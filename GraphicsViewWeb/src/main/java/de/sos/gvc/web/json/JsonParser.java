package de.sos.gvc.web.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recursive descent parser behind {@link Json#parse(String)}. Not thread safe, one instance per
 * document.
 */
final class JsonParser {

	private final String	mText;
	private int				mPos;

	JsonParser(final String text) {
		mText = text;
	}

	Object parseDocument() {
		skipWhitespace();
		final Object v = value();
		skipWhitespace();
		if (mPos != mText.length())
			throw error("Trailing characters");
		return v;
	}

	private IllegalArgumentException error(final String msg) {
		return new IllegalArgumentException(msg + " at position " + mPos);
	}

	private void skipWhitespace() {
		while (mPos < mText.length()) {
			final char c = mText.charAt(mPos);
			if (c != ' ' && c != '\n' && c != '\r' && c != '\t')
				return;
			mPos++;
		}
	}

	private char peek() {
		if (mPos >= mText.length())
			throw error("Unexpected end");
		return mText.charAt(mPos);
	}

	private Object value() {
		switch (peek()) {
		case '{':
			return object();
		case '[':
			return array();
		case '"':
			return string();
		case 't':
			return literal("true", Boolean.TRUE);
		case 'f':
			return literal("false", Boolean.FALSE);
		case 'n':
			return literal("null", null);
		default:
			return number();
		}
	}

	private Object literal(final String word, final Object value) {
		if (!mText.startsWith(word, mPos))
			throw error("Expected " + word);
		mPos += word.length();
		return value;
	}

	private Map<String, Object> object() {
		mPos++; // {
		final Map<String, Object> map = new LinkedHashMap<>();
		skipWhitespace();
		if (peek() == '}') {
			mPos++;
			return map;
		}
		while (true) {
			skipWhitespace();
			if (peek() != '"')
				throw error("Expected key");
			final String key = string();
			skipWhitespace();
			if (peek() != ':')
				throw error("Expected ':'");
			mPos++;
			skipWhitespace();
			map.put(key, value());
			if (endOfContainer('}'))
				return map;
		}
	}

	private List<Object> array() {
		mPos++; // [
		final List<Object> list = new ArrayList<>();
		skipWhitespace();
		if (peek() == ']') {
			mPos++;
			return list;
		}
		while (true) {
			skipWhitespace();
			list.add(value());
			if (endOfContainer(']'))
				return list;
		}
	}

	/** consumes ',' (returns false) or the closing character (returns true) */
	private boolean endOfContainer(final char close) {
		skipWhitespace();
		final char c = peek();
		mPos++;
		if (c == close)
			return true;
		if (c != ',')
			throw error("Expected ',' or '" + close + "'");
		return false;
	}

	private String string() {
		final int start = ++mPos;
		// fast path: no escape sequences
		while (mPos < mText.length()) {
			final char c = mText.charAt(mPos);
			if (c == '"')
				return mText.substring(start, mPos++);
			if (c == '\\')
				break;
			mPos++;
		}
		final StringBuilder sb = new StringBuilder(mText.length() - start);
		sb.append(mText, start, mPos);
		while (mPos < mText.length()) {
			final char c = mText.charAt(mPos++);
			if (c == '"')
				return sb.toString();
			if (c == '\\')
				sb.append(escape(mText.charAt(mPos++)));
			else
				sb.append(c);
		}
		throw error("Unterminated string");
	}

	private char escape(final char e) {
		switch (e) {
		case '"':
		case '\\':
		case '/':
			return e;
		case 'b':
			return '\b';
		case 'f':
			return '\f';
		case 'n':
			return '\n';
		case 'r':
			return '\r';
		case 't':
			return '\t';
		case 'u':
			final char u = (char) Integer.parseInt(mText.substring(mPos, mPos + 4), 16);
			mPos += 4;
			return u;
		default:
			throw error("Bad escape");
		}
	}

	private Number number() {
		final int start = mPos;
		boolean floatingPoint = false;
		while (mPos < mText.length()) {
			final char c = mText.charAt(mPos);
			if (c == '.' || c == 'e' || c == 'E')
				floatingPoint = true;
			else if ((c < '0' || c > '9') && c != '-' && c != '+')
				break;
			mPos++;
		}
		if (start == mPos)
			throw error("Unexpected character '" + mText.charAt(mPos) + "'");
		final String n = mText.substring(start, mPos);
		if (!floatingPoint) {
			try {
				return Long.parseLong(n);
			} catch (final NumberFormatException e) {
				// too large for a long - fall through
			}
		}
		return Double.parseDouble(n);
	}
}
