# CLAUDE.md — GraphicsView

Java-Bibliothek, die Qt's [Graphics View Framework](http://doc.qt.io/archives/qt-4.8/graphicsview.html) für Java nachbildet, inklusive geographischer Erweiterungen und experimentellem OpenGL-Backend.

---

## Modulstruktur

| Modul | Paket | Zweck |
|---|---|---|
| `GraphicsViewCore` | `de.sos.gvc.*` | Kern-Rendering-Engine (Scene, View, Items, Drawables, Handler) |
| `GeoGraphicsView` | `de.sos.gv.geo.*` | Geo-Erweiterungen: Tiles (OSM/Google/WMS), Web-Mercator, Cache |
| `GeometryEditor` | `de.sos.gv.ge.*` | Interaktiver Geometrie-Editor |
| `GeotoolsAdapter` | — | GeoTools-Integration (Shapefile, GeoTIFF) |
| `GraphicsViewTests` | — | Test-Utilities, Basis-Testklassen (JUnit 5) |
| `GraphicsViewGL` | — | **Experimentell** – OpenGL-Backend via LWJGL 3 |

---

## Build & Test

```bash
# Kompilieren und alle Tests ausführen (inkl. JaCoCo-Coverage)
mvn clean org.jacoco:jacoco-maven-plugin:prepare-agent test jacoco:report

# Nur kompilieren
mvn clean compile

# Einzelnes Modul testen
mvn -pl GraphicsViewCore test

# Version setzen (vor Release)
mvn versions:set -DnewVersion=2.2.0
mvn versions:commit
```

CI läuft auf JDK 8 (primär). Releases werden per Git-Tag ausgelöst (`v2.x.x`).

---

## Branch-Strategie

| Branch | Zweck |
|---|---|
| `develop-2.2` | Haupt-Entwicklungsbranch (PRs hier hinein) |
| `develop-2.1`, `develop-2.0` | Versions-spezifische Entwicklung (älter) |
| `develop` | Stable releases |
| `topic/*`, `feature/*`, `issue/*` | Feature- und Bugfix-Branches |

Aktueller Branch: `topic/newCache`
PR-Ziel: `develop-2.2`

---

## Code-Konventionen

### Namensgebung
- **Interfaces**: Präfix `I` → `IDrawable`, `IGraphicsViewHandler`, `ITileFactory`
- **Handler**: Suffix `Handler` → `SelectionHandler`, `MouseDelegateHandler`
- **Listener**: Suffix `Listener` → `DirtyListener`, `ViewTransformListener`
- **Filter**: Suffix `Filter` → `ItemFilter`, `RectangleSelectionFilter`
- **Properties/Konstanten**: Präfix `PROP_` → `PROP_VISIBLE`, `PROP_CENTER_X`
- **Member-Variablen**: Präfix `m` → `mListener`, `mInFlight`, `mBackgroundOps`

### Patterns
- **Property-Events**: Java Beans `PropertyChangeSupport`
- **Logging**: SLF4J 2.x über `GVLog`-Wrapper (kein direktes `System.out`)
- **Thread-Sicherheit**: `CopyOnWriteArrayList`, `AtomicInteger/AtomicBoolean`
- **Funktionale Interfaces**: `Predicate<T>`, `Consumer<T>` statt custom Callbacks

### Code-Quality-Limits (CodeClimate)
- Max. Zeilen pro Datei: **300**
- Max. Methodenkomplexität: **15**
- Max. Zeilen pro Methode: **30**
- Max. Methoden pro Klasse: **30**

### Javadoc
Komplexe Klassen erhalten ausführlichen Javadoc mit HTML-Tags, Querverweisen und Architektur-Notizen.

---

## Wichtige Dateien

```
pom.xml                          # Parent-POM (Plugin-Management)
GraphicsViewCore/src/main/java/de/sos/gvc/
  GraphicsScene.java             # Zentrale Scene-Klasse
  GraphicsView.java              # View auf die Scene
  GraphicsItem.java              # Basis-Item (mit ausführlichem Javadoc)
GeoGraphicsView/src/main/java/de/sos/gv/geo/tiles/cache/
  *                              # Tile-Cache-Implementierungen (aktueller Fokus: topic/newCache)
GraphicsViewTests/               # Basis-Testklassen für alle Module
.gitlab-ci.yml                   # CI/CD-Konfiguration
Changes.md                       # Changelog
```

---

## IDE

**Eclipse** (primär). Die `.project`- und `.classpath`-Dateien sind Teil des Repos. `.vscode/settings.json` ist vorhanden, wird aber nicht aktiv genutzt.

---

## Aktuelle Entwicklung: `topic/newCache`

Neues Tile-Cache-Framework in `GeoGraphicsView/src/main/java/com/example/geocache/` — ersetzt die Legacy-Implementierung in `de.sos.gv.geo.tiles.cache`.

**Architektur (multi-stage pipeline mit single-copy promotion):**
```
Request → TileChain
  Stage[0]: StageMemoryImage   (L1, decoded BufferedImage, LRU)
  Stage[1]: StageMemoryBytes   (L2, encoded byte[], LRU)
  Stage[2]: StageDisk          (persistent, LRU nach mtime)
  Stage[3]: StageWeb           (HTTP-Download, read-only)
```

**Schlüssel-Features:** In-flight-Deduplication, eviction→demotion-Callbacks, PNG-Transcoding, Cancellation-Support, `whenIdle()`/`whenBackgroundIdle()`.

**Was noch fehlt / abzuschließen ist:**
- `TileCache2Example.java` Zeile 71: `// TODO: do the example specific part`
- Kein Metrics/Statistics-Tracking in den Stages
- `StageDisk.enforceBudget()` macht O(n) File-Walk — kein In-Memory-LRU-Index
- Web-Retry ohne Backoff-Scheduling

**Tests:** `CacheComparisonTests.java`, `ChainSingleCopyTest.java` (beide in `GeoGraphicsView/src/test/`)

---

## Nächste Entwicklungsphase: GraphicsViewGL (OpenGL-Backend)

Experimentelles LWJGL 3-basiertes Rendering-Backend. Aktuell nur zwei Beispieldateien (`ExampleTemplate.java`, `Intro4.java`). Noch nicht in den Haupt-Build integriert.

**Stack:** LWJGL 3.3.4, JOML 1.10.6, GLFW (Window-Management), jemalloc, VMA, shaderc.

---

## Was zu beachten ist

- **Java 8 Kompatibilität** – kein Java 9+ API verwenden (Compiler-Target ist 1.8)
- **Headless-Tests** – `java.awt.headless=true` in der CI; GUI-Tests müssen das berücksichtigen
- **GraphicsViewGL** ist experimentell und nicht im Haupt-Build-Zyklus integriert
- **Snapshot-Deployments** laufen nur auf `develop-2.2`; Release-Deployments per Git-Tag
- Vor Änderungen an `GeoGraphicsView` den Tile-Cache (`de.sos.gv.geo.tiles.cache`) lesen – dort läuft gerade aktive Entwicklung
