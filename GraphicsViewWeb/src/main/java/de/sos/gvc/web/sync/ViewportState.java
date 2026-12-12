package de.sos.gvc.web.sync;

import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import de.sos.gvc.web.json.Json.IJsonWritable;

/**
 * Immutable description of what a viewport synchronized page has to display: the visible area of
 * a GraphicsView plus an overscan margin. All values are derived from the view transform, so web
 * content and native items share exactly one coordinate system.
 *
 * <h2>JSON representation (received by {@code gvw.onViewport(fn)})</h2>
 *
 * <pre>
 * {
 *   seq, width, height, dpr, overscan,     // page size in CSS px, device pixel ratio
 *   center: [x, y], resolution, rotation,  // scene coordinates, scene units per CSS px, degrees
 *   matrix: [a, b, c, d, e, f],            // scene -&gt; CSS px (order of canvas setTransform)
 *   extent: [minX, minY, maxX, maxY],      // scene bounding box of the page
 *   crs: "scene" | "EPSG:3857",
 *   geo: { lon, lat, zoom, bearing, x, y, resolution }   // EPSG:3857 only
 * }
 * </pre>
 */
public final class ViewportState implements IJsonWritable {

	private final long					mSequence;
	private final int					mCssWidth;
	private final int					mCssHeight;
	private final double				mDevicePixelRatio;
	private final int					mOverscan;
	private final AffineTransform		mSceneToPage;
	private final double				mCenterX, mCenterY;
	private final double				mResolutionX, mResolutionY;
	private final double				mRotationDegrees;
	private final Rectangle2D			mExtent;
	private final Map<String, Object>	mExtra;

	/**
	 * @param sceneToPage transformation from scene coordinates into CSS pixel of the page
	 * @param extra       coordinate system specific values, see {@link IViewportMapper}
	 */
	public ViewportState(final long sequence, final int cssWidth, final int cssHeight, final double devicePixelRatio, final int overscan,
			final AffineTransform sceneToPage, final Map<String, Object> extra) {
		mSequence = sequence;
		mCssWidth = cssWidth;
		mCssHeight = cssHeight;
		mDevicePixelRatio = devicePixelRatio;
		mOverscan = overscan;
		mSceneToPage = new AffineTransform(sceneToPage);
		mExtra = extra != null ? Map.copyOf(extra) : Map.of();
		final AffineTransform	inv		= inverse(sceneToPage);
		final Point2D			center	= inv.transform(new Point2D.Double(cssWidth / 2.0, cssHeight / 2.0), null);
		final double[]			axes	= { 1, 0, 0, 1 };
		inv.deltaTransform(axes, 0, axes, 0, 2);
		mCenterX = center.getX();
		mCenterY = center.getY();
		mResolutionX = Math.hypot(axes[0], axes[1]);
		mResolutionY = Math.hypot(axes[2], axes[3]);
		mRotationDegrees = Math.toDegrees(Math.atan2(axes[1], axes[0]));
		mExtent = inv.createTransformedShape(new Rectangle2D.Double(0, 0, cssWidth, cssHeight)).getBounds2D();
	}

	private static AffineTransform inverse(final AffineTransform t) {
		try {
			return t.createInverse();
		} catch (final NoninvertibleTransformException e) {
			return new AffineTransform();
		}
	}

	/** @return a copy with another sequence number and additional values */
	public ViewportState with(final long sequence, final Map<String, Object> extra) {
		return new ViewportState(sequence, mCssWidth, mCssHeight, mDevicePixelRatio, mOverscan, mSceneToPage, extra);
	}

	/** @return true if both states describe the same page content (the sequence number is ignored) */
	public boolean hasSameGeometry(final ViewportState o) {
		return o != null && mCssWidth == o.mCssWidth && mCssHeight == o.mCssHeight && mDevicePixelRatio == o.mDevicePixelRatio
				&& mSceneToPage.equals(o.mSceneToPage) && Objects.equals(mExtra, o.mExtra);
	}

	public Point2D sceneToPage(final double x, final double y) {
		return mSceneToPage.transform(new Point2D.Double(x, y), null);
	}

	public Point2D pageToScene(final double cssX, final double cssY) {
		return inverse(mSceneToPage).transform(new Point2D.Double(cssX, cssY), null);
	}

	public long getSequence() {
		return mSequence;
	}

	public int getCssWidth() {
		return mCssWidth;
	}

	public int getCssHeight() {
		return mCssHeight;
	}

	public double getDevicePixelRatio() {
		return mDevicePixelRatio;
	}

	public int getOverscan() {
		return mOverscan;
	}

	/** @return scene coordinate of the page center */
	public double getCenterX() {
		return mCenterX;
	}

	public double getCenterY() {
		return mCenterY;
	}

	/** @return scene units per CSS pixel along the page's x-axis */
	public double getResolutionX() {
		return mResolutionX;
	}

	public double getResolutionY() {
		return mResolutionY;
	}

	/** @return direction of the page's x-axis in the scene (degrees, counter clockwise) */
	public double getRotationDegrees() {
		return mRotationDegrees;
	}

	/** @return scene width covered by the page */
	public double getSceneWidth() {
		return mCssWidth * mResolutionX;
	}

	/** @return scene height covered by the page */
	public double getSceneHeight() {
		return mCssHeight * mResolutionY;
	}

	public AffineTransform getSceneToPage() {
		return new AffineTransform(mSceneToPage);
	}

	public Rectangle2D getExtent() {
		return (Rectangle2D) mExtent.clone();
	}

	public Map<String, Object> getExtra() {
		return mExtra;
	}

	@Override
	public Object toJson() {
		final double[] matrix = new double[6];
		mSceneToPage.getMatrix(matrix); // m00 m10 m01 m11 m02 m12 == canvas a b c d e f
		final Map<String, Object> m = new LinkedHashMap<>();
		m.put("seq", mSequence);
		m.put("width", mCssWidth);
		m.put("height", mCssHeight);
		m.put("dpr", mDevicePixelRatio);
		m.put("overscan", mOverscan);
		m.put("center", new double[] { mCenterX, mCenterY });
		m.put("resolution", (mResolutionX + mResolutionY) / 2);
		m.put("rotation", mRotationDegrees);
		m.put("matrix", matrix);
		m.put("extent", new double[] { mExtent.getMinX(), mExtent.getMinY(), mExtent.getMaxX(), mExtent.getMaxY() });
		m.put("crs", "scene");
		m.putAll(mExtra);
		return m;
	}
}
