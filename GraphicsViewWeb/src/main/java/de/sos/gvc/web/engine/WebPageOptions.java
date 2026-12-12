package de.sos.gvc.web.engine;

import de.sos.gvc.web.resource.IResourceResolver;

/**
 * Configuration of a single web page. Instances are immutable, see {@link #builder()}.
 */
public final class WebPageOptions {

	private final int				mWidth;
	private final int				mHeight;
	private final double			mDeviceScaleFactor;
	private final boolean			mTransparent;
	private final int				mMaxFps;
	private final IResourceResolver	mResolver;

	private WebPageOptions(final Builder b) {
		mWidth = b.mWidth;
		mHeight = b.mHeight;
		mDeviceScaleFactor = b.mDeviceScaleFactor;
		mTransparent = b.mTransparent;
		mMaxFps = b.mMaxFps;
		mResolver = b.mResolver;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** @return width in CSS pixels */
	public int getWidth() {
		return mWidth;
	}

	/** @return height in CSS pixels */
	public int getHeight() {
		return mHeight;
	}

	/** @return device pixels per CSS pixel */
	public double getDeviceScaleFactor() {
		return mDeviceScaleFactor;
	}

	/** @return true if the page background is transparent (default), false for a white background */
	public boolean isTransparent() {
		return mTransparent;
	}

	public int getMaxFps() {
		return mMaxFps;
	}

	/** @return resolver for resources below the virtual origin, may be {@code null} */
	public IResourceResolver getResolver() {
		return mResolver;
	}

	/**
	 * Builder for {@link WebPageOptions}.
	 */
	public static final class Builder {
		private int					mWidth				= 800;
		private int					mHeight				= 600;
		private double				mDeviceScaleFactor	= 1.0;
		private boolean				mTransparent		= true;
		private int					mMaxFps				= 30;
		private IResourceResolver	mResolver;

		private Builder() {
		}

		/** @param width  width in CSS pixels
		 *  @param height height in CSS pixels */
		public Builder size(final int width, final int height) {
			mWidth = Math.max(1, width);
			mHeight = Math.max(1, height);
			return this;
		}

		public Builder deviceScaleFactor(final double factor) {
			mDeviceScaleFactor = factor > 0 ? factor : 1;
			return this;
		}

		public Builder transparent(final boolean transparent) {
			mTransparent = transparent;
			return this;
		}

		public Builder maxFps(final int fps) {
			mMaxFps = Math.max(1, Math.min(120, fps));
			return this;
		}

		public Builder resolver(final IResourceResolver resolver) {
			mResolver = resolver;
			return this;
		}

		public WebPageOptions build() {
			return new WebPageOptions(this);
		}
	}
}
