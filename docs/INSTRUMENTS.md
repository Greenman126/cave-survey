# Instruments

The BRIC4 is the first instrument. Everything instrument-specific sits behind one interface,
so the DistoX X310 (classic Bluetooth, next), DistoX BLE, Cavway and SAP can be added
without touching shot entry, storage or Survex.

## How the pieces fit

| Piece | Where | What it does |
|---|---|---|
| `InstrumentReading`, `InstrumentDriver`, `InstrumentHost` | `lib/instrument/.../instrument/Instrument.kt` | The common interface. A driver turns packets into readings; the host saves them. |
| `GattLink` | `lib/instrument/.../instrument/GattLink.kt` | A Bluetooth Low Energy link, shared by every BLE instrument. |
| `AndroidBleLink` | `app/.../instrument/AndroidBleLink.kt` | The Android version: one operation at a time, time limits, notifications or indications as the device offers. |
| `Bric4`, `Bric4Assembler`, `Bric4Driver` | `lib/instrument/.../instrument/` | The BRIC4 protocol, packet assembly, connecting, reconnecting and catching up from its memory. |
| `InstrumentRegistry` | `lib/instrument/.../instrument/InstrumentRegistry.kt` | Picks the driver from the advertised name (`BRIC4_…`) or service (58d0). |
| `LiveShots`, `SurveyInstrumentHost` | `lib/live-shots/.../live/LiveShots.kt` | Names stations and makes legs; saves into the open survey. |
| `InstrumentLedger` | `lib/live-shots/.../live/InstrumentLedger.kt` | Which survey each instrument last sent readings into. |
| `SimulatedBric4` | `lib/instrument/.../instrument/SimulatedBric4.kt` | A pretend BRIC4 for the tests and for trying the screens (debug builds list it as "Practice BRIC4"). |
| `InstrumentController`, `InstrumentButton` | `app/.../instrument/` | Finding, permissions and connecting; the instrument button at the top of the shot list (green dot connected, red not). A tap opens connecting; a long press also shows the remote Shot, Scan, Laser and Get missed buttons. |

The interface uses callbacks on one driver thread rather than Kotlin coroutines, so the core
stays free of libraries and every test runs on any computer.

## The BRIC4 protocol

The app's own code (`Bric4Protocol.kt`), written from the BRIC4's wire format below. The
tests in `Bric4ProtocolTest` check it against packets written out by hand from this table.
Numbers are little-endian.

| Characteristic | Use |
|---|---|
| 58d0 / 58d1 | Primary measurement: time (8 bytes: year, month, day, hour, minute, second, hundredths), distance, azimuth, clino as floats |
| 58d0 / 58d2 | Metadata: shot number, dip, roll, temperature, samples, type (0 shot, 1 scan) |
| 58d0 / 58d3 | Errors: two slots of code and values |
| 58d0 / 58d4 | Write a time here (8 time bytes then four `0` characters) and the BRIC4 sends again every measurement after it |
| 58e0 / 58e1 | Text commands: `shot`, `scan`, `laser`, `power off`, `clear memory` |

The app never sends `clear memory`: the memory is the backup for missed shots.

Each measurement arrives as primary, metadata and error packets. A repeat of the same primary
packet is ignored. A laser failure (codes 7 to 13) or a zero distance is not stored; the
screen says the shot failed. Sensor warnings (codes 1 to 6, 14, 15) are stored with the
reading, as a comment such as "BRIC4 warning: magnetometers disagree".

## Units

The BRIC4 sends metres and degrees. Readings are converted into the survey's own units
before they are stored (`LiveShots.inSurveyUnits`): a survey whose `survey.txt` says
`length=feet` gets feet in `shots.log`, and `survey.svx` tells Survex `*units tape feet`.
Grads are converted the same way. The `raw` packets keep the instrument's own values.

## Shots, legs and splays

