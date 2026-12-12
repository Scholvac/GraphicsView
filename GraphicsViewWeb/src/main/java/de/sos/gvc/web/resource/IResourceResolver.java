package de.sos.gvc.web.resource;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Serves resources to web pages below the virtual origin {@value #ORIGIN}.
 * <p>
 * Requests to that origin never reach the network: the browser intercepts them and Java answers
 * them, e.g. from the class path or a directory (see {@link ResourceResolvers}). Web applications
 * can therefore be shipped inside a JAR and run offline, without opening a local HTTP port. As an
 * {@code https} origin the pages are a <i>secure context</i> (WebGL2, workers, WASM and
 * {@code fetch} work).
 * </p>
 */
@FunctionalInterface
public interface IResourceResolver {

	/** The virtual origin of all resources served by resolvers. */
	String ORIGIN = "https://gvw.local";

	/**
	 * A served resource.
	 */
	final class Resource {
		private final byte[]	mData;
		private final String	mMimeType;

		public Resource(final byte[] data, final String mimeType) {
			mData = data;
			mMimeType = mimeType;
		}

		public static Resource of(final String text, final String mimeType) {
			return new Resource(text.getBytes(StandardCharsets.UTF_8), mimeType);
		}

		public byte[] getData() {
			return mData;
		}

		public String getMimeType() {
			return mMimeType;
		}
	}

	/**
	 * @param path absolute path of the request below the origin, starting with '/', without query
	 * @return the resource or empty, if this resolver does not know the path
	 */
	Optional<Resource> resolve(String path);

	/** @return a resolver asking this resolver first and {@code next} afterwards */
	default IResourceResolver orElse(final IResourceResolver next) {
		return ResourceResolvers.chain(this, next);
	}
}
