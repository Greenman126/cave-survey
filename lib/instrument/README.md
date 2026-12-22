# instrument: BRIC4 over Bluetooth LE

Package `cavesurvey.core.instrument`. Depends on nothing but the Kotlin standard library.

The instrument layer, with no Android code and no survey storage:

- `GattLink` / `GattCallback`: the few Bluetooth LE operations a driver needs (open, subscribe, write, close). The app's Android implementation is `app/.../instrument/AndroidBleLink.kt`, one file you can copy.
- `Bric4` (packet layouts, commands, error codes), `Bric4Assembler` (primary + metadata + errors packets into one `InstrumentReading`), `Bric4Driver` (connect, reconnect, catch up on shots taken while out of range).
- `InstrumentHost`: what the driver calls with each reading and state change. You implement it; `live-shots` has one that saves into a survey.
- `InstrumentRegistry.identify(name, services)`: picks the driver from the advertised name or service.
- `SimulatedBric4`: a pretend BRIC4 that is also a `GattLink`, for tests and demos (drop packets, lose the link, take shots).
- `DriverLoop` / `ExecutorLoop`: the single thread the driver runs on.

## Example

```kotlin
import cavesurvey.core.instrument.*

val sim = SimulatedBric4()
val loop = ExecutorLoop("bric4")
val driver = Bric4Driver(sim.name, sim, myHost, loop)   // myHost: your InstrumentHost
driver.connect()
sim.takeShot(distance = 4.2, azimuth = 120.0, clino = -10.0)   // myHost.record(...) is called
```

## Gotchas

- Everything in a driver runs on its `DriverLoop`; call it from that loop or post to it.
- `InstrumentHost.record` must save the reading before returning `SaveOutcome.SAVED`; the driver uses that to decide what to fetch again after a reconnect.
- Not yet tried with a real BRIC4 (see docs/INSTRUMENTS.md).

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:instrument:publishToMavenLocal` and depend on `cavesurvey:instrument:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
