package de.sos.gvc.web.items;

import java.awt.Cursor;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.SwingUtilities;

import org.slf4j.Logger;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.WebItemHandler;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebFrame;

/**
 * Base class of all items displaying an {@link IWebPage}.
 * <p>
 * A web item is an ordinary {@link GraphicsItem}: it has a z-order, can be hidden, combined with
 * native items above and below it or be the child of another item, and it is rendered by the
 * Java2D as well as the OpenGL backend. Transparent areas of the page show the scene behind it.
 * </p>
 * <h2>Threading</h2> Frames arrive on a background thread. They are only queued there; the item
 * adopts a new frame - and the scene geometry belonging to it - at the beginning of the next paint
 * pass on the render thread (see {@link WebItemHandler}). The geometry of the item therefore never
 * changes concurrently to the scene index or the renderer.
 * <h2>Lifecycle</h2> The page stops producing frames while the item is invisible or after it has
 * been removed from its scene. {@link #close()} releases the resources of the item and - if the
 * item owns it - closes the page.
 */
public abstract class AbstractWebItem extends GraphicsItem implements AutoCloseable {

	private static final Logger					LOG					= GVLog.getLogger(AbstractWebItem.class);

	protected final IWebPage					mPage;
	private final boolean						mOwnsPage;
	private final FrameSlot						mFrames				= new FrameSlot();
	private final WebFrameDrawable				mDrawable			= new WebFrameDrawable(this);
	private final Runnable						mFrameListenerRemoval;
	private final AtomicBoolean					mRegistering		= new AtomicBoolean();
	private volatile boolean					mClosed;
	private volatile boolean					mRemoved;
	private volatile GraphicsScene				mScene;
	private volatile InteractionMode			mInteractionMode	= InteractionMode.NONE;
	private volatile boolean					mPassThroughTransparent	= true;
	private volatile Cursor						mPageCursor;

	/**
	 * @param ownsPage true if {@link #close()} shall close the page as well
	 */
	protected AbstractWebItem(final IWebPage page, final boolean ownsPage) {
		super(new Rectangle2D.Double(-0.5, -0.5, 1, 1));
		mPage = page;
		mOwnsPage = ownsPage;
		setDrawable(mDrawable);
		setSelectable(false);
		mFrameListenerRemoval = page.addFrameListener(this::onFrame);
		page.getBridge().subscribe("gvw:cursor", css -> mPageCursor = CssCursors.toAwt(String.valueOf(css)));
	}

	public IWebPage getPage() {
		return mPage;
	}

	/** called on the frame thread: queue the frame and request a repaint */
	private void onFrame(final WebFrame frame) {
		if (mClosed || !mFrames.offer(frame))
			return;
		// GraphicsView does not notify child items about scene membership: resolve the scene lazily
		if (mScene == null && !mRemoved)
			mScene = getScene();
		final GraphicsScene scene = mScene;
		if (scene != null) {
			ensureRegistered(scene);
			scene.markDirty(); // thread safe: schedules a repaint of all views
		}
	}

	/** Views created after the item joined the scene still need their {@link WebItemHandler}. */
	private void ensureRegistered(final GraphicsScene scene) {
		final List<GraphicsView> views = scene.getViews();
		if (views == null)
			return;
		for (final GraphicsView v : views)
			if (!WebItemHandler.isRegistered(v, this) && mRegistering.compareAndSet(false, true))
				SwingUtilities.invokeLater(() -> {
					mRegistering.set(false);
					if (!mClosed && getSceneOrNull() == v.getScene())
						WebItemHandler.register(v, this);
				});
	}

	/**
	 * Called by the {@link WebItemHandler} at the beginning of each paint pass of the view, on the
	 * render thread: adopts a pending frame and updates the geometry of the item.
	 */
	public final void beforePaint(final GraphicsView view) {
		if (mClosed)
			return;
		onBeforePaint(view);
		final WebFrame frame = mFrames.takePending();
		if (frame == null)
			return;
		final boolean geometryChanged;
		try {
			geometryChanged = applyFrameGeometry(frame, view);
		} catch (final RuntimeException e) {
			frame.release();
			throw e;
		}
		mFrames.display(frame);
		// Java2D paints the current frame anyway; sprite caching backends (OpenGL) have to be told
		if (RenderBackends.isSpriteCaching(view) && !RenderBackends.invalidateSprite(view, this) && !geometryChanged)
			markDirty();
	}

	/** Hook of sub classes, called on each paint pass before a frame is adopted. */
	protected void onBeforePaint(final GraphicsView view) {
	}

	/**
	 * Updates position, rotation and shape of the item for the given frame.
	 *
	 * @return true if the geometry changed
	 */
	protected abstract boolean applyFrameGeometry(WebFrame frame, GraphicsView view);

	/** @return true if the item shall be drawn in the given view (layers belong to a single view) */
	public boolean isDrawnIn(final GraphicsView view) {
		return true;
	}

	/** @return the displayed frame (retained, the caller has to release it) or {@code null} */
	public WebFrame acquireDisplayedFrame() {
		return mFrames.acquireDisplayed();
	}

