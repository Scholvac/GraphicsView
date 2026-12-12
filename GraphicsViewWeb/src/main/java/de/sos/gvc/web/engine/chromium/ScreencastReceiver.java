package de.sos.gvc.web.engine.chromium;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.IWebPage.FrameStatistics;
import de.sos.gvc.web.engine.WebFrame;
import de.sos.gvc.web.json.Json;

/**
 * Receives the frames of a page through the CDP screencast.
 * <p>
 * The browser only sends a frame when the content of the page changed, so a static page costs
 * nothing. The frame rate is limited by delaying the acknowledge of a frame. Frames are decoded
 * by the {@link PngDecoder} into a small pool of images to avoid allocations per frame.
 * </p>
 */
final class ScreencastReceiver {

	private static final Logger				LOG			= GVLog.getLogger(ScreencastReceiver.class);
	private static final int				MAX_POOL	= 4;

	private final CdpSession			mSession;
	private final IWebPage					mPage;
	private final PngDecoder				mDecoder	= new PngDecoder();
	private final ArrayDeque<WebFrame>		mPool		= new ArrayDeque<>();
	private final List<Consumer<WebFrame>>	mListeners	= new CopyOnWriteArrayList<>();
	private final AtomicBoolean				mRunning	= new AtomicBoolean();
	private final Object					mFrameLock	= new Object();
	private final long[]					mFrameTimes	= new long[30];
	private WebFrame						mLatest;
	private long							mSequence;
	private int								mFrameCount;
	private double							mDecodeMillis;
	private volatile int					mMaxFps;
	private volatile long					mLastAck;
	private volatile boolean				mPaused;
	private volatile boolean				mClosed;

	ScreencastReceiver(final CdpSession session, final IWebPage page, final int maxFps) {
		mSession = session;
		mPage = page;
		mMaxFps = maxFps;
		session.addListener("Page.screencastFrame", this::onFrame);
	}

	void setMaxFps(final int fps) {
		mMaxFps = Math.max(1, Math.min(120, fps));
	}

	void setPaused(final boolean paused) {
		mPaused = paused;
		update();
	}

	boolean isPaused() {
		return mPaused;
	}

