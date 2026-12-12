package de.sos.gvc.web.items;

import static de.sos.gvc.web.BrowserTestSupport.awaitReady;
import static de.sos.gvc.web.BrowserTestSupport.isAt;
import static de.sos.gvc.web.BrowserTestSupport.render;
import static de.sos.gvc.web.BrowserTestSupport.renderUntil;
import static de.sos.gvc.web.BrowserTestSupport.rgb;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.TestGraphicsView;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Synchronization of a layer with the view, transparency and z-order with native items.
 */
public class WebLayerItemTest {

	/** Canvas page: red disc at scene (100, 50) with radius 20, semi transparent blue bar (150..180, 40..50) */
	static final String	SCENE_PAGE	= "<html><body style='margin:0;overflow:hidden'><canvas id=c></canvas>"
			+ "<script src='/gvw/adapters.js'></script><script>"
			+ "gvw.adapters.canvas2d(document.getElementById('c'), (ctx, vp) => {"
			+ "  ctx.beginPath(); ctx.arc(100, 50, 20, 0, 2 * Math.PI); ctx.fillStyle = 'rgb(255,0,0)'; ctx.fill();"
			+ "  ctx.fillStyle = 'rgba(0,0,255,0.5)'; ctx.fillRect(150, 40, 30, 10);"
			+ "});"
			+ "gvw.ready();</script></body></html>";

	private static WebLayerItem createLayer(final TestGraphicsView view, final int overscan) throws Exception {
		final IWebPage		page	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().build());
		final WebLayerItem	layer	= new WebLayerItem(view, page, true, IViewportMapper.SCENE, overscan, 1.0);
		view.getScene().addItem(layer);
		page.loadHtml(SCENE_PAGE).get(20, TimeUnit.SECONDS);
		awaitReady(page, 10000);
		return layer;
	}

	@Test
	public void layerStaysLockedToSceneCoordinates() throws Exception {
		final TestGraphicsView view = BrowserTestSupport.createView(640, 480);
		view.setScale(0.5);
		view.setCenter(100, -50);
		try (WebLayerItem layer = createLayer(view, 32)) {
			assertTrue(renderUntil(view, 10000, () -> isAt(view, 0xFF0000, 100, 50, 0.3)), "initial");
			assertEquals(32, layer.getViewport().getOverscan());
			final double[][] cameras = { { 130, -70, 0.5, 0 }, { 130, -70, 0.25, 0 }, { 90, -40, 0.3, 30 }, { 60, -10, 0.8, -75 }, { 100, -50, 0.1, 180 } };
			for (final double[] c : cameras) {
				view.setCenter(c[0], c[1]);
				view.setScale(c[2]);
				view.setRotation(c[3]);
				// even the first paint, that still shows an older frame, is aligned ...
				render(view);
				assertTrue(isAt(view, 0xFF0000, 100, 50, 0.5), "first paint after change " + Arrays.toString(c));
				// ... as well as the frame rendered for the new viewport
				Thread.sleep(300);
				assertTrue(renderUntil(view, 5000, () -> isAt(view, 0xFF0000, 100, 50, 0.3)), "final " + Arrays.toString(c));
			}
		}
	}

	@Test
	public void combinesWithNativeItems() throws Exception {
		final TestGraphicsView view = BrowserTestSupport.createView(400, 300);
		view.setScale(0.5);
		view.setCenter(140, -45);
		view.getScene().addItem(nativeItem(Color.GREEN, 60, 165, 45, -200)); // below the layer
		view.getScene().addItem(nativeItem(Color.BLACK, 10, 100, 50, 100)); // above the layer
		try (WebLayerItem layer = createLayer(view, 0)) { // z-order -100
			assertTrue(renderUntil(view, 10000, () -> isAt(view, 0xFF0000, 100, 50, 0.6)));
			final BufferedImage img = render(view);
			assertEquals(0x000000, rgb(img, screen(view, 100, 50)), "native item above the web layer");
			assertEquals(0xFF0000, rgb(img, screen(view, 100, 62)), "web content");
			assertEquals(0x00FF00, rgb(img, screen(view, 190, 45)), "transparent page area shows the native item below");
			assertEquals(0xFFFFFF, rgb(img, screen(view, 60, 0)), "transparent page area shows the background");
			final int mixed = rgb(img, screen(view, 165, 45));
			assertTrue(Math.abs((mixed >> 8 & 255) - 128) < 8 && Math.abs((mixed & 255) - 128) < 8, "50% blue over green: " + Integer.toHexString(mixed));

			layer.getFrameDrawable().setOpacity(0.5f);
			final int faded = rgb(render(view), screen(view, 100, 62));
			assertTrue(Math.abs((faded >> 8 & 255) - 128) < 6, "opacity 0.5 over white: " + Integer.toHexString(faded));
		}
	}

	private static Point2D screen(final TestGraphicsView view, final double x, final double y) {
		return view.getPositionInComponent(new Point2D.Double(x, y));
	}

	private static GraphicsItem nativeItem(final Color color, final double size, final double x, final double y, final float z) {
		final GraphicsItem item = new GraphicsItem(new Rectangle2D.Double(-size / 2, -size / 2, size, size));
		final DrawableStyle style = new DrawableStyle();
		style.setFillPaint(color);
		style.setLinePaint(color);
		item.setStyle(style);
		item.setCenter(x, y);
		item.setZOrder(z);
		return item;
	}
}
