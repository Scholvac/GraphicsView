package de.sos.gvc.web.engine.chromium;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Random;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

public class PngDecoderTest {

	private static byte[] png(final BufferedImage img) throws Exception {
		final ByteArrayOutputStream bos = new ByteArrayOutputStream();
		ImageIO.write(img, "png", bos);
		return bos.toByteArray();
	}

	@Test
	public void decodesRgbaWithAllFilters() throws Exception {
		// noise + gradients make the encoder choose different filter types per row
		final BufferedImage src = new BufferedImage(97, 61, BufferedImage.TYPE_INT_ARGB);
		final Random r = new Random(1);
		for (int y = 0; y < src.getHeight(); y++)
			for (int x = 0; x < src.getWidth(); x++) {
				final int a = (y % 3 == 0) ? 255 : (y % 3 == 1 ? 0 : (x * 5) & 255);
				final int c = (y < 30) ? r.nextInt(0xFFFFFF) : ((x * 3) << 16 | (y * 4) << 8 | (x + y));
				src.setRGB(x, y, a << 24 | (c & 0xFFFFFF));
			}
		final BufferedImage dst = new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB_PRE);
		final PngDecoder d = new PngDecoder();
		assertTrue(d.decode(png(src), dst, false));
		assertEquals(97, d.getWidth());
		assertEquals(61, d.getHeight());
		for (int y = 0; y < src.getHeight(); y++)
			for (int x = 0; x < src.getWidth(); x++) {
				final int s = src.getRGB(x, y), o = dst.getRGB(x, y);
				final int sa = s >>> 24, oa = o >>> 24;
				assertEquals(sa, oa, "alpha at " + x + "," + y);
				if (sa >= 16) // colour precision of premultiplied storage depends on alpha
					for (int sh = 0; sh <= 16; sh += 8)
						assertTrue(Math.abs(((s >> sh) & 255) - ((o >> sh) & 255)) <= 255 / sa + 1, "colour at " + x + "," + y);
			}
	}

	@Test
	public void decodesRgb() throws Exception {
		final BufferedImage src = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < 10; y++)
			for (int x = 0; x < 20; x++) src.setRGB(x, y, x * 10 << 16 | y * 20 << 8 | 77);
		final BufferedImage dst = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB_PRE);
		assertTrue(new PngDecoder().decode(png(src), dst, false));
		for (int y = 0; y < 10; y++)
			for (int x = 0; x < 20; x++) assertEquals(0xFF000000 | src.getRGB(x, y), dst.getRGB(x, y));
	}

	@Test
	public void premultipliedSourceIsTakenAsIs() throws Exception {
		// Chromium screencast frames store premultiplied colours in the PNG
		final BufferedImage src = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
		src.setRGB(0, 0, 0x80000080); // = 50% blue, premultiplied
		src.setRGB(1, 0, 0x00000000);
		final BufferedImage dst = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB_PRE);
		assertTrue(new PngDecoder().decode(png(src), dst, true));
		final int[] raw = ((java.awt.image.DataBufferInt) dst.getRaster().getDataBuffer()).getData();
		assertEquals(0x80000080, raw[0]);
		assertEquals(0, raw[1]);
		assertEquals(0x800000FF, dst.getRGB(0, 0)); // straight alpha view: full blue at 50%
	}

	@Test
	public void reportsTooSmallTarget() throws Exception {
		final BufferedImage src = new BufferedImage(50, 50, BufferedImage.TYPE_INT_ARGB);
		final PngDecoder d = new PngDecoder();
		assertFalse(d.decode(png(src), new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB_PRE), false));
		assertEquals(50, d.getWidth());
	}
}
