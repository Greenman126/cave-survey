# Survex on the device

The app runs Survex's `cavern` on the phone or tablet as you survey. It closes loops
properly, and its station positions feed the lineplot.

## When it runs

- When a survey is opened, straight away.
- After a change, once 1.5 seconds have passed with no further change, so a burst of
  instrument shots gives one run, not one per shot.
- Only when the legs change. Cavern is given the legs alone (no splays, comments or team),
  because splays and comments don't move stations. Adding a splay or editing a comment needs
  no run; the app draws splays itself from cavern's station positions.

Cavern has no way to process only what changed, so each run reads the whole survey. On a
desktop a 5,000-leg cave with 100 loops takes about 60 ms; expect a tablet to be several
times slower. A maze where nearly every station is a junction is much slower (Survex's work
grows with the cube of the junctions): a 30 by 30 grid took 5 s on a desktop. The details
screen shows how long each run took, to check on the tablet.

To go back to the first version's behaviour, set `AppModel.SURVEX_PAUSE_MS` to 0 (run after
every save) and pass `legsOnly = false` to `Cavern` in `CaveSurveyApp.makeCavern` (give
cavern the same text as `survey.svx`, splays and all).

## What you see

- **Survex line on the shot list.** Green: processed, with the number of loops and the worst
  loop's error. Amber: processed with warnings. Red: errors to fix. Grey: still working, or
  Survex couldn't run on this device. Tap it for the details.
- **Details.** Errors and warnings, each tied to the shot on that line ("Shot 7 → 7: Survey
  leg with same station at both ends"). Each loop with its stations, legs, length, how far
  cavern moved the end to close it and that as a percentage, worst first. Cavern's totals and,
  on request, its whole output.
- **Lineplot.** Uses cavern's adjusted positions once cavern has run on exactly the shots on
  screen. Until then, or while cavern reports errors, it uses the simple traverse, and the
  info panel says which.

## Keeping the survey safe

- Cavern never sees `Documents/CaveSurvey`. Each run writes a fresh `.svx`, made from the
  shots in memory, into its own empty folder in the app's cache, runs there, and the folder
  is deleted afterwards. The survey's own `survey.svx` is not used.
- Cavern runs as a separate program on its own thread. If it fails, hangs (stopped after 60
  seconds) or crashes, only that run is lost and the app shows what happened.
- If the shots change while cavern runs, the older answer is thrown away and a new run follows.
- Running cavern inside the app instead of as a program would save only its start-up (tens
  of milliseconds), but cavern ends its whole process on a fatal error, so a bad line could
  close the app. That's why it stays a separate program.

## Pieces

| Where | What |
|---|---|
| `survex/` | Cavern's sources, the build script and the PROJ stand-in (see `survex/README.md`) |
| `lib/survey-formats/.../formats/SvxWriter.kt` | Writes the shots as `.svx`; `build()` also returns which shot is on which line and the Survex name of each station |
| `lib/survex/.../survex/Cavern.kt` | Runs cavern in its own folder with a time limit and reads the results |
| `lib/survex/.../survex/Img3d.kt` | Reads cavern's `.3d` output (format 8): stations, legs, loop figures |
| `lib/survex/.../survex/CavernReport.kt` | Reads cavern's messages and its `.err` loop closure file |
| `lib/survex/.../survex/CavernLayout.kt` | Turns a run into the lineplot's `Layout`, falling back to the simple traverse |
| `app/.../SurvexPanel.kt` | The Survex line and details screen |

Station names are kept as typed (`*case preserve`). Names Survex can't take are cleaned
(`1.2` becomes `1_2`), and two names that would clean to the same thing get different Survex
names, so Survex never joins stations by mistake.

## Not yet

- Real-world coordinates (`*cs`, `*fix` against a grid): needs PROJ in place of the stand-in.
- Extended elevation from Survex's `extend` program; the lineplot's profile still unfolds the
  legs itself, using the directions set on the shot list (see LINEPLOT.md).
- Only English messages are bundled.
- Survex's warnings about splays (such as a compass reading over 360) aren't shown, since
  splays aren't sent to cavern.
