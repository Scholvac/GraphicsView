package de.sos.gvc.web.input;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Point2D;
import java.util.HashMap;
import java.util.Map;

import de.sos.gvc.web.engine.WebInput;

/**
 * Converts AWT input events into engine neutral {@link WebInput} events.
 */
public final class AwtInputMapper {

	/** CSS pixels scrolled per wheel notch (Chromium's default on Windows and Linux). */
	public static final double					PIXELS_PER_WHEEL_NOTCH	= 100;

	private static final Map<Integer, Integer>	WINDOWS_VK				= new HashMap<>();
	private static final Map<Integer, String[]>	NAMED_KEYS				= new HashMap<>();
	static {
		final int[][] vk = { { KeyEvent.VK_ENTER, 0x0D }, { KeyEvent.VK_DELETE, 0x2E }, { KeyEvent.VK_INSERT, 0x2D }, { KeyEvent.VK_META, 0x5B },
				{ KeyEvent.VK_SEMICOLON, 0xBA }, { KeyEvent.VK_EQUALS, 0xBB }, { KeyEvent.VK_COMMA, 0xBC }, { KeyEvent.VK_MINUS, 0xBD },
				{ KeyEvent.VK_PERIOD, 0xBE }, { KeyEvent.VK_SLASH, 0xBF }, { KeyEvent.VK_BACK_QUOTE, 0xC0 }, { KeyEvent.VK_OPEN_BRACKET, 0xDB },
				{ KeyEvent.VK_BACK_SLASH, 0xDC }, { KeyEvent.VK_CLOSE_BRACKET, 0xDD }, { KeyEvent.VK_QUOTE, 0xDE } };
		for (final int[] m : vk)
			WINDOWS_VK.put(m[0], m[1]);
		named(KeyEvent.VK_ENTER, "Enter", "Enter");
		named(KeyEvent.VK_ESCAPE, "Escape", "Escape");
		named(KeyEvent.VK_BACK_SPACE, "Backspace", "Backspace");
		named(KeyEvent.VK_TAB, "Tab", "Tab");
		named(KeyEvent.VK_DELETE, "Delete", "Delete");
		named(KeyEvent.VK_INSERT, "Insert", "Insert");
		named(KeyEvent.VK_HOME, "Home", "Home");
		named(KeyEvent.VK_END, "End", "End");
		named(KeyEvent.VK_PAGE_UP, "PageUp", "PageUp");
		named(KeyEvent.VK_PAGE_DOWN, "PageDown", "PageDown");
		named(KeyEvent.VK_LEFT, "ArrowLeft", "ArrowLeft");
		named(KeyEvent.VK_RIGHT, "ArrowRight", "ArrowRight");
		named(KeyEvent.VK_UP, "ArrowUp", "ArrowUp");
		named(KeyEvent.VK_DOWN, "ArrowDown", "ArrowDown");
		named(KeyEvent.VK_SHIFT, "Shift", "ShiftLeft");
		named(KeyEvent.VK_CONTROL, "Control", "ControlLeft");
		named(KeyEvent.VK_ALT, "Alt", "AltLeft");
		named(KeyEvent.VK_META, "Meta", "MetaLeft");
		named(KeyEvent.VK_SPACE, " ", "Space");
	}

	private AwtInputMapper() {
	}

	public static int modifiers(final InputEvent e) {
		int m = 0;
		if (e.isAltDown()) m |= WebInput.MOD_ALT;
		if (e.isControlDown()) m |= WebInput.MOD_CTRL;
		if (e.isMetaDown() && !(e instanceof MouseEvent)) m |= WebInput.MOD_META; // isMetaDown == right button for mouse events
		if (e.isShiftDown()) m |= WebInput.MOD_SHIFT;
		return m;
	}

	public static int buttons(final MouseEvent e) {
		final int ex = e.getModifiersEx();
		int b = 0;
		if ((ex & InputEvent.BUTTON1_DOWN_MASK) != 0) b |= WebInput.BTN_LEFT;
		if ((ex & InputEvent.BUTTON3_DOWN_MASK) != 0) b |= WebInput.BTN_RIGHT;
		if ((ex & InputEvent.BUTTON2_DOWN_MASK) != 0) b |= WebInput.BTN_MIDDLE;
		return b;
	}

