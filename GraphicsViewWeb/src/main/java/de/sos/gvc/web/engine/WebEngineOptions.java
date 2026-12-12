package de.sos.gvc.web.engine;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Configuration of a web engine. Instances are immutable, see {@link #builder()}.
 */
public final class WebEngineOptions {

	/**
	 * How the browser rasterizes WebGL and canvas content.
	 */
	public enum GpuMode {
		/** Browser decides; software fallback (SwiftShader) is allowed. Recommended. */
		AUTO,
		/** Prefer the GPU (ignores the GPU blocklist). Falls back to software if not available. */
		HARDWARE,
		/** Force software rendering. Works everywhere, including CI machines and VMs without GPU. */
		SOFTWARE,
		/** No GPU process at all: WebGL is not available, HTML and Canvas2D work. Lowest memory footprint. */
		DISABLED
	}

	private final Path			mBrowserPath;
	private final GpuMode		mGpuMode;
	private final List<String>	mExtraArguments;
	private final Boolean		mSandbox;
	private final Duration		mStartupTimeout;
	private final Duration		mCommandTimeout;
	private final boolean		mLogBrowserOutput;

	private WebEngineOptions(final Builder b) {
		mBrowserPath = b.mBrowserPath;
		mGpuMode = b.mGpuMode;
		mExtraArguments = Collections.unmodifiableList(new ArrayList<>(b.mExtraArguments));
		mSandbox = b.mSandbox;
		mStartupTimeout = b.mStartupTimeout;
		mCommandTimeout = b.mCommandTimeout;
		mLogBrowserOutput = b.mLogBrowserOutput;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** @return explicit browser executable or {@code null} for auto detection */
	public Path getBrowserPath() {
		return mBrowserPath;
	}

	public GpuMode getGpuMode() {
		return mGpuMode;
	}

	/** @return additional command line switches of the browser */
	public List<String> getExtraArguments() {
		return mExtraArguments;
	}

	/** @return {@code null}: automatic (disabled when running as root on Linux, which Chromium requires) */
	public Boolean getSandbox() {
		return mSandbox;
	}

	public Duration getStartupTimeout() {
		return mStartupTimeout;
	}

	public Duration getCommandTimeout() {
		return mCommandTimeout;
	}

	/** @return true, if the browser's console output shall be logged (debug level) */
	public boolean isLogBrowserOutput() {
		return mLogBrowserOutput;
	}

	/**
	 * Builder for {@link WebEngineOptions}.
	 */
	public static final class Builder {
		private Path				mBrowserPath;
		private GpuMode				mGpuMode			= GpuMode.AUTO;
		private final List<String>	mExtraArguments		= new ArrayList<>();
		private Boolean				mSandbox;
		private Duration			mStartupTimeout		= Duration.ofSeconds(30);
		private Duration			mCommandTimeout		= Duration.ofSeconds(30);
		private boolean				mLogBrowserOutput;

		private Builder() {
		}

		public Builder browserPath(final Path path) {
			mBrowserPath = path;
			return this;
		}

		public Builder gpuMode(final GpuMode mode) {
			mGpuMode = mode;
			return this;
		}

		/** Adds a browser command line switch, e.g. {@code --proxy-server=host:port}. */
		public Builder addArgument(final String argument) {
			mExtraArguments.add(argument);
			return this;
		}

		public Builder sandbox(final Boolean enabled) {
			mSandbox = enabled;
			return this;
		}

		public Builder startupTimeout(final Duration timeout) {
			mStartupTimeout = timeout;
			return this;
		}

		public Builder commandTimeout(final Duration timeout) {
			mCommandTimeout = timeout;
			return this;
		}

		public Builder logBrowserOutput(final boolean log) {
			mLogBrowserOutput = log;
			return this;
		}

		public WebEngineOptions build() {
			return new WebEngineOptions(this);
		}
	}
}
