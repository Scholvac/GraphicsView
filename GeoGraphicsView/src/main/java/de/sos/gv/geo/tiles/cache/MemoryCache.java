package de.sos.gv.geo.tiles.cache;

import java.awt.image.BufferedImage;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

import de.sos.gv.geo.tiles.ITileImageProvider;
import de.sos.gv.geo.tiles.SizeUnit;
import de.sos.gv.geo.tiles.TileInfo;

/** Thread-safe FIFO cache. The wrapped provider must support concurrent loads. */
public class MemoryCache implements ITileImageProvider {

	private static final class CacheEntry {
		private final BufferedImage mImage;
		private final long mLength;

		private CacheEntry(final BufferedImage image) {
			mImage = image;
			mLength = (long) image.getWidth() * image.getHeight() * 4;
		}
	}

	private final Map<TileInfo, CacheEntry>	mCache = new LinkedHashMap<>();
	private final ITileImageProvider			mProvider;
	private long								mMaxSize;
	private long								mCurrentSize;

	public MemoryCache(final ITileImageProvider provider,
			final long size, final SizeUnit unit) {
		this(provider, size, unit, null);
	}

	/** The executor parameter is retained for compatibility; loading remains synchronous. */
	public MemoryCache(final ITileImageProvider provider,
			final long size, final SizeUnit unit, final Executor executor) {
		mProvider = Objects.requireNonNull(provider, "provider");
		setMaxmimumSize(size, unit);
	}

	public synchronized void setMaxmimumSize(final long size, final SizeUnit unit) {
		mMaxSize = Math.max(0, Objects.requireNonNull(unit, "unit").toBytes(size));
		enforceMaximumSize();
	}

	@Override
	public BufferedImage load(final TileInfo info) {
		Objects.requireNonNull(info, "info");

		synchronized (this) {
			final CacheEntry entry = mCache.get(info);
			if (entry != null)
				return entry.mImage;
		}

		// Loading must not block access to other cached tiles.
		final BufferedImage image = mProvider.load(info);
		if (image == null)
			return null;

		final CacheEntry loaded = new CacheEntry(image);

		synchronized (this) {
			// Another thread may have loaded the same tile in the meantime.
			final CacheEntry existing = mCache.get(info);
			if (existing != null)
				return existing.mImage;

			// Oversized tiles are returned without evicting the entire cache.
			if (loaded.mLength > mMaxSize)
				return image;

			mCache.put(info, loaded);
			mCurrentSize += loaded.mLength;
			enforceMaximumSize();
		}

		return image;
	}

	/** Called only while holding this instance's monitor. */
	private void enforceMaximumSize() {
		final Iterator<CacheEntry> iterator = mCache.values().iterator();
		while (mCurrentSize > mMaxSize && iterator.hasNext()) {
			mCurrentSize -= iterator.next().mLength;
			iterator.remove();
		}
	}

	@Override
	public synchronized void free(final TileInfo info, final BufferedImage image) {
		final CacheEntry removed = mCache.remove(Objects.requireNonNull(info, "info"));
		if (removed != null)
			mCurrentSize -= removed.mLength;
	}
}