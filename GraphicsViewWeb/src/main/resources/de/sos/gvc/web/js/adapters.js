/*
 * GraphicsViewWeb adapters: synchronise popular web visualisation libraries with the
 * GraphicsView viewport. Load with
 *
 *     <script src="/gvw/adapters.js"></script>
 *
 * The adapters only use the public API of the libraries and receive already created instances,
 * so they work regardless of how a library was loaded (ES module, UMD bundle, CDN, local copy).
 *
 *   gvw.adapters.maplibre(map, opts)     MapLibre GL JS (also Mapbox GL JS v1)   - needs crs EPSG:3857
 *   gvw.adapters.openlayers(map, opts)   OpenLayers with an EPSG:3857 view
 *   gvw.adapters.deck(deck, opts)        deck.gl  (MapView for EPSG:3857, OrthographicView for plain scenes)
 *   gvw.adapters.canvas2d(canvas, draw)  any Canvas2D drawing in scene coordinates
 *   gvw.adapters.webgl(canvas, draw)     any WebGL drawing; draw(gl, vp, matrix3x3) with scene->clip matrix
 *
 * Common options:
 *   interactive: false   keep the library's own mouse/keyboard camera handlers (default: disabled,
 *                        GraphicsView controls the camera; hover / click events still reach the library)
 */
