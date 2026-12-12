package de.sos.gvc.web.engine.chromium;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;

/**
 * Workaround for a JDK problem on Windows: if the path of the temporary directory contains
 * characters outside of ASCII (e.g. a user name with an umlaut), no {@code Selector} can be opened
 * and therefore no {@code java.net.http.HttpClient} can be created ("Unable to establish loopback
 * connection"). The JDK creates an unix domain socket file in that directory.
 * <p>
 * In that case the system property {@value #PROPERTY} is set to another directory. A value that has
 * been set by the application is never changed.
 * <p>
 * The JDK reads the property only once, when it uses unix domain sockets for the first time.
 * {@link #apply()} therefore has to be called before the first {@code HttpClient} is created.
 */
final class WindowsSocketPathFix {

	static final String			PROPERTY	= "jdk.net.unixdomain.tmpdir";

	private static final Logger	LOG			= GVLog.getLogger(WindowsSocketPathFix.class);

	private WindowsSocketPathFix() {}

	static void apply() {
		if (!System.getProperty("os.name", "").startsWith("Windows") || System.getProperty(PROPERTY) != null)
			return;
		if (isAscii(realPath(System.getenv("TEMP"))))
			return;
		final String replacement = firstUsable(System.getenv("PUBLIC"), System.getenv("ProgramData"));
		if (replacement == null) {
			LOG.warn("The temporary directory contains non ASCII characters, please set -D{}=<directory>", PROPERTY);
			return;
		}
		LOG.debug("Temporary directory contains non ASCII characters, using {} for unix domain sockets", replacement);
		System.setProperty(PROPERTY, replacement);
	}

	/** The first existing and writable directory with an ASCII only path, or null. */
	static String firstUsable(final String... directories) {
		for (final String directory : directories) {
			if (directory != null && isAscii(directory) && Files.isDirectory(Path.of(directory)) && Files.isWritable(Path.of(directory)))
				return directory;
		}
		return null;
	}

	/** Resolves short names like {@code C:\Users\SRENSC~1}, which hide the characters that matter. */
	static String realPath(final String directory) {
		if (directory == null)
			return "";
		try {
			return Path.of(directory).toRealPath().toString();
		} catch (final IOException e) {
			return directory;
		}
	}

	static boolean isAscii(final String text) {
		return StandardCharsets.US_ASCII.newEncoder().canEncode(text);
	}
}
