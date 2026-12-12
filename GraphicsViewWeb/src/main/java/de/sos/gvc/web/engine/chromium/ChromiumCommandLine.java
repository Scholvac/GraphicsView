package de.sos.gvc.web.engine.chromium;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.sos.gvc.web.engine.WebEngineOptions;
import de.sos.gvc.web.resource.IResourceResolver;

/**
 * Command line and environment of the headless browser process.
 */
final class ChromiumCommandLine {

	/** host name of the virtual resource origin, see {@link IResourceResolver#ORIGIN} */
	static final String				VIRTUAL_HOST	= "gvw.local";

	/** quiet, deterministic, no background services, no throttling of invisible pages */
	private static final String[]	BASE_ARGUMENTS	= {
			"--remote-debugging-port=0",
			"--remote-allow-origins=*",
			"--no-first-run",
			"--no-default-browser-check",
			"--disable-background-networking",
			"--disable-background-timer-throttling",
			"--disable-backgrounding-occluded-windows",
			"--disable-renderer-backgrounding",
			"--disable-component-update",
			"--disable-default-apps",
			"--disable-extensions",
			"--disable-sync",
			"--disable-features=Translate,MediaRouter,OptimizationHints,OptimizationGuideModelDownloading,OptimizationHintsFetching,"
					+ "OptimizationTargetPrediction,AcceptCHFrame,PaintHolding,AutofillServerCommunication,CertificateTransparencyComponentUpdater",
			"--disable-hang-monitor",
			"--disable-ipc-flooding-protection",
			"--disable-popup-blocking",
			"--disable-breakpad",
			"--disable-domain-reliability",
			"--disable-client-side-phishing-detection",
			"--no-pings",
			"--metrics-recording-only",
			"--mute-audio",
			"--hide-scrollbars",
			"--password-store=basic",
			"--force-color-profile=srgb",
			// the virtual resource origin must never reach the network
			"--host-resolver-rules=MAP " + VIRTUAL_HOST + " ~NOTFOUND",
			"--proxy-bypass-list=" + VIRTUAL_HOST };

	private ChromiumCommandLine() {
	}

	static List<String> create(final Path executable, final WebEngineOptions options, final Path userDataDir) {
		final List<String> cmd = new ArrayList<>();
		cmd.add(executable.toString());
		if (!executable.getFileName().toString().toLowerCase(Locale.ROOT).contains("headless-shell"))
			cmd.add("--headless=new");
		cmd.add("--user-data-dir=" + userDataDir.toAbsolutePath());
		cmd.addAll(Arrays.asList(BASE_ARGUMENTS));
		if (!ChromiumLocator.isWindows())
			cmd.add("--disable-dev-shm-usage");
		cmd.addAll(gpuArguments(options.getGpuMode()));
		final Boolean sandbox = options.getSandbox();
		if (Boolean.FALSE.equals(sandbox) || sandbox == null && isRootOnLinux())
			cmd.add("--no-sandbox");
		cmd.addAll(options.getExtraArguments());
		cmd.add("about:blank");
		return cmd;
	}

	private static List<String> gpuArguments(final WebEngineOptions.GpuMode mode) {
		switch (mode) {
		case SOFTWARE:
			return List.of("--use-angle=swiftshader", "--enable-unsafe-swiftshader");
		case HARDWARE:
			return List.of("--ignore-gpu-blocklist", "--enable-gpu-rasterization", "--enable-zero-copy", "--enable-unsafe-swiftshader");
		case DISABLED:
			return List.of("--disable-gpu", "--disable-software-rasterizer");
		default:
			return List.of("--enable-unsafe-swiftshader");
		}
	}

	/**
	 * Proxies configured through environment variables (Linux) ignore {@code --proxy-bypass-list}:
	 * exclude the virtual origin there as well, so not even speculative connections leave the machine.
	 */
	static void configureEnvironment(final Map<String, String> environment) {
		for (final String key : new String[] { "no_proxy", "NO_PROXY" }) {
			final String value = environment.get(key);
			environment.put(key, value == null || value.isBlank() ? VIRTUAL_HOST : value + "," + VIRTUAL_HOST);
		}
	}

	private static boolean isRootOnLinux() {
		return !ChromiumLocator.isWindows() && "root".equals(System.getProperty("user.name"));
	}
}
