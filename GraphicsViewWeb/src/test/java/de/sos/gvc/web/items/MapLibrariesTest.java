package de.sos.gvc.web.items;

import static de.sos.gvc.web.BrowserTestSupport.centroid;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import de.sos.gvc.TestGraphicsView;
import de.sos.gvc.rt.ImageRenderTarget.BufferedImageRenderTarget;
import de.sos.gvc.web.BrowserTestSupport;
import de.sos.gvc.web.engine.IWebPage;
import de.sos.gvc.web.engine.WebPageOptions;
import de.sos.gvc.web.resource.ResourceResolvers;
import de.sos.gvc.web.sync.IViewportMapper;
import de.sos.gvc.web.sync.WebMercatorViewportMapper;

/**
 * Alignment of real web map libraries with the GraphicsView scene: each library draws a red
 * point at a position and a blue one 1 km east; both must appear exactly where GraphicsView
 * projects these coordinates - for several zoom levels and view rotations.
 * <p>
 * Needs the libraries locally: {@code -Dgvw.vendor.dir=<dir>} with {@code maplibre/maplibre-gl.mjs}
 * (+ chunks), {@code ol/ol.js} and {@code deck/dist.min.js} (e.g. extracted from {@code npm pack}). Skipped otherwise.
 * </p>
 */
public class MapLibrariesTest {

	static final double LAT = 53.523495, LON = 8.641542;
	static final String CSS = "<style>html,body{margin:0;height:100%;overflow:hidden;background:transparent}#m{position:absolute;inset:0}</style>";

	static String points() {
		final double lon2 = WebMercatorViewportMapper.lon(WebMercatorViewportMapper.x(LON) + 1000);
		return "{type:'FeatureCollection',features:[{type:'Feature',properties:{color:'#ff0000'},geometry:{type:'Point',coordinates:[" + LON + "," + LAT
				+ "]}},{type:'Feature',properties:{color:'#0000ff'},geometry:{type:'Point',coordinates:[" + lon2 + "," + LAT + "]}}]}";
	}

	static final String MAPLIBRE = "<html><head>" + CSS + "</head><body><div id=m></div><script src='/gvw/adapters.js'></script><script type=module>"
			+ "import * as maplibregl from '/vendor/maplibre/maplibre-gl.mjs';"
			+ "const map=new maplibregl.Map({container:'m',attributionControl:false,fadeDuration:0,center:[0,0],zoom:1,style:{version:8,sources:{p:{type:'geojson',data:" + points()
			+ "}},layers:[{id:'c',type:'circle',source:'p',paint:{'circle-radius':12,'circle-color':['get','color']}}]}});"
			+ "map.on('load',()=>{gvw.adapters.maplibre(map);gvw.ready();});</script></body></html>";

	static final String OPENLAYERS = "<html><head>" + CSS + "<script src='/vendor/ol/ol.js'></script></head><body><div id=m></div><script src='/gvw/adapters.js'></script><script>"
			+ "const src=new ol.source.Vector({features:new ol.format.GeoJSON().readFeatures(" + points() + ",{featureProjection:'EPSG:3857'})});"
			+ "const layer=new ol.layer.Vector({source:src,style:f=>new ol.style.Style({image:new ol.style.Circle({radius:12,fill:new ol.style.Fill({color:f.get('color')})})})});"
			+ "const map=new ol.Map({target:'m',layers:[layer],controls:[],view:new ol.View({center:[0,0],zoom:2,constrainResolution:false,smoothResolutionConstraint:false,multiWorld:true})});"
			+ "gvw.adapters.openlayers(map);gvw.ready();</script></body></html>";

	static final String DECK = "<html><head>" + CSS + "<script src='/vendor/deck/dist.min.js'></script></head><body><script src='/gvw/adapters.js'></script><script>"
			+ "const d=new deck.Deck({parent:document.body,initialViewState:{longitude:0,latitude:0,zoom:1},controller:false,layers:[new deck.ScatterplotLayer({id:'s',data:"
			+ points() + ".features,getPosition:f=>f.geometry.coordinates,getFillColor:f=>f.properties.color==='#ff0000'?[255,0,0]:[0,0,255],radiusUnits:'pixels',getRadius:12})]});"
			+ "gvw.adapters.deck(d);gvw.ready();</script></body></html>";

	@Test
	public void maplibre() throws Exception { verify(MAPLIBRE, 0.5); }

	@Test
	public void openlayers() throws Exception { verify(OPENLAYERS, 1.0); } // OpenLayers snaps point symbols to whole pixels

	@Test
	public void deckgl() throws Exception { verify(DECK, 0.5); }

	private static void verify(final String html, final double tolerancePx) throws Exception {
		final String dir = System.getProperty("gvw.vendor.dir");
		assumeTrue(dir != null && Files.isDirectory(Path.of(dir)), "set -Dgvw.vendor.dir to run the map library tests");
		final TestGraphicsView	view	= BrowserTestSupport.createView(800, 600);
		final double			x		= WebMercatorViewportMapper.x(LON), y = WebMercatorViewportMapper.y(LAT);
		final IWebPage			page	= BrowserTestSupport.engine().createPage(WebPageOptions.builder().resolver(ResourceResolvers.directory("/vendor/", Path.of(dir))).build());
		try (WebLayerItem layer = new WebLayerItem(view, page, true, IViewportMapper.WEB_MERCATOR, 32, 1.0)) {
			view.getScene().addItem(layer);
			page.loadHtml(html).get(30, TimeUnit.SECONDS);
			BrowserTestSupport.awaitReady(page, 30000);
			final double[][] cameras = { { 300, -200, 15, 0 }, { 300, -200, 7, 35 }, { -500, 100, 30, -120 }, { 0, 0, 6, 90 } };
			for (final double[] c : cameras) {
				view.setCenter(x + c[0], -(y + c[1])); // GraphicsView stores the center y negated
				view.setScale(c[2]);
				view.setRotation(c[3]);
				final double deviation = awaitDeviation(view, x, y, tolerancePx);
				assertTrue(deviation < tolerancePx, "camera " + Arrays.toString(c) + ": deviation " + deviation + " px");
			}
		}
	}

	/** @return the larger deviation of the red and the blue point from their expected screen positions */
	private static double awaitDeviation(final TestGraphicsView view, final double x, final double y, final double tolerancePx) throws InterruptedException {
		final Point2D	red			= view.getPositionInComponent(new Point2D.Double(x, y));
		final Point2D	blue		= view.getPositionInComponent(new Point2D.Double(x + 1000, y));
		final double[]	deviation	= { Double.MAX_VALUE };
		BrowserTestSupport.renderUntil(view, 10000, () -> {
			final BufferedImage	img	= ((BufferedImageRenderTarget) view.getRenderTarget()).getImage();
			final double[]		r	= centroid(img, 0xFF0000, 60), b = centroid(img, 0x0000FF, 60);
			if (r == null || b == null)
				return false;
			deviation[0] = Math.max(red.distance(r[0], r[1]), blue.distance(b[0], b[1]));
			return deviation[0] < tolerancePx;
		});
		return deviation[0];
	}
}
