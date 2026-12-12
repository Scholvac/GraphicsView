package de.sos.gvc.web.items;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.TestGraphicsView;
import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebFrame;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.engine.chromium.ChromiumEngine;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Measures the frame rate from the browser into a painted GraphicsView for an animated layer and
 * checks that static content costs nothing. Excluded from the regular build (like the performance
 * tests of GraphicsViewGL); the expected frame rate can be set with {@code -Dgvw.minFps} (default 10,
 * as CI machines usually render without GPU; the target on desktop hardware is 30).
 */
public class WebPerformanceTest {

	/** 3000 animated lines in scene coordinates */
	static final String ANIMATED_PAGE = "<body style='margin:0;overflow:hidden'><canvas id=c></canvas><script src='/gvw/adapters.js'></script><script>"
			+ "const pts = Array.from({length: 3000}, () => [Math.random() * 1000 - 500, Math.random() * 800 - 400, Math.random() * 6.28]);"
			+ "const layer = gvw.adapters.canvas2d(document.getElementById('c'), (ctx, vp) => {"
			+ "  ctx.strokeStyle = 'rgba(30,90,200,0.8)'; ctx.lineWidth = vp.resolution * 1.5; ctx.beginPath();"
			+ "  for (const p of pts) { p[2] += 0.05; const x = p[0] + 20 * Math.cos(p[2]), y = p[1] + 20 * Math.sin(p[2]);"
			+ "    ctx.moveTo(x, y); ctx.lineTo(x + 6 * vp.resolution, y + 6 * vp.resolution); }"
			+ "  ctx.stroke();"
			+ "});"
			+ "(function loop() { layer.redraw(); requestAnimationFrame(loop); })();"
			+ "gvw.ready();</script></body>";

	@Test
	public void animatedLayerFrameRate() throws Exception {
		final TestGraphicsView	view	= BrowserTestSupport.createView(1024, 768);
		final IWebPage			page	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().maxFps(30).build());
		try (WebLayerItem layer = new WebLayerItem(view, page, true, IViewportMapper.SCENE, 0, 1.0)) {
			view.getScene().addItem(layer);
			page.loadHtml(ANIMATED_PAGE).get(20, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 10000);
			Thread.sleep(1500); // warm up

			final long		start		= System.nanoTime();
			final long		cpuStart	= browserCpuNanos();
			final long[]	counts		= paintLoop(view, layer, 5_000_000_000L);
			final double seconds = (System.nanoTime() - start) / 1e9, fps = counts[0] / seconds;
			System.out.printf("[performance] 1024x768 animated layer: %.1f new frames/s painted, %s, GraphicsView paint %.2f ms, browser CPU %.0f%% of one core%n",
					fps, page.getStatistics(), counts[1] / 1e6 / counts[2], (browserCpuNanos() - cpuStart) / 1e7 / seconds);
			assertTrue(fps >= Integer.getInteger("gvw.minFps", 10), "frame rate " + fps);
		}
	}

	/**
	 * Emulates the repaint loop of GraphicsView (30 fps).
	 *
	 * @return number of new frames painted, total paint time (ns) and number of paints
	 */
	private static long[] paintLoop(final TestGraphicsView view, final WebLayerItem layer, final long durationNanos) throws InterruptedException {
		final long	start			= System.nanoTime();
		long		lastSequence	= -1, shown = 0, paintNanos = 0, paints = 0;
		while (System.nanoTime() - start < durationNanos) {
			final long t0 = System.nanoTime();
			BrowserTestSupport.render(view);
			paintNanos += System.nanoTime() - t0;
			paints++;
			final WebFrame frame = layer.acquireDisplayedFrame();
			if (frame != null) {
				if (frame.getSequence() != lastSequence)
					shown++;
				lastSequence = frame.getSequence();
				frame.release();
			}
			TimeUnit.NANOSECONDS.sleep(Math.max(0, 33_333_333 - (System.nanoTime() - t0)));
		}
		return new long[] { shown, paintNanos, paints };
	}

	@Test
	public void staticContentIsFree() throws Exception {
		final TestGraphicsView	view	= BrowserTestSupport.createView(800, 600);
		final IWebPage			page	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().build());
		try (WebLayerItem layer = new WebLayerItem(view, page, true, IViewportMapper.SCENE, 0, 1.0)) {
			view.getScene().addItem(layer);
			page.loadHtml("<body><h1>static</h1><script>gvw.ready()</script></body>").get(20, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 10000);
			BrowserTestSupport.render(view);
			Thread.sleep(1500);
			final long before = page.getStatistics().getFrames();
			Thread.sleep(3000);
			final long frames = page.getStatistics().getFrames() - before;
			System.out.printf("[performance] static page: %d frames in 3 s%n", frames);
			assertTrue(frames <= 2, "a static page must not produce a stream of frames");
			layer.setVisible(false);
			assertTrue(page.isPaused(), "hidden items do not produce frames");
		}
	}

	private static long browserCpuNanos() throws Exception {
		if (!(BrowserTestSupport.engine() instanceof ChromiumEngine))
			return 0;
		final ProcessHandle	browser	= ((ChromiumEngine) BrowserTestSupport.engine()).getProcessHandle();
		long				sum		= browser.info().totalCpuDuration().map(Duration::toNanos).orElse(0L);
		for (final ProcessHandle child : browser.descendants().toList())
			sum += child.info().totalCpuDuration().map(Duration::toNanos).orElse(0L);
		return sum;
	}
}
