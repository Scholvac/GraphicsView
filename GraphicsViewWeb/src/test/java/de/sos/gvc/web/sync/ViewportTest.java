package de.sos.gvc.web.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.sos.gvc.web.engine.WebFrame;

public class ViewportTest {

	/** GraphicsView style transform: y up, scale = scene units per pixel, rotation in degrees */
	private static AffineTransform viewTransform(final int w, final int h, final double cx, final double cy, final double res, final double rotDeg) {
		final AffineTransform t = new AffineTransform();
		t.translate(w / 2.0, h / 2.0);
		t.rotate(Math.toRadians(rotDeg));
		t.scale(1 / res, -1 / res);
		t.translate(-cx, -cy);
		return t;
	}

	@Test
	public void sceneViewport() {
		final ViewportTracker tr = new ViewportTracker(IViewportMapper.SCENE, 10, 2.0);
		final ViewportState vp = tr.compute(viewTransform(800, 600, 100, 50, 0.5, 30), 800, 600, 7);
		assertEquals(820, vp.getCssWidth());
		assertEquals(620, vp.getCssHeight());
		assertEquals(2.0, vp.getDevicePixelRatio(), 0);
		assertEquals(100, vp.getCenterX(), 1e-9);
		assertEquals(50, vp.getCenterY(), 1e-9);
		assertEquals(0.5, vp.getResolutionX(), 1e-12);
		assertEquals(0.5, vp.getResolutionY(), 1e-12);
		final Point2D p = vp.sceneToPage(100, 50);
		assertEquals(410, p.getX(), 1e-9);
		assertEquals(310, p.getY(), 1e-9);
		final Point2D back = vp.pageToScene(410, 310);
		assertEquals(100, back.getX(), 1e-9);
		assertEquals(30, vp.getRotationDegrees(), 1e-9); // page x axis direction in the scene
		assertEquals("scene", ((Map<?, ?>) vp.toJson()).get("crs"));
	}

	@Test
	public void webMercator() {
		final double x = WebMercatorViewportMapper.x(8.6415), y = WebMercatorViewportMapper.y(53.5235);
		final double res = WebMercatorViewportMapper.resolution(12.5);
		final ViewportTracker tr = new ViewportTracker(IViewportMapper.WEB_MERCATOR, 0, 1);
		final ViewportState vp = tr.compute(viewTransform(800, 600, x, y, res, 90), 800, 600, 1);
		final Map<?, ?> geo = (Map<?, ?>) vp.getExtra().get("geo");
		assertEquals(8.6415, (Double) geo.get("lon"), 1e-9);
		assertEquals(53.5235, (Double) geo.get("lat"), 1e-9);
		assertEquals(12.5, (Double) geo.get("zoom"), 1e-9);
		// screen rotated by 90 deg clockwise in scene terms: "up" on screen points to the west
		assertEquals(-90, (Double) geo.get("bearing"), 1e-9);
		assertEquals("EPSG:3857", vp.getExtra().get("crs"));
		assertEquals(53.5235, WebMercatorViewportMapper.lat(WebMercatorViewportMapper.y(53.5235)), 1e-12);
	}

	@Test
	public void markerLookup() {
		final ViewportTracker tr = new ViewportTracker(IViewportMapper.SCENE, 0, 1);
		final AffineTransform t = viewTransform(100, 100, 0, 0, 1, 0);
		final ViewportState a = tr.compute(t, 100, 100, 5), b = tr.compute(t, 100, 100, 517); // 517 % 512 == 5
		tr.sent(a);
		tr.sent(b);
		assertSame(b, tr.forMarker(5)); // the newest state wins
		assertNull(tr.forMarker(6));
		assertNull(tr.forMarker(-1));
	}

	/** Paints a marker exactly the way gvw-bridge.js does and decodes it. */
	@Test
	public void frameMarkerRoundTrip() {
		for (final double dpr : new double[] { 1, 1.5, 2 })
			for (final int seq : new int[] { 0, 1, 77, 300, 511, 512 + 42 }) {
				final int w = 64, h = 32;
				final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
				final int v = seq % 512;
				fill(img, 0, (int) Math.ceil(8 * dpr), (int) Math.ceil(8 * dpr), color(v));
				fill(img, (int) Math.floor(8 * dpr), (int) Math.ceil(16 * dpr), (int) Math.ceil(8 * dpr), color(511 - v));
				final WebFrame f = new WebFrame(img, null).init(1, w, h, dpr);
				assertEquals(v, FrameMarker.decode(f), "seq " + seq + " dpr " + dpr);
				FrameMarker.erase(f);
				assertEquals(0, img.getRGB(2, 2) >>> 24);
				assertEquals(-1, FrameMarker.decode(f));
			}
	}

	private static int lvl(final int b) { return (int) Math.round(b * 255 / 7.0); }

	private static int color(final int v) {
		return 0xFF000000 | lvl((v >> 6) & 7) << 16 | lvl((v >> 3) & 7) << 8 | lvl(v & 7);
	}

	private static void fill(final BufferedImage img, final int x0, final int x1, final int h, final int argb) {
		for (int y = 0; y < h; y++)
			for (int x = x0; x < x1; x++) img.setRGB(x, y, argb);
	}
}
