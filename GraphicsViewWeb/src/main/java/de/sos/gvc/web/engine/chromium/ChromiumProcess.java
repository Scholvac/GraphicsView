package de.sos.gvc.web.engine.chromium;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.engine.WebEngineOptions;

/**
 * The browser process: start, discovery of the CDP endpoint, termination and cleanup of the
 * temporary profile.
 */
final class ChromiumProcess {

	private static final Logger		LOG				= GVLog.getLogger(ChromiumProcess.class);
	private static final Pattern	CDP_URL	= Pattern.compile("DevTools listening on (ws://\\S+)");

	private final Process			mProcess;
	private final Path				mProfileDir;
	private final URI				mCdpUri;

	private ChromiumProcess(final Process process, final Path profileDir, final URI cdpUri) {
		mProcess = process;
		mProfileDir = profileDir;
		mCdpUri = cdpUri;
	}

	static ChromiumProcess start(final WebEngineOptions options) throws IOException {
		final Path executable = options.getBrowserPath() != null ? options.getBrowserPath()
				: ChromiumLocator.find().orElseThrow(() -> new IOException("No Chromium based browser found. Install Chrome, Chromium, Edge or "
						+ "chrome-headless-shell, or set the system property '" + ChromiumLocator.SYSTEM_PROPERTY + "'."));
		final Path				profileDir	= Files.createTempDirectory("gvw-browser-");
		final List<String>		cmd			= ChromiumCommandLine.create(executable, options, profileDir);
		final ProcessBuilder	pb			= new ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD);
		ChromiumCommandLine.configureEnvironment(pb.environment());
		LOG.debug("Starting {}", cmd);
		final Process process = pb.start();
		try {
			final String url = readCdpUrl(process, options).get(options.getStartupTimeout().toMillis(), TimeUnit.MILLISECONDS);
			return new ChromiumProcess(process, profileDir, URI.create(url));
		} catch (final Exception e) {
			process.descendants().forEach(ProcessHandle::destroyForcibly);
			process.destroyForcibly();
			deleteDirectory(profileDir);
			final Throwable cause = e.getCause() != null ? e.getCause() : e;
			throw new IOException("Failed to start " + executable + ": " + cause.getMessage(), cause);
		}
	}

	/**
	 * The browser prints the CDP endpoint to stderr. The stream has to be drained during the
	 * whole lifetime of the process, otherwise the browser blocks once the pipe is full.
	 */
	private static CompletableFuture<String> readCdpUrl(final Process process, final WebEngineOptions options) {
		final CompletableFuture<String>	url		= new CompletableFuture<>();
		final StringBuilder				early	= new StringBuilder();
		final Thread reader = new Thread(() -> {
			try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
				String line;
				while ((line = br.readLine()) != null) {
					final Matcher m = CDP_URL.matcher(line);
					if (!url.isDone() && m.find())
						url.complete(m.group(1));
					else if (!url.isDone() && early.length() < 8000)
						early.append(line).append('\n');
					if (options.isLogBrowserOutput())
						LOG.debug("[browser] {}", line);
				}
			} catch (final IOException e) {
				// process terminated
			}
			url.completeExceptionally(new IOException("Browser terminated during startup:\n" + early));
		}, "gvw-browser-output");
		reader.setDaemon(true);
		reader.start();
		return url;
	}

	URI getCdpUri() {
		return mCdpUri;
	}

	ProcessHandle getHandle() {
		return mProcess.toHandle();
	}

	CompletableFuture<Process> onExit() {
		return mProcess.onExit();
	}

	int exitValue() {
		return mProcess.exitValue();
	}

	/** Waits for the process to end, terminates it (and its children) otherwise and deletes the profile. */
	void terminate() {
		try {
			if (!mProcess.waitFor(3, TimeUnit.SECONDS)) {
				mProcess.descendants().forEach(ProcessHandle::destroy);
				mProcess.destroy();
				if (!mProcess.waitFor(3, TimeUnit.SECONDS)) {
					mProcess.descendants().forEach(ProcessHandle::destroyForcibly);
					mProcess.destroyForcibly();
				}
			}
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			mProcess.destroyForcibly();
		}
		deleteDirectory(mProfileDir);
	}

	/** Deletes a directory tree; retries, as files may still be locked for a moment on Windows. */
	private static void deleteDirectory(final Path dir) {
		for (int attempt = 0; attempt < 5 && Files.exists(dir); attempt++) {
			try (Stream<Path> s = Files.walk(dir)) {
				s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
			} catch (final IOException | UncheckedIOException e) {
				// files vanished concurrently - retried
			}
			if (Files.exists(dir)) {
				try {
					Thread.sleep(200);
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
	}
}
