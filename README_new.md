GraphicsView
===========================
**Interactive 2D scenes and maps for Java** - the idea of QT's well-known ["Graphics View Framework"](http://doc.qt.io/archives/qt-4.8/graphicsview.html), brought to Java2D and Swing.

![Harbour map](doc/images/showcase/harbour-map.png "Map, ships, route and a selected item in one scene")

Java2D can draw almost anything. But as soon as the user wants to click, drag, rotate or zoom what has been drawn, you start to write your own transformations, hit tests and repaint logic. GraphicsView does that for you: you describe *what* is in your world, and the framework takes care of how it is shown and how it is used.

Its core idea: **what** exists is separated from **how you look at it**. A **GraphicsScene** holds your objects, a **GraphicsView** looks at them.

# Core and Add-ons
**GraphicsViewCore** is the library. Everything about scenes, views, items and interaction is in there, and it is all you need for a drawing or an editor. Maps and web content are **add-ons**: take them if you want them, leave them if you don't.

```
  GraphicsViewCore                 scene, views, items, interaction        Java 8
    + GeoGraphicsView  (add-on)    map tiles and geographic shapes         Java 8
    + GraphicsViewWeb  (add-on)    web content as items of the scene       Java 21
```

| You want | Add |
|---|---|
| interactive 2D graphics | `GraphicsViewCore` |
| ... on a map | `GeoGraphicsView` |
| ... with HTML, Canvas or WebGL content | `GraphicsViewWeb`, with or without a map |

All modules use the group id `io.gitlab.scholvac`.

# One Scene, many Views
```
                         +--> View "main map"    zoomed in, rotated, editable
  your data --> Scene ---+--> View "overview"    zoomed out, reduced content
                         +--> View "snapshot"    off screen, into an image
```
The scene is your world: items with position, size, rotation and hierarchy, in *scene coordinates*. It knows nothing about pixels, windows or the mouse. A view is a camera on that world: it decides which part is visible and how, and where the result goes.

| The Scene knows | Each View decides on its own |
|---|---|
| items and their parent / child relations | center, zoom and rotation |
| position, rotation, scale and Z-Order of items | which items to show (item filters) |
| styles and drawables | how the user interacts (handlers) |
| state like *visible* and *selected* | where to render: Swing component, image, OpenGL |

![One scene, three views](doc/images/showcase/one-scene-many-views.png "Main view, overview and heading up view on the same scene")

What you gain from that:

* **Update once, see it everywhere** : move an item, and every view on the scene notices and repaints. No synchronisation code
* **Overview and detail for free** : a second view on the same data is a few lines, without copying anything
* **Different audiences, same data** : let one view edit while another one only displays, or hide layers in one of them
* **Your model stays clean** : zooming or rotating the view never changes a single coordinate of your items
* **Works without a window** : build a scene on a server or in a test and render it into an image

```java
final GraphicsView overview = new GraphicsView(scene);		// same scene, second view
overview.setScale(10);										// zoomed out
overview.addItemFilter(it -> it.getZOrder() >= 0);		// shows only a part of the items
```

# Fast and responsive
A busy display must not freeze the rest of your application. Where the painting happens is decided by the **render target** of a view - your items stay the same.

* **Off the EDT** : with an `ImageRenderTarget` the scene is painted into an image on the repaint thread of GraphicsView. The Swing Event Dispatch Thread only copies the finished image
* **Asynchronous by design** : changes are collected into one repaint, at most as often as you allow (`setMaximumFPS`)
* **Move items from your own threads** : your simulation or receiver updates positions directly, with the default scene storage
* **Map tiles load in the background** and appear as they arrive (add-on GeoGraphicsView)

```java
final GraphicsView view = new GraphicsView(scene, new BufferedImageRenderTarget(true));	// paints beside the EDT
view.setMaximumFPS(30);
frame.add(view.getComponent());
```

![Moving ships](doc/images/showcase/moving-ships.gif "Items moved by a worker thread")

The default render target paints on the EDT like any Swing component, which is fine for calm scenes.

# Is it for you?
GraphicsView is made for applications with many objects in a freely zoomable plane, for example

* situation displays and monitoring of moving objects on a map
* editors for geometries, diagrams or floor plans
* simulation and sensor data viewers
* any Swing application that needs more than a static map or a plain canvas