(function () {
	'use strict';
	if (!window.gvw) { console.error('GraphicsViewWeb bridge missing'); return; }
	const adapters = (window.gvw.adapters = window.gvw.adapters || {});

	const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
	const raf = () => new Promise(r => requestAnimationFrame(r));
	function withTimeout(promise, ms) {
		return Promise.race([promise, new Promise(r => setTimeout(r, ms))]);
	}

	/** Mirrors CSS cursor changes of an element to the Java component. */
	function mirrorCursor(el) {
		let last = null;
		const obs = new MutationObserver(() => {
			const c = el.style.cursor || 'default';
			if (c !== last) { last = c; gvw.setCursor(c); }
		});
		obs.observe(el, { attributes: true, attributeFilter: ['style'] });
		return () => obs.disconnect();
	}

	/** CSS scaling of a container to emulate zoom levels outside the library's supported range. */
	function setOverZoom(el, factor) {
		el.style.transformOrigin = '50% 50%';
		el.style.transform = Math.abs(factor - 1) < 1e-9 ? '' : 'scale(' + factor + ')';
	}

	// ------------------------------------------------------------------------------ MapLibre
	adapters.maplibre = function (map, opts) {
		opts = opts || {};
		if (!opts.interactive) {
			['dragPan', 'scrollZoom', 'boxZoom', 'dragRotate', 'keyboard', 'doubleClickZoom', 'touchZoomRotate', 'touchPitch']
				.forEach(h => map[h] && map[h].disable && map[h].disable());
		}
		const minZoom = opts.minZoom !== undefined ? opts.minZoom : -2;
		const maxZoom = opts.maxZoom !== undefined ? opts.maxZoom : 24;
		map.setMinZoom(minZoom);
		map.setMaxZoom(maxZoom);
		if (map.setMaxPitch) map.setPitch(0);
		const container = map.getContainer();

		const unsubscribe = gvw.onViewport(async (vp) => {
			if (vp.crs !== 'EPSG:3857') { console.warn('maplibre adapter needs a WEB_MERCATOR viewport, got ' + vp.crs); return; }
			const g = vp.geo;
			const canvas = map.getCanvas();
			if (Math.round(canvas.clientWidth) !== vp.width || Math.round(canvas.clientHeight) !== vp.height) map.resize();
			const z = clamp(g.zoom, minZoom, maxZoom);
			setOverZoom(container, Math.pow(2, g.zoom - z));
			const rendered = new Promise(res => map.once('render', res));
			map.jumpTo({ center: [g.lon, g.lat], zoom: z, bearing: g.bearing, pitch: 0 });
			map.triggerRepaint();
			await withTimeout(rendered, 250); // render happens in the next animation frame
		});
		const stopCursor = mirrorCursor(map.getCanvas());
		return { detach() { unsubscribe(); stopCursor(); } };
	};

	// ------------------------------------------------------------------------------ OpenLayers
	adapters.openlayers = function (map, opts) {
		opts = opts || {};
		if (!opts.interactive) map.getInteractions().forEach(i => i.setActive(false));
		const view = map.getView();
		const code = view.getProjection().getCode();
		if (code !== 'EPSG:3857' && code !== 'EPSG:900913')
			console.warn('openlayers adapter expects an EPSG:3857 view, got ' + code);
		const unsubscribe = gvw.onViewport((vp) => {
			if (vp.crs !== 'EPSG:3857') { console.warn('openlayers adapter needs a WEB_MERCATOR viewport, got ' + vp.crs); return; }
			const g = vp.geo;
			const size = map.getSize();
			if (!size || size[0] !== vp.width || size[1] !== vp.height) map.updateSize();
			view.setCenter([g.x, g.y]);
			view.setResolution(g.resolution);
			view.setRotation(-g.bearing * Math.PI / 180);
			map.renderSync();
		});
		const stopCursor = mirrorCursor(map.getViewport());
		return { detach() { unsubscribe(); stopCursor(); } };
	};

	// ------------------------------------------------------------------------------ deck.gl
	adapters.deck = function (deck, opts) {
		opts = opts || {};
		if (!opts.interactive) deck.setProps({ controller: false });
		const unsubscribe = gvw.onViewport((vp) => {
			let viewState;
			if (vp.crs === 'EPSG:3857') {
				const g = vp.geo;
				viewState = { longitude: g.lon, latitude: g.lat, zoom: g.zoom, bearing: g.bearing, pitch: 0 };
			} else {
				if (Math.abs(vp.rotation) > 1e-6) console.warn('deck.gl OrthographicView does not support rotation');
				viewState = { target: [vp.center[0], vp.center[1], 0], zoom: Math.log2(1 / vp.resolution) };
			}
			deck.setProps({ viewState: viewState, width: vp.width, height: vp.height });
			deck.redraw(true);
		});
		return { detach() { unsubscribe(); } };
	};

	// ------------------------------------------------------------------------------ Canvas 2D
	/**
	 * Sizes the canvas to the page, sets the scene->pixel transform and calls draw(ctx, vp).
	 * Call the returned redraw() whenever your data changes (e.g. in an animation loop).
	 */
	adapters.canvas2d = function (canvas, draw) {
		const ctx = canvas.getContext('2d');
		let current = null;
		function redraw() {
			const vp = current;
			if (!vp) return;
			ctx.setTransform(1, 0, 0, 1, 0, 0);
			ctx.clearRect(0, 0, canvas.width, canvas.height);
			const m = vp.matrix, d = vp.dpr;
			ctx.setTransform(d * m[0], d * m[1], d * m[2], d * m[3], d * m[4], d * m[5]);
			draw(ctx, vp);
		}
		const unsubscribe = gvw.onViewport((vp) => {
			current = vp;
			sizeCanvas(canvas, vp);
			redraw();
		});
		return { redraw, detach: unsubscribe, get viewport() { return current; } };
	};

	// ------------------------------------------------------------------------------ WebGL
	/**
	 * draw(gl, vp, m) with m = column-major 3x3 matrix mapping scene coordinates to clip space.
	 */
	adapters.webgl = function (canvas, draw, contextAttributes) {
		const gl = canvas.getContext('webgl2', contextAttributes) || canvas.getContext('webgl', contextAttributes);
		let current = null;
		function redraw() {
			const vp = current;
			if (!vp) return;
			gl.viewport(0, 0, canvas.width, canvas.height);
			draw(gl, vp, sceneToClip(vp));
		}
		const unsubscribe = gvw.onViewport((vp) => {
			current = vp;
			sizeCanvas(canvas, vp);
			redraw();
		});
		return { gl, redraw, detach: unsubscribe, get viewport() { return current; } };
	};

	function sizeCanvas(canvas, vp) {
		const w = Math.round(vp.width * vp.dpr), h = Math.round(vp.height * vp.dpr);
		if (canvas.width !== w) canvas.width = w;
		if (canvas.height !== h) canvas.height = h;
		canvas.style.width = vp.width + 'px';
		canvas.style.height = vp.height + 'px';
	}

	/** scene -> clip space (column major 3x3) */
	function sceneToClip(vp) {
		const m = vp.matrix; // scene -> css px
		const sx = 2 / vp.width, sy = -2 / vp.height;
		// clip = S * (M * p) + T ; S = diag(sx, sy), T = (-1, 1)
		return new Float32Array([
			sx * m[0], sy * m[1], 0,
			sx * m[2], sy * m[3], 0,
			sx * m[4] - 1, sy * m[5] + 1, 1
		]);
	}
	adapters.sceneToClip = sceneToClip;
})();