	/** Starts or stops the screencast according to the paused / closed state. */
	void update() {
		final boolean shouldRun = !mPaused && !mClosed;
		if (shouldRun && mRunning.compareAndSet(false, true)) {
			final Map<String, Object> params = Json.obj("format", "png", "everyNthFrame", 1,
					"maxWidth", (int) Math.ceil(mPage.getCssWidth() * mPage.getDeviceScaleFactor()),
					"maxHeight", (int) Math.ceil(mPage.getCssHeight() * mPage.getDeviceScaleFactor()));
			mSession.send("Page.startScreencast", params).whenComplete((r, ex) -> {
				if (ex == null || mClosed || mSession.isDetached())
					return;
				// e.g. "Not attached to an active page" while a navigation swaps the renderer: retry
				LOG.debug("startScreencast failed ({}), retrying", ex.getMessage());
				mRunning.set(false);
				CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS).execute(this::update);
			});
		} else if (!shouldRun && mRunning.compareAndSet(true, false)) {
			mSession.post("Page.stopScreencast", null);
		}
	}

	/** Restarts the screencast, e.g. after a resize or a navigation (renderer may have changed). */
	void restart() {
		if (mRunning.compareAndSet(true, false))
			mSession.post("Page.stopScreencast", null);
		update();
	}

	private void onFrame(final Map<String, Object> params) {
		if (mClosed)
			return;
		try {
			final long		t0		= System.nanoTime();
			final WebFrame	frame	= decode(Base64.getDecoder().decode((String) params.get("data")));
			updateStatistics((System.nanoTime() - t0) / 1e6);
			publish(frame);
		} catch (final IOException | RuntimeException e) {
			LOG.debug("Screencast frame dropped: {}", e.toString());
		}
		acknowledge(params.get("sessionId"));
	}

	/** Delaying the acknowledge limits the frame rate of the browser. */
	private void acknowledge(final Object frameSessionId) {
		final long wait = mLastAck + 1_000_000_000L / mMaxFps - System.nanoTime();
		if (wait > 0) {
			try {
				TimeUnit.NANOSECONDS.sleep(wait);
			} catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		mLastAck = System.nanoTime();
		mSession.post("Page.screencastFrameAck", Json.obj("sessionId", frameSessionId));
	}

	private WebFrame decode(final byte[] png) throws IOException {
		final int	cssWidth	= mPage.getCssWidth();
		final double dsf		= mPage.getDeviceScaleFactor();
		synchronized (mDecoder) { // close() disposes the decoder
			if (mClosed)
				throw new IOException("closed");
			WebFrame frame = obtain((int) Math.ceil(cssWidth * dsf), (int) Math.ceil(mPage.getCssHeight() * dsf));
			// Chromium's screencast PNGs carry premultiplied colours (unlike its screenshots)
			if (!mDecoder.decode(png, frame.getImage(), true)) {
				recycle(frame);
				frame = obtain(mDecoder.getWidth(), mDecoder.getHeight());
				if (!mDecoder.decode(png, frame.getImage(), true))
					throw new IOException("PNG decoding failed");
			}
			return frame.init(++mSequence, mDecoder.getWidth(), mDecoder.getHeight(), mDecoder.getWidth() / (double) Math.max(1, cssWidth));
		}
	}

	/** @return a pooled frame whose image is at least w x h (but not much larger) or a new one */
	private WebFrame obtain(final int w, final int h) {
		synchronized (mPool) {
			for (final Iterator<WebFrame> it = mPool.iterator(); it.hasNext();) {
				final WebFrame		frame	= it.next();
				final BufferedImage	img		= frame.getImage();
				if (img.getWidth() >= w && img.getHeight() >= h && (long) img.getWidth() * img.getHeight() <= 2L * Math.max(1, (long) w * h)) {
					it.remove();
					return frame;
				}
			}
		}
		return new WebFrame(new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB_PRE), this::recycle);
	}

	private void recycle(final WebFrame frame) {
		synchronized (mPool) {
			if (!mClosed && mPool.size() < MAX_POOL)
				mPool.addLast(frame);
		}
	}

	private void publish(final WebFrame frame) {
		for (final Consumer<WebFrame> l : mListeners) {
			try {
				l.accept(frame);
			} catch (final RuntimeException e) {
				LOG.warn("Frame listener failed", e);
			}
		}
		final WebFrame old;
		synchronized (mFrameLock) {
			old = mLatest;
			mLatest = frame; // takes over the initial reference
		}
		if (old != null)
			old.release();
	}

	Runnable addListener(final Consumer<WebFrame> listener) {
		mListeners.add(listener);
		return () -> mListeners.remove(listener);
	}

	WebFrame acquireLatest() {
		synchronized (mFrameLock) {
			return mLatest != null && mLatest.retain() ? mLatest : null;
		}
	}

	private synchronized void updateStatistics(final double decodeMillis) {
		mDecodeMillis = mDecodeMillis == 0 ? decodeMillis : mDecodeMillis * 0.9 + decodeMillis * 0.1;
		mFrameTimes[mFrameCount++ % mFrameTimes.length] = System.nanoTime();
	}

	synchronized FrameStatistics getStatistics() {
		final int	n	= Math.min(mFrameCount, mFrameTimes.length);
		double		fps	= 0;
		if (n >= 2) {
			final long newest = mFrameTimes[(mFrameCount - 1) % mFrameTimes.length];
			final long oldest = mFrameTimes[(mFrameCount - n) % mFrameTimes.length];
			if (System.nanoTime() - newest < 1_000_000_000L && newest > oldest)
				fps = (n - 1) * 1e9 / (newest - oldest);
		}
		return new FrameStatistics(mFrameCount, mDecodeMillis, fps);
	}

	void close() {
		mClosed = true;
		synchronized (mFrameLock) {
			if (mLatest != null)
				mLatest.release();
			mLatest = null;
		}
		synchronized (mPool) {
			mPool.clear();
		}
		synchronized (mDecoder) {
			mDecoder.dispose();
		}
	}
}
