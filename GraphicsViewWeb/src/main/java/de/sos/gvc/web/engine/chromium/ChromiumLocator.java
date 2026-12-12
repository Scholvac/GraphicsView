package de.sos.gvc.web.engine.chromium;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Finds a Chromium based browser (Chrome, Chromium, chrome-headless-shell, Microsoft Edge) on
 * Windows and Linux.
 * <p>
 * Lookup order:
 * </p>
 * <ol>
 * <li>system property {@value #SYSTEM_PROPERTY}</li>
 * <li>environment variable {@value #ENV_VARIABLE}, then {@code CHROME_PATH}</li>
 * <li>well known installation directories of the platform</li>
 * <li>executables on the {@code PATH}</li>
 * </ol>
 * Microsoft Edge is part of every current Windows installation, thus Windows clients usually do not
 * need an additional installation.
 */
public final class ChromiumLocator {

	public static final String		SYSTEM_PROPERTY	= "gvw.browser.path";
	public static final String		ENV_VARIABLE	= "GVW_BROWSER_PATH";

	private static final String[]	LINUX_NAMES		= { "chrome-headless-shell", "google-chrome", "google-chrome-stable", "chromium",
			"chromium-browser", "chrome", "microsoft-edge", "microsoft-edge-stable" };
	private static final String[]	LINUX_DIRS		= { "/usr/bin", "/usr/local/bin", "/opt/google/chrome", "/snap/bin", "/opt/microsoft/msedge" };
	private static final String[]	WINDOWS_NAMES	= { "chrome.exe", "msedge.exe", "chrome-headless-shell.exe" };
	private static final String[]	WINDOWS_DIRS	= { "Google\\Chrome\\Application\\chrome.exe", "Chromium\\Application\\chrome.exe",
			"Microsoft\\Edge\\Application\\msedge.exe" };

	private ChromiumLocator() {
	}

	public static boolean isWindows() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
	}

	/** @return the browser executable, if one could be found */
	public static Optional<Path> find() {
		final String prop = System.getProperty(SYSTEM_PROPERTY);
		if (prop != null && !prop.isBlank())
			return executable(Paths.get(prop));
		for (final String env : new String[] { ENV_VARIABLE, "CHROME_PATH" }) {
			final String value = System.getenv(env);
			if (value != null && !value.isBlank() && executable(Paths.get(value)).isPresent())
				return executable(Paths.get(value));
		}
		for (final Path p : candidates()) {
			final Optional<Path> e = executable(p);
			if (e.isPresent())
				return e;
		}
		return Optional.empty();
	}

	private static List<Path> candidates() {
		final List<Path> out = new ArrayList<>();
		if (isWindows()) {
			final String[] roots = { System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA") };
			for (final String rel : WINDOWS_DIRS)
				for (final String root : roots)
					if (root != null)
						out.add(Paths.get(root, rel));
			addFromPath(out, WINDOWS_NAMES);
		} else {
			for (final String name : LINUX_NAMES)
				for (final String dir : LINUX_DIRS)
					out.add(Paths.get(dir, name));
			addFromPath(out, LINUX_NAMES);
		}
		return out;
	}

	private static void addFromPath(final List<Path> out, final String[] names) {
		final String path = System.getenv("PATH");
		if (path == null)
			return;
		for (final String dir : path.split(File.pathSeparator))
			for (final String name : names)
				if (!dir.isBlank())
					out.add(Paths.get(dir, name));
	}

	private static Optional<Path> executable(final Path p) {
		try {
			if (Files.isRegularFile(p) && Files.isExecutable(p))
				return Optional.of(p.toAbsolutePath());
		} catch (final SecurityException e) {
			// not accessible - ignore
		}
		return Optional.empty();
	}
}
