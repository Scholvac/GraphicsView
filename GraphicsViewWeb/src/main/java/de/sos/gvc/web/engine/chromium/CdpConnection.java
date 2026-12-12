package de.sos.gvc.web.engine.chromium;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.json.Json;

/**
 * WebSocket connection to the browser endpoint of the Chrome DevTools Protocol (CDP).
 * <p>
 * CDP is Chromium's official automation interface (also used by Puppeteer,
 * Playwright and Selenium). The connection runs in <i>flattened session mode</i>: each page gets
 * its own {@link CdpSession}, all of them share this socket. Commands are correlated by id,
 * events are dispatched to the session they belong to. Only {@code java.net.http} is used.
 * </p>
 */
class CdpConnection implements AutoCloseable {

	private static final Logger LOG = GVLog.getLogger(CdpConnection.class);

	private final WebSocket											mSocket;
	private final Duration											mCommandTimeout;
	private final CdpSession									mBrowserSession;
	private final AtomicLong										mNextId		= new AtomicLong(1);
	private final Map<Long, CompletableFuture<Map<String, Object>>>	mPending	= new ConcurrentHashMap<>();
	private final Map<String, CdpSession>						mSessions	= new ConcurrentHashMap<>();
	private final AtomicBoolean										mClosed		= new AtomicBoolean();
	private final Object											mSendLock	= new Object();
	/** java.net.http.WebSocket allows only one outstanding send operation */
	private CompletableFuture<WebSocket>							mSendChain;

	private CdpConnection(final WebSocket socket, final Duration commandTimeout) {
		mSocket = socket;
		mCommandTimeout = commandTimeout;
		mSendChain = CompletableFuture.completedFuture(socket);
		mBrowserSession = new CdpSession(this, null);
	}

	static CdpConnection connect(final URI uri, final Duration commandTimeout) throws IOException {
		WindowsSocketPathFix.apply(); // must happen before the HttpClient is created
		final CdpSocketListener listener = new CdpSocketListener();
		try {
			final WebSocket ws = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(10)).build()
					.newWebSocketBuilder().buildAsync(uri, listener).get(15, TimeUnit.SECONDS);
			final CdpConnection con = new CdpConnection(ws, commandTimeout);
			listener.bind(con::onMessage, con::onClosed);
			return con;
		} catch (final Exception e) {
			throw new IOException("Could not connect to the CDP endpoint " + uri, e);
		}
	}

	/** @return the session for browser level commands (Target.*, Browser.*) */
	CdpSession getBrowserSession() {
		return mBrowserSession;
	}

	/** Attaches to the given target and returns the new session. */
	CompletableFuture<CdpSession> attach(final String targetId) {
		return mBrowserSession.send("Target.attachToTarget", Json.obj("targetId", targetId, "flatten", true)).thenApply(res -> {
			final String sessionId = (String) res.get("sessionId");
			return mSessions.computeIfAbsent(sessionId, s -> new CdpSession(this, s));
		});
	}

	void removeSession(final String sessionId) {
		if (sessionId != null)
			mSessions.remove(sessionId);
	}

	CompletableFuture<Map<String, Object>> send(final String sessionId, final String method, final Map<String, Object> params) {
		final CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
		if (mClosed.get()) {
			future.completeExceptionally(new IOException("CDP connection closed"));
			return future;
		}
		final long					id	= mNextId.getAndIncrement();
		final Map<String, Object>	msg	= Json.obj("id", id, "method", method);
		if (params != null && !params.isEmpty())
			msg.put("params", params);
		if (sessionId != null)
			msg.put("sessionId", sessionId);
		final String text = Json.write(msg);
		mPending.put(id, future);
		synchronized (mSendLock) {
			mSendChain = mSendChain.thenCompose(ws -> ws.sendText(text, true)).whenComplete((ws, ex) -> {
				if (ex != null && mPending.remove(id) != null)
					future.completeExceptionally(ex);
			}).exceptionally(ex -> mSocket); // keep the chain alive after a failure
		}
		return future.orTimeout(mCommandTimeout.toMillis(), TimeUnit.MILLISECONDS).whenComplete((r, ex) -> mPending.remove(id));
	}

	private void onMessage(final String text) {
		final Map<String, Object> msg;
		try {
			msg = Json.parseObject(text);
		} catch (final RuntimeException e) {
			LOG.warn("Unparsable CDP message: {}", e.getMessage());
			return;
		}
		if (msg.get("id") instanceof Number)
			onResponse(((Number) msg.get("id")).longValue(), msg);
		else if (msg.get("method") != null)
			onEvent((String) msg.get("method"), (String) msg.get("sessionId"), Json.get(msg, "params"));
	}

	private void onResponse(final long id, final Map<String, Object> msg) {
		final CompletableFuture<Map<String, Object>> future = mPending.remove(id);
		if (future == null)
			return;
		final Map<String, Object> error = Json.get(msg, "error");
		if (error != null) {
			future.completeExceptionally(new CdpException(Json.getString(error, "?", "message"), Json.getLong(error, 0, "code")));
		} else {
			final Map<String, Object> result = Json.get(msg, "result");
			future.complete(result != null ? result : Map.of());
		}
	}

	private void onEvent(final String method, final String sessionId, final Map<String, Object> params) {
		final Map<String, Object>	p		= params != null ? params : Map.of();
		final CdpSession		session	= sessionId == null ? mBrowserSession : mSessions.get(sessionId);
		if (session != null)
			session.dispatch(method, p);
		if ("Target.detachedFromTarget".equals(method)) {
			final CdpSession detached = mSessions.remove((String) p.get("sessionId"));
			if (detached != null)
				detached.markDetached();
		}
	}

	private void onClosed(final Throwable cause) {
		if (mClosed.getAndSet(true))
			return;
		final IOException ex = new IOException("CDP connection closed", cause);
		mPending.values().forEach(f -> f.completeExceptionally(ex));
		mPending.clear();
		mSessions.values().forEach(CdpSession::markDetached);
		mBrowserSession.markDetached();
	}

	boolean isClosed() {
		return mClosed.get();
	}

	@Override
	public void close() {
		if (mClosed.get())
			return;
		try {
			mSocket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS);
		} catch (final Exception e) {
			mSocket.abort();
		}
		onClosed(null);
	}
}
