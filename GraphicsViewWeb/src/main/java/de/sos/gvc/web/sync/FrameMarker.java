package de.sos.gvc.web.sync;

import java.awt.image.BufferedImage;

import de.sos.gvc.web.engine.WebFrame;

/**
 * Decodes (and removes) the viewport marker that the JavaScript bridge composites into the top
 * left corner of a viewport synchronised page ({@code gvw.onViewport}).
 * <p>
 * The marker consists of two 8x8 CSS pixel blocks. The first encodes the viewport sequence
 * number modulo 512 with 3 bits per colour channel, the second its complement as checksum. It
 * is drawn in the same compositor frame as the content belonging to that viewport, which makes
 * the association of frames and viewports independent of clocks and latencies.
 * </p>
 */
public final class FrameMarker {

	/** edge length of one marker block (CSS pixel) */
	public static final int	BLOCK_CSS_PX	= 8;
	/** sequence numbers are encoded modulo this value */
	public static final int	MODULO			= 512;

	private FrameMarker() {
	}

	/** @return the encoded sequence number modulo {@value #MODULO}, or -1 if the frame carries no valid marker */
	public static int decode(final WebFrame frame) {
		final double d = frame.getDeviceScaleFactor();
		final int cy = (int) (BLOCK_CSS_PX / 2.0 * d);
		final int ax = (int) (BLOCK_CSS_PX / 2.0 * d);
		final int bx = (int) (BLOCK_CSS_PX * 1.5 * d);
		if (bx >= frame.getWidth() || cy >= frame.getHeight())
			return -1;
		final BufferedImage img = frame.getImage();
		final int a = decodeColor(img.getRGB(ax, cy));
		final int b = decodeColor(img.getRGB(bx, cy));
		if (a < 0 || b < 0 || a + b != MODULO - 1)
			return -1;
		return a;
	}

	private static int decodeColor(final int argb) {
		if ((argb >>> 24) < 250)
			return -1;
		final int r = lvl((argb >> 16) & 0xFF), g = lvl((argb >> 8) & 0xFF), b = lvl(argb & 0xFF);
		if (r < 0 || g < 0 || b < 0)
			return -1;
		return r << 6 | g << 3 | b;
	}

	/** maps a channel value to one of 8 levels, rejecting values far from any level */
	private static int lvl(final int v) {
		final double l = v * 7 / 255.0;
		final long r = Math.round(l);
		return Math.abs(l - r) <= 0.3 ? (int) r : -1;
	}

	/** Removes the marker from the frame (the area becomes transparent). */
	public static void erase(final WebFrame frame) {
		final double d = frame.getDeviceScaleFactor();
		final int w = Math.min(frame.getWidth(), (int) Math.ceil(2 * BLOCK_CSS_PX * d));
		final int h = Math.min(frame.getHeight(), (int) Math.ceil(BLOCK_CSS_PX * d));
		final BufferedImage img = frame.getImage();
		for (int x = 0; x < w; x++)
			for (int y = 0; y < h; y++)
				img.setRGB(x, y, 0);
	}
}
