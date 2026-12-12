package de.sos.gvc.web.engine.chromium;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.imageio.ImageIO;

/**
 * Decoder for the PNG flavour produced by Chromium (8 bit RGB / RGBA, not interlaced). It writes
 * directly into the {@code int[]} raster of a pooled {@link BufferedImage#TYPE_INT_ARGB_PRE} image,
 * avoiding the comparatively slow ImageIO pipeline and any allocation per frame. Other PNG
 * variants fall back to ImageIO.
 * <p>
 * Not thread safe, one instance per producer.
 * </p>
 */
final class PngDecoder {

	private static final long	SIGNATURE	= 0x89504E470D0A1A0AL;
	private static final int	IHDR		= 0x49484452, IDAT = 0x49444154, IEND = 0x49454E44;

	private final Inflater		mInflater	= new Inflater();
	private final byte[]		mFilter		= new byte[1];
	private byte[]				mPrevious	= new byte[0];
	private byte[]				mCurrent	= new byte[0];
	private byte[]				mData		= new byte[0];
	private int					mDataLength;
	private int					mWidth, mHeight, mColorType, mBitDepth, mInterlace;

	/** @return width of the last decoded (or attempted) image */
	int getWidth() {
		return mWidth;
	}

	/** @return height of the last decoded (or attempted) image */
	int getHeight() {
		return mHeight;
	}

	/**
	 * Decodes {@code png} into the top left corner of {@code target}.
	 *
	 * @param premultipliedSource the colour values of the PNG are already premultiplied with alpha
	 *                            (the case for Chromium screencast frames)
	 * @return false if the target is too small; use {@link #getWidth()} / {@link #getHeight()} to
	 *         allocate a large enough image and call again
	 */
	boolean decode(final byte[] png, final BufferedImage target, final boolean premultipliedSource) throws IOException {
		readChunks(png);
		if (target.getWidth() < mWidth || target.getHeight() < mHeight)
			return false;
		if (mBitDepth != 8 || mInterlace != 0 || (mColorType != 6 && mColorType != 2))
			return decodeWithImageIO(png, target);
		final int bpp = mColorType == 6 ? 4 : 3;
		final int rowBytes = mWidth * bpp;
		if (mPrevious.length < rowBytes) {
			mPrevious = new byte[rowBytes];
			mCurrent = new byte[rowBytes];
		}
		Arrays.fill(mPrevious, 0, rowBytes, (byte) 0);
		mInflater.reset();
		mInflater.setInput(mData, 0, mDataLength);
		final int[] dst = ((DataBufferInt) target.getRaster().getDataBuffer()).getData();
		try {
			for (int y = 0; y < mHeight; y++) {
				readRow(rowBytes, bpp);
				writeRow(dst, y * target.getWidth(), rowBytes, bpp, premultipliedSource);
				final byte[] t = mPrevious;
				mPrevious = mCurrent;
				mCurrent = t;
			}
		} catch (final DataFormatException e) {
			throw new IOException("Corrupt PNG data", e);
		}
		return true;
	}

	/** Parses the header and concatenates all IDAT chunks. */
	private void readChunks(final byte[] png) throws IOException {
		if (png.length < 33 || ((long) readInt(png, 0) << 32 | readInt(png, 4) & 0xFFFFFFFFL) != SIGNATURE)
			throw new IOException("Not a PNG");
		mDataLength = 0;
		int pos = 8;
		while (pos + 8 <= png.length) {
			final int length = readInt(png, pos), type = readInt(png, pos + 4), data = pos + 8;
			if (length < 0 || data + length > png.length)
				throw new IOException("Corrupt PNG chunk");
			if (type == IHDR) {
				mWidth = readInt(png, data);
				mHeight = readInt(png, data + 4);
				mBitDepth = png[data + 8] & 0xFF;
				mColorType = png[data + 9] & 0xFF;
				mInterlace = png[data + 12] & 0xFF;
			} else if (type == IDAT) {
				appendData(png, data, length);
			} else if (type == IEND) {
				return;
			}
			pos = data + length + 4; // skip CRC
		}
	}

