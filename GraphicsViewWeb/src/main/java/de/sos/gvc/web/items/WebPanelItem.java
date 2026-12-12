package de.sos.gvc.web.items;

import de.sos.gvc.GraphicsView;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebFrame;

/**
 * A web page placed <i>inside</i> the scene, like any other item: a chart, a table, an HTML label
 * or an interactive widget. Position and rotation are controlled with the usual
 * {@link de.sos.gvc.GraphicsItem} methods; the item may also be the child of another item.
 * <ul>
 * <li>{@link SizeMode#SCENE}: fixed size in scene units, the panel scales with the zoom</li>
 * <li>{@link SizeMode#SCREEN}: constant size on screen (e.g. labels)</li>
 * </ul>
 * The page has a fixed CSS size and is not viewport synchronized.
 */
public class WebPanelItem extends AbstractWebItem {

	public enum SizeMode {
		SCENE, SCREEN
	}

	private volatile SizeMode	mSizeMode;
	private volatile double		mSceneWidth;
	private volatile double		mSceneHeight;
	private volatile double		mScreenScale	= 1;

	/**
	 * Creates a panel with a fixed size in scene units.
	 */
	public WebPanelItem(final IWebPage page, final boolean ownsPage, final double sceneWidth, final double sceneHeight) {
		super(page, ownsPage);
		setSceneSize(sceneWidth, sceneHeight);
	}

	/**
	 * Creates a panel with constant size on screen: one CSS pixel of the page is drawn as
	 * {@code screenScale} screen pixels.
	 */
	public WebPanelItem(final IWebPage page, final boolean ownsPage, final double screenScale) {
		super(page, ownsPage);
		setScreenSize(screenScale);
		setSize(page.getCssWidth(), page.getCssHeight());
	}

	public SizeMode getSizeMode() {
		return mSizeMode;
	}

	public void setSceneSize(final double width, final double height) {
		mSizeMode = SizeMode.SCENE;
		mSceneWidth = width;
		mSceneHeight = height;
		setSize(width, height);
	}

	public void setScreenSize(final double screenScale) {
		mSizeMode = SizeMode.SCREEN;
		mScreenScale = screenScale > 0 ? screenScale : 1;
		markDirty();
	}

	@Override
	protected void onBeforePaint(final GraphicsView view) {
		if (mSizeMode != SizeMode.SCREEN)
			return;
		// scene units per screen pixel of this view, corrected by the scale of the parents
		final double w = mPage.getCssWidth() * mScreenScale * Math.abs(view.getScaleX()) / Math.max(1e-12, getSceneScaleX());
		final double h = mPage.getCssHeight() * mScreenScale * Math.abs(view.getScaleY()) / Math.max(1e-12, getSceneScaleY());
		setSize(w, h);
	}

	@Override
	protected boolean applyFrameGeometry(final WebFrame frame, final GraphicsView view) {
		return mSizeMode == SizeMode.SCENE && setSize(mSceneWidth, mSceneHeight);
	}
}
