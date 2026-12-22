# survex: run Survex cavern and read its results

Package `cavesurvey.core.survex`. Depends on [survey-model](../survey-model), [plot](../plot), [survey-formats](../survey-formats).

- `Cavern(executable, messageDir, workRoot).process(info, shots)`: writes the survey as `.svx`, runs Survex's `cavern` in its own folder with a time limit, and returns a `SurvexResult`: loop-closed station positions, loop closures, errors and warnings tied back to shot ids, and cavern's summary.
- `Img3d.read(bytes)`: reads cavern's `.3d` file (format 8).
- `CavernReport.messages(output, svxName)` and `errFile(text)`: parse cavern's messages and `.err` file.
- `CavernLayout(result)`: turns a result into the same `Layout` the plot library uses, falling back to the simple traverse for stations cavern couldn't place.

## Example

```kotlin
val cavern = Cavern(File("/usr/bin/cavern"), File("/usr/share/survex"), File("/tmp/cavern-runs"))
val result = cavern.process(info, shots)
if (result.processed) result.loops.forEach { println("${it.stations} ${it.percent}%") }
```

## Gotchas

- You need a `cavern` program. The repository builds one from `survex/` (`./gradlew :lib:survex:buildHostCavern` for this computer; the app builds it for Android with the NDK) and its message file is in `survex/assets/survex`.
- `cavern` is GPL software (Survex); this library only runs it as a separate program.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:survex:publishToMavenLocal` and depend on `cavesurvey:survex:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
