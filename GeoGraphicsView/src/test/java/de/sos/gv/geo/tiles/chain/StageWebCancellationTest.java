package de.sos.gv.geo.tiles.chain;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import de.sos.gv.geo.tiles.chain.Cancellation.CancellationSource;

public class StageWebCancellationTest {

	@Test
	public void cancelAbortsSlowHttpReadPromptly() throws Exception {
		final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		final ExecutorService serverExecutor = Executors.newSingleThreadExecutor();
		final ExecutorService clientExecutor = Executors.newSingleThreadExecutor();
		server.setExecutor(serverExecutor);
		server.createContext("/", this::handleSlowResponse);
		server.start();

		try {
			final StageWeb stage = new StageWeb(
					"http://127.0.0.1:" + server.getAddress().getPort() + "/{z}/{x}/{y}.png",
					1_000,
					30_000,
					clientExecutor,
					0,
					"GeoGraphicsView-Test");
			final CancellationSource source = new CancellationSource();
			final TileId id = new TileId(1, 2, 3, "test", "png");

			final long startNanos = System.nanoTime();
			final CompletableFuture<Optional<TilePayload>> future = stage.get(id, source.token());
			Thread.sleep(200);
			source.cancel();

			try {
				future.get(2, TimeUnit.SECONDS);
				fail("Expected request to be cancelled");
			} catch (final ExecutionException e) {
				assertTrue(e.getCause() instanceof java.util.concurrent.CancellationException,
						"Cancellation should abort the HTTP read");
			}

			final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
			assertTrue(elapsedMs < 2_500, "Cancellation should complete well before the read timeout");
		} finally {
			server.stop(0);
			serverExecutor.shutdownNow();
			clientExecutor.shutdownNow();
		}
	}

	private void handleSlowResponse(final HttpExchange exchange) throws IOException {
		exchange.getResponseHeaders().add("Content-Type", "image/png");
		exchange.sendResponseHeaders(200, 0);
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47 });
			out.flush();
			for (int i = 0; i < 50; i++) {
				try {
					Thread.sleep(200);
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
				out.write(new byte[] { 0, 0, 0, 0 });
				out.flush();
			}
		} catch (final IOException ignored) {
			// The client closed the connection as part of cancellation.
		} finally {
			exchange.close();
		}
	}
}
