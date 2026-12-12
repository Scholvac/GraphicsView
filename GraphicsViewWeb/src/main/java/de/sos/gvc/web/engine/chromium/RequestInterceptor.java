package de.sos.gvc.web.engine.chromium;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.IResourceResolver.Resource;

/**
 * Answers all requests of a page to the virtual origin {@link IResourceResolver#ORIGIN} from Java
 * (CDP {@code Fetch} domain). The requests never reach the network.
 */
final class RequestInterceptor {

	private static final Logger		LOG	= GVLog.getLogger(RequestInterceptor.class);

	private final CdpSession	mSession;
	private final IResourceResolver	mResolver;

	RequestInterceptor(final CdpSession session, final IResourceResolver resolver) {
		mSession = session;
		mResolver = resolver;
		session.addListener("Fetch.requestPaused", this::onRequest);
	}

	/** @return parameters of the {@code Fetch.enable} command */
	static Map<String, Object> enableParameters() {
		return Json.obj("patterns", List.of(Json.obj("urlPattern", IResourceResolver.ORIGIN + "/*", "requestStage", "Request")));
	}

	private void onRequest(final Map<String, Object> params) {
		final String		requestId	= (String) params.get("requestId");
		final String		path		= toPath(Json.getString(params, "", "request", "url"));
		Optional<Resource>	resource	= Optional.empty();
		try {
			resource = mResolver.resolve(URLDecoder.decode(path, StandardCharsets.UTF_8));
		} catch (final RuntimeException e) {
			LOG.warn("Resource resolver failed for " + path, e);
		}
		if (resource.isPresent()) {
			fulfill(requestId, 200, resource.get().getMimeType(), resource.get().getData());
		} else {
			LOG.debug("Resource not found: {}", path);
			fulfill(requestId, 404, "text/plain", ("Not found: " + path).getBytes(StandardCharsets.UTF_8));
		}
	}

	/** @return the path of the URL below the virtual origin, without query and fragment */
	static String toPath(final String url) {
		String path = url.startsWith(IResourceResolver.ORIGIN) ? url.substring(IResourceResolver.ORIGIN.length()) : url;
		for (final char c : new char[] { '?', '#' }) {
			final int i = path.indexOf(c);
			if (i >= 0)
				path = path.substring(0, i);
		}
		return path.isEmpty() ? "/" : path;
	}

	private void fulfill(final String requestId, final int status, final String mimeType, final byte[] body) {
		final List<Map<String, Object>> headers = new ArrayList<>();
		headers.add(Json.obj("name", "Content-Type", "value", mimeType));
		headers.add(Json.obj("name", "Access-Control-Allow-Origin", "value", "*"));
		headers.add(Json.obj("name", "Cache-Control", "value", "no-cache"));
		mSession.post("Fetch.fulfillRequest", Json.obj("requestId", requestId, "responseCode", status, "responseHeaders", headers,
				"body", Base64.getEncoder().encodeToString(body)));
	}
}
