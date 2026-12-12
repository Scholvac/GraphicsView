package de.sos.gv.geo.examples.showcase;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;

import de.sos.gv.geo.GeoGraphicsItem;
import de.sos.gv.geo.GeoUtils;
import de.sos.gv.geo.LatLonPoint;
import de.sos.gv.geo.tiles.SizeUnit;
import de.sos.gv.geo.tiles.TileFactory;
import de.sos.gv.geo.tiles.TileHandler;
import de.sos.gv.geo.tiles.chain.TileChainImageProvider;
import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.styles.DrawableStyle;

/**
 * Best practice for a situation display: map tiles in the background, ships with correct size, a
 * planned route and an information box next to the own ship.
 * <p>
 * Map data: &copy; OpenStreetMap contributors. Please respect the tile usage policy of the server.
 */
public class HarbourMapExample {

	private static final double SCALE = 3.0; // meters per pixel

	/** Adds the map background. The tile chain keeps tiles in memory and on disk. */
	public static TileHandler addMap(final GraphicsView view) {
		final TileChainImageProvider	tiles	= TileChainImageProvider.build(TileChainImageProvider.OSM_URL, 50, SizeUnit.MegaByte,
				new File("./.cache"), 200, SizeUnit.MegaByte);
		final TileFactory				factory	= new TileFactory(tiles);
		factory.setZOrder(-1000);
		final TileHandler handler = new TileHandler(factory);
		view.addHandler(handler);
		return handler;
	}

	/** Creates the content of the map, centers the view on it and returns the own ship. */
	public static GraphicsItem createContent(final GraphicsView view) {
		final GraphicsScene scene = view.getScene();
		addRoute(scene, new double[][] { { 53.5415, 9.9150 }, { 53.5419, 9.9330 }, { 53.5416, 9.9480 }, { 53.5426, 9.9650 } });
		final GraphicsItem own = addShip(scene, 53.5419, 9.9330, 87, 180, Harbour.SHIPS[0]);
		addShip(scene, 53.5409, 9.9490, 272, 140, Harbour.SHIPS[1]);
		addShip(scene, 53.5408, 9.9235, 82, 110, Harbour.SHIPS[3]);
		addShip(scene, 53.5422, 9.9568, 75, 80, Harbour.SHIPS[2]);
		addInfoBox(scene, own, "Nordlicht", "12.4 kn  |  course 087");

		view.setScale(SCALE);
		GeoUtils.setViewCenter(view, new LatLonPoint(53.5430, 9.9400));
		return own;
	}

	private static GraphicsItem addShip(final GraphicsScene scene, final double lat, final double lon, final double heading, final double length,
			final Color color) {
		final GraphicsItem ship = new GeoGraphicsItem(Harbour.shipShape(length));
		ship.setStyle(new DrawableStyle("ship", Color.WHITE, new BasicStroke(5), color));
		ship.setCenter(GeoUtils.getXY(new LatLonPoint(lat, lon)));
		ship.setRotation(-heading);
		ship.setZOrder(10);
		scene.addItem(ship);
		return ship;
	}

	private static void addRoute(final GraphicsScene scene, final double[][] waypoints) {
		final Path2D.Double path = new Path2D.Double();
		for (final double[] latLon : waypoints) {
			final Point2D p = GeoUtils.getXY(new LatLonPoint(latLon[0], latLon[1]));
			if (path.getCurrentPoint() == null)
				path.moveTo(p.getX(), p.getY());
			else
				path.lineTo(p.getX(), p.getY());
		}
		final GraphicsItem route = new GraphicsItem(path);
		route.setStyle(new DrawableStyle("route", new Color(0xD7263D),
				new BasicStroke(9, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10, new float[] { 30, 24 }, 0), null));
		route.setZOrder(5);
		route.setSelectable(false);
		scene.addItem(route);
	}

	/**
	 * A box with two lines of text. It is an own item of the scene (not a child of the ship), so it
	 * stays upright while the ship turns. Its size is given in pixels and scaled to meters.
	 */
	private static void addInfoBox(final GraphicsScene scene, final GraphicsItem ship, final String title, final String details) {
		final GraphicsItem box = new GraphicsItem(new RoundRectangle2D.Double(-95, -26, 190, 52, 10, 10));
		box.setStyle(new DrawableStyle("box", Harbour.TEXT, new BasicStroke(1), new Color(255, 255, 255, 235)));
		box.setScale(SCALE);
		box.setCenter(ship.getCenterX(), ship.getCenterY() + 80 * SCALE);
		box.setZOrder(40);
		box.setSelectable(false);
		box.addItem(text(title, 10, Font.BOLD, 15));
		box.addItem(text(details, -12, Font.PLAIN, 13));
		scene.addItem(box);
	}

	private static GraphicsItem text(final String value, final double y, final int fontStyle, final int size) {
		final GraphicsItem	text	= GraphicsItem.createFromText(value);
		final DrawableStyle	style	= new DrawableStyle("text", Harbour.TEXT, null, null);
		style.setFont(new Font(Font.SANS_SERIF, fontStyle, size));
		text.setStyle(style);
		text.setCenter(0, y);
		text.setSelectable(false);
		return text;
	}

	public static void main(final String[] args) {
		final GraphicsView view = new GraphicsView(new GraphicsScene());
		addMap(view);
		Harbour.addInteraction(view);
		createContent(view);
		Harbour.show("Harbour map", view.getComponent(), 1400, 850);
	}
}