	public static WebInput.Button button(final MouseEvent e) {
		switch (e.getButton()) {
		case MouseEvent.BUTTON1:
			return WebInput.Button.LEFT;
		case MouseEvent.BUTTON2:
			return WebInput.Button.MIDDLE;
		case MouseEvent.BUTTON3:
			return WebInput.Button.RIGHT;
		default:
			return WebInput.Button.NONE;
		}
	}

	/** @param page position of the event in CSS pixel of the page */
	public static WebInput.Mouse mouse(final MouseEvent e, final Point2D page) {
		final double	x		= page.getX(), y = page.getY();
		final int		mods	= modifiers(e);
		switch (e.getID()) {
		case MouseEvent.MOUSE_PRESSED:
			return new WebInput.Mouse(WebInput.MouseType.PRESSED, x, y, button(e), buttons(e), Math.max(1, e.getClickCount()), mods, 0, 0);
		case MouseEvent.MOUSE_RELEASED:
			return new WebInput.Mouse(WebInput.MouseType.RELEASED, x, y, button(e), buttons(e), Math.max(1, e.getClickCount()), mods, 0, 0);
		case MouseEvent.MOUSE_WHEEL:
			final double d = ((MouseWheelEvent) e).getPreciseWheelRotation() * PIXELS_PER_WHEEL_NOTCH;
			// Shift + wheel scrolls horizontally (browser convention)
			return e.isShiftDown() ? WebInput.Mouse.wheel(x, y, d, 0, mods) : WebInput.Mouse.wheel(x, y, 0, d, mods);
		default:
			return WebInput.Mouse.move(x, y, buttons(e), mods);
		}
	}

	/** Maps a key pressed / released event. Returns {@code null} for unknown keys. */
	public static WebInput.Key key(final KeyEvent e) {
		final int mods = modifiers(e);
		if (e.getID() == KeyEvent.KEY_TYPED) {
			final char c = e.getKeyChar();
			if (c == KeyEvent.CHAR_UNDEFINED || Character.isISOControl(c)) {
				// Enter produces a "char" too in browsers
				if (c == '\n' || c == '\r')
					return new WebInput.Key(WebInput.KeyType.CHAR, "Enter", "Enter", "\r", 13, mods);
				return null;
			}
			final String s = String.valueOf(c);
			return new WebInput.Key(WebInput.KeyType.CHAR, s, null, s, 0, mods);
		}
		final WebInput.KeyType type = e.getID() == KeyEvent.KEY_PRESSED ? WebInput.KeyType.KEY_DOWN : WebInput.KeyType.KEY_UP;
		final int vk = e.getKeyCode();
		final String[] kc = keyAndCode(vk, e.getKeyChar());
		return new WebInput.Key(type, kc[0], kc[1], "", windowsVk(vk), mods);
	}

	/** @return the Windows virtual key code; it differs from the AWT code for a few keys */
	static int windowsVk(final int vk) {
		return WINDOWS_VK.getOrDefault(vk, vk);
	}

	/** @return DOM {@code key} and {@code code} of an AWT key code */
	static String[] keyAndCode(final int vk, final char ch) {
		final String[] named = NAMED_KEYS.get(vk);
		if (named != null)
			return named;
		final boolean	printable	= ch != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(ch);
		if (vk >= KeyEvent.VK_F1 && vk <= KeyEvent.VK_F12)
			return new String[] { "F" + (vk - KeyEvent.VK_F1 + 1), "F" + (vk - KeyEvent.VK_F1 + 1) };
		if (vk >= KeyEvent.VK_A && vk <= KeyEvent.VK_Z)
			return new String[] { printable ? String.valueOf(ch) : String.valueOf((char) Character.toLowerCase(vk)), "Key" + (char) vk };
		if (vk >= KeyEvent.VK_0 && vk <= KeyEvent.VK_9)
			return new String[] { printable ? String.valueOf(ch) : String.valueOf((char) vk), "Digit" + (char) vk };
		if (vk >= KeyEvent.VK_NUMPAD0 && vk <= KeyEvent.VK_NUMPAD9)
			return new String[] { String.valueOf(vk - KeyEvent.VK_NUMPAD0), "Numpad" + (vk - KeyEvent.VK_NUMPAD0) };
		return new String[] { printable ? String.valueOf(ch) : "Unidentified", null };
	}

	private static void named(final int vk, final String key, final String code) {
		NAMED_KEYS.put(vk, new String[] { key, code });
	}
}
