package de.sos.gvc.web.engine.chromium;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.bridge.JsBridge;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebFrame;
import de.sos.gvc.web.engine.WebInput;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.InMemoryResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;

/**
 * {@link IWebPage} implementation on top of one Chromium page target.
 */
final class ChromiumPage implements IWebPage {

	private static final Logger						LOG				= GVLog.getLogger(ChromiumPage.class);
	private static final Logger						CONSOLE			= GVLog.getLogger("de.sos.gvc.web.console");
	private static final String						BRIDGE_SCRIPT	= readBridgeScript();
	private static final AtomicLong					sDocumentCounter	= new AtomicLong();

	private final ChromiumEngine					mEngine;
	private final CdpSession					mSession;
	private final String							mTargetId;
	private final WebPageOptions					mOptions;
	private final JsBridge							mBridge;
	private final InMemoryResourceResolver			mDocuments		= ResourceResolvers.inMemory();
	private final ScreencastReceiver				mScreencast;
	private final List<Consumer<String>>			mCrashListeners	= new CopyOnWriteArrayList<>();
	private final AtomicBoolean						mClosed			= new AtomicBoolean();
	private volatile int							mCssWidth;
	private volatile int							mCssHeight;
	private volatile double							mDeviceScaleFactor;

	ChromiumPage(final ChromiumEngine engine, final CdpSession session, final String targetId, final WebPageOptions options) {
		mEngine = engine;
		mSession = session;
		mTargetId = targetId;
		mOptions = options;
		mCssWidth = options.getWidth();
		mCssHeight = options.getHeight();
		mDeviceScaleFactor = options.getDeviceScaleFactor();
		mBridge = new JsBridge(this::evaluate);
		mScreencast = new ScreencastReceiver(session, this, options.getMaxFps());
		final IResourceResolver library = ResourceResolvers.classpath("/gvw/", "de/sos/gvc/web/js/", ChromiumPage.class.getClassLoader());
		new RequestInterceptor(session, ResourceResolvers.chain(library, mDocuments, options.getResolver()));
	}

	/** Registers the event listeners and enables the required CDP domains. */
	void initialize() throws Exception {
		mSession.addListener("Runtime.bindingCalled", p -> {
			if (JsBridge.BINDING_NAME.equals(p.get("name")))
				mBridge.handleMessage(String.valueOf(p.get("payload")));
		});
		mSession.addListener("Inspector.targetCrashed", p -> notifyCrash("renderer crashed"));
		mSession.addListener("Runtime.consoleAPICalled", ChromiumPage::logConsole);
		mSession.addListener("Runtime.exceptionThrown", p -> CONSOLE.warn("Uncaught: {}", Json.getString(p, "?", "exceptionDetails", "exception", "description")));

		final List<CompletableFuture<?>> init = new ArrayList<>();
		init.add(mSession.send("Page.enable"));
		init.add(mSession.send("Runtime.enable"));
		init.add(mSession.send("Runtime.addBinding", Json.obj("name", JsBridge.BINDING_NAME)));
		init.add(mSession.send("Page.addScriptToEvaluateOnNewDocument", Json.obj("source", BRIDGE_SCRIPT)));
		init.add(mSession.send("Fetch.enable", RequestInterceptor.enableParameters()));
		init.add(mSession.send("Emulation.setFocusEmulationEnabled", Json.obj("enabled", true)));
		if (mEngine.getUserAgent() != null)
			init.add(mSession.send("Emulation.setUserAgentOverride", Json.obj("userAgent", mEngine.getUserAgent())));
		if (mOptions.isTransparent())
			init.add(mSession.send("Emulation.setDefaultBackgroundColorOverride", Json.obj("color", Json.obj("r", 0, "g", 0, "b", 0, "a", 0))));
		init.add(applyMetrics());
		CompletableFuture.allOf(init.toArray(CompletableFuture[]::new)).get(mEngine.getOptions().getCommandTimeout().toMillis(), TimeUnit.MILLISECONDS);
		mScreencast.update();
	}

	private CompletableFuture<Map<String, Object>> applyMetrics() {
		return mSession.send("Emulation.setDeviceMetricsOverride",
				Json.obj("width", mCssWidth, "height", mCssHeight, "deviceScaleFactor", mDeviceScaleFactor, "mobile", false));
	}

	@Override
	public CompletableFuture<Void> navigate(final String url) {
		final CompletableFuture<Void>	done	= new CompletableFuture<>();
		final Runnable					remove	= mSession.addListener("Page.loadEventFired", p -> done.complete(null));
		mSession.send("Page.navigate", Json.obj("url", url)).whenComplete((r, ex) -> {
			final String error = ex != null ? ex.getMessage() : Json.getString(r, "", "errorText");
			if (!error.isEmpty())
				done.completeExceptionally(new IOException("Navigation to " + url + " failed: " + error));
		});
		// a navigation may swap the renderer process, which ends a running screencast
		return done.orTimeout(mEngine.getOptions().getCommandTimeout().toMillis(), TimeUnit.MILLISECONDS).whenComplete((v, ex) -> {
			remove.run();
			if (!mClosed.get())
				mScreencast.restart();
		});
	}

	@Override
	public CompletableFuture<Void> loadHtml(final String html) {
		final String path = "/__gvw/document-" + sDocumentCounter.incrementAndGet() + ".html";
		mDocuments.put(path, html);
		return navigate(IResourceResolver.ORIGIN + path);
	}

