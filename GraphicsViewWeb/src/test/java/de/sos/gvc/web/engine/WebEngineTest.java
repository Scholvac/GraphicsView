package de.sos.gvc.web.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.chromium.ChromiumEngine;
import de.sos.gvc.web.resource.InMemoryResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;

/**
 * Engine lifecycle, the Java &lt;-&gt; JavaScript bridge, resources and frames.
 */
public class WebEngineTest {

	private static final String BRIDGE_PAGE = "<script>"
			+ "gvw.on('ping', d => gvw.emit('pong', {echo: d}));"
			+ "gvw.expose('mul', (a, b) => a * b);"
			+ "gvw.expose('callJava', async () => [await gvw.call('add', 2, 3), await gvw.call('later', 'x')]);"
			+ "let cfg = null; gvw.on('config', c => cfg = c); gvw.expose('cfg', () => cfg);"
			+ "gvw.expose('fails', () => { throw new Error('boom'); });"
			+ "gvw.ready();</script>";

	@Test
	public void lifecycleReleasesEverything() throws Exception {
		BrowserTestSupport.engine(); // skips the test without browser
		final ChromiumEngine	engine	= ChromiumEngine.start(WebEngineOptions.builder().build());
		final ProcessHandle		browser	= engine.getProcessHandle();
		final IWebPage			p1		= engine.createPage(WebPageOptions.builder().build());
		final IWebPage			p2		= engine.createPage(WebPageOptions.builder().build());
		assertEquals(2, engine.getPageCount());
		p1.close();
		p1.close(); // idempotent
		assertTrue(p1.isClosed());
		assertEquals(1, engine.getPageCount());

		engine.close();
		assertTrue(p2.isClosed(), "closing the engine closes its pages");
		browser.onExit().get(10, TimeUnit.SECONDS);
		assertFalse(browser.isAlive());
		assertTrue(browser.descendants().noneMatch(ProcessHandle::isAlive), "no orphaned child processes");
		assertThrows(IllegalStateException.class, () -> engine.createPage(WebPageOptions.builder().build()));
	}

	@Test
	public void bridgeWorksInBothDirections() throws Exception {
		try (IWebPage page = BrowserTestSupport.engine().createPage(WebPageOptions.builder().build())) {
			final List<Object> received = new CopyOnWriteArrayList<>();
			page.getBridge().subscribe("pong", received::add);
			page.getBridge().registerFunction("add", args -> ((Number) args.get(0)).doubleValue() + ((Number) args.get(1)).doubleValue());
			page.getBridge().registerFunction("later", args -> CompletableFuture.supplyAsync(() -> "async:" + args.get(0)));
			page.getBridge().setState("config", Map.of("color", "red")); // sticky - before the document even exists
			page.loadHtml(BRIDGE_PAGE).get(20, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 10000);

			assertEquals(42.0, ((Number) page.getBridge().call("mul", 6, 7).get(10, TimeUnit.SECONDS)).doubleValue(), 0);
			assertEquals(List.of(5L, "async:x"), page.getBridge().call("callJava").get(10, TimeUnit.SECONDS));
			assertEquals(Map.of("color", "red"), page.getBridge().call("cfg").get(10, TimeUnit.SECONDS));
			final ExecutionException ex = assertThrows(ExecutionException.class, () -> page.getBridge().call("fails").get(10, TimeUnit.SECONDS));
			assertTrue(ex.getCause().getMessage().contains("boom"));

			page.getBridge().publish("ping", 17);
			final long end = System.currentTimeMillis() + 5000;
			while (received.isEmpty() && System.currentTimeMillis() < end)
				Thread.sleep(20);
			assertEquals(List.of(Map.of("echo", 17L)), received);
			checkStateSurvivesReload(page);
		}
	}

	private static void checkStateSurvivesReload(final IWebPage page) throws Exception {
		page.evaluate("location.reload()");
		Thread.sleep(300);
		BrowserTestSupport.awaitReady(page, 10000);
		assertEquals(Map.of("color", "red"), page.getBridge().call("cfg").get(10, TimeUnit.SECONDS));
	}

	@Test
	public void resourcesAreServedWithoutNetwork() throws Exception {
		final InMemoryResourceResolver resolver = ResourceResolvers.inMemory().put("/data/values.json", "[1,2,3]");
		try (IWebPage page = BrowserTestSupport.engine().createPage(WebPageOptions.builder().resolver(resolver).build())) {
			page.loadHtml("<script src='/gvw/adapters.js'></script><script>gvw.ready()</script>").get(20, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 10000);
			assertEquals("object", page.evaluate("typeof gvw.adapters").get());
			assertEquals(List.of(1L, 2L, 3L), page.evaluate("fetch('/data/values.json').then(r => r.json())").get(10, TimeUnit.SECONDS));
			assertEquals(404L, page.evaluate("fetch('/missing').then(r => r.status)").get(10, TimeUnit.SECONDS));
		}
	}

	@Test
	public void framesAreTransparentAndSupportWebGL() throws Exception {
		try (IWebPage page = BrowserTestSupport.engine().createPage(WebPageOptions.builder().size(200, 100).build())) {
			page.loadHtml("<body style='margin:0'><canvas id=c width=200 height=100></canvas><script>"
					+ "const gl = document.getElementById('c').getContext('webgl');"
					+ "gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);"
					+ "gl.enable(gl.SCISSOR_TEST); gl.scissor(0, 0, 100, 100); gl.clearColor(0, 1, 0, 1); gl.clear(gl.COLOR_BUFFER_BIT);"
					+ "gvw.ready();</script></body>").get(20, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 10000);
			final WebFrame frame = awaitFrame(page, 0x00FF00);
			assertNotNull(frame, "no WebGL frame received");
			try {
				assertEquals(200, frame.getWidth());
				assertEquals(100, frame.getHeight());
				assertEquals(255, frame.alphaAt(50, 50));
				assertEquals(0, frame.alphaAt(150, 50), "the right half is transparent");
			} finally {
				frame.release();
			}
		}
	}

	/** @return the first frame showing the colour at (50, 50) - retained - or null */
	private static WebFrame awaitFrame(final IWebPage page, final int rgb) throws InterruptedException {
		final long end = System.currentTimeMillis() + 10000;
		while (System.currentTimeMillis() < end) {
			final WebFrame frame = page.acquireLatestFrame();
			if (frame != null && (frame.getImage().getRGB(50, 50) & 0xFFFFFF) == rgb)
				return frame;
			if (frame != null)
				frame.release();
			Thread.sleep(50);
		}
		return null;
	}
}
