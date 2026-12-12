package de.sos.gvc.web.engine;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import de.sos.gvc.web.bridge.JsBridge;

/**
 * One off-screen web page (HTML, JavaScript, Canvas, WebGL) rendered by an {@link IWebEngine}.
 * <p>
 * A page never shows a window. Its output is delivered as {@link WebFrame}s whenever the content
 * changed, input events are injected programmatically. All methods are thread safe.
 * </p>
 */
public interface IWebPage extends AutoCloseable {

	/**
	 * Statistics about the received frames.
	 */
	final class FrameStatistics {
		private final long		mFrames;
		private final double	mDecodeMillis;
		private final double	mFps;

		public FrameStatistics(final long frames, final double decodeMillis, final double fps) {
			mFrames = frames;
			mDecodeMillis = decodeMillis;
			mFps = fps;
		}

		/** @return number of frames received since the page has been created */
		public long getFrames() {
			return mFrames;
		}

		/** @return average time to decode a frame (milliseconds) */
		public double getDecodeMillis() {
			return mDecodeMillis;
		}

		/** @return current frame rate, 0 if the page did not change within the last second */
		public double getFps() {
			return mFps;
		}

		@Override
		public String toString() {
			return String.format("frames=%d, decode=%.1fms, fps=%.1f", mFrames, mDecodeMillis, mFps);
		}
	}

	/** Loads the given URL; completes once the page fired its {@code load} event. */
	CompletableFuture<Void> navigate(String url);

	/**
	 * Loads an HTML document from a string. The document is served from the virtual origin
	 * ({@link de.sos.gvc.web.resource.IResourceResolver#ORIGIN}), thus relative URLs are resolved
	 * by the page's resource resolver.
	 */
	CompletableFuture<Void> loadHtml(String html);

	/** Resizes the page (CSS pixels). The device scale factor determines the frame resolution. */
	void resize(int cssWidth, int cssHeight, double deviceScaleFactor);

	int getCssWidth();

	int getCssHeight();

	double getDeviceScaleFactor();

	/**
	 * Evaluates a JavaScript expression. Promises are awaited, the result is converted into plain
	 * Java types (Map, List, String, Number, Boolean, null).
	 */
	CompletableFuture<Object> evaluate(String expression);

	/** @return the bidirectional Java &lt;-&gt; JavaScript channel of this page */
	JsBridge getBridge();

	void dispatchMouse(WebInput.Mouse event);

	void dispatchKey(WebInput.Key event);

	/**
	 * Registers a listener that receives each new frame on a background thread. The frame is only
	 * borrowed for the duration of the call, see {@link WebFrame}.
	 *
	 * @return runnable that removes the listener
	 */
	Runnable addFrameListener(Consumer<WebFrame> listener);

	/** @return the most recent frame (retained, the caller has to release it) or {@code null} */
	WebFrame acquireLatestFrame();

	/** Pauses the frame production (e.g. while the page is not visible). JavaScript keeps running. */
	void setPaused(boolean paused);

	boolean isPaused();

	/** Limits the number of frames per second delivered by the browser. */
	void setMaxFps(int fps);

	FrameStatistics getStatistics();

	/** Registers a callback that is called if the page or the browser terminates unexpectedly. */
	void addCrashListener(Consumer<String> listener);

	boolean isClosed();

	/** Releases all browser resources of this page. Idempotent. */
	@Override
	void close();
}
