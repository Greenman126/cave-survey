# survey-formats: import and export survey files

Package `cavesurvey.core.formats and cavesurvey.core.importer`. Depends on [survey-model](../survey-model).

- Import: `SurveyImport.detect(fileName, bytes)` and `SurveyImport.read(fileName, bytes)` read Survex `.svx`, Compass `.dat` and TopoDroid `.zip` archives into `ImportedSurvey`s (info, shots, notes on anything skipped). `SurvexImport`, `CompassImport` and `TopoDroidImport` can be called directly.
- Export: `SvxWriter.write(info, shots)` (Survex), `CompassExport.write(data)`, `WallsExport.write(data)`, `CsvExport.write(info, shots)`.
- `ExportData(info, shots, typed)`: the legs, splays and stations ready for export, with LRUD per station, typed or estimated from splays (`ExportData.lrud`, `estimated`, `facing`).

## Example

```kotlin
import cavesurvey.core.formats.*
import cavesurvey.core.importer.SurveyImport

val result = SurveyImport.read("cave.svx", bytes)
val first = result.surveys.first()
val svx: String = SvxWriter.write(info, shots)
val dat: String = CompassExport.write(ExportData(info, shots), appVersion = "1.0")
```

## Gotchas

- Imports throw `ImportException` with a plain-words message for files they can't read; files over `SurveyImport.LARGEST_FILE` are refused.
- Compass and Walls limit station name length and characters; `ExportData` renames stations when it must and the export lists the renames.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:survey-formats:publishToMavenLocal` and depend on `cavesurvey:survey-formats:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
