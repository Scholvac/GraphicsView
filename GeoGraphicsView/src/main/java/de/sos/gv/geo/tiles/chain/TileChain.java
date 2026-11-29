package de.sos.gv.geo.tiles.chain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import de.sos.gv.geo.tiles.chain.Cancellation.CancellationToken;
import de.sos.gv.geo.tiles.chain.TilePayload.Encoded;
import de.sos.gv.geo.tiles.chain.TilePayload.Image;

/**
 * Orchestrates the multi-stage tile cache pipeline.
 *
 * <h2>How it works</h2>
 * <ol>
 *   <li><b>Request arrives</b> via {@link #getImage}. If the same tile is already being
 *       fetched, the new caller joins that in-flight future (deduplication via {@code mInFlight}).
 *       No duplicate network or disk operations are started.</li>
 *   <li><b>Stages are searched</b> in order (fastest first). The first stage that returns
 *       a non-empty result wins.</li>
 *   <li><b>Single-copy promotion</b>: the found payload is moved to the highest stage that
 *       accepts its format. The source stage entry is deleted. Format conversion
 *       (ENCODED↔IMAGE) is handled by {@link ImageIOTranscoder} as needed.</li>
 *   <li><b>Eviction-to-demotion</b>: when a stage evicts a tile due to budget pressure,
 *       the {@link EvictionListener} wired in the constructor pushes it down to the next
 *       compatible stage. These background writes are tracked in {@code mBackgroundOps}.</li>
 * </ol>
 *
 * <h2>Synchronisation</h2>
 * <ul>
 *   <li>{@link #whenIdle()}           — all active tile requests done</li>
 *   <li>{@link #whenBackgroundIdle()} — all eviction-demotion background writes done</li>
 *   <li>{@link #whenTrulyIdle()}      — both, polling until no new work appears</li>
 * </ul>
 *
 * <p>Touch this class if the promotion strategy, deduplication logic, or eviction-wiring
 * needs to change. To add or reorder stages, change the list passed to the constructor.
 */
public class TileChain {
	private final List<TileStage> 					mStages; // 0 = fastest, last = slowest
	private final ImageIOTranscoder 				mTranscoder;
	private final TileExecutors 					mExecs;
	private final ConcurrentHashMap<String, Group> 	mInFlight = new ConcurrentHashMap<String, Group>();
	// Tracks background move/encode operations triggered by evictions/promotions
	private final Set<CompletableFuture<?>> 		mBackgroundOps = Collections.newSetFromMap(new ConcurrentHashMap<CompletableFuture<?>, Boolean>());


	private static final class Group {
		final AtomicInteger subscribers = new AtomicInteger(0);
		final CompletableFuture<TilePayload.Image> future;
		Group(final CompletableFuture<TilePayload.Image> f){ this.future = f; }
	}

	public TileChain(final List<TileStage> stages, final ImageIOTranscoder transcoder, final TileExecutors execs){
		this.mStages = Collections.unmodifiableList(new ArrayList<TileStage>(stages));
		this.mTranscoder = transcoder;
		this.mExecs = execs;
		wireEvictions();
	}

	/**
	 * Returns a CompletableFuture that completes when all currently active
	 * tile requests (the Group futures in 'inFlight') have finished —
	 * whether they complete normally, fail, or are cancelled.
	 *
	 * New requests started after this call are not tracked by the returned future.
	 */
	public CompletableFuture<Void> whenIdle() {
		// Take a snapshot of all active Group futures
		final java.util.List<CompletableFuture<?>> list = new java.util.ArrayList<>();
		for (final Group g : mInFlight.values())
			list.add(g.future);
		if (list.isEmpty())
			return CompletableFuture.completedFuture(null);
		return CompletableFuture.allOf(list.toArray(new CompletableFuture<?>[0]));
	}

