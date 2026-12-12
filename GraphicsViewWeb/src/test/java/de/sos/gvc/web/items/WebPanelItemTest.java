package de.sos.gvc.web.items;

import static de.sos.gvc.web.BrowserTestSupport.centroid;
import static de.sos.gvc.web.BrowserTestSupport.render;
import static de.sos.gvc.web.BrowserTestSupport.renderUntil;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.TestGraphicsView;
import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebPageOptions;

/**
 * Panels with scene size and with screen size, also as child item.
 */
public class WebPanelItemTest {

	private static final String HTML = "<body style='margin:0;background:rgb(255,0,0)'><script>gvw.ready()</script></body>";

	@Test
	public void panelsScaleWithSceneOrKeepScreenSize() throws Exception {
		final TestGraphicsView	view	= BrowserTestSupport.createView(400, 300);
		final IWebPage			p1		= BrowserTestSupport.engine().createPage(WebPageOptions.builder().size(100, 50).transparent(false).build());
		final IWebPage			p2		= BrowserTestSupport.engine().createPage(WebPageOptions.builder().size(40, 20).build());
		view.setScale(1);
		try (WebPanelItem scenePanel = new WebPanelItem(p1, true, 100, 50); WebPanelItem label = new WebPanelItem(p2, true, 1.0)) {
			scenePanel.setCenter(-30, 0);
			view.getScene().addItem(scenePanel);
			// the label is the child of a native item
			final GraphicsItem parent = new GraphicsItem(new Rectangle2D.Double(-1, -1, 2, 2));
			parent.setCenter(80, 0);
			parent.addItem(label);
			view.getScene().addItem(parent);
			p1.loadHtml(HTML).get(20, TimeUnit.SECONDS);
			p2.loadHtml(HTML.replace("255,0,0", "0,0,255")).get(20, TimeUnit.SECONDS);
			assertTrue(renderUntil(view, 10000, () -> centroid(render(view), 0xFF0000, 10) != null && centroid(render(view), 0x0000FF, 10) != null));
			assertEquals(100 * 50, centroid(render(view), 0xFF0000, 10)[2], 120);
			assertEquals(40 * 20, centroid(render(view), 0x0000FF, 10)[2], 60);

			view.setScale(0.5); // zoom in by 2
			render(view);
			assertEquals(200 * 100, centroid(render(view), 0xFF0000, 10)[2], 400, "the scene sized panel grows");
			assertEquals(40 * 20, centroid(render(view), 0x0000FF, 10)[2], 60, "the label keeps its screen size");
			final double[] c = centroid(render(view), 0x0000FF, 10);
			assertEquals(view.getPositionInComponent(new Point2D.Double(80, 0)).getX(), c[0], 0.6, "the label follows its parent");
		}
	}
}
