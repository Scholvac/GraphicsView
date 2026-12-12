package de.sos.gvc.web.resource;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread safe resolver for generated content, e.g. HTML documents or data created at runtime.
 */
public class InMemoryResourceResolver implements IResourceResolver {

	private final Map<String, Resource> mResources = new ConcurrentHashMap<>();

	public InMemoryResourceResolver put(final String path, final Resource resource) {
		mResources.put(normalize(path), resource);
		return this;
	}

	/** Adds a text resource; the mime type is derived from the file extension. */
	public InMemoryResourceResolver put(final String path, final String text) {
		return put(path, Resource.of(text, ResourceResolvers.mimeType(path)));
	}

	public InMemoryResourceResolver remove(final String path) {
		mResources.remove(normalize(path));
		return this;
	}

	@Override
	public Optional<Resource> resolve(final String path) {
		return Optional.ofNullable(mResources.get(path));
	}

	private static String normalize(final String path) {
		return path.startsWith("/") ? path : "/" + path;
	}
}
