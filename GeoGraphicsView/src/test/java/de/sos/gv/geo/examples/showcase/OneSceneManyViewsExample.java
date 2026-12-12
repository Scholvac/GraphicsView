package de.sos.gv.geo.examples.showcase;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.geom.Rectangle2D;

import javax.swing.JPanel;
import javax.swing.Timer;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.rt.IRenderTarget;
import de.sos.gvc.rt.JPanelRenderTarget;
import de.sos.gvc.styles.DrawableStyle;

/**
 * Best practice: ONE scene (the data), MANY views (the cameras).
 * <ul>
 * <li><b>main view</b>: north up, the user can pan, zoom and select</li>
 * <li><b>overview</b>: zoomed out, without labels, shows where the main view is looking</li>
 * <li><b>bridge view</b>: follows one ship and rotates with it ("heading up")</li>
 * </ul>
 * The ship is moved once, in the scene. All views repaint on their own - there is no code that
 * synchronizes them.
 */
public class OneSceneManyViewsExample {

	/** The scene and its three views. */
	public static class Model {
		public final GraphicsScene	scene	= new GraphicsScene();
		public final GraphicsItem	ownShip;
		public final GraphicsView	main, overview, bridge;
		/** Rectangle that shows the area of the main view - only the overview draws it */
		private final GraphicsItem	mFrame	= new GraphicsItem(new Rectangle2D.Double(-0.5, -0.5, 1, 1));

		/** The render targets decide where the views are painted to (window, image, ...). */
		public Model(final IRenderTarget mainTarget, final IRenderTarget overviewTarget, final IRenderTarget bridgeTarget) {
			Harbour.addChart(scene);
			ownShip = Harbour.addShips(scene).get(0);
			// the line width is scaled together with the item, hence the small value
			mFrame.setStyle(new DrawableStyle("frame", new Color(0xD7263D), new BasicStroke(0.008f), new Color(215, 38, 61, 35)));
			mFrame.setZOrder(30);
			mFrame.setSelectable(false);
			scene.addItem(mFrame);

			// scale = meters per pixel
			main = new GraphicsView(scene, mainTarget);
			main.setScale(2.6);
			main.setCenter(-400, 150);
			main.addItemFilter(item -> item != mFrame);

			overview = new GraphicsView(scene, overviewTarget);
			overview.setScale(12);
			overview.addItemFilter(item -> item.getZOrder() != 20); // no labels

			bridge = new GraphicsView(scene, bridgeTarget);
			bridge.setScale(2.2);
			bridge.addItemFilter(item -> item != mFrame && item.getZOrder() != 20);
			followShip();
		}

		/** Moves the ship a bit and lets the bridge view follow it. */
		public void step() {
			final double heading = Math.toRadians(-ownShip.getRotation());
			ownShip.setCenter(ownShip.getCenterX() + Math.sin(heading) * 4, ownShip.getCenterY() + Math.cos(heading) * 4);
			followShip();
		}

		private void followShip() {
			bridge.setRotation(ownShip.getRotation());
			bridge.setCenter(ownShip.getCenterX(), -ownShip.getCenterY()); // the view stores y negated
		}

		/** Call this whenever the main view may have been panned, zoomed or resized. */
		public void updateFrame() {
			final Rectangle2D area = main.getVisibleSceneRect();
			mFrame.setCenter(area.getCenterX(), area.getCenterY());
			mFrame.setScale(area.getWidth(), area.getHeight());
		}
	}

	public static void main(final String[] args) {
		final Model model = new Model(new JPanelRenderTarget(), new JPanelRenderTarget(), new JPanelRenderTarget());
		Harbour.addInteraction(model.main);

		final JPanel side = new JPanel(new GridLayout(2, 1, 0, 4));
		side.add(model.overview.getComponent());
		side.add(model.bridge.getComponent());
		side.setPreferredSize(new Dimension(450, 800));
		final JPanel content = new JPanel(new BorderLayout(4, 0));
		content.add(model.main.getComponent(), BorderLayout.CENTER);
		content.add(side, BorderLayout.EAST);
		Harbour.show("One scene, many views", content, 1500, 850);

		// a Swing timer, so that the scene is changed on the event dispatch thread
		new Timer(50, e -> {
			model.step();
			model.updateFrame();
		}).start();
	}
}
