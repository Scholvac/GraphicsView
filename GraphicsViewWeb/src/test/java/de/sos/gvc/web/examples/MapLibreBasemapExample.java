package de.sos.gvc.web.examples;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import de.sos.gv.geo.GeoUtils;
import de.sos.gv.geo.LatLonPoint;
import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.web.items.InteractionMode;
import de.sos.gvc.web.items.WebLayerItem;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * A MapLibre GL JS vector map as background of a native GraphicsView scene, with native vessel
 * items moving on top. GraphicsView pans, zooms and rotates, MapLibre follows. Hovering reports
 * MapLibre features to Java, the check box calls a JavaScript function.
 */
public class MapLibreBasemapExample {

	private static final double[][]	TRACK	= { { 53.54, 8.58 }, { 54.6, 7.0 }, { 55.8, 4.0 }, { 57.2, 1.5 }, { 57.15, -2.09 } };

	public static void main(final String[] args) throws IOException {
		final GraphicsScene	scene	= new GraphicsScene();
		final GraphicsView	view	= new GraphicsView(scene);
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());

		final IResourceResolver resolver = ResourceResolvers.classpath("/examples/", "de/sos/gvc/web/examples/", null);
		final WebLayerItem map = WebLayerItem.builder(view).mapper(IViewportMapper.WEB_MERCATOR).resolver(resolver)
				.url(IResourceResolver.ORIGIN + "/examples/maplibre.html").build();
		map.setInteractionMode(InteractionMode.HOVER);
		map.getPage().getBridge().setState("style", "https://demotiles.maplibre.org/style.json");
		scene.addItem(map); // z-order -100: background

		startSimulation(addVessels(scene, 5));

		GeoUtils.setViewCenter(view, new LatLonPoint(55.6, 3.5));
		view.setScale(1200);

		final JFrame frame = new JFrame("MapLibreBasemapExample");
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.setLayout(new BorderLayout());
		frame.add(view.getComponent(), BorderLayout.CENTER);
		frame.add(createControls(view, map), BorderLayout.NORTH);
		frame.add(createStatusBar(map), BorderLayout.SOUTH);
		frame.setSize(1100, 820);
		frame.setVisible(true);
	}

	/** JS -> Java: MapLibre reports the feature under the mouse. */
	private static JLabel createStatusBar(final WebLayerItem map) {
		final JLabel status = new JLabel(" Hover the map ...");
		map.getPage().getBridge().subscribe("feature", data -> SwingUtilities.invokeLater(() -> status.setText(data instanceof Map
				? " MapLibre feature: " + Json.getString(data, "", "name") + "  (layer " + Json.getString(data, "", "layer") + ")" : " ")));
		return status;
	}

	private static JPanel createControls(final GraphicsView view, final WebLayerItem map) {
		final JPanel	controls	= new JPanel(new FlowLayout(FlowLayout.LEFT));
		final JCheckBox	route		= new JCheckBox("web route layer", true);
		final JSlider	rotation	= new JSlider(-180, 180, 0);
		route.addActionListener(e -> map.getPage().getBridge().call("showRoute", route.isSelected()));
		rotation.addChangeListener(e -> view.setRotation(rotation.getValue()));
		controls.add(route);
		controls.add(new JLabel("rotation"));
		controls.add(rotation);
		return controls;
	}

	private static GraphicsItem[] addVessels(final GraphicsScene scene, final int count) {
		final GraphicsItem[] vessels = new GraphicsItem[count];
		for (int i = 0; i < count; i++) {
			vessels[i] = createVessel(new Color(30 + i * 40, 60, 160));
			scene.addItem(vessels[i]);
		}
		return vessels;
	}

	/** native items, moved by another thread along the route that MapLibre draws */
	private static void startSimulation(final GraphicsItem[] vessels) {
		final long t0 = System.currentTimeMillis();
		Executors.newSingleThreadScheduledExecutor(r -> {
			final Thread t = new Thread(r, "vessels");
			t.setDaemon(true);
			return t;
		}).scheduleAtFixedRate(() -> {
			final double t = (System.currentTimeMillis() - t0) / 1000.0;
			for (int i = 0; i < vessels.length; i++) {
				final double[] pos = positionOnTrack((t / 60.0 + i / (double) vessels.length) % 1.0);
				vessels[i].setCenter(pos[0], pos[1]);
				vessels[i].setRotation(pos[2]);
			}
		}, 0, 40, TimeUnit.MILLISECONDS);
	}

	/** @return scene position (x, y) and heading (degrees) at the fraction f of the track */
	private static double[] positionOnTrack(final double f) {
		final double			segment	= f * (TRACK.length - 1);
		final int				i		= Math.min(TRACK.length - 2, (int) segment);
		final double			t		= segment - i;
		final Point2D.Double	a		= GeoUtils.getXY(TRACK[i][0], TRACK[i][1]), b = GeoUtils.getXY(TRACK[i + 1][0], TRACK[i + 1][1]);
		return new double[] { a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, Math.toDegrees(Math.atan2(b.y - a.y, b.x - a.x)) };
	}

	private static GraphicsItem createVessel(final Color color) {
		final Path2D.Double shape = new Path2D.Double();
		shape.moveTo(12, 0);
		shape.lineTo(-8, 6);
		shape.lineTo(-4, 0);
		shape.lineTo(-8, -6);
		shape.closePath();
		final GraphicsItem	item	= new GraphicsItem(shape);
		final DrawableStyle	style	= new DrawableStyle();
		style.setFillPaint(color);
		style.setLinePaint(Color.WHITE);
		item.setStyle(style);
		item.setScale(1200); // pixel sized at the start zoom
		item.setZOrder(100);
		return item;
	}
}
