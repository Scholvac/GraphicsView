package de.sos.gv.geo.examples.showcase;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

import de.sos.gv.geo.tiles.TileHandler;
import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.SelectionHandler;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;

/**
 * Renders the images of the README from the showcase examples, without opening a window.
 * Run it from the root directory of the project; the images are written to doc/images/showcase.
 */
public class ShowcaseImages {

	private static final File DIR = new File("doc/images/showcase");

	public static void main(final String[] args) throws Exception {
		DIR.mkdirs();
		harbourMap();
		oneSceneManyViews();
		scaleCorrection();
		interaction();
		movingShips();
		System.exit(0); // the tile and repaint threads would keep the VM alive
	}

	/** A render target without component. */
	private static BufferedImageRenderTarget target(final int width, final int height) {
		return new BufferedImageRenderTarget(width, height, false);
	}

	/** Paints the view now, on the calling thread, and returns a copy of the result. */
	private static BufferedImage render(final GraphicsView view) {
		view.enableRepaintTrigger(false); // we decide when to paint
		view.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		view.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		final BufferedImageRenderTarget target = (BufferedImageRenderTarget) view.getRenderTarget();
		target.setClearColor(Harbour.WATER);
		target.requestRepaint();
		final BufferedImage copy = new BufferedImage(target.getWidth(), target.getHeight(), BufferedImage.TYPE_INT_RGB);
		copy.getGraphics().drawImage(target.getImage(), 0, 0, null);
		return copy;
	}

	private static void harbourMap() throws IOException {
		final GraphicsView	view	= new GraphicsView(new GraphicsScene(), target(1600, 800));
		final TileHandler	map		= HarbourMapExample.addMap(view);
		map.waitForAllTiles(30, TimeUnit.SECONDS);
		final SelectionHandler selection = new SelectionHandler();
		view.addHandler(selection);
		final GraphicsItem own = HarbourMapExample.createContent(view);
		render(view); // the first frame loads the tiles
		click(view, selection, own);
		final BufferedImage image = render(view);
		if (!map.isComplete())
			System.err.println("harbour-map: not all tiles could be loaded");
		caption(image, "© OpenStreetMap contributors", image.getWidth() - 250, image.getHeight() - 10, 13);
		write(image, "harbour-map.png");
	}

	private static void oneSceneManyViews() throws IOException {
		final OneSceneManyViewsExample.Model model = new OneSceneManyViewsExample.Model(target(1056, 800), target(536, 396), target(536, 396));
		model.updateFrame();
		final BufferedImage image = compose(1600, 800);
		draw(image, render(model.main), 0, 0);
		draw(image, render(model.overview), 1064, 0);
		draw(image, render(model.bridge), 1064, 404);
		caption(image, "main view", 16, 30, 20);
		caption(image, "overview", 1080, 30, 20);
		caption(image, "heading up", 1080, 434, 20);
		write(image, "one-scene-many-views.png");
	}

	private static void scaleCorrection() throws IOException {
		final GraphicsView[]	views	= ScaleCorrectionExample.createViews(target(796, 500), target(796, 500));
		final BufferedImage		image	= compose(1600, 500);
		draw(image, render(views[0]), 0, 0);
		draw(image, render(views[1]), 804, 0);
		caption(image, "equator", 16, 32, 22);
		caption(image, "70° north", 820, 32, 22);
		caption(image, "red: GraphicsItem    green: GeoGraphicsItem    both 300 m, same zoom", 16, 484, 18);
		write(image, "scale-correction.png");
	}

	/** Drives the real selection handler with mouse events and records the result. */
	private static void interaction() throws IOException {
		final BufferedImageRenderTarget	target	= new BufferedImageRenderTarget(900, 560, true); // needs a component for events
		final GraphicsView				view	= InteractionExample.createView(new GraphicsView(new GraphicsScene(), target));
		final List<BufferedImage>		frames	= new ArrayList<>();
		render(view);
		repeat(frames, view, 5);

		final GraphicsItem ship = view.getScene().getItems(view.getVisibleSceneRect(), null).stream()
				.filter(i -> i.getCenterX() == -300 && i.getCenterY() == -330).findFirst().get();
		final Point2D start = view.getPositionInComponent(ship.getSceneLocation());
		mouse(view, MouseEvent.MOUSE_CLICKED, start, start);
		repeat(frames, view, 5);
		// move
		drag(view, frames, start, new Point2D.Double(start.getX() + 120, start.getY() - 150), 14);
		repeat(frames, view, 5);
		// rotate: the rotate handle is located in front of the bow
		final Point2D handle = view.getPositionInComponent(ship.getWorldTransform().transform(
				new Point2D.Double(0, ship.getBoundingBox().getHeight() * 0.7), null));
		drag(view, frames, handle, new Point2D.Double(handle.getX() + 200, handle.getY()), 14);
		repeat(frames, view, 10);
		writeGif(frames, 90, "interaction.gif");
	}

	private static void movingShips() throws IOException {
		final GraphicsScene							scene	= new GraphicsScene();
		final List<AsyncRenderingExample.Vessel>	fleet	= AsyncRenderingExample.createTraffic(scene, 1000);
		final GraphicsView							view	= new GraphicsView(scene, target(900, 560));
		view.setScale(6);
		final List<BufferedImage> frames = new ArrayList<>();
		for (int i = 0; i < 24; i++) {
			frames.add(render(view));
			for (int step = 0; step < 4; step++)
				fleet.forEach(AsyncRenderingExample.Vessel::move);
		}
		writeGif(frames, 100, "moving-ships.gif");
	}