	private void appendData(final byte[] png, final int offset, final int length) {
		if (mData.length < mDataLength + length)
			mData = Arrays.copyOf(mData, Math.max(mDataLength + length, mData.length * 3 / 2));
		System.arraycopy(png, offset, mData, mDataLength, length);
		mDataLength += length;
	}

	private void readRow(final int rowBytes, final int bpp) throws DataFormatException, IOException {
		inflate(mFilter, 1);
		inflate(mCurrent, rowBytes);
		unfilter(mFilter[0] & 0xFF, mCurrent, mPrevious, rowBytes, bpp);
	}

	private void writeRow(final int[] dst, final int offset, final int rowBytes, final int bpp, final boolean premultiplied) {
		final byte[] c = mCurrent;
		int o = offset;
		for (int i = 0; i < rowBytes; i += bpp) {
			final int r = c[i] & 0xFF, g = c[i + 1] & 0xFF, b = c[i + 2] & 0xFF;
			final int a = bpp == 4 ? c[i + 3] & 0xFF : 255;
			if (a == 255 || premultiplied && a != 0)
				dst[o++] = a << 24 | r << 16 | g << 8 | b;
			else if (a == 0)
				dst[o++] = 0;
			else
				dst[o++] = a << 24 | multiply(r, a) << 16 | multiply(g, a) << 8 | multiply(b, a);
		}
	}

	/** @return round(c * a / 255) */
	private static int multiply(final int c, final int a) {
		final int t = c * a + 128;
		return (t + (t >> 8)) >> 8;
	}

	private void inflate(final byte[] buffer, final int length) throws DataFormatException, IOException {
		int offset = 0;
		while (offset < length) {
			final int n = mInflater.inflate(buffer, offset, length - offset);
			if (n == 0 && (mInflater.finished() || mInflater.needsInput() || mInflater.needsDictionary()))
				throw new IOException("Truncated PNG data");
			offset += n;
		}
	}

	private static void unfilter(final int filter, final byte[] cur, final byte[] prev, final int len, final int bpp) throws IOException {
		switch (filter) {
		case 0:
			return;
		case 1: // Sub
			for (int i = bpp; i < len; i++)
				cur[i] = (byte) (cur[i] + cur[i - bpp]);
			return;
		case 2: // Up
			for (int i = 0; i < len; i++)
				cur[i] = (byte) (cur[i] + prev[i]);
			return;
		case 3: // Average
			for (int i = 0; i < len; i++)
				cur[i] = (byte) (cur[i] + ((i >= bpp ? cur[i - bpp] & 0xFF : 0) + (prev[i] & 0xFF) >>> 1));
			return;
		case 4: // Paeth
			for (int i = 0; i < len; i++)
				cur[i] = (byte) (cur[i] + paeth(i >= bpp ? cur[i - bpp] & 0xFF : 0, prev[i] & 0xFF, i >= bpp ? prev[i - bpp] & 0xFF : 0));
			return;
		default:
			throw new IOException("Unknown PNG filter " + filter);
		}
	}

	private static int paeth(final int a, final int b, final int c) {
		final int p = a + b - c;
		final int pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
		return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
	}

	private boolean decodeWithImageIO(final byte[] png, final BufferedImage target) throws IOException {
		final BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
		if (img == null)
			throw new IOException("Unsupported image");
		final Graphics2D g = target.createGraphics();
		g.setComposite(AlphaComposite.Src);
		g.drawImage(img, 0, 0, null);
		g.dispose();
		return true;
	}

	private static int readInt(final byte[] b, final int p) {
		return (b[p] & 0xFF) << 24 | (b[p + 1] & 0xFF) << 16 | (b[p + 2] & 0xFF) << 8 | b[p + 3] & 0xFF;
	}

	void dispose() {
		mInflater.end();
	}
}
