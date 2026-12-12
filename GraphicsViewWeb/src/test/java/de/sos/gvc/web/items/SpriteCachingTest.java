package de.sos.gvc.web.items;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;
import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Behaviour with render targets that cache item sprites (like GraphicsViewGL), verified with a
 * stand-in render target, so neither JOGL nor a GPU is required.
 */
public class SpriteCachingTest {

	/**
	 * Mimics the relevant surface of GraphicsViewGL's render targets: the public method
	 * {@code invalidateSprite(GraphicsItem)}, declared in a package private base class.
	 */
	abstract static class AbstractSpriteRenderTarget extends BufferedImageRenderTarget {
		final List<GraphicsItem> mInvalidated = new ArrayList<>();

		AbstractSpriteRenderTarget(final int w, final int h) {
			super(w, h, false);
		}

		public void invalidateSprite(final GraphicsItem item) {
			synchronized (mInvalidated) {
				mInvalidated.add(item);
			}
		}

		long count(final GraphicsItem item) {
			synchronized (mInvalidated) {
				return mInvalidated.stream().filter(i -> i == item).count();
			}
		}
	}

	public static class SpriteRenderTarget extends AbstractSpriteRenderTarget {
		public SpriteRenderTarget(final int w, final int h) {
			super(w, h);
		}
	}

	@Test
	public void spritesAreInvalidatedAndLimitedInSize() throws Exception {
		final SpriteRenderTarget	rt		= new SpriteRenderTarget(2400, 1200); // wider than the sprite limit
		final GraphicsView			view	= new GraphicsView(new GraphicsScene(), rt);
		view.enableRepaintTrigger(false);
		assertTrue(RenderBackends.isSpriteCaching(view));
		assertFalse(RenderBackends.isSpriteCaching(BrowserTestSupport.createView(10, 10)));

		final IWebPage		layerPage	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().build());
		final IWebPage		childPage	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().size(100, 40).build());
		final GraphicsItem	parent		= new GraphicsItem(new Rectangle2D.Double(-5, -5, 10, 10));
		view.getScene().addItem(parent);
		try (WebLayerItem layer = new WebLayerItem(view, layerPage, true, IViewportMapper.SCENE, 0, 1.0);
				WebPanelItem child = new WebPanelItem(childPage, true, 1.0)) {
			view.getScene().addItem(layer);
			parent.addItem(child); // GraphicsViewGL does not observe child items itself
			layerPage.loadHtml(WebPerformanceTest.ANIMATED_PAGE).get(20, TimeUnit.SECONDS);
			childPage.loadHtml("<body style='background:red'><script>let i = 0; setInterval(() => document.body.textContent = i++, 50);</script></body>")
					.get(20, TimeUnit.SECONDS);
			for (int i = 0; i < 40; i++) {
				rt.requestRepaint();
				Thread.sleep(50);
			}
			assertTrue(rt.count(layer) >= 5, "the layer sprite is invalidated for new frames");
			assertTrue(rt.count(child) >= 1, "the child sprite is invalidated as well");
			// device pixels of the page are limited to the sprite size: 2400 css px -> dpr 2048 / 2400
			assertEquals(RenderBackends.MAX_SPRITE_SIZE / 2400.0, layerPage.getDeviceScaleFactor(), 1e-9);
		}
	}
}
