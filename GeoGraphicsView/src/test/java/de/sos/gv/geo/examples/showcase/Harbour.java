package de.sos.gv.geo.examples.showcase;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import javax.swing.JFrame;
import javax.swing.WindowConstants;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.handler.SelectionHandler;
import de.sos.gvc.styles.DrawableStyle;

/**
 * The common "world" of the showcase examples: a small harbour with land, a fairway and some ships.
 * Scene coordinates are meters, x to the east and y to the north.
 */
public final class Harbour {

	public static final Color	WATER	= new Color(0xD6E8F3);
	public static final Color	LAND	= new Color(0xEDE6D3);
	public static final Color	COAST	= new Color(0x9A8F74);
	public static final Color	TEXT	= new Color(0x1F3347);
	public static final Color[]	SHIPS	= { new Color(0xE4572E), new Color(0x17877A), new Color(0xF2A541), new Color(0x4059AD) };

	private Harbour() {}

	/** A ship seen from above, the bow points north. A shape can be shared by any number of items. */
	public static Path2D shipShape(final double length) {
		final double		w	= length / 4.0, l = length / 2.0;
		final Path2D.Double	p	= new Path2D.Double();
		p.moveTo(0, l);
		p.lineTo(w / 2, l - w);
		p.lineTo(w / 2, -l);
		p.lineTo(-w / 2, -l);
		p.lineTo(-w / 2, l - w);
		p.closePath();
		return p;
	}

	/** A ship item. The heading is given as on a compass: 0 = north, 90 = east. */
	public static GraphicsItem ship(final double x, final double y, final double heading, final Color color) {
		final GraphicsItem ship = new GraphicsItem(shipShape(180));
		ship.setStyle(new DrawableStyle("ship", color.darker(), new BasicStroke(2), color));
		ship.setCenter(x, y);
		ship.setRotation(-heading); // items rotate counter clockwise
		ship.setZOrder(10);
		return ship;
	}

	/** A text item. Text is measured in scene units: scale 8 = one font pixel covers 8 m. */
	public static GraphicsItem label(final String text, final double x, final double y, final double scale) {
		final GraphicsItem	label	= GraphicsItem.createFromText(text);
		final DrawableStyle	style	= new DrawableStyle("label", TEXT, null, null);
		style.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
		label.setStyle(style);
		label.setCenter(x, y);
		label.setScale(scale);
		label.setZOrder(20);
		label.setSelectable(false);
		return label;
	}

	/** Water, both river banks, quays and the fairway. */
	public static void addChart(final GraphicsScene scene) {
		scene.addItem(area(WATER, WATER, -100, -9000, -6000, 9000, -6000, 9000, 6000, -9000, 6000));
		scene.addItem(area(LAND, COAST, -50, -9000, 900, -4000, 1100, -1500, 600, 1200, 1000, 4000, 2200, 9000, 2000, 9000, 6000, -9000, 6000));
		scene.addItem(area(LAND, COAST, -50, -9000, -6000, 9000, -6000, 9000, -600, 4200, -900, 1500, -2000, -1200, -1700, -4500, -2300, -9000, -1900));
		for (int i = 0; i < 4; i++) { // quays
			final double x = -2600 + i * 650;
			scene.addItem(area(COAST, COAST, -40, x, -1900, x + 220, -1900, x + 220, -1150, x, -1150));
		}
		final GraphicsItem fairway = area(null, COAST, -20, -9000, -500, -4000, -250, -1500, -450, 1200, -150, 4000, 700, 9000, 500);
		fairway.setStyle(new DrawableStyle("fairway", new Color(0x6E8CA8),
				new BasicStroke(12, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] { 80, 60 }, 0), null));
		scene.addItem(fairway);
		addBuoys(scene);
		scene.addItem(label("North Bank", -900, 1000, 6));
		scene.addItem(label("South Harbour", -1300, -2150, 6));
	}

	/** Red and green buoys on both sides of the fairway. */
	private static void addBuoys(final GraphicsScene scene) {
		final Shape circle = new Ellipse2D.Double(-18, -18, 36, 36);
		for (int x = -5000; x <= 5000; x += 400) {
			final double y = -300 + x * 0.1; // roughly along the fairway
			for (final int side : new int[] { -1, 1 }) {
				final GraphicsItem	buoy	= new GraphicsItem(circle);
				final Color			color	= side > 0 ? new Color(0xC1121F) : new Color(0x2B9348);
				buoy.setStyle(new DrawableStyle("buoy", color.darker(), new BasicStroke(4), color));
				buoy.setCenter(x, y + side * 420);
				buoy.setZOrder(0);
				buoy.setSelectable(false);
				scene.addItem(buoy);
			}
		}
	}

	/** A closed polygon if a fill color is given, otherwise an open line. */
	private static GraphicsItem area(final Color fill, final Color line, final float zOrder, final double... xy) {
		final Path2D.Double p = new Path2D.Double();
		p.moveTo(xy[0], xy[1]);
		for (int i = 2; i < xy.length; i += 2)
			p.lineTo(xy[i], xy[i + 1]);
		if (fill != null)
			p.closePath();
		final GraphicsItem item = new GraphicsItem(p);
		item.setStyle(new DrawableStyle("area", line, new BasicStroke(8), fill));
		item.setZOrder(zOrder);
		item.setSelectable(false);
		return item;
	}

	/** Some ships, the first one is "our" ship in the middle of the fairway. */
	public static List<GraphicsItem> addShips(final GraphicsScene scene) {
		final List<GraphicsItem> ships = new ArrayList<>();
		ships.add(ship(-300, -330, 75, SHIPS[0]));
		ships.add(ship(500, 80, 255, SHIPS[1]));
		ships.add(ship(-1100, -200, 85, SHIPS[2]));
		ships.add(ship(1900, 420, 70, SHIPS[3]));
		ships.add(ship(-2270, -950, 0, SHIPS[2]));
		ships.add(ship(-1000, -950, 180, SHIPS[1]));
		final Random random = new Random(7);
		for (int i = 0; i < 24; i++) { // traffic further away
			final double x = -8000 + i * 690 + random.nextInt(300);
			if (Math.abs(x) < 3000)
				continue;
			ships.add(ship(x, -500 + random.nextInt(1100), i % 2 == 0 ? 80 : 260, SHIPS[i % SHIPS.length]));
		}
		ships.forEach(scene::addItem);
		return ships;
	}

	/** The standard handlers: mouse events for items, pan and zoom, selection by click. */
	public static void addInteraction(final GraphicsView view) {
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());
		view.addHandler(new SelectionHandler());
	}

	/** Opens a window for a Swing component. */
	public static void show(final String title, final Component content, final int width, final int height) {
		final JFrame frame = new JFrame(title);
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.add(content);
		frame.setSize(width, height);
		frame.setVisible(true);
	}
}
