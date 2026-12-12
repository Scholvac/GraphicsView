package de.sos.gvc.web;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Color;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.function.BooleanSupplier;

import de.sos.gvc.GraphicsView;
import de.sos.gvc.TestGraphicsView;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;
import de.sos.gvc.web.engine.IWebEngine;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebEngines;
import de.sos.gvc.web.engine.chromium.ChromiumLocator;

/**
 * Shared infrastructure of the tests that need a browser. Those tests are skipped (not failed) if
 * no Chromium based browser is installed or {@code -Dgvw.skipBrowserTests=true} is set.
 */
public final class BrowserTestSupport {

	private static IWebEngine sEngine;

	private BrowserTestSupport() {
	}

	/** @return the engine shared by all tests; skips the test if no browser is available */
	public static synchronized IWebEngine engine() throws IOException {
		assumeTrue(!Boolean.getBoolean("gvw.skipBrowserTests"), "browser tests disabled");
		assumeTrue(ChromiumLocator.find().isPresent(), "no Chromium based browser installed");
		if (sEngine == null || sEngine.isClosed())
			sEngine = WebEngines.getDefault();
		return sEngine;
	}

	/** @return an off-screen view with white background, rendered only on request */
	public static TestGraphicsView createView(final int width, final int height) {
		final TestGraphicsView view = TestGraphicsView.create(width, height);
		((BufferedImageRenderTarget) view.getRenderTarget()).setClearColor(Color.WHITE);
		return view;
	}

	/** @return the image of the view after rendering it */
	public static BufferedImage render(final GraphicsView view) {
		view.getRenderTarget().requestRepaint();
		return ((BufferedImageRenderTarget) view.getRenderTarget()).getImage();
	}

	/** Renders the view until the condition holds or the timeout elapsed. */
	public static boolean renderUntil(final GraphicsView view, final long timeoutMillis, final BooleanSupplier condition) throws InterruptedException {
		final long end = System.currentTimeMillis() + timeoutMillis;
		while (System.currentTimeMillis() < end) {
			render(view);
			if (condition.getAsBoolean())
				return true;
			Thread.sleep(25);
		}
		render(view);
		return condition.getAsBoolean();
	}

	/** Waits until the page called {@code gvw.ready()}. */
	public static void awaitReady(final IWebPage page, final long timeoutMillis) throws InterruptedException {
		final long end = System.currentTimeMillis() + timeoutMillis;
		while (!page.getBridge().isReady() && System.currentTimeMillis() < end)
			Thread.sleep(20);
		if (!page.getBridge().isReady())
			throw new AssertionError("page did not become ready");
	}

	/** @return {x, y, count} of all pixels close to the given colour or {@code null} if (almost) none */
	public static double[] centroid(final BufferedImage img, final int rgb, final int tolerance) {
		double	sx	= 0, sy = 0;
		int		n	= 0;
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				final int c = img.getRGB(x, y);
				final int d = Math.abs((c >> 16 & 255) - (rgb >> 16 & 255)) + Math.abs((c >> 8 & 255) - (rgb >> 8 & 255)) + Math.abs((c & 255) - (rgb & 255));
				if (d <= tolerance) {
					sx += x + 0.5;
					sy += y + 0.5;
					n++;
				}
			}
		}
		return n < 10 ? null : new double[] { sx / n, sy / n, n };
	}

	/** @return true if the centroid of the given colour is within the tolerance of the expected screen position */
	public static boolean isAt(final GraphicsView view, final int rgb, final double sceneX, final double sceneY, final double tolerancePx) {
		final double[] c = centroid(((BufferedImageRenderTarget) view.getRenderTarget()).getImage(), rgb, 30);
		return c != null && view.getPositionInComponent(new Point2D.Double(sceneX, sceneY)).distance(c[0], c[1]) < tolerancePx;
	}

	/** @return RGB of the pixel at the given component position */
	public static int rgb(final BufferedImage img, final Point2D p) {
		return img.getRGB((int) p.getX(), (int) p.getY()) & 0xFFFFFF;
	}
}
