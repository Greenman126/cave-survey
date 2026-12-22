# export: sketch PDF and SVG, and everything at once

Package `cavesurvey.core.export`. Depends on [sketch](../sketch), [survey-formats](../survey-formats), [survey-sheet](../survey-sheet), [pdf](../pdf), [survex](../survex), [durable](../durable).

- `SketchDrawing`: one view of a survey's sketch (all scraps) with its centreline, at the drawing scale.
- `SketchPdf.write(drawings, info, appVersion)`: the sketches as a PDF at true paper scale, tiled over Letter pages with a grid and page index.
- `SketchSvgExport.write(drawing, info, appVersion)`: one view as an SVG at paper scale, each scrap its own layer.
- `SurveyExport.bytes(format, ...)` / `writeAll(folder, formats, ...)`: every format at once (`ExportFormat`: Survex, Compass, Walls, CSV, survey sheet PDF, sketch PDF, sketch SVG).

## Example

```kotlin
val drawing = SketchDrawing(SketchView.PLAN, items, centreline, ratio = 500, lengthUnit = "metres")
val pdf: ByteArray = SketchPdf.write(listOf(drawing), info, appVersion = "1.0")
val svg: String = SketchSvgExport.write(drawing, info, appVersion = "1.0")
```

## Gotchas

- The scale is 1:`ratio` (for example 1:500 metric, 1:240 for 1 inch = 20 feet).

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:export:publishToMavenLocal` and depend on `cavesurvey:export:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