	@Override
	public CompletableFuture<Object> evaluate(final String expression) {
		return mSession.send("Runtime.evaluate", Json.obj("expression", expression, "awaitPromise", true, "returnByValue", true)).thenApply(r -> {
			final Map<String, Object> exception = Json.get(r, "exceptionDetails");
			if (exception != null)
				throw new IllegalStateException(Json.getString(exception, Json.getString(exception, "JavaScript error", "text"), "exception", "description"));
			return Json.get(r, "result", "value");
		});
	}

	@Override
	public void resize(final int cssWidth, final int cssHeight, final double deviceScaleFactor) {
		final int		w	= Math.max(1, cssWidth), h = Math.max(1, cssHeight);
		final double	d	= deviceScaleFactor > 0 ? deviceScaleFactor : 1;
		if (w == mCssWidth && h == mCssHeight && d == mDeviceScaleFactor)
			return;
		mCssWidth = w;
		mCssHeight = h;
		mDeviceScaleFactor = d;
		applyMetrics().whenComplete((r, ex) -> mScreencast.restart());
	}

	@Override
	public void dispatchMouse(final WebInput.Mouse e) {
		final Map<String, Object> p = Json.obj("type", "mouse" + capitalize(e.type() == WebInput.MouseType.WHEEL ? "Wheel" : e.type().name()),
				"x", e.x(), "y", e.y(), "modifiers", e.modifiers(), "button", e.button().name().toLowerCase(Locale.ROOT),
				"buttons", e.buttons(), "clickCount", e.clickCount());
		if (e.type() == WebInput.MouseType.WHEEL) {
			p.put("deltaX", e.deltaX());
			p.put("deltaY", e.deltaY());
		}
		mSession.post("Input.dispatchMouseEvent", p);
	}

	@Override
	public void dispatchKey(final WebInput.Key e) {
		final String type = e.type() == WebInput.KeyType.KEY_DOWN ? "rawKeyDown" : e.type() == WebInput.KeyType.KEY_UP ? "keyUp" : "char";
		final Map<String, Object> p = Json.obj("type", type, "modifiers", e.modifiers(),
				"windowsVirtualKeyCode", e.windowsVirtualKeyCode(), "nativeVirtualKeyCode", e.windowsVirtualKeyCode());
		if (e.key() != null)
			p.put("key", e.key());
		if (e.code() != null)
			p.put("code", e.code());
		if (e.text() != null && !e.text().isEmpty()) {
			p.put("text", e.text());
			p.put("unmodifiedText", e.text());
		}
		mSession.post("Input.dispatchKeyEvent", p);
	}

	/** "PRESSED" -> "Pressed" */
	private static String capitalize(final String s) {
		return s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT);
	}

	private static void logConsole(final Map<String, Object> p) {
		final StringBuilder				sb		= new StringBuilder();
		final List<Map<String, Object>>	args	= Json.get(p, "args");
		if (args != null)
			for (final Map<String, Object> a : args)
				sb.append(sb.length() > 0 ? " " : "").append(a.get("value") != null ? a.get("value") : a.getOrDefault("description", a.get("type")));
		final String type = String.valueOf(p.get("type"));
		if ("error".equals(type) || "assert".equals(type))
			CONSOLE.error("{}", sb);
		else if ("warning".equals(type))
			CONSOLE.warn("{}", sb);
		else
			CONSOLE.debug("{}", sb);
	}

	@Override
	public int getCssWidth() {
		return mCssWidth;
	}

	@Override
	public int getCssHeight() {
		return mCssHeight;
	}

	@Override
	public double getDeviceScaleFactor() {
		return mDeviceScaleFactor;
	}

	@Override
	public JsBridge getBridge() {
		return mBridge;
	}

	@Override
	public Runnable addFrameListener(final Consumer<WebFrame> listener) {
		return mScreencast.addListener(listener);
	}

	@Override
	public WebFrame acquireLatestFrame() {
		return mScreencast.acquireLatest();
	}

	@Override
	public void setPaused(final boolean paused) {
		if (paused != mScreencast.isPaused())
			mScreencast.setPaused(paused);
	}

	@Override
	public boolean isPaused() {
		return mScreencast.isPaused();
	}

	@Override
	public void setMaxFps(final int fps) {
		mScreencast.setMaxFps(fps);
	}

	@Override
	public FrameStatistics getStatistics() {
		return mScreencast.getStatistics();
	}

	@Override
	public void addCrashListener(final Consumer<String> listener) {
		mCrashListeners.add(listener);
	}

	void notifyCrash(final String reason) {
		LOG.error("Web page crashed: {}", reason);
		mCrashListeners.forEach(l -> l.accept(reason));
	}

	@Override
	public boolean isClosed() {
		return mClosed.get();
	}

	@Override
	public void close() {
		if (mClosed.getAndSet(true))
			return;
		try {
			if (!mEngine.getConnection().isClosed())
				mEngine.getConnection().getBrowserSession().send("Target.closeTarget", Json.obj("targetId", mTargetId)).get(3, TimeUnit.SECONDS);
		} catch (final Exception e) {
			LOG.debug("closeTarget failed: {}", e.getMessage());
		}
		mSession.dispose();
		mScreencast.close();
		mEngine.pageClosed(this);
	}

	private static String readBridgeScript() {
		try (InputStream in = ChromiumPage.class.getResourceAsStream("/de/sos/gvc/web/js/bridge.js")) {
			if (in == null)
				throw new IllegalStateException("bridge.js missing on the class path");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (final IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
