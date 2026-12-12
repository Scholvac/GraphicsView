package de.sos.gvc.web.engine;

import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * One rendered frame of an {@link IWebPage}.
 * <p>
 * Frames are pooled to avoid the allocation of several megabytes per frame, therefore they are
 * reference counted: a frame listener only borrows the frame for the duration of the callback.
 * Whoever wants to keep it calls {@link #retain()} and later {@link #release()}.
 * </p>
 */
public final class WebFrame {

	private final BufferedImage			mImage;
	private final Consumer<WebFrame>	mRecycler;
	private final AtomicInteger			mReferences	= new AtomicInteger();
	private volatile long				mSequence;
	private volatile int				mWidth;
	private volatile int				mHeight;
	private volatile double				mDeviceScaleFactor	= 1;

	/**
	 * @param image    image of type {@link BufferedImage#TYPE_INT_ARGB_PRE}
	 * @param recycler called once the last reference has been released, may be {@code null}
	 */
	public WebFrame(final BufferedImage image, final Consumer<WebFrame> recycler) {
		mImage = image;
		mRecycler = recycler;
		mWidth = image.getWidth();
		mHeight = image.getHeight();
	}

	/** (Re-)initializes a pooled frame; used by the producer of the frame, sets the reference count to 1. */
	public WebFrame init(final long sequence, final int width, final int height, final double deviceScaleFactor) {
		mSequence = sequence;
		mWidth = width;
		mHeight = height;
		mDeviceScaleFactor = deviceScaleFactor;
		mReferences.set(1);
		return this;
	}

	/**
	 * @return the (premultiplied ARGB) image. Only the area {@code [0, getWidth()) x [0, getHeight())}
	 *         is valid, pooled images may be larger than the frame.
	 */
	public BufferedImage getImage() {
		return mImage;
	}

	public int getWidth() {
		return mWidth;
	}

	public int getHeight() {
		return mHeight;
	}

	/** @return device pixels per CSS pixel of this frame */
	public double getDeviceScaleFactor() {
		return mDeviceScaleFactor;
	}

	/** @return increasing number of the frame within its page */
	public long getSequence() {
		return mSequence;
	}

	/** @return false, if the frame has already been recycled */
	public boolean retain() {
		while (true) {
			final int r = mReferences.get();
			if (r <= 0)
				return false;
			if (mReferences.compareAndSet(r, r + 1))
				return true;
		}
	}

	public void release() {
		final int r = mReferences.decrementAndGet();
		if (r == 0 && mRecycler != null)
			mRecycler.accept(this);
		else if (r < 0)
			mReferences.set(0);
	}

	/** @return alpha value (0..255) of the given pixel, 0 outside of the frame */
	public int alphaAt(final int x, final int y) {
		if (x < 0 || y < 0 || x >= mWidth || y >= mHeight)
			return 0;
		return mImage.getRGB(x, y) >>> 24;
	}
}
