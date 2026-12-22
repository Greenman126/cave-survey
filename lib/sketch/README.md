# sketch: cave sketching

Package `cavesurvey.core.sketch`. Depends on [survey-model](../survey-model), [geometry](../geometry), [plot](../plot), [durable](../durable), [survex](../survex).

The sketch model and everything that doesn't draw on a screen:

- Model: `SketchItem` (`LineItem`, `AreaItem`, `PointItem`) made of `Node`s (points with optional curve handles and anchors to survey legs), `SketchView` (plan, extended profile, projected profile), `ItemCodec` (one item as one text line).
- Storage: `SketchStore.open(surveyFolder, view, scrap = 1)`: every change is appended and synced to `sketches/<view>-<n>.log` before it shows; every 50 changes the whole sketch is written as an SVG snapshot (viewable in any browser) and the log trimmed. `commit(ops)`, `undo()`, `redo()`. Crash tests kill it mid-stroke.
- Scraps: `ScrapIndex` (names, deletions and joins in `sketches/scraps.txt`), `Scraps`.
- Strokes: `StrokeFilter.apply(points, style)` turns a finger or pen stroke into a smooth line (hook removal, simplification, corner finding, cubic fitting).
- Editing: `LineEdit` (move, insert, delete, split, smooth or sharpen a node), `LineJoin` (join line ends).
- Symbols: `SymbolCatalog` (67 point, 27 line and 4 area symbols, with Therion names) and `SymbolLibrary`; `SketchRenderer` turns items into `Mark`s (filled and stroked paths) for any canvas, PDF or SVG.
- Following the survey: `LegFrames` and `Relayout` move drawn items when the survey data or loop closure moves the legs they were drawn on; `SketchPlacement` places a view's legs from the survey.
- `SketchScale` / `DrawingScale` (grid, scale bar, paper scale).

## Example

```kotlin
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.*

val store = SketchStore.open(surveyFolder, SketchView.PLAN)
val nodes = StrokeFilter.apply(fingerPoints, LineStyle.SMOOTH) ?: return
store.commit(listOf(SketchOp.Add(LineItem(store.newId(), "wall", Ink(), nodes))))
val marks = SketchRenderer().render(store.all.first())   // draw these on your canvas
```

## Gotchas

- Sketch coordinates are metres on the page at the survey scale, y down.
- Open one `SketchStore` per scrap file at a time; call `snapshot(renderer)` when you close it.
- Symbol names are Therion-style (`wall`, `pit`, `stalactite`...) so sketches can be taken further in Therion-like tools.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:sketch:publishToMavenLocal` and depend on `cavesurvey:sketch:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
