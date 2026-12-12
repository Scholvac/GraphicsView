package de.sos.gvc.web;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.geom.Point2D;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import de.sos.gvc.GraphicsView;
import de.sos.gvc.web.engine.WebInput;
import de.sos.gvc.web.input.AwtInputMapper;
import de.sos.gvc.web.items.AbstractWebItem;
import de.sos.gvc.web.items.InteractionMode;

/**
 * Routes the AWT input of a view to the top most web item under the mouse, according to the
 * {@link InteractionMode} of the item. Transparent page areas let the input pass through to the
 * items below. Events delivered to {@link InteractionMode#FULL} items are consumed. The CSS cursor
 * requested by a page is shown while the mouse is over it.
 */
class WebInputRouter implements MouseListener, MouseMotionListener, MouseWheelListener, KeyListener {

	private final GraphicsView						mView;
	private final Supplier<List<AbstractWebItem>>	mItems;
	private final Cursor							mDefaultCursor;
	private AbstractWebItem							mCaptured;	// FULL item that received the press: gets drag and release
	private AbstractWebItem							mHovered;
	private AbstractWebItem							mKeyFocus;
	private boolean									mCursorOverridden;

	WebInputRouter(final GraphicsView view, final Supplier<List<AbstractWebItem>> items) {
		mView = view;
		mItems = items;
		mDefaultCursor = view.getComponent() != null ? view.getComponent().getCursor() : null;
	}

	/** Removes all references to an item that left the view. */
	void forget(final AbstractWebItem item) {
		if (mCaptured == item)
			mCaptured = null;
		if (mHovered == item)
			mHovered = null;
		if (mKeyFocus == item)
			mKeyFocus = null;
	}

	/** @return the top most interactive item hit at the location of the event or {@code null} */
	private AbstractWebItem pick(final MouseEvent e) {
		final Point2D scene = mView.getSceneLocation(e.getPoint());
		if (scene == null)
			return null;
		final List<AbstractWebItem> items = mItems.get();
		items.removeIf(it -> it.getInteractionMode() == InteractionMode.NONE || !it.isVisible() || !it.isDrawnIn(mView)
				|| it.getSceneOrNull() != mView.getScene());
		items.sort(Comparator.comparingDouble(AbstractWebItem::getZOrder).reversed());
		for (final AbstractWebItem it : items)
			if (it.hitTest(scene))
				return it;
		return null;
	}

	private void forward(final AbstractWebItem item, final MouseEvent e) {
		final Point2D page = item.sceneToPage(mView.getSceneLocation(e.getPoint()));
		if (page != null)
			item.getPage().dispatchMouse(AwtInputMapper.mouse(e, page));
	}

	private void setHovered(final AbstractWebItem item) {
		if (mHovered != null && mHovered != item) // move the pointer out of the page to end hover states
			mHovered.getPage().dispatchMouse(WebInput.Mouse.move(-1, -1, 0, 0));
		mHovered = item;
		final Component c = mView.getComponent();
		if (c == null)
			return;
		final Cursor cursor = item != null ? item.getPageCursor() : null;
		if (cursor != null) {
			c.setCursor(cursor);
			mCursorOverridden = true;
		} else if (mCursorOverridden) {
			c.setCursor(mDefaultCursor);
			mCursorOverridden = false;
		}
	}

	@Override
	public void mouseMoved(final MouseEvent e) {
		final AbstractWebItem item = pick(e);
		setHovered(item);
		if (item != null)
			forward(item, e);
	}

	@Override
	public void mouseDragged(final MouseEvent e) {
		if (mCaptured != null) {
			forward(mCaptured, e);
			e.consume();
		}
	}

	@Override
	public void mousePressed(final MouseEvent e) {
		final AbstractWebItem item = pick(e);
		mKeyFocus = null;
		if (item == null)
			return;
		forward(item, e);
		if (item.getInteractionMode() == InteractionMode.FULL) {
			mCaptured = item;
			mKeyFocus = item;
			if (mView.getComponent() != null)
				mView.getComponent().requestFocusInWindow();
			e.consume();
		}
	}

	@Override
	public void mouseReleased(final MouseEvent e) {
		if (mCaptured != null) {
			forward(mCaptured, e);
			mCaptured = null;
			e.consume();
		} else {
			final AbstractWebItem item = pick(e);
			if (item != null) // HOVER items: the page shall see the click
				forward(item, e);
		}
	}

	@Override
	public void mouseClicked(final MouseEvent e) {
		// the browser synthesizes click events from press and release itself
		final AbstractWebItem item = pick(e);
		if (item != null && item.getInteractionMode() == InteractionMode.FULL)
			e.consume();
	}

	@Override
	public void mouseEntered(final MouseEvent e) {
	}

	@Override
	public void mouseExited(final MouseEvent e) {
		if (mCaptured == null)
			setHovered(null);
	}

	@Override
	public void mouseWheelMoved(final MouseWheelEvent e) {
		final AbstractWebItem item = mCaptured != null ? mCaptured : pick(e);
		if (item != null && item.getInteractionMode() == InteractionMode.FULL) {
			forward(item, e);
			e.consume();
		}
	}

	@Override
	public void keyPressed(final KeyEvent e) {
		forwardKey(e);
	}

	@Override
	public void keyReleased(final KeyEvent e) {
		forwardKey(e);
	}

	@Override
	public void keyTyped(final KeyEvent e) {
		forwardKey(e);
	}

	private void forwardKey(final KeyEvent e) {
		final AbstractWebItem item = mKeyFocus;
		if (item == null || item.isClosed() || item.getInteractionMode() != InteractionMode.FULL)
			return;
		final WebInput.Key key = AwtInputMapper.key(e);
		if (key != null)
			item.getPage().dispatchKey(key);
		e.consume();
	}
}
