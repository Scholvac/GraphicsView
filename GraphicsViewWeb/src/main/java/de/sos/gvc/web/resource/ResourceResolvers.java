package de.sos.gvc.web.resource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import de.sos.gvc.web.resource.IResourceResolver.Resource;

/**
 * Factory methods for {@link IResourceResolver}s.
 */
public final class ResourceResolvers {

	private static final Map<String, String> MIME_TYPES = createMimeTypes();

	private ResourceResolvers() {
	}

	/** @return a resolver asking the given resolvers in order; {@code null} entries are ignored */
	public static IResourceResolver chain(final IResourceResolver... resolvers) {
		final List<IResourceResolver> list = new ArrayList<>(Arrays.asList(resolvers));
		list.removeIf(Objects::isNull);
		return path -> {
			for (final IResourceResolver r : list) {
				final Optional<Resource> res = r.resolve(path);
				if (res.isPresent())
					return res;
			}
			return Optional.empty();
		};
	}

	/**
	 * Serves class path resources: a request for {@code urlPrefix + "x/y.js"} is answered with the
	 * class path resource {@code classpathPrefix + "x/y.js"}.
	 *
	 * @param loader class loader to use, {@code null} for the loader of this class
	 */
	public static IResourceResolver classpath(final String urlPrefix, final String classpathPrefix, final ClassLoader loader) {
		final String		prefix	= normalizePrefix(urlPrefix);
		final String		cpRoot	= classpathPrefix.isEmpty() || classpathPrefix.endsWith("/") ? classpathPrefix : classpathPrefix + "/";
		final String		cp		= cpRoot.startsWith("/") ? cpRoot.substring(1) : cpRoot;
		final ClassLoader	cl		= loader != null ? loader : ResourceResolvers.class.getClassLoader();
		return path -> {
			if (!path.startsWith(prefix) || path.contains(".."))
				return Optional.empty();
			final String name = cp + path.substring(prefix.length());
			try (InputStream in = cl.getResourceAsStream(name)) {
				if (in == null)
					return Optional.empty();
				return Optional.of(new Resource(in.readAllBytes(), mimeType(name)));
			} catch (final IOException e) {
				throw new UncheckedIOException(e);
			}
		};
	}

	/** Serves the files of a directory: {@code urlPrefix + "a/b.png"} &rarr; {@code dir/a/b.png}. */
	public static IResourceResolver directory(final String urlPrefix, final Path dir) {
		final String	prefix	= normalizePrefix(urlPrefix);
		final Path		root	= dir.toAbsolutePath().normalize();
		return path -> {
			if (!path.startsWith(prefix))
				return Optional.empty();
			final Path p = root.resolve(path.substring(prefix.length())).normalize();
			if (!p.startsWith(root) || !Files.isRegularFile(p))
				return Optional.empty();
			try {
				return Optional.of(new Resource(Files.readAllBytes(p), mimeType(p.getFileName().toString())));
			} catch (final IOException e) {
				throw new UncheckedIOException(e);
			}
		};
	}

	/** @return a new, thread safe resolver for generated content */
	public static InMemoryResourceResolver inMemory() {
		return new InMemoryResourceResolver();
	}

	private static String normalizePrefix(final String p) {
		String s = p == null ? "/" : p;
		if (!s.startsWith("/"))
			s = "/" + s;
		return s.endsWith("/") ? s : s + "/";
	}

	/** @return the mime type for the extension of the given file name */
	public static String mimeType(final String name) {
		final String	n	= name.toLowerCase(Locale.ROOT);
		final int		i	= n.lastIndexOf('.');
		return MIME_TYPES.getOrDefault(i >= 0 ? n.substring(i + 1) : "", "application/octet-stream");
	}

	private static Map<String, String> createMimeTypes() {
		final Map<String, String> m = new HashMap<>();
		put(m, "text/html; charset=utf-8", "html", "htm");
		put(m, "text/javascript; charset=utf-8", "js", "mjs");
		put(m, "text/css; charset=utf-8", "css");
		put(m, "application/json; charset=utf-8", "json", "geojson");
		put(m, "text/plain; charset=utf-8", "txt");
		put(m, "image/svg+xml", "svg");
		put(m, "image/png", "png");
		put(m, "image/jpeg", "jpg", "jpeg");
		put(m, "application/wasm", "wasm");
		put(m, "application/x-protobuf", "pbf", "mvt");
		put(m, "font/woff2", "woff2");
		return Collections.unmodifiableMap(m);
	}

	private static void put(final Map<String, String> map, final String mimeType, final String... extensions) {
		for (final String ext : extensions)
			map.put(ext, mimeType);
	}
}
