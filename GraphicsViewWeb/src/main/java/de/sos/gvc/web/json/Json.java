package de.sos.gvc.web.json;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal, dependency free JSON support, used for CDP and the Java &lt;-&gt;
 * JavaScript bridge.
 * <p>
 * JSON values are represented by plain Java types: object &rarr; {@link Map}, array &rarr; {@link List},
 * string &rarr; {@link String}, number &rarr; {@link Long} or {@link Double}, boolean &rarr;
 * {@link Boolean}, null &rarr; {@code null}. Objects implementing {@link IJsonWritable} are written
 * through their JSON representation.
 * </p>
 */
public final class Json {

	/**
	 * Implemented by objects that know their JSON representation.
	 */
	@FunctionalInterface
	public interface IJsonWritable {
		/** @return Map / List / String / Number / Boolean / null */
		Object toJson();
	}

	private Json() {
	}

	public static Object parse(final String text) {
		return new JsonParser(text).parseDocument();
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> parseObject(final String text) {
		final Object o = parse(text);
		if (o instanceof Map)
			return (Map<String, Object>) o;
		throw new IllegalArgumentException("JSON is not an object");
	}

	public static String write(final Object value) {
		final StringBuilder sb = new StringBuilder(64);
		write(value, sb);
		return sb.toString();
	}

	public static void write(final Object v, final StringBuilder sb) {
		if (v == null)
			sb.append("null");
		else if (v instanceof CharSequence)
			quote((CharSequence) v, sb);
		else if (v instanceof Boolean)
			sb.append(v);
		else if (v instanceof Double || v instanceof Float)
			writeDouble(((Number) v).doubleValue(), sb);
		else if (v instanceof BigDecimal)
			sb.append(((BigDecimal) v).toPlainString());
		else if (v instanceof Number)
			sb.append(((Number) v).longValue());
		else if (v instanceof Map)
			writeMap((Map<?, ?>) v, sb);
		else if (v instanceof Collection)
			writeCollection((Collection<?>) v, sb);
		else if (v instanceof double[])
			writeDoubles((double[]) v, sb);
		else if (v instanceof Object[])
			writeCollection(List.of((Object[]) v), sb);
		else if (v instanceof IJsonWritable)
			write(((IJsonWritable) v).toJson(), sb);
		else if (v instanceof Enum)
			quote(((Enum<?>) v).name(), sb);
		else
			quote(v.toString(), sb);
	}

	private static void writeMap(final Map<?, ?> map, final StringBuilder sb) {
		sb.append('{');
		boolean first = true;
		for (final Map.Entry<?, ?> e : map.entrySet()) {
			if (!first)
				sb.append(',');
			first = false;
			quote(String.valueOf(e.getKey()), sb);
			sb.append(':');
			write(e.getValue(), sb);
		}
		sb.append('}');
	}

	private static void writeCollection(final Collection<?> c, final StringBuilder sb) {
		sb.append('[');
		boolean first = true;
		for (final Object o : c) {
			if (!first)
				sb.append(',');
			first = false;
			write(o, sb);
		}
		sb.append(']');
	}

	private static void writeDoubles(final double[] arr, final StringBuilder sb) {
		sb.append('[');
		for (int i = 0; i < arr.length; i++) {
			if (i > 0)
				sb.append(',');
			writeDouble(arr[i], sb);
		}
		sb.append(']');
	}

	private static void writeDouble(final double d, final StringBuilder sb) {
		if (Double.isNaN(d) || Double.isInfinite(d))
			sb.append("null");
		else if (d == Math.rint(d) && Math.abs(d) < 1e15)
			sb.append((long) d);
		else
			sb.append(d);
	}

	/**
	 * Writes a quoted JSON string. The JavaScript line separators U+2028 / U+2029 are escaped as
	 * well, as the output is also evaluated as JavaScript source.
	 */
	public static void quote(final CharSequence s, final StringBuilder sb) {
		sb.append('"');
		for (int i = 0, n = s.length(); i < n; i++) {
			final char c = s.charAt(i);
			switch (c) {
			case '"':
				sb.append("\\\"");
				break;
			case '\\':
				sb.append("\\\\");
				break;
			case '\n':
				sb.append("\\n");
				break;
			case '\r':
				sb.append("\\r");
				break;
			case '\t':
				sb.append("\\t");
				break;
			default:
				if (c < 0x20 || c == ' ' || c == ' ')
					sb.append(String.format("\\u%04x", (int) c));
				else
					sb.append(c);
			}
		}
		sb.append('"');
	}

	/**
	 * Navigates through nested maps, e.g. {@code get(msg, "params", "data")}.
	 */
	@SuppressWarnings("unchecked")
	public static <T> T get(final Object root, final String... path) {
		Object o = root;
		for (final String p : path) {
			if (!(o instanceof Map))
				return null;
			o = ((Map<String, Object>) o).get(p);
		}
		return (T) o;
	}

	public static double getDouble(final Object root, final double def, final String... path) {
		final Object o = get(root, path);
		return o instanceof Number ? ((Number) o).doubleValue() : def;
	}

	public static long getLong(final Object root, final long def, final String... path) {
		final Object o = get(root, path);
		return o instanceof Number ? ((Number) o).longValue() : def;
	}

	public static String getString(final Object root, final String def, final String... path) {
		final Object o = get(root, path);
		return o != null ? o.toString() : def;
	}

	/**
	 * Creates a JSON object from key / value pairs: {@code Json.obj("a", 1, "b", "x")}.
	 */
	public static Map<String, Object> obj(final Object... keyValues) {
		if (keyValues.length % 2 != 0)
			throw new IllegalArgumentException("key/value pairs expected");
		final Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i < keyValues.length; i += 2)
			m.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
		return m;
	}
}
