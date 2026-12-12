package de.sos.gvc.web.items;

/**
 * Defines which user input a web item receives.
 */
public enum InteractionMode {
	/** The item is purely visual; all input goes to GraphicsView (default for synchronised layers). */
	NONE,
	/**
	 * Mouse movement and clicks are forwarded to the page (hover effects, picking, tooltips,
	 * click handlers), but nothing is consumed: dragging and wheel zoom keep controlling the
	 * GraphicsView, and native items below still receive their events.
	 */
	HOVER,
	/**
	 * The page receives all mouse, wheel and keyboard input on its (non transparent) area and
	 * the events are consumed. Use for interactive panels such as charts, forms or widgets.
	 */
	FULL
}