	private static void click(final GraphicsView view, final SelectionHandler selection, final GraphicsItem item) {
		final Point2D p = view.getPositionInComponent(item.getSceneLocation());
		selection.mouseClicked(new MouseEvent(new javax.swing.JPanel(), MouseEvent.MOUSE_CLICKED, 0, 0, (int) p.getX(), (int) p.getY(), 1, false));
	}

	/**
	 * Sends a mouse event to the component of the view. The component is not visible, therefore the
	 * handlers see (0,0) as screen position of a press. The screen position of the following events
	 * is given relative to the press, to keep both consistent (the rotation depends on it).
	 */
	private static void mouse(final GraphicsView view, final int type, final Point2D p, final Point2D pressed) {
		final Component	component	= view.getComponent();
		final int		modifiers	= type == MouseEvent.MOUSE_DRAGGED ? InputEvent.BUTTON1_DOWN_MASK : 0;
		component.dispatchEvent(new MouseEvent(component, type, System.currentTimeMillis(), modifiers, (int) p.getX(), (int) p.getY(),
				(int) (p.getX() - pressed.getX()), (int) (p.getY() - pressed.getY()), 1, false, MouseEvent.BUTTON1));
	}

	private static void drag(final GraphicsView view, final List<BufferedImage> frames, final Point2D from, final Point2D to, final int steps) {
		mouse(view, MouseEvent.MOUSE_MOVED, from, from);
		mouse(view, MouseEvent.MOUSE_PRESSED, from, from);
		Point2D p = from;
		for (int i = 1; i <= steps; i++) {
			p = new Point2D.Double(from.getX() + (to.getX() - from.getX()) * i / steps, from.getY() + (to.getY() - from.getY()) * i / steps);
			mouse(view, MouseEvent.MOUSE_DRAGGED, p, from);
			frames.add(withCursor(render(view), p));
		}
		mouse(view, MouseEvent.MOUSE_RELEASED, p, from);
	}

	private static void repeat(final List<BufferedImage> frames, final GraphicsView view, final int count) {
		final BufferedImage image = render(view);
		for (int i = 0; i < count; i++)
			frames.add(image);
	}

	private static BufferedImage withCursor(final BufferedImage image, final Point2D p) {
		final Graphics2D g = image.createGraphics();
		g.translate(p.getX(), p.getY());
		final Polygon arrow = new Polygon(new int[] { 0, 0, 5, 9, 12, 8, 14 }, new int[] { 0, 19, 15, 23, 21, 14, 14 }, 7);
		g.setColor(Color.WHITE);
		g.fill(arrow);
		g.setColor(Color.BLACK);
		g.draw(arrow);
		g.dispose();
		return image;
	}

	/** An empty white image, the parts are separated by the white background. */
	private static BufferedImage compose(final int width, final int height) {
		final BufferedImage	image	= new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		final Graphics2D	g		= image.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, width, height);
		g.dispose();
		return image;
	}

	private static void draw(final BufferedImage target, final BufferedImage part, final int x, final int y) {
		final Graphics2D g = target.createGraphics();
		g.drawImage(part, x, y, null);
		g.dispose();
	}

	private static void caption(final BufferedImage image, final String text, final int x, final int y, final int size) {
		final Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, size));
		g.setColor(new Color(255, 255, 255, 220));
		g.fillRect(x - 8, y - size - 4, g.getFontMetrics().stringWidth(text) + 16, size + 12);
		g.setColor(Harbour.TEXT);
		g.drawString(text, x, y);
		g.dispose();
	}

	private static void write(final BufferedImage image, final String name) throws IOException {
		ImageIO.write(image, "png", new File(DIR, name));
		System.out.println("written " + name);
	}

	/** Writes an endlessly repeating GIF. */
	private static void writeGif(final List<BufferedImage> frames, final int delayMillis, final String name) throws IOException {
		final ImageWriter	writer	= ImageIO.getImageWritersByFormatName("gif").next();
		final File			file	= new File(DIR, name);
		file.delete();
		try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
			writer.setOutput(out);
			writer.prepareWriteSequence(null);
			for (final BufferedImage frame : frames) {
				final IIOMetadata		meta	= writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame), null);
				final String			format	= meta.getNativeMetadataFormatName();
				final IIOMetadataNode	root	= (IIOMetadataNode) meta.getAsTree(format);

				final IIOMetadataNode control = new IIOMetadataNode("GraphicControlExtension");
				control.setAttribute("disposalMethod", "none");
				control.setAttribute("userInputFlag", "FALSE");
				control.setAttribute("transparentColorFlag", "FALSE");
				control.setAttribute("delayTime", Integer.toString(delayMillis / 10));
				control.setAttribute("transparentColorIndex", "0");
				root.appendChild(control);

				final IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
				loop.setAttribute("applicationID", "NETSCAPE");
				loop.setAttribute("authenticationCode", "2.0");
				loop.setUserObject(new byte[] { 1, 0, 0 });
				final IIOMetadataNode extensions = new IIOMetadataNode("ApplicationExtensions");
				extensions.appendChild(loop);
				root.appendChild(extensions);

				meta.setFromTree(format, root);
				writer.writeToSequence(new IIOImage(frame, null, meta), null);
			}
			writer.endWriteSequence();
		}
		System.out.println("written " + name);
	}
}
