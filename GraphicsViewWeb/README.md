GraphicsViewWeb
===============

*Optional plugin of GraphicsView (Java 21).*

GraphicsViewWeb makes arbitrary web based visualizations - plain HTML/CSS, Canvas2D, WebGL,
MapLibre GL JS, OpenLayers, deck.gl, D3, particle or flow animations, ... - **items of a native
GraphicsView scene**. GraphicsView is not replaced by a web map library: the web content is drawn
like any other item, between native items, transformed by the same view, panned, zoomed and rotated
by the same handlers.

![Wind overlay](../doc/images/WebWindOverlay.png)

*Animated web wind layer between a native background and native city markers
(`WindOverlayExample`).*

Features
--------

* **Web content as scene items**
  * `WebLayerItem` - a full view layer, kept in sync with the camera of one `GraphicsView`
  * `WebPanelItem` - a page placed in the scene like a widget; scene sized or screen sized, may be
    the child of another (native) item
* **Transparency** - transparent pages only cover the scene where they draw something
* **Headless** - a headless Chromium renders off screen; no browser window, no X11/Wayland/Xvfb
  required
* **Java <-> JS bridge** - events, sticky state and asynchronous calls in both directions
* **Input** - mouse, wheel and keyboard are forwarded to the page (`InteractionMode`), hit tests
  respect transparent pixels, the page can set the cursor
* **Viewport synchronization** - every frame is tagged with the viewport it was rendered for, so
  web and native content never drift apart while panning, zooming or rotating
* **Ready to use adapters** for MapLibre, OpenLayers, deck.gl, Canvas2D and WebGL
* **Animations** at up to 30 fps; static pages cost nothing after the first frame
* **Java2D and OpenGL** - works with every render target; `GraphicsViewGL` is supported without
  being a dependency
* **Windows and Linux**, every Chromium based browser (Chrome, Chromium, Edge)

Requirements
------------

* Java 21 (the rest of GraphicsView stays Java 8 compatible; the module is only part of the build
  when Maven runs on JDK 21 or newer, see profile `web` in the parent POM)
* A Chromium based browser (version 112 or newer for `--headless=new`). It is searched in this
  order:
  1. system property `gvw.browser.path`
  2. environment variables `GVW_BROWSER_PATH`, `CHROME_PATH`
  3. the usual installation directories of Chrome, Chromium and Edge (Windows and Linux) and the
     `PATH`
  
  or set explicitly via `WebEngineOptions.builder().browserPath(...)`.

```xml
<dependency>
	<groupId>io.gitlab.scholvac</groupId>
	<artifactId>GraphicsViewWeb</artifactId>
	<version>2.2.0-SNAPSHOT</version>
</dependency>
```

Quick start
-----------

```java
final GraphicsScene	scene	= new GraphicsScene();
final GraphicsView	view	= new GraphicsView(scene);

// pages are served from the class path under the virtual origin https://gvw.local
final IResourceResolver	resolver	= ResourceResolvers.classpath("/app/", "com/example/web/", null);
final WebLayerItem		layer		= WebLayerItem.builder(view)
		.mapper(IViewportMapper.WEB_MERCATOR)						// scene coordinates are EPSG:3857
		.resolver(resolver)
		.url(IResourceResolver.ORIGIN + "/app/wind.html")
		.build();
layer.setZOrder(0);											// between native items
layer.setInteractionMode(InteractionMode.HOVER);			// page sees the mouse, dragging still pans
scene.addItem(layer);

// Java -> JS
layer.getPage().getBridge().setState("wind", windField);	// sticky: also delivered after a reload
// JS -> Java
layer.getPage().getBridge().subscribe("probe", data -> System.out.println(data));
```

```html
<canvas id="c"></canvas>
<script src="/gvw/adapters.js"></script>
<script>
	gvw.on('wind', field => { /* new data from Java */ });
	gvw.adapters.canvas2d(document.getElementById('c'), (ctx, vp) => {
		const [x, y] = gvw.sceneToPixel(1000, 2000);		// scene coordinate -> css pixel
		ctx.fillRect(x - 2, y - 2, 4, 4);
	});
	gvw.ready();
</script>
```

A panel, e.g. an HTML info card attached to a native item:

```java
final IWebPage page = WebEngines.getDefault().createPage(WebPageOptions.builder().size(180, 62).resolver(resolver).build());
page.navigate(IResourceResolver.ORIGIN + "/app/card.html");
final WebPanelItem card = new WebPanelItem(page, true, 1.0);	// screen sized: 1 css px == 1 screen px
card.setCenter(100, 40);										// local coordinates of the parent
vesselItem.addItem(card);
```

