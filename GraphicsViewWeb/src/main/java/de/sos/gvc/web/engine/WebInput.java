package de.sos.gvc.web.engine;

/**
 * Engine neutral input events. Coordinates are CSS pixels relative to the top left corner of the page.
 */
public final class WebInput {

	/** Modifier masks (identical to CDP). */
	public static final int	MOD_ALT		= 1, MOD_CTRL = 2, MOD_META = 4, MOD_SHIFT = 8;
	/** Button masks (identical to the DOM {@code MouseEvent.buttons}). */
	public static final int	BTN_LEFT	= 1, BTN_RIGHT = 2, BTN_MIDDLE = 4;

	public enum MouseType {
		PRESSED, RELEASED, MOVED, WHEEL
	}

	public enum Button {
		NONE, LEFT, MIDDLE, RIGHT
	}

	public enum KeyType {
		KEY_DOWN, KEY_UP, CHAR
	}

	private WebInput() {
	}

	/**
	 * A mouse event.
	 *
	 * @param deltaX horizontal scroll amount in CSS pixels (wheel only)
	 * @param deltaY vertical scroll amount in CSS pixels, positive = scroll down (wheel only)
	 */
	public record Mouse(MouseType type, double x, double y, Button button, int buttons, int clickCount,
			int modifiers, double deltaX, double deltaY) {

		public static Mouse move(final double x, final double y, final int buttons, final int modifiers) {
			return new Mouse(MouseType.MOVED, x, y, Button.NONE, buttons, 0, modifiers, 0, 0);
		}

		public static Mouse wheel(final double x, final double y, final double dx, final double dy, final int modifiers) {
			return new Mouse(MouseType.WHEEL, x, y, Button.NONE, 0, 0, modifiers, dx, dy);
		}
	}

	/**
	 * A keyboard event.
	 *
	 * @param key                   DOM {@code KeyboardEvent.key}, e.g. {@code "a"}, {@code "Enter"}
	 * @param code                  DOM {@code KeyboardEvent.code}, e.g. {@code "KeyA"}, may be {@code null}
	 * @param text                  text produced by {@link KeyType#CHAR} events, otherwise empty
	 * @param windowsVirtualKeyCode Windows virtual key code (used by Chromium for {@code keyCode})
	 */
	public record Key(KeyType type, String key, String code, String text, int windowsVirtualKeyCode, int modifiers) {
	}
}