# Why GraphicsView
* **Quick start** : an item is on screen with three lines of code
* **The coordinate system you learned at school** : x to the right, y **up**
* **Interaction included** : select, move, rotate and scale items - or give each item its own mouse, motion and wheel listeners
* **Zoom and rotate freely** : no preset zoom levels, and the view can be rotated without touching your model
* **Made for many items** : a QuadTree index finds what is visible and what is below the mouse
* **Structured scenes** : build item hierarchies like in a 3D scene graph and control overlapping by Z-Order
* **Your look** : share shapes between items, style them differently or plug in your own drawables
* **Stay informed** : every item can be observed for changes
* **Fluid user interface** : draw beside the Event Dispatch Thread, see [below](#fast-and-responsive)
* **Render where you want** : into a Swing component, or off screen into an image - no window required
* **Lightweight** : Java 8 and Java2D; the core only needs the SLF4J logging API

# Quick start
```java
final GraphicsScene scene = new GraphicsScene();
final GraphicsView view = new GraphicsView(scene);

view.addHandler(new MouseDelegateHandler());		// mouse events for items
view.addHandler(new DefaultViewDragHandler());		// pan and zoom the view
view.addHandler(new SelectionHandler());			// select items by click

// the three lines: create, place, add
final GraphicsItem item = GraphicsItem.createFromWKT("POLYGON ((-50 -50, 50 -50, 0 50, -50 -50))");
item.setCenter(0, 0);
scene.addItem(item);

final JFrame frame = new JFrame("GraphicsView");
frame.add(view.getComponent());
frame.setSize(800, 600);
frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
frame.setVisible(true);
```

# Add-on: GeoGraphicsView - maps
**GeoGraphicsView** turns a scene into a map, and your items simply live on it.

* **Tiles out of the box** : OpenStreetMap, any XYZ tile server and WMS - even mixed
* **Correct sizes everywhere** : geographic shapes compensate the scale effect of [Web Mercator](https://en.wikipedia.org/wiki/Web_Mercator), so a 100 m ship stays 100 m long in Hamburg as well as at the equator
* **Fast and frugal tile cache** : memory, disk and web work as one chain with a fixed budget for each level, see the [Tile Cache HowTo](doc/TileCache_HowTo.md)

![Scale correction](doc/images/showcase/scale-correction.png "A 300 m ship at the equator and at 70 degree north")

The red outline is a plain item: far north it is much too small for the map. The green `GeoGraphicsItem` keeps its real size.

# Add-on: GraphicsViewWeb - web content
You do not have to decide between a native application and the rich world of web visualizations. A headless Chromium renders your web content off screen, and it becomes a layer or a panel between your native items: it follows pan, zoom and rotation, receives mouse and keyboard input and talks to your Java code in both directions. HTML, Canvas, WebGL, MapLibre, OpenLayers, deck.gl - see [its README](GraphicsViewWeb/README.md).

The add-on needs Java 21 and an installed Chromium based browser. The rest of GraphicsView stays on Java 8.

![Native and web content](doc/images/showcase/web-and-native.png "Map tiles, web wind layer, native ships and HTML cards")

# More Modules
| Module | What you get |
|---|---|
| **GraphicsViewGL** *(experimental)* | an OpenGL render target (JOGL) - same scene, same items |
| **GeometryEditor** | interactive editing of points, lines and polygons |
| **GeotoolsAdapter** | Shapefiles and GeoTIFFs via GeoTools |

# See it in action
The examples are part of the test sources - just start their `main` method.

## Best practice
Small and commented programs, each shows one idea. They are also the source of the images above.

| Example | Shows | Uses |
|---|---|---|
| [`HarbourMapExample`](GeoGraphicsView/src/test/java/de/sos/gv/geo/examples/showcase/HarbourMapExample.java) | a situation display: map, ships, route, information box | GeoGraphicsView |
| [`OneSceneManyViewsExample`](GeoGraphicsView/src/test/java/de/sos/gv/geo/examples/showcase/OneSceneManyViewsExample.java) | main view, overview and heading up view on one scene | Core |
| [`AsyncRenderingExample`](GeoGraphicsView/src/test/java/de/sos/gv/geo/examples/showcase/AsyncRenderingExample.java) | many moving items, painted beside the EDT | Core |
| [`InteractionExample`](GeoGraphicsView/src/test/java/de/sos/gv/geo/examples/showcase/InteractionExample.java) | select, move, rotate and scale | Core |
| [`ScaleCorrectionExample`](GeoGraphicsView/src/test/java/de/sos/gv/geo/examples/showcase/ScaleCorrectionExample.java) | the scale effect of Web Mercator, and how it is solved | GeoGraphicsView |
| [`WebShowcaseExample`](GraphicsViewWeb/src/test/java/de/sos/gvc/web/examples/WebShowcaseExample.java) | native and web content in one scene | GraphicsViewWeb, GeoGraphicsView |

![Interaction](doc/images/showcase/interaction.gif "Select, move and rotate an item")

## More
| Example | Shows |
|---|---|
| `RotateViewExample` | rotating the whole view |
| `LotsOfItemsExample` | 40,000 independent items in one scene |
| `MovingItemsExampleWithOSMBackground` | 40,000 moving items on a map |
| `OSMExample`, `WMSExample` | map backgrounds |
| `WindOverlayExample`, `WebPanelExample` | web content inside the scene |

# License
GraphicsView is free software under the [LGPL v3.0](LGPL.md) - you may use it in your own applications, also in closed source ones, within the terms of that license.

# Similar Projects
The following projects have some kind of similar objectives but none of them could fullfill all requirements. However all of them have been used as inspiration.

* [JXMapViewer](https://github.com/msteiger/jxmapviewer2)
* [OpenMap (BBN)](https://github.com/OpenMap-java/openmap)
* [Graphics2D](https://docs.oracle.com/javase/7/docs/api/java/awt/Graphics2D.html)
* [MxGraph](https://github.com/jgraph/mxgraph)
