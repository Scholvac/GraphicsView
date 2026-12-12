package de.sos.gvc.web.engine;

/**
 * A browser engine hosting several off-screen {@link IWebPage}s.
 * <p>
 * Engines are expensive (one browser process). An application should share one engine for all of
 * its pages, see {@link WebEngines#getDefault()}.
 * </p>
 */
public interface IWebEngine extends AutoCloseable {

	/** Creates a new off-screen page. */
	IWebPage createPage(WebPageOptions options);

	boolean isClosed();

	/** @return a human readable description, e.g. browser product and version */
	String getDescription();

	/** Closes all pages and terminates the browser. Idempotent. */
	@Override
	void close();
}
