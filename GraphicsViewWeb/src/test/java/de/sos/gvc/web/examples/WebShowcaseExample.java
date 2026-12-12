package de.sos.gvc.web.examples;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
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
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebEngines;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.items.WebLayerItem;
import de.sos.gvc.web.items.WebPanelItem;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;
import de.sos.gvc.web.sync.IViewportMapper;

/**
 * Best practice for mixing native and web content in one scene, from bottom to top:
 * <ul>
 * <li>native map tiles</li>
 * <li>a transparent web layer with an animated wind field ({@link WebLayerItem})</li>
 * <li>native ships, each with an HTML card as child ({@link WebPanelItem})</li>
 * </ul>
 * Start without arguments to open a window. With the argument {@code image} the picture of the
 * README is written to doc/images/showcase (run it from the root directory of the project).
 * <p>
 * Map data: &copy; OpenStreetMap contributors.
 */
public class WebShowcaseExample {

	private static final double						SCALE		= 1500; // meters per pixel
	private static final IResourceResolver	RESOLVER	= ResourceResolvers.classpath("/examples/", "de/sos/gvc/web/examples/", null);

	private static void createContent(final GraphicsView view) throws IOException {
		addMap(view);
		addWind(view);
		addShip(view.getScene(), "Nordlicht", 54.6, 5.6, 110, 12.4);
		addShip(view.getScene(), "Seeadler", 55.6, 7.2, 200, 17.8);
		addShip(view.getScene(), "Polarstern", 54.0, 7.0, 80, 8.1);
		view.setScale(SCALE);
		GeoUtils.setViewCenter(view, new LatLonPoint(54.8, 6.8));
	}

	private static void addMap(final GraphicsView view) throws IOException {
		final TileChainImageProvider	tiles	= TileChainImageProvider.build(TileChainImageProvider.OSM_URL, 50, SizeUnit.MegaByte,
				new File("./.cache"), 200, SizeUnit.MegaByte);
		final TileFactory				factory	= new TileFactory(tiles);
		factory.setZOrder(-1000);
		view.addHandler(new TileHandler(factory));
	}

	/** Java -> web: the page gets the wind field as data and draws it. */
	private static void addWind(final GraphicsView view) throws IOException {
		final WebLayerItem wind = WebLayerItem.builder(view).mapper(IViewportMapper.WEB_MERCATOR).resolver(RESOLVER)
				.url(IResourceResolver.ORIGIN + "/examples/wind.html").build();
		wind.setZOrder(0);
		wind.getPage().getBridge().setState("wind", WindOverlayExample.windField(0));
		view.getScene().addItem(wind);
	}

	private static void addShip(final GraphicsScene scene, final String name, final double lat, final double lon, final double heading,
			final double speed) throws IOException {
		final Path2D.Double shape = new Path2D.Double(); // size in pixels
		shape.moveTo(0, 16);
		shape.lineTo(8, 6);
		shape.lineTo(8, -16);
		shape.lineTo(-8, -16);
		shape.lineTo(-8, 6);
		shape.closePath();
		final GraphicsItem ship = new GraphicsItem(shape);
		ship.setStyle(new DrawableStyle("ship", Color.WHITE, new BasicStroke(2), new Color(0x1F3347)));
		final Point2D position = GeoUtils.getXY(new LatLonPoint(lat, lon));
		ship.setCenter(position);
		ship.setScale(SCALE); // keeps the size in pixels at the start zoom
		ship.setRotation(-heading);
		ship.setZOrder(10);
		scene.addItem(ship);
		addCard(scene, name, position, speed);
	}

	/** An HTML card above the ship, in constant screen size. */
	private static void addCard(final GraphicsScene scene, final String name, final Point2D ship, final double speed) throws IOException {
		final IWebPage page = WebEngines.getDefault().createPage(WebPageOptions.builder().size(180, 62).resolver(RESOLVER).build());
		page.navigate(IResourceResolver.ORIGIN + "/examples/card.html");
		page.getBridge().setState("vessel", Json.obj("name", name, "speed", speed, "history",
				Arrays.asList(speed * 0.4, speed * 0.55, speed * 0.5, speed * 0.75, speed * 0.7, speed * 0.9, speed * 0.85, speed)));
		final WebPanelItem card = new WebPanelItem(page, true, 1.0);
		card.setCenter(ship.getX(), ship.getY() + 60 * SCALE);
		card.setZOrder(20);
		scene.addItem(card);
	}

	public static void main(final String[] args) throws Exception {
		if (args.length > 0) {
			writeImage(new File("doc/images/showcase/web-and-native.png"));
			return;
		}
		final GraphicsView view = new GraphicsView(new GraphicsScene());
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());
		createContent(view);

		final JFrame frame = new JFrame("Native and web content in one scene");
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.add(view.getComponent());
		frame.setSize(1400, 850);
		frame.setVisible(true);
	}

	/** Renders without a window. The pages need some seconds to load and to animate. */
	private static void writeImage(final File file) throws Exception {
		final BufferedImageRenderTarget	target	= new BufferedImageRenderTarget(1600, 800, false);
		final GraphicsView				view	= new GraphicsView(new GraphicsScene(), target);
		view.enableRepaintTrigger(false);
		createContent(view);
		for (int i = 0; i < 80; i++) {
			target.requestRepaint();
			Thread.sleep(100);
		}
		final BufferedImage image = target.getImage();
		final Graphics2D g = image.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(image.getWidth() - 200, image.getHeight() - 22, 200, 22);
		g.setColor(Color.BLACK);
		g.drawString("© OpenStreetMap contributors", image.getWidth() - 190, image.getHeight() - 7);
		g.dispose();
		file.getParentFile().mkdirs();
		ImageIO.write(image, "png", file);
		System.exit(0); // the browser and tile threads would keep the VM alive
	}
}
