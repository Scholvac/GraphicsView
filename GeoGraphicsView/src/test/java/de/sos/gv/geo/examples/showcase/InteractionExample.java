package de.sos.gv.geo.examples.showcase;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.handler.SelectionHandler;
import de.sos.gvc.handler.selection.BoundingBoxSelectionItem;

/**
 * Best practice for interaction: items are selected, moved, rotated and scaled by the
 * {@link SelectionHandler}. An operation is only offered if a callback for it is registered - the
 * callback is the place to write the change back into the item and into your own data model.
 * <p>
 * The handler can be adapted: this example turns the direction of the rotation around, so that
 * dragging the rotate handle to the right turns the item clockwise.
 */
public class InteractionExample {

	/** The selection frame of the library, with a mirrored rotation. */
	static class ClockwiseSelectionItem extends BoundingBoxSelectionItem {
		/** true while the frame takes over the rotation of the selected item */
		private boolean mFollowsItem;

		ClockwiseSelectionItem(final SelectionHandler handler) {
			super(handler);
		}

		@Override
		public void setSceneRotation(final double degrees) {
			mFollowsItem = true;
			super.setSceneRotation(degrees);
			mFollowsItem = false;
		}

		@Override
		public void setRotation(final double degrees) {
			// while dragging: apply the change in the opposite direction
			super.setRotation(mFollowsItem ? degrees : 2 * getRotation() - degrees);
		}
	}

	/** A SelectionHandler that uses the frame above. */
	static class ClockwiseSelectionHandler extends SelectionHandler {
		@Override
		protected GraphicsItem getSelectionMarker(final GraphicsItem item) {
			final ClockwiseSelectionItem marker = new ClockwiseSelectionItem(this);
			marker.setSelectedItem(item);
			return marker;
		}
	}

	public static GraphicsView createView(final GraphicsView view) {
		Harbour.addChart(view.getScene());
		Harbour.addShips(view.getScene());

		final SelectionHandler selection = new ClockwiseSelectionHandler();
		selection.addMoveCallback(event -> event.items.get(0).setSceneLocation(event.newSceneLocations.get(0)));
		selection.addRotationCallback(event -> event.items.get(0).setRotation(event.endAngles.get(0)));
		selection.addScaleCallback(event -> {
			final double[] factor = event.getScaleFactors(0);
			event.items.get(0).setScale(factor[0], factor[1]);
		});

		view.addHandler(new MouseDelegateHandler()); // forwards mouse events to the items
		view.addHandler(new DefaultViewDragHandler()); // pan and zoom
		view.addHandler(selection);
		view.setScale(2.2);
		view.setCenter(0, 150);
		return view;
	}

	public static void main(final String[] args) {
		final GraphicsView view = createView(new GraphicsView(new GraphicsScene()));
		Harbour.show("Select, move, rotate, scale", view.getComponent(), 1100, 750);
	}
}
