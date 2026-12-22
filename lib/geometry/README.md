# geometry: small 2D geometry

Package `cavesurvey.core.geom`. Depends on nothing but the Kotlin standard library.

`P2` points, `Affine` transforms, `Path2` paths of move/line/cubic segments (`Seg`), `Box` bounds, `Path2.flatten()` into polylines, `Measure` (walk along a polyline by distance), `cubicAt`, `segmentDistance`, `angleOf`. No dependencies.

## Example

```kotlin
import cavesurvey.core.geom.*

val p = Path2(listOf(Seg.MoveTo(P2(0.0, 0.0)), Seg.CubicTo(P2(1.0, 0.0), P2(1.0, 1.0), P2(2.0, 1.0))))
val box = p.transform(Affine.scale(2.0, 2.0)).bounds()
```

## Gotchas

- y grows downwards, as on a screen; use `Path2.mirrorY()` for y-up output such as PDF.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:geometry:publishToMavenLocal` and depend on `cavesurvey:geometry:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
