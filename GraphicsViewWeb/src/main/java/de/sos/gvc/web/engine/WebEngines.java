package de.sos.gvc.web.engine;

import java.io.IOException;

import de.sos.gvc.web.engine.chromium.ChromiumEngine;

/**
 * Creation of {@link IWebEngine}s and access to the application wide default engine.
 */
public final class WebEngines {

	private static IWebEngine		sDefaultEngine;
	private static WebEngineOptions	sDefaultOptions	= WebEngineOptions.builder().build();

	private WebEngines() {
	}

	/**
	 * Starts a headless Chromium based browser (Chrome, Chromium, Edge or chrome-headless-shell),
	 * controlled through the Chrome DevTools Protocol.
	 */
	public static IWebEngine chromium(final WebEngineOptions options) throws IOException {
		return ChromiumEngine.start(options);
	}

	/**
	 * Options used for the default engine. Has to be called before the first call of
	 * {@link #getDefault()}.
	 */
	public static synchronized void configureDefault(final WebEngineOptions options) {
		sDefaultOptions = options;
	}

	/**
	 * @return the lazily started, application wide engine. It is closed at JVM shutdown; if it has
	 *         been closed explicitly, the next call starts a new one.
	 */
	public static synchronized IWebEngine getDefault() throws IOException {
		if (sDefaultEngine == null || sDefaultEngine.isClosed())
			sDefaultEngine = chromium(sDefaultOptions);
		return sDefaultEngine;
	}
}
