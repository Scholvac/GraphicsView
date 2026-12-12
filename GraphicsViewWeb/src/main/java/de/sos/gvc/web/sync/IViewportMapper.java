package de.sos.gvc.web.sync;

import java.util.Map;

/**
 * Adds coordinate system specific values to a {@link ViewportState}, e.g. the geographic center,
 * zoom and bearing used by web map libraries.
 */
@FunctionalInterface
public interface IViewportMapper {

	/** Plain scene coordinates; JavaScript uses {@code matrix}, {@code center} and {@code resolution}. */
	IViewportMapper	SCENE			= state -> Map.of("crs", "scene");

	/**
	 * The scene uses Web Mercator (EPSG:3857) metres with y pointing north - the convention of
	 * GeoGraphicsView ({@code GeoUtils.getXY}).
	 */
	IViewportMapper	WEB_MERCATOR	= new WebMercatorViewportMapper(1.0);

	/**
	 * @param state viewport in scene coordinates
	 * @return additional JSON values, never {@code null}
	 */
	Map<String, Object> map(ViewportState state);
}
