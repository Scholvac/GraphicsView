package de.sos.gvc.web.bridge;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;

import de.sos.gvc.log.GVLog;
import de.sos.gvc.web.json.Json;

/**
 * Bidirectional, asynchronous communication between Java and the JavaScript of one web page.
 *
 * <h2>Java &rarr; JavaScript</h2>
 * <ul>
 * <li>{@link #publish(String, Object)}: sends an event, received in JS with {@code gvw.on(topic, fn)}</li>
 * <li>{@link #setState(String, Object)}: like publish, but <i>sticky</i>: late subscribers get the last
 * value immediately and the value is sent again after each (re-)load of the page</li>
 * <li>{@link #call(String, Object...)}: calls a function exposed with {@code gvw.expose(name, fn)} (or any
 * global function path, e.g. {@code "map.getZoom"}) and returns its (awaited) result</li>
 * </ul>
 * <h2>JavaScript &rarr; Java</h2>
 * <ul>
 * <li>{@code gvw.emit(topic, data)} is delivered to {@link #subscribe(String, Consumer)}</li>
 * <li>{@code await gvw.call(name, ...args)} calls a function registered with
 * {@link #registerFunction(String, Function)}, which may return a value or a {@link CompletableFuture}</li>
 * </ul>
 * Payloads are JSON compatible values. Handlers are called on a background thread.
 */
public class JsBridge {

	private static final Logger LOG = GVLog.getLogger(JsBridge.class);

	/** Name of the binding function, the bootstrap script uses to post messages to Java. */
	public static final String BINDING_NAME = "__gvwPost";

	private final Function<String, CompletableFuture<Object>>	mEvaluator;
	private final Map<String, List<Consumer<Object>>>			mSubscribers	= new ConcurrentHashMap<>();
	private final Map<String, Function<List<Object>, Object>>	mFunctions		= new ConcurrentHashMap<>();
	private final Map<String, Object>							mStates			= new ConcurrentHashMap<>();
	private final List<Runnable>								mReadyListeners	= new CopyOnWriteArrayList<>();
	private final List<Runnable>								mDocumentListeners	= new CopyOnWriteArrayList<>();
	private volatile boolean									mReady;

	/**
	 * @param evaluator evaluates a JavaScript expression within the page, used for all messages to JS
	 */
	public JsBridge(final Function<String, CompletableFuture<Object>> evaluator) {
		mEvaluator = evaluator;
	}

	public void publish(final String topic, final Object data) {
		send(Json.obj("t", "event", "topic", topic, "data", data));
	}

	/** Sticky publish, see class documentation. A {@code null} value removes the state. */
	public void setState(final String topic, final Object data) {
		if (data == null)
			mStates.remove(topic);
		else
			mStates.put(topic, data);
		send(Json.obj("t", "event", "topic", topic, "data", data, "sticky", true));
	}

	public Object getState(final String topic) {
		return mStates.get(topic);
	}

	/**
	 * Calls a JavaScript function and returns its (awaited) result.
	 *
	 * @param function name exposed with {@code gvw.expose} or a global path like {@code "map.getZoom"}
	 */
	public CompletableFuture<Object> call(final String function, final Object... args) {
		return mEvaluator.apply("window.gvw._invoke(" + Json.write(function) + "," + Json.write(List.of(args)) + ")");
	}

	private void send(final Map<String, Object> msg) {
		mEvaluator.apply("window.gvw && window.gvw._recv(" + Json.write(msg) + ")").exceptionally(ex -> {
			LOG.debug("Message could not be delivered: {}", ex.getMessage());
			return null;
		});
	}

	/** @return runnable that removes the subscription */
	public Runnable subscribe(final String topic, final Consumer<Object> handler) {
		mSubscribers.computeIfAbsent(topic, k -> new CopyOnWriteArrayList<>()).add(handler);
		return () -> mSubscribers.getOrDefault(topic, List.of()).remove(handler);
	}

	/**
	 * Registers a Java function, callable from JS with {@code await gvw.call(name, ...args)}. The
	 * function receives the argument list and returns a plain value or a {@link CompletableFuture}.
	 */
	public void registerFunction(final String name, final Function<List<Object>, Object> function) {
		mFunctions.put(name, function);
	}

	public void unregisterFunction(final String name) {
		mFunctions.remove(name);
	}

	/** Called whenever the page called {@code gvw.ready()}. */
	public void addReadyListener(final Runnable listener) {
		mReadyListeners.add(listener);
		if (mReady)
			listener.run();
	}

	public boolean isReady() {
		return mReady;
	}

	/** Called whenever a new document initialized the bridge (each navigation or reload). */
	public void addDocumentListener(final Runnable listener) {
		mDocumentListeners.add(listener);
	}

	/** Entry point for messages posted by the page. */
	public void handleMessage(final String payload) {
		final Map<String, Object> msg;
		try {
			msg = Json.parseObject(payload);
		} catch (final RuntimeException e) {
			LOG.warn("Malformed bridge message: {}", e.getMessage());
			return;
		}
		switch (String.valueOf(msg.get("t"))) {
		case "event":
			dispatchEvent(String.valueOf(msg.get("topic")), msg.get("data"));
			break;
		case "call":
			handleCall(msg);
			break;
		case "hello":
			onNewDocument();
			break;
		case "ready":
			mReady = true;
			mReadyListeners.forEach(JsBridge::runSafe);
			break;
		case "error":
			LOG.warn("Page error: {} {}", msg.get("message"), msg.getOrDefault("source", ""));
			break;
		default:
			LOG.debug("Unknown bridge message {}", msg.get("t"));
		}
	}

	private void dispatchEvent(final String topic, final Object data) {
		for (final Consumer<Object> h : mSubscribers.getOrDefault(topic, List.of())) {
			try {
				h.accept(data);
			} catch (final RuntimeException e) {
				LOG.warn("Subscriber of '" + topic + "' failed", e);
			}
		}
	}

	private void onNewDocument() {
		mReady = false;
		for (final Map.Entry<String, Object> e : mStates.entrySet())
			send(Json.obj("t", "event", "topic", e.getKey(), "data", e.getValue(), "sticky", true));
		mDocumentListeners.forEach(JsBridge::runSafe);
	}

	@SuppressWarnings("unchecked")
	private void handleCall(final Map<String, Object> msg) {
		final Object							id			= msg.get("id");
		final Function<List<Object>, Object>	function	= mFunctions.get(String.valueOf(msg.get("name")));
		if (function == null) {
			reply(id, false, "No Java function registered as '" + msg.get("name") + "'");
			return;
		}
		final Object args = msg.get("args");
		try {
			final Object result = function.apply(args instanceof List ? (List<Object>) args : List.of());
			if (result instanceof CompletableFuture)
				((CompletableFuture<?>) result).whenComplete((v, ex) -> reply(id, ex == null, ex == null ? v : String.valueOf(ex.getMessage())));
			else
				reply(id, true, result);
		} catch (final RuntimeException e) {
			reply(id, false, e.getClass().getSimpleName() + ": " + e.getMessage());
		}
	}

	private void reply(final Object id, final boolean ok, final Object value) {
		send(Json.obj("t", "result", "id", id, "ok", ok, ok ? "value" : "error", value));
	}

	private static void runSafe(final Runnable r) {
		try {
			r.run();
		} catch (final RuntimeException e) {
			LOG.warn("Bridge listener failed", e);
		}
	}
}
