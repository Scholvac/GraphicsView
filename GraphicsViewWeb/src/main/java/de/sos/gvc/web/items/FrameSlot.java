package de.sos.gvc.web.items;

import java.util.concurrent.atomic.AtomicReference;

import de.sos.gvc.web.engine.WebFrame;

/**
 * Double buffer of reference counted {@link WebFrame}s: the frame thread offers new frames, the
 * render thread takes the pending frame and displays it. Every frame held by the slot is retained
 * once; replaced frames are released.
 */
final class FrameSlot {

	private final AtomicReference<WebFrame>	mPending	= new AtomicReference<>();
	private final Object					mLock		= new Object();
	private WebFrame						mDisplayed;

	/**
	 * Queues the frame (any thread), replacing a pending frame that has not been taken yet.
	 *
	 * @return false if the frame could not be retained (already recycled)
	 */
	boolean offer(final WebFrame frame) {
		if (!frame.retain())
			return false;
		release(mPending.getAndSet(frame));
		return true;
	}

	/** @return the pending frame (ownership moves to the caller) or {@code null} */
	WebFrame takePending() {
		return mPending.getAndSet(null);
	}

	/** Displays the frame; takes over its reference. */
	void display(final WebFrame frame) {
		final WebFrame old;
		synchronized (mLock) {
			old = mDisplayed;
			mDisplayed = frame;
		}
		release(old);
	}

	/** @return the displayed frame (retained, the caller has to release it) or {@code null} */
	WebFrame acquireDisplayed() {
		synchronized (mLock) {
			return mDisplayed != null && mDisplayed.retain() ? mDisplayed : null;
		}
	}

	/** Releases the pending and the displayed frame. */
	void clear() {
		release(mPending.getAndSet(null));
		display(null);
	}

	private static void release(final WebFrame frame) {
		if (frame != null)
			frame.release();
	}
}