	/**
	 * Completes when all currently pending background operations (eviction demotions, etc.) are finished.
	 */
	public CompletableFuture<Void> whenBackgroundIdle() {
		final CompletableFuture<?>[] snap = mBackgroundOps.toArray(new CompletableFuture<?>[0]);
		return snap.length == 0 ? CompletableFuture.completedFuture(null) : CompletableFuture.allOf(snap);
	}

	/**
	 * Returns a CompletableFuture that completes only when the chain is truly idle —
	 * meaning all currently active requests are finished, and no new requests
	 * have appeared in the meantime.
	 *
	 * ⚠️ Warning: if new requests keep being submitted continuously,
	 * this method may never complete.
	 */
	public CompletableFuture<Void> whenTrulyIdle() {
		return whenIdle().thenCompose(v -> mInFlight.isEmpty()
				? CompletableFuture.completedFuture(null)
						: whenTrulyIdle());
	}
	// Wire eviction degradation: stage i -> first lower stage that accepts the payload
	private void wireEvictions(){
		for (int i=0;i<mStages.size();i++){
			final int from = i;
			final TileStage s = mStages.get(i);
			s.setEvictionListener((key, payload) -> {
				// find first lower stage that accepts payload.kind
				for (int j=from+1;j<mStages.size();j++){
					final TileStage lower = mStages.get(j);
					if (lower.accepts().contains(payload.kind())) {
						// Move down: put to lower
						final TileId id = keyToId(key);
						if (id != null)
							trackBackground(lower.put(id, payload, CancellationToken.none()));
						return;
					} else if (payload.kind()==TilePayload.Kind.IMAGE && lower.accepts().contains(TilePayload.Kind.ENCODED)) {
						// Re-encode to bytes then store
						final TileId id = keyToId(key);
						if (id != null)
							mTranscoder.encodePng((TilePayload.Image)payload, CancellationToken.none())
							.thenCompose(enc -> trackBackground(lower.put(id, enc, CancellationToken.none())));
						return;
					}
				}
				// no lower stage accepts this payload — drop it
			});
		}
	}

	private <T> CompletableFuture<T> trackBackground(final CompletableFuture<T> f) {
		mBackgroundOps.add(f);
		f.whenComplete((x, e) -> mBackgroundOps.remove(f));
		return f;
	}


	// Parse key back to TileId (our keys are style/z/x/y.ext)
	private TileId keyToId(final String key){
		try {
			final String[] parts = key.split("/");
			final String style = parts[0];
			final int z = Integer.parseInt(parts[1]);
			final int x = Integer.parseInt(parts[2]);
			final String[] rest = parts[3].split("\\.");
			final int y = Integer.parseInt(rest[0]);
			final String ext = rest[1];
			return new TileId(z,x,y,style,ext);
		} catch (final Exception e){ return null; }
	}

	public CompletableFuture<TilePayload.Image> getImage(final TileId id, final CancellationToken ct){
		final String key = id.cacheKey();

		final Group g = mInFlight.compute(key, (k, existing) -> {
			if (existing != null) {
				existing.subscribers.incrementAndGet();
				return existing;
			}
			final CompletableFuture<TilePayload.Image> core = resolveSingleCopy(id, ct);
			final Group created = new Group(core);
			created.subscribers.set(1);
			return created;
		});

		final CompletableFuture<TilePayload.Image> perCaller = new CompletableFuture<TilePayload.Image>();
		g.future.whenComplete((img, ex) -> {
			if (!perCaller.isCancelled())
				if (ex != null)
					perCaller.completeExceptionally(ex);
				else
					perCaller.complete(img);
		});
		perCaller.whenComplete((r, ex) -> {
			final int left = g.subscribers.decrementAndGet();
			if (perCaller.isCancelled() && left <= 0)
				g.future.cancel(true);
			if (left <= 0)
				mInFlight.remove(key, g);
		});

		if (ct != null && ct.isCancelled())
			perCaller.cancel(true);
		return perCaller;
	}

