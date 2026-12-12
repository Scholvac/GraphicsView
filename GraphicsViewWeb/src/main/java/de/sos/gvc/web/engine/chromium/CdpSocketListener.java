package de.sos.gvc.web.engine.chromium;

import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * WebSocket listener of the {@link CdpConnection}: assembles fragmented text messages and
 * hands them over to a single dispatch thread, so the HTTP client's selector thread is never
 * blocked by message processing.
 */
class CdpSocketListener implements WebSocket.Listener {

	private static final int		MAX_RETAINED_BUFFER	= 1 << 22;

	private final StringBuilder		mBuffer				= new StringBuilder();
	private final List<String>		mEarlyMessages		= new ArrayList<>();
	private final ExecutorService	mDispatcher			= Executors.newSingleThreadExecutor(r -> {
		final Thread t = new Thread(r, "gvw-cdp-dispatch");
		t.setDaemon(true);
		return t;
	});
	private volatile Consumer<String>		mMessageHandler;
	private volatile Consumer<Throwable>	mCloseHandler;

	/** Connects the listener to its connection; messages received before are delivered now. */
	void bind(final Consumer<String> messageHandler, final Consumer<Throwable> closeHandler) {
		synchronized (mEarlyMessages) {
			mMessageHandler = messageHandler;
			mCloseHandler = closeHandler;
			for (final String m : mEarlyMessages)
				mDispatcher.execute(() -> messageHandler.accept(m));
			mEarlyMessages.clear();
		}
	}

	@Override
	public void onOpen(final WebSocket webSocket) {
		webSocket.request(1);
	}

	@Override
	public CompletionStage<?> onText(final WebSocket webSocket, final CharSequence data, final boolean last) {
		mBuffer.append(data);
		if (last) {
			final String message = mBuffer.toString();
			mBuffer.setLength(0);
			if (mBuffer.capacity() > MAX_RETAINED_BUFFER)
				mBuffer.trimToSize(); // do not keep the buffer of a large frame forever
			deliver(message);
		}
		webSocket.request(1);
		return null;
	}

	private void deliver(final String message) {
		synchronized (mEarlyMessages) {
			final Consumer<String> handler = mMessageHandler;
			if (handler == null)
				mEarlyMessages.add(message);
			else
				mDispatcher.execute(() -> handler.accept(message));
		}
	}

	@Override
	public CompletionStage<?> onBinary(final WebSocket webSocket, final ByteBuffer data, final boolean last) {
		webSocket.request(1);
		return null;
	}

	@Override
	public CompletionStage<?> onClose(final WebSocket webSocket, final int statusCode, final String reason) {
		closed(null);
		return null;
	}

	@Override
	public void onError(final WebSocket webSocket, final Throwable error) {
		closed(error);
	}

	private void closed(final Throwable cause) {
		final Consumer<Throwable> handler = mCloseHandler;
		if (mDispatcher.isShutdown())
			return;
		if (handler != null)
			mDispatcher.execute(() -> handler.accept(cause));
		mDispatcher.shutdown();
	}
}
