# survey-store: a survey on disk

Package `cavesurvey.core.store`. Depends on [survey-model](../survey-model), [durable](../durable), [survey-formats](../survey-formats).

One survey is one folder of readable files (see docs/FILES.md):

- `SurveyFolder.create(folder, info)` / `open(folder)`: opens a survey, checks and repairs it (`check`), and keeps `shots` up to date. `record(...)` appends a reading to `shots.log` and returns only once it is on disk (`RecordResult.Saved`); readings sent twice by an instrument come back as `Duplicate`; if the disk refuses, the reading is held in memory as `Pending` and written by `retryPending()`. Also `edit`, `delete`, `restore`, `setLrud`, `updateInfo`, and `survey.svx` kept up to date.
- `ShotLog`: the append-only `shots.log` (each line CRC-checked; damaged lines are skipped and reported, never deleted).
- `SurveyInfoFile`: `survey.txt`, falling back to the newest good backup.
- `SurveyLibrary(root)`: the folder of surveys: list, create, open, archive, delete archived, import an `ImportedSurvey`.
- `SurveyBackup.zip(folder)`: a dated zip of the survey in its `backups/` folder.

## Example

```kotlin
import cavesurvey.core.*
import cavesurvey.core.store.*

val library = SurveyLibrary(File("/data/CaveSurvey"))
val survey = library.create(SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES))
when (val r = survey.record(ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "0", to = "1")) {
    is RecordResult.Saved -> println("saved shot ${r.shot.id}")
    is RecordResult.Pending -> println("held, will retry: ${r.error.message}")
    is RecordResult.Duplicate -> {}
}
```

## Gotchas

- One `SurveyFolder` per folder per process; it is thread-safe (synchronized) but not safe across processes.
- `survey.svx` is written a moment after changes (`svxDelayMs`); call `flushSvx()` before reading it yourself.
- The shot log is never rewritten: an edit or delete is a new line.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:survey-store:publishToMavenLocal` and depend on `cavesurvey:survey-store:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
