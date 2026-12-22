# survey-sheet: printable survey sheet

Package `cavesurvey.core.sheet`. Depends on [survey-formats](../survey-formats), [pdf](../pdf).

`SurveySheet.write(data, appVersion)`: a PDF of the survey's notes, the kind cavers fill in by hand underground: one row per station with the leg to the next, LRUD, and comments, 11 stations a page.

## Example

A complete example that compiles and runs (it is part of the tests) is in [docs/REUSE.md](../../docs/REUSE.md#survey-sheet-printable-notes-sheet).

## Gotchas

- Uses the survey's unit for lengths, as typed.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:survey-sheet:publishToMavenLocal` and depend on `cavesurvey:survey-sheet:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