![Web panels](../doc/images/WebPanels.png)

*HTML cards as children of native items and an interactive dashboard (`WebPanelExample`).*

Concepts
--------

### Architecture

```
GraphicsView ──► WebLayerItem / WebPanelItem ──► IWebPage ──► IWebEngine (Chromium, headless)
     ▲                 │       ▲                     │  CDP over WebSocket (java.net.http)
     │                 │       │ frames (PNG)        ▼
 WebItemHandler   WebInputRouter └── ScreencastReceiver ◄── one browser process, one target per page
 (prePaint: adopt     (mouse, keys)
  pending frames)
```

* **Engine** - `WebEngines.getDefault()` starts one shared headless browser on first use and
  closes it on JVM shutdown. Every page is a separate browser target with its own size, scale
  factor and frame rate. The browser is controlled through the Chrome DevTools Protocol (CDP).
* **Frames** are delivered by the screencast of the browser as PNG (needed for the alpha channel)
  and decoded into pooled, reference counted `BufferedImage`s. The browser only sends frames when
  the page actually changes.
* **Frame adoption** - frames arrive on a background thread. They are only queued there; the item
  takes the latest frame - and the geometry belonging to it - at the beginning of the next paint
  pass on the render thread (`WebItemHandler`, an `IPaintListener`). The scene index is therefore
  never modified concurrently.
* **Virtual origin** - `https://gvw.local` is not a real host: requests are intercepted and
  answered by the `IResourceResolver` of the page, so pages and libraries can be shipped inside
  jars and work offline. Other URLs are loaded normally.

### Viewport synchronization

A `WebLayerItem` covers the view plus an *overscan* border (default 32 px), so the page has
content to show while it is still rendering a new viewport. On each view change the item sends
the viewport (`gvw:viewport`) to the page. The bridge draws a tiny marker encoding the sequence
number of the viewport into the overscan corner of the very frame that shows the new content.
Java decodes the marker, places the frame at exactly the viewport it was rendered for and erases
the marker. Therefore the web content stays glued to native items, even if the page needs a few
frames to follow.

`IViewportMapper` defines what the page receives besides the generic scene viewport:

| Mapper | Use |
|---|---|
| `IViewportMapper.SCENE` | Plain scene coordinates (`center`, `resolution`, `rotation`, `matrix`, `extent`) |
| `IViewportMapper.WEB_MERCATOR` | Additionally `lon`, `lat`, `zoom` (512 px tiles), `bearing` - for map libraries; scene coordinates are EPSG:3857 meters as used by GeoGraphicsView |

### Interaction

| `InteractionMode` | Behavior |
|---|---|
| `NONE` (default) | The page is display only |
| `HOVER` | Mouse moves reach the page (tool tips, hover effects, picking); clicks, dragging and the wheel stay with GraphicsView |
| `FULL` | All mouse, wheel and keyboard input over the page goes to the page; it is consumed and not seen by other handlers |

Input on fully transparent pixel passes through to the items below
(`setPassThroughTransparent(false)` to change that).

### Lifecycle

* An invisible item or an item that has been removed from its scene pauses its page - it does
  not produce frames anymore.
* `close()` releases the frames and closes the page if the item owns it (`ownsPage`).
* A crashed page is reported to the `addCrashListener` listeners.

JavaScript API
--------------

The bridge (`/gvw/bridge.js`) is injected into every document before any page script runs:

| Function | Description |
|---|---|
| `gvw.on(topic, fn)` | Receive Java events (`bridge.publish` / `bridge.setState`); returns an unsubscribe function |
| `gvw.emit(topic, data)` | Send an event to Java (`bridge.subscribe`) |
| `gvw.call(name, ...args)` | Call a Java function (`bridge.registerFunction`), returns a `Promise` |
| `gvw.expose(name, fn)` | Make a JS function callable from Java (`bridge.call`, returns a `CompletableFuture`) |
| `gvw.ready()` | Tell Java the page is initialized (`bridge.addReadyListener`) |
| `gvw.setCursor(css)` | Cursor shown by the Java component while the mouse is over the page |
| `gvw.onViewport(fn)` | Receive the synchronized viewport; `fn` may return a `Promise` - the frame is acknowledged once it resolved |
| `gvw.viewport` | The last viewport |
| `gvw.sceneToPixel(x, y)`, `gvw.pixelToScene(px, py)` | Coordinate conversion for the current viewport |

