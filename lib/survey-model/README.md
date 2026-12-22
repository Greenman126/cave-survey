# survey-model: cave survey data

Package `cavesurvey.core`. Depends on nothing but the Kotlin standard library.

Plain data and rules for a cave survey, with no files and no I/O:

- `Shot`: one reading (from, to, distance, azimuth, clino, flags, comment...). A splay has no to-station.
- `LogEntry` (`Reading`, `Edit`, `Delete`, `Restore`, `LrudEntry`): the lines of the append-only shot log, and `ShotReducer.reduce(entries)`, which replays them into the current list of shots.
- `LineCodec`: one log line = `body crc=xxxxxxxx`; `seal`/`unseal` add and check a CRC-32, `encodeValue`/`decodeValue` escape spaces, `%`, `=` and line breaks.
- `SurveyInfo`: what `survey.txt` holds (name, date, team, units, declination...), with `toText()` and `SurveyInfo.parse(bytes)`.
- `ShotRow.of(shots)`: groups repeated readings of one leg into a single row, as a shot list shows them.
- `Backsights`: finds backsights (the same leg read in reverse) and checks whether they agree.
- `Stations.next(shots)` / `Stations.nextName(name, shots)`: station naming ("7" to "8", "A15a" to "A15b").
- `Lengths` (feet and metres), `Lrud` (passage size at a station), `Extend` (left/right/vertical on the extended profile).

## Example

```kotlin
import cavesurvey.core.*

val entries = listOf(
    LogEntry.Reading(1, java.time.Instant.now(), ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "0", to = "1"),
)
val shots = ShotReducer.reduce(entries).shots
val (from, to) = Stations.next(shots)          // "1" to "2"
```

## Gotchas

- Distances are in the survey's own unit (`SurveyInfo.lengthUnit`, "metres" or "feet"); convert with `Lengths.toMetres`.
- Angles are degrees unless `SurveyInfo.angleUnit` is "grads". Clino is negative for down.
- `Shot.deleted` shots stay in the list (so they can be restored); filter them out before drawing or exporting.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:survey-model:publishToMavenLocal` and depend on `cavesurvey:survey-model:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
