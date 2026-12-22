# live-shots: instrument readings into a survey

Package `cavesurvey.core.live`. Depends on [instrument](../instrument), [survey-store](../survey-store), [durable](../durable).

- `LiveShots(survey).record(reading)`: saves an instrument reading into a `SurveyFolder` first as a splay from the current station, then, when three normal shots in a row agree, turns them into the next leg with the next station name. Scan shots stay splays. Backsights are recognised.
- `SurveyInstrumentHost(survey, onRecorded, stateChanged, notice, ledger)`: an `InstrumentHost` (from `instrument`) that does the above, for a `Bric4Driver`.
- `InstrumentLedger`: which survey each instrument last sent readings into, so a reconnect catches up into the right one.

## Example

```kotlin
val host = SurveyInstrumentHost(survey, onRecorded = { println(it.outcome) }, stateChanged = {}, notice = ::println)
val driver = Bric4Driver(deviceName, gattLink, host, ExecutorLoop("bric4"))
driver.connect()
```

## Gotchas

- The reading is saved before any leg is made, so a crash between the two leaves a splay that can be renamed, never a lost reading.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:live-shots:publishToMavenLocal` and depend on `cavesurvey:live-shots:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
