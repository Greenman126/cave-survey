# stats: survey statistics

Package `cavesurvey.core.stats`. Depends on [survey-model](../survey-model), [survey-store](../survey-store), [plot](../plot), [survex](../survex).

`SurveyStats.of(info, shots, survex)`: length (true, plan, vertical), legs, splays, stations, longest leg, highest and lowest station, extent, loops and the worst loop closure. Positions come from Survex when a result is given, otherwise from the simple traverse. `StatsTotals.of(list)` adds surveys up; `StatsFormat` prints lengths in feet or metres.

## Example

```kotlin
val s = SurveyStats.of(info, shots)
println(StatsFormat.length(s.length, info.lengthUnit))
```

## Gotchas

- Duplicate and surface legs are counted apart and left out of the length, as Survex does.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:stats:publishToMavenLocal` and depend on `cavesurvey:stats:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
