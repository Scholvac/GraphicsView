package de.sos.gvc.web.items;

import java.awt.Component;
import java.awt.GraphicsConfiguration;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import de.sos.gvc.GraphicsView;
import de.sos.gvc.GraphicsView.IViewTransformListener;
import de.sos.gvc.IDrawContext;
import de.sos.gvc.web.engine.IWebEngine;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebEngines;
import de.sos.gvc.web.engine.WebFrame;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.sync.FrameMarker;
import de.sos.gvc.web.sync.IViewportMapper;
import de.sos.gvc.web.sync.ViewportState;
import de.sos.gvc.web.sync.ViewportTracker;

/**
 * A web page covering the visible area of one {@link GraphicsView}, synchronized with center,
 * zoom, rotation and size of the view - e.g. a MapLibre or OpenLayers map, a deck.gl layer or an
 * animated wind field.
 * <p>
 * The GraphicsView controls the camera: every change of its transform is sent to the page
 * ({@code gvw.onViewport(fn)}, see the adapters in {@code /gvw/adapters.js}). Each frame is placed
 * at the viewport it has been rendered for (identified by the {@link FrameMarker}), so web content
 * moves in lock-step with the native items while panning and zooming, even if the page needs
 * some milliseconds to catch up. The overscan margin hides the uncovered border during fast pans.
 * </p>
 * Use {@link #setZOrder(float)} to place the layer below (background) or above (overlay) native
 * items. The layer is only drawn in the view it belongs to.
 *
 * <pre>
 * final WebLayerItem map = WebLayerItem.builder(view)
 * 		.mapper(IViewportMapper.WEB_MERCATOR)
 * 		.resolver(ResourceResolvers.classpath("/app/", "web/", null))
 * 		.url(IResourceResolver.ORIGIN + "/app/map.html")
 * 		.build();
 * scene.addItem(map);
 * </pre>
 */
public class WebLayerItem extends AbstractWebItem implements IViewTransformListener {

	/** bridge topic of the viewport state */
	public static final String		TOPIC_VIEWPORT		= "gvw:viewport";
	/** bridge topic used by the page to acknowledge an applied viewport */
	public static final String		TOPIC_VIEWPORT_ACK	= "gvw:viewport-ack";

	private final GraphicsView		mView;
	private final ViewportTracker	mTracker;
	private final AtomicLong		mSequence			= new AtomicLong();
	private volatile boolean		mAutoRenderScale;
	private ViewportState			mLastSent;			// render thread only
	private AffineTransform			mLastViewTransform;	// render thread only

	/**
	 * @param overscan    margin around the visible area in CSS pixel
	 * @param renderScale page pixels per screen pixel; &lt;= 0 to use the device scale (HiDPI)
	 */
	public WebLayerItem(final GraphicsView view, final IWebPage page, final boolean ownsPage, final IViewportMapper mapper, final int overscan,
			final double renderScale) {
		super(page, ownsPage);
		mView = view;
		mAutoRenderScale = renderScale <= 0;
		mTracker = new ViewportTracker(mapper, overscan, renderScale);
		page.getBridge().subscribe(TOPIC_VIEWPORT_ACK, data -> mTracker.acknowledged(Json.getLong(data, -1, "seq")));
		page.getBridge().addDocumentListener(mTracker::reset);
		view.addViewTransformListener(this);
		setZOrder(-100); // background layer by default
	}

	public static Builder builder(final GraphicsView view) {
		return new Builder(view);
	}

	public GraphicsView getView() {
		return mView;
	}

	/** @return the viewport most recently sent to the page */
	public ViewportState getViewport() {
		return mTracker.getLatestSent();
	}

	/** Sets the margin (CSS pixel) rendered around the visible area. */
	public void setOverscan(final int px) {
		mTracker.setOverscan(px);
		forceViewportUpdate();
	}

	/**
	 * @param scale page pixels per screen pixel: 1 = full resolution, 0.5 = a quarter of the pixels
	 *              (cheaper, e.g. for animations), &lt;= 0 = device scale (HiDPI)
	 */
	public void setRenderScale(final double scale) {
		mAutoRenderScale = scale <= 0;
		mTracker.setRenderScale(scale);
		forceViewportUpdate();
	}

	private void forceViewportUpdate() {
		mLastViewTransform = null;
		mView.triggerRepaint();
	}

	@Override
	public boolean isDrawnIn(final GraphicsView view) {
		return view == mView;
	}

	@Override
	public void onViewTransformChanged(final IDrawContext context) {
		update(context.getViewTransform());
	}

	@Override
	protected void onBeforePaint(final GraphicsView view) {
		if (view == mView && mLastViewTransform == null) {
			final AffineTransform t = currentViewTransform();
			if (t != null)
				update(t);
		}
	}