	// Write-through policy: after resolving from stage i, COPY it into all faster writable stages.
	private CompletableFuture<TilePayload.Image> resolveSingleCopy(final TileId id, final CancellationToken ct){
		// Step 1: search stages in order
		CompletableFuture<LocatedPayload> cursor = CompletableFuture.completedFuture(new LocatedPayload(-1, null));

		for (int i=0;i<mStages.size();i++){
			final int idx = i;
			final TileStage s = mStages.get(i);
			cursor = cursor.thenCompose((Function<LocatedPayload, CompletableFuture<LocatedPayload>>) prev -> {
				if (ct!=null && ct.isCancelled())
					return cancelledLocated();
				if (prev.payload != null)
					return CompletableFuture.completedFuture(prev);
				return s.get(id, ct).thenApply(opt -> {
					if (opt.isPresent()) return new LocatedPayload(idx, opt.get());
					return new LocatedPayload(-1, null);
				});
			});
		}

		// Step 2: if found at i with payload P, warm all faster writable stages.
		return cursor.thenCompose((Function<LocatedPayload, CompletableFuture<Image>>) loc -> {
			if (ct!=null && ct.isCancelled())
				return cancelled();
			if (loc.payload == null)
				return failed(new NoSuchElementException("Tile not found"));

			final CompletableFuture<TilePayload.Image> imgFuture = materializeImage(loc.payload, ct);
			return imgFuture.thenCompose((Function<Image, CompletableFuture<Image>>) img ->
				populateFasterStages(id, loc.index, loc.payload, img, ct).thenApply(v -> img));
		});
	}

	private CompletableFuture<TilePayload.Image> materializeImage(final TilePayload payload, final CancellationToken ct) {
		if (payload.kind() == TilePayload.Kind.IMAGE)
			return CompletableFuture.completedFuture((TilePayload.Image) payload);
		return mTranscoder.decode((TilePayload.Encoded) payload, ct);
	}

	private CompletableFuture<TilePayload.Encoded> materializeEncoded(final TilePayload payload, final TilePayload.Image image, final CancellationToken ct) {
		if (payload.kind() == TilePayload.Kind.ENCODED)
			return CompletableFuture.completedFuture((TilePayload.Encoded) payload);
		return mTranscoder.encodePng(image, ct);
	}

	private CompletableFuture<Void> populateFasterStages(final TileId id, final int sourceIndex,
			final TilePayload payload, final TilePayload.Image image, final CancellationToken ct) {
		CompletableFuture<TilePayload.Encoded> encodedFuture = null;
		CompletableFuture<Void> writes = CompletableFuture.completedFuture(null);

		for (int i = 0; i < sourceIndex; i++) {
			final TileStage stage = mStages.get(i);
			if (stage.accepts().contains(TilePayload.Kind.IMAGE)) {
				writes = writes.thenCompose(v -> stage.put(id, image, ct));
			} else if (stage.accepts().contains(TilePayload.Kind.ENCODED)) {
				if (encodedFuture == null)
					encodedFuture = materializeEncoded(payload, image, ct);
				final CompletableFuture<TilePayload.Encoded> cachedEncodedFuture = encodedFuture;
				writes = writes.thenCompose(v -> cachedEncodedFuture.thenCompose(enc -> stage.put(id, enc, ct)));
			}
		}
		return writes;
	}

	private static final class LocatedPayload {
		final int index;
		final TilePayload payload;
		LocatedPayload(final int index, final TilePayload payload){ this.index=index; this.payload=payload; }
	}

	private static <T> CompletableFuture<T> failed(final Throwable t){ final CompletableFuture<T> f=new CompletableFuture<T>(); f.completeExceptionally(t); return f; }
	private static <T> CompletableFuture<T> cancelled(){ final CompletableFuture<T> f=new CompletableFuture<T>(); f.cancel(true); return f; }
	private static CompletableFuture<LocatedPayload> cancelledLocated(){ final CompletableFuture<LocatedPayload> f=new CompletableFuture<LocatedPayload>(); f.cancel(true); return f; }
}
