package de.sos.gvc.web;

import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.IDrawContext;
import de.sos.gvc.IGraphicsViewHandler;
import de.sos.gvc.IPaintListener;
import de.sos.gvc.web.items.AbstractWebItem;

/**
 * Integrates web items into one {@link GraphicsView}. The handler is installed automatically when
 * the first web item joins a scene shown by the view, or explicitly with {@link #of(GraphicsView)}.
 * <ul>
 * <li><b>Frames</b>: pending frames of the web items are adopted at the beginning of each paint
 * pass, on the render thread (Java2D and OpenGL backend).</li>
 * <li><b>Input</b>: mouse, wheel and keyboard events are routed to the web items, see
 * {@link WebInputRouter}. To be able to consume events before handlers registered earlier (e.g.
 * the {@link de.sos.gvc.handler.DefaultViewDragHandler}) get them, the mouse listeners of the
 * handler are moved to the front of the component's listener lists.</li>
 * </ul>
 */
public class WebItemHandler implements IGraphicsViewHandler, IPaintListener {

	private static final Map<GraphicsView, WebItemHandler>	sHandlers	= new WeakHashMap<>();

	private final Set<AbstractWebItem>						mItems		= ConcurrentHashMap.newKeySet();
	private GraphicsView									mView;
	private WebInputRouter									mRouter;

	/** @return the handler of the view, installs a new one if required */
	public static synchronized WebItemHandler of(final GraphicsView view) {
		WebItemHandler handler = sHandlers.get(view);
		if (handler == null) {
			handler = new WebItemHandler();
			sHandlers.put(view, handler);
			view.addHandler(handler);
			for (final GraphicsItem item : view.getScene().getItems())
				if (item instanceof AbstractWebItem)
					handler.mItems.add((AbstractWebItem) item);
		}
		return handler;
	}

	/** Called by web items when they join a scene shown by the view. */
	public static void register(final GraphicsView view, final AbstractWebItem item) {
		of(view).mItems.add(item);
		view.triggerRepaint();
	}

	public static synchronized boolean isRegistered(final GraphicsView view, final AbstractWebItem item) {
		final WebItemHandler handler = sHandlers.get(view);
		return handler != null && handler.mItems.contains(item);
	}

	/** Called by web items when they leave their scene or are closed. */
	public static synchronized void unregister(final AbstractWebItem item) {
		for (final WebItemHandler handler : sHandlers.values()) {
			handler.mItems.remove(item);
			if (handler.mRouter != null)
				handler.mRouter.forget(item);
		}
	}

	public GraphicsView getView() {
		return mView;
	}

	/** @return the web items handled for this view */
	public List<AbstractWebItem> getItems() {
		return new ArrayList<>(mItems);
	}

	@Override
	public void install(final GraphicsView view) {
		mView = view;
		mRouter = new WebInputRouter(view, this::getItems);
		view.addPaintListener(this);
		final Component c = view.getComponent();
		if (c != null) {
			installFirst(c, mRouter);
			c.addKeyListener(mRouter);
			c.setFocusable(true);
		}
	}

	@Override
	public void uninstall(final GraphicsView view) {
		view.removePaintListener(this);
		final Component c = view.getComponent();
		if (c != null) {
			c.removeMouseListener(mRouter);
			c.removeMouseMotionListener(mRouter);
			c.removeMouseWheelListener(mRouter);
			c.removeKeyListener(mRouter);
		}
		synchronized (WebItemHandler.class) {
			sHandlers.remove(view);
		}
	}

	/** Registers the router as first mouse listener, so it can consume events before all others. */
	private static void installFirst(final Component c, final WebInputRouter router) {
		final MouseListener[]		ml	= c.getMouseListeners();
		final MouseMotionListener[]	mml	= c.getMouseMotionListeners();
		final MouseWheelListener[]	mwl	= c.getMouseWheelListeners();
		for (final MouseListener l : ml)
			c.removeMouseListener(l);
		for (final MouseMotionListener l : mml)
			c.removeMouseMotionListener(l);
		for (final MouseWheelListener l : mwl)
			c.removeMouseWheelListener(l);
		c.addMouseListener(router);
		c.addMouseMotionListener(router);
		c.addMouseWheelListener(router);
		for (final MouseListener l : ml)
			c.addMouseListener(l);
		for (final MouseMotionListener l : mml)
			c.addMouseMotionListener(l);
		for (final MouseWheelListener l : mwl)
			c.addMouseWheelListener(l);
	}

	@Override
	public void prePaint(final Graphics2D graphics, final IDrawContext context) {
		final GraphicsScene scene = mView.getScene();
		for (final AbstractWebItem item : mItems)
			if (item.getSceneOrNull() == scene)
				item.beforePaint(mView);
	}

	@Override
	public void postPaint(final Graphics2D graphics, final IDrawContext context) {
	}
}
