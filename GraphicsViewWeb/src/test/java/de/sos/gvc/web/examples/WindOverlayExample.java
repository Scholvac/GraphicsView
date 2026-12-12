package de.sos.gvc.web.examples;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import de.sos.gv.geo.GeoUtils;
import de.sos.gv.geo.LatLonPoint;
import de.sos.gv.geo.tiles.SizeUnit;
import de.sos.gv.geo.tiles.TileFactory;
import de.sos.gv.geo.tiles.TileHandler;
import de.sos.gv.geo.tiles.chain.TileChainImageProvider;
import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.web.items.InteractionMode;
import de.sos.gvc.web.items.RenderBackends;
import de.sos.gvc.web.items.WebLayerItem;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Native GraphicsView scene (OSM tiles of GeoGraphicsView, city markers) with an animated,
 * transparent web wind visualization in between:
 * <ul>
 * <li>Java computes a (synthetic) wind field and streams it to the page ({@code setState("wind", ...)})</li>
 * <li>the page reports the wind under the mouse back to Java ({@code "probe"})</li>
 * <li>GraphicsView pans, zooms and rotates; the web layer follows exactly</li>
 * </ul>
 * See {@link WindOverlayExampleGL} for the same example rendered with the OpenGL backend.
 */
public class WindOverlayExample {

	public static void main(final String[] args) throws IOException {
		final GraphicsScene scene = new GraphicsScene();
		show(new GraphicsView(scene), "WindOverlayExample");
	}

	/** Fills the scene of the view and shows it in a frame. */
	static void show(final GraphicsView view, final String title) throws IOException {
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());

		addOsmTiles(view);

		// web layer between the tiles and the native markers; the page is served from the class path
		final IResourceResolver resolver = ResourceResolvers.classpath("/examples/", "de/sos/gvc/web/examples/", null);
		final WebLayerItem wind = WebLayerItem.builder(view).mapper(IViewportMapper.WEB_MERCATOR).resolver(resolver)
				.url(IResourceResolver.ORIGIN + "/examples/wind.html").overscan(48).build();
		wind.setZOrder(0);
		wind.setInteractionMode(InteractionMode.HOVER); // the page sees the mouse, dragging still pans the view
		view.getScene().addItem(wind);
		addCities(view.getScene());
		startWindModel(wind);

		GeoUtils.setViewCenter(view, new LatLonPoint(56.0, 6.0));
		view.setScale(2500);

		final JFrame frame = new JFrame(title + (RenderBackends.isSpriteCaching(view) ? " (OpenGL)" : " (Java2D)"));
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.setLayout(new BorderLayout());
		frame.add(view.getComponent(), BorderLayout.CENTER);
		frame.add(createControls(view, wind), BorderLayout.NORTH);
		frame.add(createStatusBar(wind), BorderLayout.SOUTH);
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