	/** GraphicsView.getViewTransform() is protected - derive the transform from the public API. */
	private AffineTransform currentViewTransform() {
		final Point2D o = mView.getPositionInComponent(new Point2D.Double(0, 0));
		final Point2D x = mView.getPositionInComponent(new Point2D.Double(1, 0));
		final Point2D y = mView.getPositionInComponent(new Point2D.Double(0, 1));
		if (o == null || x == null || y == null)
			return null;
		return new AffineTransform(x.getX() - o.getX(), x.getY() - o.getY(), y.getX() - o.getX(), y.getY() - o.getY(), o.getX(), o.getY());
	}

	/** render thread: send the new viewport to the page, if it changed */
	private void update(final AffineTransform viewTransform) {
		if (isClosed() || mView.getImageWidth() <= 0 || mView.getImageHeight() <= 0)
			return;
		mLastViewTransform = new AffineTransform(viewTransform);
		if (mAutoRenderScale)
			mTracker.setRenderScale(deviceScale(mView.getComponent()));
		final ViewportState state = mTracker.compute(viewTransform, mView.getImageWidth(), mView.getImageHeight(), 0);
		if (state.hasSameGeometry(mLastSent))
			return;
		mLastSent = state.with(mSequence.incrementAndGet(), state.getExtra());
		double dpr = state.getDevicePixelRatio();
		if (RenderBackends.isSpriteCaching(mView)) // the OpenGL backend does not rasterize sprites beyond 2048 px
			dpr = Math.min(dpr, RenderBackends.MAX_SPRITE_SIZE / (double) Math.max(state.getCssWidth(), state.getCssHeight()));
		mPage.resize(state.getCssWidth(), state.getCssHeight(), dpr);
		mTracker.sent(mLastSent);
		mPage.getBridge().setState(TOPIC_VIEWPORT, mLastSent);
	}

	private static double deviceScale(final Component c) {
		final GraphicsConfiguration gc = c != null ? c.getGraphicsConfiguration() : null;
		return gc != null ? Math.max(1.0, gc.getDefaultTransform().getScaleX()) : 1.0;
	}

	@Override
	protected boolean applyFrameGeometry(final WebFrame frame, final GraphicsView view) {
		ViewportState state = mTracker.forMarker(FrameMarker.decode(frame));
		if (state != null)
			FrameMarker.erase(frame);
		else if ((state = mTracker.getLatestAcknowledged()) == null)
			state = mTracker.getLatestSent();
		if (state == null)
			return false;
		return setPlacement(state.getCenterX(), state.getCenterY(), state.getRotationDegrees(), state.getSceneWidth(), state.getSceneHeight());
	}

	@Override
	public void close() {
		mView.removeViewTransformListener(this);
		super.close();
	}

	/**
	 * Creates a {@link WebLayerItem} together with its page.
	 */
	public static final class Builder {
		private final GraphicsView				mView;
		private final WebPageOptions.Builder	mPageOptions	= WebPageOptions.builder();
		private IWebEngine						mEngine;
		private IViewportMapper					mMapper			= IViewportMapper.SCENE;
		private int								mOverscan		= 64;
		private double							mRenderScale;
		private String							mUrl;
		private String							mHtml;

		private Builder(final GraphicsView view) {
			mView = view;
		}

		/** @param engine engine to use, default: {@link WebEngines#getDefault()} */
		public Builder engine(final IWebEngine engine) {
			mEngine = engine;
			return this;
		}

		public Builder mapper(final IViewportMapper mapper) {
			mMapper = mapper;
			return this;
		}

		public Builder overscan(final int px) {
			mOverscan = px;
			return this;
		}

		/** see {@link WebLayerItem#setRenderScale(double)} */
		public Builder renderScale(final double scale) {
			mRenderScale = scale;
			return this;
		}

		public Builder resolver(final IResourceResolver resolver) {
			mPageOptions.resolver(resolver);
			return this;
		}

		public Builder transparent(final boolean transparent) {
			mPageOptions.transparent(transparent);
			return this;
		}

		public Builder maxFps(final int fps) {
			mPageOptions.maxFps(fps);
			return this;
		}

		public Builder url(final String url) {
			mUrl = url;
			return this;
		}

		public Builder html(final String html) {
			mHtml = html;
			return this;
		}

		/** Creates page and item and starts loading the content. The item owns (and closes) the page. */
		public WebLayerItem build() throws IOException {
			final IWebEngine engine = mEngine != null ? mEngine : WebEngines.getDefault();
			mPageOptions.size(Math.max(1, mView.getImageWidth()) + 2 * mOverscan, Math.max(1, mView.getImageHeight()) + 2 * mOverscan);
			final IWebPage		page	= engine.createPage(mPageOptions.build());
			final WebLayerItem	item	= new WebLayerItem(mView, page, true, mMapper, mOverscan, mRenderScale);
			if (mUrl != null)
				page.navigate(mUrl);
			else if (mHtml != null)
				page.loadHtml(mHtml);
			return item;
		}
	}
}
