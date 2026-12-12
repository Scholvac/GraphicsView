package de.sos.gvc.web.items;

import java.awt.Cursor;
import java.util.HashMap;
import java.util.Map;

/**
 * Maps CSS cursor names to AWT cursors.
 */
final class CssCursors {

	private static final Map<String, Integer> CURSORS = new HashMap<>();
	static {
		register(Cursor.HAND_CURSOR, "pointer");
		register(Cursor.TEXT_CURSOR, "text");
		register(Cursor.CROSSHAIR_CURSOR, "crosshair");
		register(Cursor.MOVE_CURSOR, "move", "grab", "grabbing", "all-scroll");
		register(Cursor.WAIT_CURSOR, "wait", "progress");
		register(Cursor.E_RESIZE_CURSOR, "ew-resize", "col-resize", "e-resize", "w-resize");
		register(Cursor.N_RESIZE_CURSOR, "ns-resize", "row-resize", "n-resize", "s-resize");
		register(Cursor.NE_RESIZE_CURSOR, "nesw-resize", "ne-resize", "sw-resize");
		register(Cursor.NW_RESIZE_CURSOR, "nwse-resize", "nw-resize", "se-resize");
	}

	private CssCursors() {
	}

	private static void register(final int awtCursor, final String... cssNames) {
		for (final String name : cssNames)
			CURSORS.put(name, awtCursor);
	}

	/** @return the AWT cursor for a CSS cursor name, {@code null} for the default cursor */
	static Cursor toAwt(final String css) {
		final Integer type = css != null ? CURSORS.get(css.trim()) : null;
		return type != null ? Cursor.getPredefinedCursor(type) : null;
	}
}
