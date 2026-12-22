# plot: positions, plan and profiles

Package `cavesurvey.core.plot`. Depends on [survey-model](../survey-model).

- `SimpleTraverse.layout(info, shots)`: station positions by adding up the legs from the first station (loops not adjusted), as a `Layout` (stations, legs, splays, misclosures). `survex` gives loop-closed positions with the same `Layout` type.
- `ExtendedProfile.unfold(layout, shots)`: the extended (unrolled) profile, honouring each leg's `Extend`.
- `ProjectedProfile.project(layout, facing)` and `bestFacing(layout)`: the projected profile seen from a bearing.
- `Turn` (a 3D view direction), `Reach`, `normalizeBearing`, `bearingLabel`, `compassPoint`.

## Example

```kotlin
import cavesurvey.core.plot.*

val layout = SimpleTraverse.layout(info, shots)
val profile = ExtendedProfile.unfold(layout, shots)
val projected = ProjectedProfile.project(layout, ProjectedProfile.bestFacing(layout))
```

## Gotchas

- Positions are in metres (east, north, up), whatever the survey unit.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:plot:publishToMavenLocal` and depend on `cavesurvey:plot:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