	/** Java -> JS: a new wind field every 2 seconds (a cyclone travelling east). */
	private static void startWindModel(final WebLayerItem wind) {
		final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
			final Thread t = new Thread(r, "wind-model");
			t.setDaemon(true);
			return t;
		});
		final long t0 = System.currentTimeMillis();
		timer.scheduleAtFixedRate(() -> wind.getPage().getBridge().setState("wind", windField((System.currentTimeMillis() - t0) / 1000.0)), 0, 2,
				TimeUnit.SECONDS);
	}

	private static JPanel createControls(final GraphicsView view, final WebLayerItem wind) {
		final JPanel	controls	= new JPanel(new FlowLayout(FlowLayout.LEFT));
		final JSlider	count		= new JSlider(500, 15000, 5000);
		final JSlider	rotation	= new JSlider(-180, 180, 0);
		count.addChangeListener(e -> wind.getPage().getBridge().setState("settings", Json.obj("count", count.getValue())));
		rotation.addChangeListener(e -> view.setRotation(rotation.getValue()));
		controls.add(new JLabel("particles"));
		controls.add(count);
		controls.add(new JLabel("view rotation"));
		controls.add(rotation);
		return controls;
	}

	/** JS -> Java: the page reports the wind under the mouse. */
	private static JLabel createStatusBar(final WebLayerItem wind) {
		final JLabel status = new JLabel(" Move the mouse over the map ...");
		wind.getPage().getBridge().subscribe("probe", data -> SwingUtilities.invokeLater(() -> {
			if (data instanceof Map) {
				final double u = Json.getDouble(data, 0, "u"), v = Json.getDouble(data, 0, "v");
				status.setText(String.format(" lat %.3f  lon %.3f   wind %.1f m/s from %03.0f°   |   web fps %.0f", Json.getDouble(data, 0, "lat"),
						Json.getDouble(data, 0, "lon"), Math.hypot(u, v), (Math.toDegrees(Math.atan2(-u, -v)) + 360) % 360,
						wind.getPage().getStatistics().getFps()));
			} else {
				status.setText(" outside of the wind field");
			}
		}));
		return status;
	}

	private static void addCities(final GraphicsScene scene) {
		final Object[][] cities = { { "Bremerhaven", 53.5396, 8.5809 }, { "Hamburg", 53.5511, 9.9937 }, { "Oslo", 59.9139, 10.7522 },
				{ "Aberdeen", 57.1497, -2.0943 }, { "Amsterdam", 52.3676, 4.9041 }, { "Copenhagen", 55.6761, 12.5683 } };
		for (final Object[] c : cities) {
			final GraphicsItem	dot		= new GraphicsItem(new Ellipse2D.Double(-4, -4, 8, 8));
			final DrawableStyle	style	= new DrawableStyle();
			style.setFillPaint(new Color(20, 20, 20));
			style.setLinePaint(Color.WHITE);
			dot.setStyle(style);
			dot.setZOrder(200);
			dot.setScale(2500); // pixel sized at the start zoom
			final Point2D.Double xy = GeoUtils.getXY((Double) c[1], (Double) c[2]);
			dot.setCenter(xy.x, xy.y);

			final GraphicsItem	label		= GraphicsItem.createFromText((String) c[0]);
			final DrawableStyle	labelStyle	= new DrawableStyle();
			labelStyle.setLinePaint(new Color(20, 20, 20));
			labelStyle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
			label.setStyle(labelStyle);
			label.setCenter(0, 14);
			dot.addItem(label);
			scene.addItem(dot);
		}
	}

	/**
	 * Synthetic wind field on a 0.5 degree grid: westerly flow and a cyclone travelling east. Real
	 * applications would read e.g. GRIB or NetCDF forecasts here.
	 */
	static Map<String, Object> windField(final double t) {
		final double		lon0	= -20, lat0 = 40, step = 0.5;
		final int			nx		= 101, ny = 61;
		final double		cLon	= -8 + t * 0.05 % 30, cLat = 58 + 2 * Math.sin(t * 0.02);
		final List<Double>	u		= new ArrayList<>(nx * ny), v = new ArrayList<>(nx * ny);
		for (int j = 0; j < ny; j++) {
			for (int i = 0; i < nx; i++) {
				final double	lon			= lon0 + i * step, lat = lat0 + j * step;
				final double	dx			= (lon - cLon) * Math.cos(Math.toRadians(lat)), dy = lat - cLat;
				final double	r			= Math.hypot(dx, dy) + 1e-6;
				final double	vortex		= 22 * (r < 3 ? r / 3 : Math.exp(-(r - 3) / 4)); // Rankine like profile
				final double	westerly	= 9 * Math.exp(-Math.pow((lat - 52) / 7, 2));
				u.add(Math.round((westerly - vortex * dy / r) * 100) / 100.0);
				v.add(Math.round((vortex * dx / r + 2 * Math.sin(lon / 6)) * 100) / 100.0);
			}
		}
		return Json.obj("lon0", lon0, "lat0", lat0, "dlon", step, "dlat", step, "nx", nx, "ny", ny, "u", u, "v", v);
	}
}
