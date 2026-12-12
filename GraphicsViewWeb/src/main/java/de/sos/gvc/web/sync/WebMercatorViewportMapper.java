package de.sos.gvc.web.sync;

import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.util.Map;

import de.sos.gvc.web.json.Json;

/**
 * Maps a scene in Web Mercator coordinates (EPSG:3857) to the camera parameters of web map
 * libraries:
 * <ul>
 * <li>MapLibre GL / Mapbox GL / deck.gl: {@code center=[lon, lat]}, {@code zoom} (512 px tiles) and
 * {@code bearing} (compass direction pointing up, degrees)</li>
 * <li>OpenLayers: {@code center=[x, y]} in EPSG:3857, {@code resolution} (m/px) and
 * {@code rotation = -bearing} in radians (done by the JavaScript adapter)</li>
 * </ul>
 * The standard spherical mercator formulas are used, there is no dependency to GeoGraphicsView.
 */
public class WebMercatorViewportMapper implements IViewportMapper {

	public static final double	EARTH_RADIUS		= 6378137.0;
	public static final double	EARTH_CIRCUMFERENCE	= 2 * Math.PI * EARTH_RADIUS;
	/** tile size of the zoom definition used by MapLibre GL, Mapbox GL and deck.gl */
	public static final double	TILE_SIZE			= 512.0;

	private final double		mMetersPerSceneUnit;

	/** @param metersPerSceneUnit scale between scene units and mercator metres (1 for GeoGraphicsView) */
	public WebMercatorViewportMapper(final double metersPerSceneUnit) {
		mMetersPerSceneUnit = metersPerSceneUnit;
	}

	@Override
	public Map<String, Object> map(final ViewportState vp) {
		final double	x			= vp.getCenterX() * mMetersPerSceneUnit;
		final double	y			= vp.getCenterY() * mMetersPerSceneUnit;
		final double	resolution	= (vp.getResolutionX() + vp.getResolutionY()) / 2 * mMetersPerSceneUnit;
		final Map<String, Object> geo = Json.obj("lon", lon(x), "lat", lat(y), "zoom", zoom(resolution), "bearing", bearing(vp.getSceneToPage()),
				"x", x, "y", y, "resolution", resolution);
		return Json.obj("crs", "EPSG:3857", "geo", geo);
	}

	/** @return compass direction of the screen's "up" vector (page y axis points down) */
	private static double bearing(final AffineTransform sceneToPage) {
		final double[] up = { 0, -1 };
		try {
			sceneToPage.createInverse().deltaTransform(up, 0, up, 0, 1);
		} catch (final NoninvertibleTransformException e) {
			return 0;
		}
		double deg = Math.toDegrees(Math.atan2(up[0], up[1])) % 360;
		if (deg > 180)
			deg -= 360;
		if (deg <= -180)
			deg += 360;
		return deg;
	}

	/** @return zoom level (512 px tiles) for a resolution in metres per pixel */
	public static double zoom(final double metersPerPixel) {
		return Math.log(EARTH_CIRCUMFERENCE / (TILE_SIZE * metersPerPixel)) / Math.log(2);
	}

	/** @return resolution in metres per pixel of a zoom level (512 px tiles) */
	public static double resolution(final double zoom) {
		return EARTH_CIRCUMFERENCE / (TILE_SIZE * Math.pow(2, zoom));
	}

	public static double lon(final double x) {
		return Math.toDegrees(x / EARTH_RADIUS);
	}

	public static double lat(final double y) {
		return Math.toDegrees(2 * Math.atan(Math.exp(y / EARTH_RADIUS)) - Math.PI / 2);
	}

	public static double x(final double lon) {
		return Math.toRadians(lon) * EARTH_RADIUS;
	}

	public static double y(final double lat) {
		return Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)) * EARTH_RADIUS;
	}
}
