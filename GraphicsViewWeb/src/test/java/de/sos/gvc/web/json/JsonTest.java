package de.sos.gvc.web.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;


public class JsonTest {

	@Test
	public void roundTrip() {
		final Map<String, Object> m = Json.obj("a", 1, "b", "x\"y\n\u2028", "c", List.of(1.5, true, Json.obj()), "d", null, "e", new double[] { 1, 2.25 });
		final String s = Json.write(m);
		final Map<String, Object> back = Json.parseObject(s);
		assertEquals(1L, back.get("a"));
		assertEquals("x\"y\n\u2028", back.get("b"));
		assertEquals(List.of(1.5, true, Map.of()), back.get("c"));
		assertTrue(back.containsKey("d"));
		assertEquals(List.of(1L, 2.25), back.get("e"));
		// line separators must be escaped - the output is evaluated as JavaScript
		assertTrue(s.contains("\\u2028"));
	}

	@Test
	public void numbersAndEscapes() {
		assertEquals(-12.5e3, ((Number) Json.parse("-12.5e3")).doubleValue(), 1e-9);
		assertEquals("\u00e4", Json.parse("\"\\u00e4\""));
		assertEquals("null", Json.write(Double.NaN));
		assertEquals("3", Json.write(3.0));
		assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":1"));
		assertThrows(IllegalArgumentException.class, () -> Json.parse("[1,2] x"));
	}

	@Test
	public void navigation() {
		final Object o = Json.parse("{\"a\":{\"b\":{\"c\":42}}}");
		assertEquals(42L, Json.getLong(o, 0, "a", "b", "c"));
		assertEquals(42.0, Json.getDouble(o, 0, "a", "b", "c"), 0);
		assertEquals("def", Json.getString(o, "def", "a", "x"));
	}
}