Every reading is saved first, as a splay from the current station. When three normal shots in
a row agree (their vectors differ by under 5% of their length), the third
is saved as the next leg and the two before it get the same to-station, each as an edit line
in `shots.log`. Scan shots are always splays. Stations follow the shot list's "Next leg"
(the last leg's to-station, then the next number).

If the app stops between saving the third shot and naming the earlier two, all three readings
are still in the log; the earlier two just stay splays until renamed.

Backsights are marked on the shot list. A leg shot is a backsight when it is taken from an
earlier leg's to-station and either names that leg's from-station (3 to 2 after 2 to 3), or
points back along it within a loose window: length within 10% (or 30 cm), azimuth turned round
and inclination with the sign flipped within 15°. The second case is needed because a BRIC4
backsight is named as the next leg forward (3 to 4 rather than 3 to 2). A backsight that agrees
with its foresight (the mean of that leg's shots) within 2° on azimuth and on inclination, as
BCRA grade 5 asks, gets a quiet blue row; one further off gets a red row. Length is not judged.
When both are steeper than 75° only inclination is judged. Splays are never marked. See
`lib/survey-model/.../core/Backsights.kt`.

## Dropped links

After a drop the app tries again quickly three times (after 1, 2 and 4 seconds). If the
BRIC4 still can't be reached, it asks Android to wait for it in the background at low power
and reconnect the moment it is back in range (Android's "auto connect"). Every 60 seconds of
waiting it also makes one quick try, because the background wait can stall on some phones and
tablets. Disconnect (behind the instrument button) ends the wait. Shots taken meanwhile come in from the BRIC4's memory, as
below. To be confirmed on the Tab Active2: how soon it reconnects after walking back into range.

## No shot lost

The BRIC4 has no acknowledgement the app can hold back: Android's Bluetooth confirms each
indication before the app sees it. So the BRIC4's own memory is the safety net:

1. A reading counts as received only once it is synced to `shots.log`.
2. On every connect and every automatic reconnect, the app asks the BRIC4 for all readings
   after the newest one saved, so shots taken while the link was down come in. If the newest
   20 saved shot numbers have a gap, it asks from before the gap instead, which brings back a
   shot lost just before the app stopped.
3. When the shot numbers jump while connected, it asks from before the gap. If the memory
   doesn't fill it either, the screen names the missing numbers.
4. A reading sent twice is stored once, recognised by instrument and shot number (`src` and
   `idx` in `shots.log`).
5. The catch-up is skipped when the BRIC4 has been used for another survey since, so
   reopening an older survey never pulls in another survey's shots.

`lib/live-shots/src/test/.../live/Bric4CrashTest.kt` kills a stand-in app at random moments while a
simulated BRIC4 keeps shooting (and losing about one shot in ten on the way), and checks that
every shot the instrument took ends up in the survey exactly once.

Known limits:

- A survey's very first shot, if lost on the way, can't be told apart from an earlier survey's
  shots, so it isn't fetched. It is still in the BRIC4's memory.
- A measurement whose metadata packet is lost is stored without a shot number. When the
  catch-up brings it back with its number, it is recognised by its identical first packet
  (date, length and angles) and not stored twice. `Bric4FuzzTest` cuts the link at random
  points, including between a shot's two packets, and checks every shot is stored once.

## Permissions and Android versions

| Android | Needs |
|---|---|
| 8 to 11 (Tab Active2 is on 9) | Location permission and Location switched on; Android finds no Bluetooth devices otherwise. The app never reads the location. |
| 12 and later | Nearby devices permission (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`) |

The app asks for these the first time the instrument button is tapped, offers to turn Bluetooth on, and
points to Location settings when needed.

## To try with a real BRIC4

None of this has met a real BRIC4 yet. Worth checking:

- It is found by name (`BRIC4_` and its number) and connects on the Tab Active2 and a newer phone.
- Shot and Scan from the app take measurements; the BRIC4's own button works too.
- Three shots from the same spot make a leg; scans become splays.
- Writing a time to 58d4 does make it resend memory. Switch the BRIC4 off mid-survey, take
  shots on it, switch it back on: the shots should arrive. Also walk out of range and back.
- The clock fields: the app reads months as 1 to 12. A shot's time shows in `shots.log`'s
  `raw` field.
- Whether a failed shot uses up a shot number (if it does, a "didn't arrive" message may
  follow a failed shot).
