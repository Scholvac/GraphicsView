package de.sos.gvc.web;

import static de.sos.gvc.web.BrowserTestSupport.awaitReady;
import static de.sos.gvc.web.BrowserTestSupport.renderUntil;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.items.InteractionMode;
import de.sos.gvc.web.items.WebPanelItem;

/**
 * Routing of mouse, wheel and keyboard input to a web panel.
 */
public class WebInputRouterTest {

	private static final String HTML = "<body style='margin:0'>"
			+ "<button id=b style='position:absolute;left:0;top:0;width:100px;height:100px'>B</button>"
			+ "<input id=t style='position:absolute;left:100px;top:0;width:100px;height:50px'>"
			+ "<script>"
			+ "document.getElementById('b').addEventListener('click', e => gvw.emit('evt', 'click:' + e.clientX + ',' + e.clientY));"
			+ "document.getElementById('b').addEventListener('mousemove', e => gvw.emit('evt', 'move'));"
			+ "document.getElementById('t').addEventListener('input', e => gvw.emit('evt', 'text:' + e.target.value));"
			+ "document.addEventListener('wheel', e => gvw.emit('evt', 'wheel:' + Math.sign(e.deltaY)));"
			+ "gvw.ready();</script></body>";

	private final List<Object>	mEvents	= new CopyOnWriteArrayList<>();
	private GraphicsView		mView;
	private Component			mComp;

	@Test
	public void fullAndHoverMode() throws Exception {
		final BufferedImageRenderTarget rt = new BufferedImageRenderTarget(400, 300, true);
		rt.setClearColor(Color.WHITE);
		mView = new GraphicsView(new GraphicsScene(), rt);
		mView.enableRepaintTrigger(false);
		mView.addHandler(new DefaultViewDragHandler()); // registered BEFORE the web handler - must be overruled anyway
		mView.setScale(1);
		mComp = mView.getComponent();
		mComp.setSize(400, 300);
		final IWebPage page = BrowserTestSupport.engine().createPage(WebPageOptions.builder().size(200, 100).build());
		page.getBridge().subscribe("evt", mEvents::add);
		try (WebPanelItem panel = new WebPanelItem(page, true, 1.0)) {
			mView.getScene().addItem(panel); // centered at (0,0) -> screen (200,150); page (25,50) = screen (125,150)
			page.loadHtml(HTML).get(20, TimeUnit.SECONDS);
			awaitReady(page, 10000);
			assertTrue(renderUntil(mView, 10000, () -> panel.hitTest(mView.getSceneLocation(new Point(125, 150)))), "button visible");
			assertFalse(panel.hitTest(mView.getSceneLocation(new Point(260, 175))), "transparent area passes the input through");
			checkFullMode(panel);
			checkHoverMode(panel);
		}
	}

	private void checkFullMode(final WebPanelItem panel) throws InterruptedException {
		panel.setInteractionMode(InteractionMode.FULL);
		final double centerX = mView.getCenterX();
		mouse(mComp, MouseEvent.MOUSE_PRESSED, 125, 150);
		mouse(mComp, MouseEvent.MOUSE_DRAGGED, 135, 150);
		mouse(mComp, MouseEvent.MOUSE_RELEASED, 125, 150);
		await(mEvents, "click:25,50");
		assertEquals(centerX, mView.getCenterX(), 0, "FULL consumes the drag - the view does not pan");

		mouse(mComp, MouseEvent.MOUSE_PRESSED, 250, 125); // focus the input field
		mouse(mComp, MouseEvent.MOUSE_RELEASED, 250, 125);
		type(mComp, "Hi");
		await(mEvents, "text:Hi");

		mComp.dispatchEvent(new MouseWheelEvent(mComp, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, 125, 150, 0, false,
				MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
		await(mEvents, "wheel:1");
		assertEquals(1.0, mView.getScaleX(), 0, "FULL consumes the wheel - the view does not zoom");
	}

	private void checkHoverMode(final WebPanelItem panel) throws InterruptedException {
		panel.setInteractionMode(InteractionMode.HOVER);
		mEvents.clear();
		final double centerX = mView.getCenterX();
		mouse(mComp, MouseEvent.MOUSE_MOVED, 126, 151);
		await(mEvents, "move");
		mouse(mComp, MouseEvent.MOUSE_PRESSED, 125, 150);
		mouse(mComp, MouseEvent.MOUSE_DRAGGED, 145, 150);
		mouse(mComp, MouseEvent.MOUSE_RELEASED, 145, 150);
		assertFalse(centerX == mView.getCenterX(), "HOVER does not block dragging the view");
	}

	private static void mouse(final Component c, final int id, final int x, final int y) {
		final int modifiers = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.BUTTON1_DOWN_MASK : 0;
		final int button = id == MouseEvent.MOUSE_MOVED || id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
		c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), modifiers, x, y, id == MouseEvent.MOUSE_MOVED ? 0 : 1, false, button));
	}

	/** headless AWT drops key events without focus owner, therefore the listeners are called directly */
	private static void type(final Component c, final String text) {
		for (final char ch : text.toCharArray()) {
			final int code = Character.toUpperCase(ch);
			for (final KeyListener l : c.getKeyListeners()) {
				l.keyPressed(new KeyEvent(c, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), Character.isUpperCase(ch) ? KeyEvent.SHIFT_DOWN_MASK : 0, code, ch));
				l.keyTyped(new KeyEvent(c, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, KeyEvent.VK_UNDEFINED, ch));
				l.keyReleased(new KeyEvent(c, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, code, ch));
			}
		}
	}

	private static void await(final List<Object> events, final String expected) throws InterruptedException {
		final long end = System.currentTimeMillis() + 5000;
		while (!events.contains(expected) && System.currentTimeMillis() < end)
			Thread.sleep(20);
		assertTrue(events.contains(expected), "expected page event '" + expected + "', got " + events);
	}
}
