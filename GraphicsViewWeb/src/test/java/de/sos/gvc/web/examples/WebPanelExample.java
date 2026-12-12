package de.sos.gvc.web.examples;

import java.awt.Color;
import java.awt.geom.Ellipse2D;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.WindowConstants;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.styles.DrawableStyle;
import de.sos.gvc.handler.DefaultViewDragHandler;
import de.sos.gvc.handler.MouseDelegateHandler;
import de.sos.gvc.web.engine.IWebEngine;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebEngines;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.items.InteractionMode;
import de.sos.gvc.web.items.WebPanelItem;
import de.sos.gvc.web.json.Json;
import de.sos.gvc.web.resource.IResourceResolver;
import de.sos.gvc.web.resource.ResourceResolvers;

/**
 * Web pages as ordinary scene items (no map library involved):
 * <ul>
 * <li>an HTML/SVG info card is a <b>child</b> of every native vessel item - it moves with its
 * parent and keeps its on-screen size ({@link WebPanelItem.SizeMode#SCREEN});</li>
 * <li>an interactive dashboard (sliders, buttons) lives in the scene with a fixed scene size and
 * receives mouse and keyboard input ({@link InteractionMode#FULL}); its sliders change the
 * speed of the native items through {@code gvw.call("setSpeed", ...)}.</li>
 * </ul>
 */
public class WebPanelExample {

	/** a native item moving on a circle, with a web card attached */
	static final class Vessel {
		final String		mName;
		final GraphicsItem	mItem;
		final double		mRadius;
		final List<Double>	mHistory	= new ArrayList<>();
		volatile double		mSpeed;
		double				mAngle;
		IWebPage			mCard;

		Vessel(final String name, final double speed, final double radius, final Color color) {
			mName = name;
			mSpeed = speed;
			mRadius = radius;
			mItem = new GraphicsItem(new Ellipse2D.Double(-6, -6, 12, 12));
			final DrawableStyle style = new DrawableStyle();
			style.setFillPaint(color);
			style.setLinePaint(Color.BLACK);
			mItem.setStyle(style);
			mItem.setZOrder(100);
		}
	}

	public static void main(final String[] args) throws Exception {
		final GraphicsScene	scene	= new GraphicsScene();
		final GraphicsView	view	= new GraphicsView(scene);
		view.addHandler(new MouseDelegateHandler());
		view.addHandler(new DefaultViewDragHandler());
		final IWebEngine		engine		= WebEngines.getDefault();
		final IResourceResolver	resolver	= ResourceResolvers.classpath("/examples/", "de/sos/gvc/web/examples/", null);
		scene.addItem(createBasin());

		final Vessel[] fleet = { new Vessel("Nordlicht", 12, 140, new Color(0xE63946)), new Vessel("Seeadler", 18, 230, new Color(0x2A9D8F)),
				new Vessel("Polarstern", 8, 320, new Color(0xF4A261)) };
		for (final Vessel v : fleet) {
			scene.addItem(v.mItem);
			// HTML card as CHILD of the native item, positioned in the local coordinates of the item
			v.mCard = engine.createPage(WebPageOptions.builder().size(180, 62).resolver(resolver).build());
			v.mCard.navigate(IResourceResolver.ORIGIN + "/examples/card.html");
			final WebPanelItem card = new WebPanelItem(v.mCard, true, 1.0);
			card.setCenter(100, 40);
			v.mItem.addItem(card);
		}
		final IWebPage dashboard = createDashboard(view, engine, resolver, fleet);
		startSimulation(fleet, dashboard);

		view.setScale(1.0);
		view.setCenter(60, -40);
		final JFrame frame = new JFrame("WebPanelExample");
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.add(view.getComponent());
		frame.setSize(1100, 800);
		frame.setVisible(true);
	}

	private static GraphicsItem createBasin() {
		final GraphicsItem	basin	= new GraphicsItem(new Ellipse2D.Double(-420, -420, 840, 840));
		final DrawableStyle	style	= new DrawableStyle();
		style.setFillPaint(new Color(0xD6E8F5));
		style.setLinePaint(new Color(0x5A7A99));
		basin.setStyle(style);
		basin.setZOrder(-10);
		return basin;
	}

	/** interactive dashboard in the scene (fixed scene size, receives all input) */
	private static IWebPage createDashboard(final GraphicsView view, final IWebEngine engine, final IResourceResolver resolver, final Vessel[] fleet) {
		final IWebPage page = engine.createPage(WebPageOptions.builder().size(360, 170).resolver(resolver).build());
		page.getBridge().registerFunction("setSpeed", args -> {
			fleet[((Number) args.get(0)).intValue()].mSpeed = ((Number) args.get(1)).doubleValue();
			return null;
		});
		page.getBridge().registerFunction("focus", args -> {
			final GraphicsItem item = fleet[((Number) args.get(0)).intValue()].mItem;
			view.setCenter(item.getCenterX(), -item.getCenterY()); // GraphicsView stores the center y negated
			return null;
		});
		page.navigate(IResourceResolver.ORIGIN + "/examples/dashboard.html");
		final WebPanelItem panel = new WebPanelItem(page, true, 360, 170);
		panel.setCenter(330, 330);
		panel.setInteractionMode(InteractionMode.FULL);
		panel.setZOrder(200);
		view.getScene().addItem(panel);
		return page;
	}

	/** Java drives the native items and streams their state into the pages */
	private static void startSimulation(final Vessel[] fleet, final IWebPage dashboard) {
		final long[] tick = { 0 };
		Executors.newSingleThreadScheduledExecutor(r -> {
			final Thread t = new Thread(r, "simulation");
			t.setDaemon(true);
			return t;
		}).scheduleAtFixedRate(() -> {
			final boolean		publish	= tick[0]++ % 25 == 0;
			final List<Object>	state	= new ArrayList<>();
			for (final Vessel v : fleet) {
				v.mAngle += v.mSpeed * 0.18 / v.mRadius;
				v.mItem.setCenter(Math.cos(v.mAngle) * v.mRadius, Math.sin(v.mAngle) * v.mRadius);
				if (publish) {
					v.mHistory.add(v.mSpeed);
					if (v.mHistory.size() > 30)
						v.mHistory.remove(0);
					v.mCard.getBridge().setState("vessel", Json.obj("name", v.mName, "speed", v.mSpeed, "history", new ArrayList<>(v.mHistory)));
				}
				state.add(Json.obj("name", v.mName, "speed", v.mSpeed));
			}
			if (publish)
				dashboard.getBridge().setState("fleet", state);
		}, 0, 40, TimeUnit.MILLISECONDS);
	}
}
