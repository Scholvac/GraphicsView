package de.sos.gvc.web.engine.chromium;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;

/**
 * A CDP session, either browser level or attached to one page.
 * <p>
 * Events are delivered on a dedicated thread per session, therefore event listeners may wait for
 * command results without blocking the connection.
 * </p>
 */
class CdpSession {

	private static final Logger LOG = GVLog.getLogger(CdpSession.class);

	private final CdpConnection							mConnection;
	private final String										mSessionId;
	private final Map<String, List<Consumer<Map<String, Object>>>>	mListeners	= new ConcurrentHashMap<>();
	private final ExecutorService								mEventThread;
	private volatile boolean									mDetached;

	CdpSession(final CdpConnection connection, final String sessionId) {
		mConnection = connection;
		mSessionId = sessionId;
		final String name = "gvw-cdp-" + (sessionId == null ? "browser" : sessionId.substring(0, Math.min(8, sessionId.length())));
		mEventThread = Executors.newSingleThreadExecutor(r -> {
			final Thread t = new Thread(r, name);
			t.setDaemon(true);
			return t;
		});
	}

	boolean isDetached() {
		return mDetached || mConnection.isClosed();
	}

	CompletableFuture<Map<String, Object>> send(final String method) {
		return send(method, null);
	}

	CompletableFuture<Map<String, Object>> send(final String method, final Map<String, Object> params) {
		if (mDetached)
			return CompletableFuture.failedFuture(new IllegalStateException("Session detached"));
		return mConnection.send(mSessionId, method, params);
	}

	/** Sends a command without waiting for the result; failures are logged (debug). */
	void post(final String method, final Map<String, Object> params) {
		send(method, params).exceptionally(ex -> {
			LOG.debug("{} failed: {}", method, ex.getMessage());
			return null;
		});
	}

	/** @return runnable that removes the listener */
	Runnable addListener(final String event, final Consumer<Map<String, Object>> listener) {
		mListeners.computeIfAbsent(event, k -> new CopyOnWriteArrayList<>()).add(listener);
		return () -> mListeners.getOrDefault(event, List.of()).remove(listener);
	}

	void dispatch(final String event, final Map<String, Object> params) {
		final List<Consumer<Map<String, Object>>> list = mListeners.get(event);
		if (list == null || list.isEmpty() || mEventThread.isShutdown())
			return;
		mEventThread.execute(() -> {
			for (final Consumer<Map<String, Object>> l : list) {
				try {
					l.accept(params);
				} catch (final RuntimeException e) {
					LOG.warn("Listener of " + event + " failed", e);
				}
			}
		});
	}

	void markDetached() {
		mDetached = true;
		mEventThread.shutdown();
	}

	/** Detaches the session locally, the target itself is not closed. */
	void dispose() {
		mConnection.removeSession(mSessionId);
		markDetached();
		mListeners.clear();
	}
}
