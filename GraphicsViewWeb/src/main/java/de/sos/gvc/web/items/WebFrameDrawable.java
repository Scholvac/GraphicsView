package de.sos.gvc.web.items;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

import de.sos.gvc.IDrawContext;
import de.sos.gvc.IDrawable;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.web.engine.WebFrame;

/**
 * Draws the current frame of an {@link AbstractWebItem} into the rectangle of the item.
 * <p>
 * The image is mapped onto the item shape, its top row to the maximum local y (the scene uses a
 * y-up coordinate system). If the resulting device transform is a pure integer translation - the
 * normal case for viewport synchronized layers - the frame is copied without any resampling,
 * which is pixel exact and the fastest Java2D path. Render targets caching sprites (OpenGL)
 * rasterize the drawable the same way.
 * </p>
 */
public class WebFrameDrawable implements IDrawable {

	private static final double		EPSILON			= 1e-6;

	private final AbstractWebItem	mItem;
	private volatile float			mOpacity		= 1f;
	private volatile boolean		mSmoothScaling	= true;

	WebFrameDrawable(final AbstractWebItem item) {
		mItem = item;
	}

	public float getOpacity() {
		return mOpacity;
	}

	/** @param opacity opacity of the whole page, 0 (invisible) to 1 (default) */
	public void setOpacity(final float opacity) {
		mOpacity = Math.max(0f, Math.min(1f, opacity));
		mItem.markDirty();
	}

	/** @return true (default) if the frame is filtered bilinear when it has to be scaled or rotated */
	public boolean isSmoothScaling() {
		return mSmoothScaling;
	}

	public void setSmoothScaling(final boolean smooth) {
		mSmoothScaling = smooth;
		mItem.markDirty();
	}

	@Override
	public void paintItem(final Graphics2D g, final DrawableStyle style, final IDrawContext ctx) {
		if (ctx != null && !mItem.isDrawnIn(ctx.getView()) || mOpacity <= 0f)
			return;
		final WebFrame frame = mItem.acquireDisplayedFrame();
		if (frame == null)
			return;
		final AffineTransform	oldTransform	= g.getTransform();
		final Composite			oldComposite	= g.getComposite();
		final Object			oldInterpolation	= g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
		try {
			if (mOpacity < 1f)
				g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, mOpacity));
			draw(g, frame);
		} finally {
			g.setTransform(oldTransform);
			g.setComposite(oldComposite);
			if (oldInterpolation != null)
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterpolation);
			frame.release();
		}
	}

	private void draw(final Graphics2D g, final WebFrame frame) {
		final Rectangle2D	r	= mItem.getShape().getBounds2D();
		final int			w	= frame.getWidth(), h = frame.getHeight();
		if (w <= 0 || h <= 0 || r.getWidth() <= 0 || r.getHeight() <= 0)
			return;
		// image pixel -> item local coordinates
		final AffineTransform	imageToLocal	= new AffineTransform(r.getWidth() / w, 0, 0, -r.getHeight() / h, r.getX(), r.getMaxY());
		final AffineTransform	imageToDevice	= new AffineTransform(g.getTransform());
		imageToDevice.concatenate(imageToLocal);
		if (isIntegerTranslation(imageToDevice)) {
			final int x = (int) Math.round(imageToDevice.getTranslateX()), y = (int) Math.round(imageToDevice.getTranslateY());
			g.setTransform(new AffineTransform());
			g.drawImage(frame.getImage(), x, y, x + w, y + h, 0, 0, w, h, null);
		} else {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
					mSmoothScaling ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			g.transform(imageToLocal);
			g.drawImage(frame.getImage(), 0, 0, w, h, 0, 0, w, h, null);
		}
	}

	static boolean isIntegerTranslation(final AffineTransform t) {
		return Math.abs(t.getScaleX() - 1) < EPSILON && Math.abs(t.getScaleY() - 1) < EPSILON && Math.abs(t.getShearX()) < EPSILON
				&& Math.abs(t.getShearY()) < EPSILON && Math.abs(t.getTranslateX() - Math.rint(t.getTranslateX())) < 1e-3
				&& Math.abs(t.getTranslateY() - Math.rint(t.getTranslateY())) < 1e-3;
	}
}