Values are exchanged as JSON (`Map`, `List`, `String`, `Number`, `Boolean`, `null` on the Java side;
see `de.sos.gvc.web.json.Json`).

### Adapters

`/gvw/adapters.js` couples common libraries to the viewport; the libraries themselves are loaded by
the page (CDN or class path):

| Adapter | |
|---|---|
| `gvw.adapters.maplibre(map, opts)` | MapLibre GL JS (also Mapbox GL JS v1), requires `WEB_MERCATOR` |
| `gvw.adapters.openlayers(map, opts)` | OpenLayers with an EPSG:3857 view |
| `gvw.adapters.deck(deck, opts)` | deck.gl - `MapView` for EPSG:3857, `OrthographicView` for plain scenes |
| `gvw.adapters.canvas2d(canvas, draw)` | Any Canvas2D drawing, `draw(ctx, viewport)` |
| `gvw.adapters.webgl(canvas, draw)` | Any WebGL drawing, `draw(gl, viewport, matrix)` with a 3x3 scene-to-clip matrix |

The adapters disable the own interaction of the libraries - GraphicsView owns the camera.

OpenGL (GraphicsViewGL)
-----------------------

Web items work with the OpenGL render target without any additional code. GraphicsViewGL caches
items as sprites; a web item invalidates its sprite whenever a new frame has been adopted. The
render target is detected at runtime, so there is no compile time dependency to GraphicsViewGL.
Sprites are limited to 2048 px, larger layers are rendered with a reduced device pixel ratio.

On Windows with JDK 17+ JOGL needs these JVM arguments (see `WindOverlayExampleGL`):

```
--add-exports java.base/java.lang=ALL-UNNAMED
--add-exports java.desktop/sun.awt=ALL-UNNAMED
--add-exports java.desktop/sun.java2d=ALL-UNNAMED
```

Performance
-----------

Measured with `WebPerformanceTest` (1024 x 768 layer, animated Canvas2D page, maxFps 30, Linux,
software rendering, 2 cores):

| | |
|---|---|
| New frames painted | ~28 fps |
| PNG decode (background thread) | ~8 ms / frame |
| GraphicsView paint incl. the layer | ~4.5 ms |
| Browser CPU | ~1.2 cores |
| Static page | 0 frames after the first one |

Recommendations:

* Use `WebPageOptions.maxFps` / `WebLayerItem.Builder.maxFps` to limit the frame rate of pages that
  do not need 30 fps.
* Reduce the `renderScale` of large layers on HiDPI screens if pixel exact output is not needed.
* Keep pages static when nothing changes - idle pages produce no frames and no CPU load.
* GPU rasterization (`GpuMode.HARDWARE`) helps WebGL heavy pages; `AUTO` lets Chromium decide.

Limitations
-----------

* Frames travel as PNG through the DevTools Protocol; this is the main CPU cost and limits the
  practical frame rate of large layers.
* A frame is at least one browser frame behind the native items while the view moves; the
  overscan hides this at the borders.
* Text input methods (IME) and drag & drop into pages are not supported.
* Every page runs in the same browser process; use separate `IWebEngine`s for isolation.

Examples
--------

The examples are in `src/test/java/de/sos/gvc/web/examples`:

| Example | |
|---|---|
| `WindOverlayExample` | Animated wind particles between OSM tiles and native markers, Java -> JS data, JS -> Java probe |
| `WindOverlayExampleGL` | The same with the OpenGL render target of GraphicsViewGL |
| `MapLibreBasemapExample` | MapLibre vector base map below native items, features under the mouse reported to Java |
| `OpenLayersAndDeckExample` | OpenLayers and deck.gl as two independent layers above native tiles |
| `WebPanelExample` | HTML cards as children of native items and an interactive dashboard panel |

`MapLibreBasemapExample` and `OpenLayersAndDeckExample` load the libraries from a CDN.

Tests
-----

Browser based tests are skipped if no browser is found (or with `-Dgvw.skipBrowserTests=true`).
`*PerformanceTest` is excluded by default; run it with

```bash
mvn -pl GraphicsViewWeb test -Dtest=WebPerformanceTest -Dgvw.minFps=20
```

`MapLibrariesTest` needs the JavaScript libraries locally: `-Dgvw.vendor.dir=<dir>` with
`maplibre/maplibre-gl.mjs`, `ol/ol.js` and `deck/dist.min.js` (e.g. copied from the npm packages
`maplibre-gl`, `ol` and `deck.gl`).
