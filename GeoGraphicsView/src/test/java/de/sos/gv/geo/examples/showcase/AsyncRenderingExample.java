package de.sos.gv.geo.examples.showcase;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;

/**
 * Best practice for many moving items: keep the drawing away from the Event Dispatch Thread (EDT).
 * <ul>
 * <li>an {@code ImageRenderTarget} paints into an image, on the repaint thread of GraphicsView.
 * The EDT only copies that image to the screen</li>
 * <li>the items are moved by an own worker thread</li>
 * <li>many changes are collected into one repaint, limited by {@code setMaximumFPS}</li>
 * </ul>
 * Note: moving items from another thread works with the default storage of a {@link GraphicsScene},
 * a frame may then show a mix of old and new positions. Do not add or remove items this way if you
 * use a different storage, e.g. the QuadTreeStorage.
 */
public class AsyncRenderingExample {

	/** A ship with its own speed in meters per step. */
	static final class Vessel {
		final GraphicsItem	item;
		final double		speed;

		Vessel(final GraphicsItem item, final double speed) {
			this.item = item;
			this.speed = speed;
		}

		void move() {
			// ships that leave the area come back on the other side
			final double x = (item.getCenterX() + speed + 9000 + 18000) % 18000 - 9000;
			item.setCenter(x, item.getCenterY());
		}
	}

	/** Fills the scene with a chart and the given number of ships on the river. */
	public static List<Vessel> createTraffic(final GraphicsScene scene, final int count) {
		Harbour.addChart(scene);
		final Random		random	= new Random(1);
		final List<Vessel>	fleet	= new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			final double		y			= -800 + random.nextInt(1300);
			final boolean		eastbound	= y < -150; // keep to the right
			final GraphicsItem	ship		= Harbour.ship(random.nextInt(18000) - 9000, y, eastbound ? 90 : 270,
					Harbour.SHIPS[i % Harbour.SHIPS.length]);
			scene.addItem(ship);
			fleet.add(new Vessel(ship, (eastbound ? 1 : -1) * (2 + random.nextDouble() * 8)));
		}
		return fleet;
	}

	public static void main(final String[] args) {
		final GraphicsScene	scene	= new GraphicsScene();
		final List<Vessel>	fleet	= createTraffic(scene, 1000);

		// "true": the target provides a component that shows the image
		final GraphicsView view = new GraphicsView(scene, new BufferedImageRenderTarget(true));
		view.setMaximumFPS(30);
		view.setScale(6);
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());

		SwingUtilities.invokeLater(() -> Harbour.show("Drawing beside the EDT", view.getComponent(), 1400, 850));

		final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
		worker.scheduleAtFixedRate(() -> fleet.forEach(Vessel::move), 0, 40, TimeUnit.MILLISECONDS);
	}
}
