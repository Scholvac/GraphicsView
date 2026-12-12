package de.sos.gvc.web.examples;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import de.sos.gv.geo.GeoUtils;
import de.sos.gv.geo.LatLonPoint;
import de.sos.gv.geo.tiles.SizeUnit;
import de.sos.gv.geo.tiles.TileFactory;
import de.sos.gv.geo.tiles.TileHandler;
import de.sos.gv.geo.tiles.chain.TileChainImageProvider;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.web.items.InteractionMode;
import de.sos.gvc.web.items.WebLayerItem;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Two independent web libraries - OpenLayers and deck.gl - as separate transparent layers above
 * the native OSM tiles, all driven by one GraphicsView camera. The data is created in Java, hover
 * and picking results are reported back to Java.
 */
public class OpenLayersAndDeckExample {

	private static final String FEATURES = "{'type':'FeatureCollection','features':["
			+ "{'type':'Feature','properties':{'name':'Wind farm area N-3','kind':'area'},'geometry':{'type':'Polygon','coordinates':[[[5.2,54.0],[6.4,54.0],[6.6,54.6],[5.4,54.7],[5.2,54.0]]]}},"
			+ "{'type':'Feature','properties':{'name':'Exclusion zone','kind':'area'},'geometry':{'type':'Polygon','coordinates':[[[2.0,55.5],[3.5,55.2],[3.8,56.3],[2.4,56.6],[2.0,55.5]]]}},"
			+ "{'type':'Feature','properties':{'name':'Platform Alpha','kind':'point'},'geometry':{'type':'Point','coordinates':[3.0,56.0]}},"
			+ "{'type':'Feature','properties':{'name':'Platform Bravo','kind':'point'},'geometry':{'type':'Point','coordinates':[6.0,54.3]}}]}";

	public static void main(final String[] args) throws IOException {
		final GraphicsScene	scene	= new GraphicsScene();
		final GraphicsView	view	= new GraphicsView(scene);
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());
		addOsmTiles(view);

		final WebLayerItem openLayers = createLayer(view, "openlayers.html", -50);
		openLayers.getPage().getBridge().setState("features", Json.parse(FEATURES.replace('\'', '"')));
		final WebLayerItem deck = createLayer(view, "deck.html", -40); // above OpenLayers
		deck.getPage().getBridge().setState("data", createDeckData());

		GeoUtils.setViewCenter(view, new LatLonPoint(55.6, 4.5));
		view.setScale(1500);

		final JFrame frame = new JFrame("OpenLayersAndDeckExample");
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.setLayout(new BorderLayout());
		frame.add(view.getComponent(), BorderLayout.CENTER);
		frame.add(createStatusBar(openLayers, deck), BorderLayout.SOUTH);
		frame.setSize(1100, 800);
		frame.setVisible(true);
	}

	/** native background: OSM tiles through the tile cache chain, below the web layers */
	private static void addOsmTiles(final GraphicsView view) {
		final TileChainImageProvider tiles = TileChainImageProvider.build(TileChainImageProvider.OSM_URL, 50, SizeUnit.MegaByte, new File("./.cache"), 500,
				SizeUnit.MegaByte);
		final TileFactory factory = new TileFactory(tiles);
		factory.setZOrder(-1000);
		view.addHandler(new TileHandler(factory));
	}

	/** JS -> Java: hover results of both libraries */
	private static JPanel createStatusBar(final WebLayerItem openLayers, final WebLayerItem deck) {
		final JLabel olStatus = new JLabel(" OpenLayers: -"), deckStatus = new JLabel(" deck.gl: -");
		openLayers.getPage().getBridge().subscribe("hover",
				data -> SwingUtilities.invokeLater(() -> olStatus.setText(" OpenLayers: " + (data instanceof Map ? Json.getString(data, "", "name") : "-"))));
		deck.getPage().getBridge().subscribe("pick", data -> SwingUtilities.invokeLater(() -> deckStatus.setText(" deck.gl: " + (data instanceof Map
				? String.format("point #%d, value %.2f", Json.getLong(data, 0, "index"), Json.getDouble(data, 0, "value")) : "-"))));
		final JPanel statusBar = new JPanel(new GridLayout(1, 2));
		statusBar.add(olStatus);
		statusBar.add(deckStatus);
		return statusBar;
	}

	private static WebLayerItem createLayer(final GraphicsView view, final String page, final float zOrder) throws IOException {
		final IResourceResolver	resolver	= ResourceResolvers.classpath("/examples/", "de/sos/gvc/web/examples/", null);
		final WebLayerItem		layer		= WebLayerItem.builder(view).mapper(IViewportMapper.WEB_MERCATOR).resolver(resolver)
				.url(IResourceResolver.ORIGIN + "/examples/" + page).build();
		layer.setZOrder(zOrder);
		layer.setInteractionMode(InteractionMode.HOVER);
		view.getScene().addItem(layer);
		return layer;
	}

	/** random points around the North Sea and connections between some harbours */
	private static Map<String, Object> createDeckData() {
		final Random		rnd		= new Random(7);
		final List<Object>	points	= new ArrayList<>(), arcs = new ArrayList<>();
		for (int i = 0; i < 400; i++)
			points.add(List.of(rnd.nextGaussian() * 2.5 + 4, rnd.nextGaussian() * 1.2 + 55.5, rnd.nextDouble()));
		final double[][] harbours = { { 8.58, 53.54 }, { 4.9, 52.37 }, { -2.09, 57.15 }, { 10.75, 59.91 }, { 12.57, 55.68 } };
		for (final double[] a : harbours)
			for (final double[] b : harbours)
				if (a[0] < b[0])
					arcs.add(List.of(a[0], a[1], b[0], b[1]));
		return Json.obj("points", points, "arcs", arcs);
	}
}
