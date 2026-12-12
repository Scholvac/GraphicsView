package de.sos.gv.geo.examples.showcase;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GridLayout;
import java.awt.geom.Point2D;

import javax.swing.JPanel;

import de.sos.gv.geo.GeoGraphicsItem;
import de.sos.gv.geo.GeoUtils;
import de.sos.gv.geo.LatLonPoint;
import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.rt.IRenderTarget;
import de.sos.gvc.rt.JPanelRenderTarget;
import de.sos.gvc.styles.DrawableStyle;

/**
 * Best practice for maps: use a {@link GeoGraphicsItem} for everything that has a size in meters.
 * <p>
 * Map tiles use the Web Mercator projection, which stretches the world towards the poles. The red
 * outline is a normal item of 300 m length, the green one a GeoGraphicsItem with the same shape. At
 * the equator both are equal, at 70&deg; north only the green one still has the size of a 300 m
 * ship on the map.
 */
public class ScaleCorrectionExample {

	/** Adds both kinds of items at the given latitude. */
	private static Point2D addShips(final GraphicsScene scene, final double lat) {
		final Point2D position = GeoUtils.getXY(new LatLonPoint(lat, 8.0));

		final GraphicsItem corrected = new GeoGraphicsItem(Harbour.shipShape(300));
		corrected.setStyle(new DrawableStyle("corrected", new Color(0x0F6B57), new BasicStroke(3), new Color(0x8FD3C1)));
		corrected.setCenter(position);
		corrected.setZOrder(1);
		scene.addItem(corrected);

		final GraphicsItem plain = new GraphicsItem(Harbour.shipShape(300));
		plain.setStyle(new DrawableStyle("plain", new Color(0xD7263D), new BasicStroke(5), null));
		plain.setCenter(position);
		plain.setZOrder(2); // drawn above the corrected item
		scene.addItem(plain);
		return position;
	}

	/** One scene, two views with the same zoom: one at the equator, one in the north. */
	public static GraphicsView[] createViews(final IRenderTarget left, final IRenderTarget right) {
		final GraphicsScene		scene	= new GraphicsScene();
		final GraphicsView[]	views	= { new GraphicsView(scene, left), new GraphicsView(scene, right) };
		final double[]			lats	= { 0, 70 };
		for (int i = 0; i < 2; i++) {
			final Point2D position = addShips(scene, lats[i]);
			views[i].setScale(2.2);
			views[i].setCenter(position.getX(), -position.getY()); // the view stores y negated
		}
		return views;
	}

	public static void main(final String[] args) {
		final GraphicsView[]	views	= createViews(new JPanelRenderTarget(), new JPanelRenderTarget());
		final JPanel			content	= new JPanel(new GridLayout(1, 2, 4, 0));
		for (final GraphicsView view : views) {
			view.addHandler(new DefaultViewDragHandler());
			content.add(view.getComponent());
		}
		Harbour.show("Equator (left) and 70 degree north (right)", content, 1200, 800);
	}
}