	/**
	 * Sets center, rotation and size of the item. Property changes (and thus index updates and
	 * repaints) are only fired for values that actually changed.
	 *
	 * @return true if anything changed
	 */
	protected boolean setPlacement(final double cx, final double cy, final double rotationDegrees, final double width, final double height) {
		boolean changed = false;
		if (getCenterX() != cx || getCenterY() != cy) {
			setCenter(cx, cy);
			changed = true;
		}
		if (getRotation() != rotationDegrees) {
			setRotation(rotationDegrees);
			changed = true;
		}
		return setSize(width, height) || changed;
	}

	/** Sets the size (scene units) of the item rectangle, centered at the local origin. */
	protected boolean setSize(final double width, final double height) {
		final Rectangle2D r = getShape() != null ? getShape().getBounds2D() : null;
		if (r != null && r.getWidth() == width && r.getHeight() == height && r.getX() == -width / 2 && r.getY() == -height / 2)
			return false;
		setShape(new Rectangle2D.Double(-width / 2, -height / 2, width, height));
		return true;
	}

	/**
	 * Maps a scene coordinate into CSS pixel of the page, based on the displayed frame (what the
	 * user sees).
	 *
	 * @return the page coordinate or {@code null} if nothing is displayed yet
	 */
	public Point2D sceneToPage(final Point2D scene) {
		return mapToFrame(scene, (frame, u, v) -> {
			final double scale = frame.getDeviceScaleFactor();
			return new Point2D.Double(u * frame.getWidth() / scale, v * frame.getHeight() / scale);
		}, null);
	}

	/**
	 * @return true if the scene point hits the page and - unless pass through is disabled - the page
	 *         is not transparent at that point
	 */
	public boolean hitTest(final Point2D scene) {
		return mapToFrame(scene, (frame, u, v) -> u >= 0 && v >= 0 && u < 1 && v < 1
				&& (!mPassThroughTransparent || frame.alphaAt((int) (u * frame.getWidth()), (int) (v * frame.getHeight())) > 8), Boolean.FALSE);
	}

	/** Function of the displayed frame and a position relative to it: (0,0) top left, (1,1) bottom right. */
	private interface IFrameFunction<T> {
		T apply(WebFrame frame, double u, double v);
	}

	private <T> T mapToFrame(final Point2D scene, final IFrameFunction<T> function, final T fallback) {
		final Point2D	local	= scene != null ? scene2Local(scene, null) : null;
		final WebFrame	frame	= local != null ? acquireDisplayedFrame() : null;
		if (frame == null)
			return fallback;
		try {
			final Rectangle2D r = getShape().getBounds2D();
			return function.apply(frame, (local.getX() - r.getX()) / r.getWidth(), (r.getMaxY() - local.getY()) / r.getHeight());
		} finally {
			frame.release();
		}
	}

	public InteractionMode getInteractionMode() {
		return mInteractionMode;
	}

	public void setInteractionMode(final InteractionMode mode) {
		mInteractionMode = mode != null ? mode : InteractionMode.NONE;
	}

	/** @return true (default) if input on fully transparent pixel passes through to items below */
	public boolean isPassThroughTransparent() {
		return mPassThroughTransparent;
	}

	public void setPassThroughTransparent(final boolean passThrough) {
		mPassThroughTransparent = passThrough;
	}

	/** @return the drawable painting the frames, it controls opacity and scaling quality */
	public WebFrameDrawable getFrameDrawable() {
		return mDrawable;
	}

	/** @return the cursor requested by the page ({@code gvw.setCursor(css)}), {@code null} for the default cursor */
	public Cursor getPageCursor() {
		return mPageCursor;
	}

	@Override
	public void setVisible(final boolean visible) {
		super.setVisible(visible);
		updatePaused();
	}

	@Override
	protected void onAddedToScene(final GraphicsScene scene) {
		super.onAddedToScene(scene);
		mScene = scene;
		mRemoved = false;
		final List<GraphicsView> views = scene.getViews();
		if (views != null)
			for (final GraphicsView v : views)
				WebItemHandler.register(v, this);
		updatePaused();
	}

	@Override
	protected void onRemovedFromScene(final GraphicsScene scene) {
		super.onRemovedFromScene(scene);
		mScene = null;
		mRemoved = true;
		WebItemHandler.unregister(this);
		updatePaused();
	}

	/** @return the scene of the item (for child items through their parents) or {@code null} */
	public GraphicsScene getSceneOrNull() {
		final GraphicsScene scene = getScene();
		return scene != null ? scene : mScene;
	}

	private void updatePaused() {
		if (!mClosed && !mPage.isClosed())
			mPage.setPaused(!isVisible() || mRemoved);
	}

	public boolean isClosed() {
		return mClosed;
	}

	/** Releases frames and listeners and closes the page if the item owns it. Idempotent. */
	@Override
	public void close() {
		if (mClosed)
			return;
		mClosed = true;
		WebItemHandler.unregister(this);
		mFrameListenerRemoval.run();
		mFrames.clear();
		if (mOwnsPage) {
			try {
				mPage.close();
			} catch (final RuntimeException e) {
				LOG.debug("Closing the page failed", e);
			}
		}
	}
}
