package de.sos.gvc.web.engine.chromium;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.engine.IWebEngine;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebEngineOptions;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.json.Json;

/**
 * {@link IWebEngine} backed by a headless Chromium based browser, controlled through the Chrome
 * DevTools Protocol (CDP).
 * <p>
 * Chromium's headless mode renders entirely off-screen and needs no display server (X11, Wayland,
 * Xvfb), which makes the engine usable on desktops, servers and CI machines - on Windows and
 * Linux. WebGL is rendered by the GPU or, without GPU, by Chromium's software rasterizer.
 * </p>
 */
public class ChromiumEngine implements IWebEngine {

	private static final Logger			LOG		= GVLog.getLogger(ChromiumEngine.class);

	private final WebEngineOptions		mOptions;
	private final ChromiumProcess		mProcess;
	private final CdpConnection	mConnection;
	private final String				mDescription;
	private final String				mUserAgent;
	private final Set<ChromiumPage>		mPages	= ConcurrentHashMap.newKeySet();
	private final AtomicBoolean			mClosed	= new AtomicBoolean();
	private final Thread				mShutdownHook;

	private ChromiumEngine(final WebEngineOptions options, final ChromiumProcess process, final CdpConnection connection,
			final Map<String, Object> version) {
		mOptions = options;
		mProcess = process;
		mConnection = connection;
		mDescription = Json.getString(version, "Chromium", "product");
		// some services (e.g. tile servers) refuse "HeadlessChrome" - present a regular browser
		final String ua = Json.getString(version, null, "userAgent");
		mUserAgent = ua != null ? ua.replace("HeadlessChrome", "Chrome") : null;
		mShutdownHook = new Thread(this::close, "gvw-browser-shutdown");
		Runtime.getRuntime().addShutdownHook(mShutdownHook);
		mProcess.onExit().thenRun(this::onProcessExit);
	}

	/** Starts the browser. */
	public static ChromiumEngine start(final WebEngineOptions options) throws IOException {
		final ChromiumProcess		process		= ChromiumProcess.start(options);
		final CdpConnection	connection	= CdpConnection.connect(process.getCdpUri(), options.getCommandTimeout());
		Map<String, Object> version = Map.of();
		try {
			version = connection.getBrowserSession().send("Browser.getVersion").get(10, TimeUnit.SECONDS);
		} catch (final Exception e) {
			LOG.debug("Browser.getVersion failed", e);
		}
		final ChromiumEngine engine = new ChromiumEngine(options, process, connection, version);
		LOG.info("Web engine started: {} (gpu={})", engine.getDescription(), options.getGpuMode());
		return engine;
	}

	@Override
	public IWebPage createPage(final WebPageOptions options) {
		if (mClosed.get())
			throw new IllegalStateException("Engine closed");
		final long timeout = mOptions.getCommandTimeout().toMillis();
		try {
			final Map<String, Object>	target	= mConnection.getBrowserSession().send("Target.createTarget", Json.obj("url", "about:blank"))
					.get(timeout, TimeUnit.MILLISECONDS);
			final String				id		= (String) target.get("targetId");
			final CdpSession		session	= mConnection.attach(id).get(timeout, TimeUnit.MILLISECONDS);
			final ChromiumPage			page	= new ChromiumPage(this, session, id, options);
			mPages.add(page);
			page.initialize();
			return page;
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while creating a page", e);
		} catch (final Exception e) {
			throw new IllegalStateException("Could not create web page: " + e.getMessage(), e);
		}
	}

	CdpConnection getConnection() {
		return mConnection;
	}

	WebEngineOptions getOptions() {
		return mOptions;
	}

	String getUserAgent() {
		return mUserAgent;
	}

	void pageClosed(final ChromiumPage page) {
		mPages.remove(page);
	}

	public int getPageCount() {
		return mPages.size();
	}

	/** @return handle of the browser process, e.g. to query its resource usage */
	public ProcessHandle getProcessHandle() {
		return mProcess.getHandle();
	}

	@Override
	public String getDescription() {
		return mDescription;
	}

	@Override
	public boolean isClosed() {
		return mClosed.get();
	}

	private void onProcessExit() {
		if (mClosed.get())
			return;
		LOG.error("Browser terminated unexpectedly (exit code {})", mProcess.exitValue());
		for (final ChromiumPage p : new ArrayList<>(mPages))
			p.notifyCrash("browser process terminated");
		close();
	}

	@Override
	public void close() {
		if (mClosed.getAndSet(true))
			return;
		for (final ChromiumPage p : new ArrayList<>(mPages))
			p.close();
		try {
			mConnection.getBrowserSession().send("Browser.close").get(3, TimeUnit.SECONDS);
		} catch (final Exception e) {
			LOG.debug("Browser.close failed: {}", e.getMessage());
		}
		mConnection.close();
		mProcess.terminate();
		try {
			Runtime.getRuntime().removeShutdownHook(mShutdownHook);
		} catch (final IllegalStateException e) {
			// shutdown in progress
		}
		LOG.info("Web engine closed");
	}
}
