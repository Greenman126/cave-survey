# Survex on the device

The app runs Survex's `cavern` on the phone or tablet after every saved change. It closes
loops properly, and its station positions feed the lineplot.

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

## Pieces

| Where | What |
|---|---|
| `survex/` | Cavern's sources, the build script and the PROJ stand-in (see `survex/README.md`) |
| `core/.../SvxWriter.kt` | Writes the shots as `.svx`; `build()` also returns which shot is on which line and the Survex name of each station |
| `core/.../survex/Cavern.kt` | Runs cavern in its own folder with a time limit and reads the results |
| `core/.../survex/Img3d.kt` | Reads cavern's `.3d` output (format 8): stations, legs, loop figures |
| `core/.../survex/CavernReport.kt` | Reads cavern's messages and its `.err` loop closure file |
| `core/.../survex/CavernLayout.kt` | Turns a run into the lineplot's `Layout`, falling back to the simple traverse |
| `app/.../SurvexPanel.kt` | The Survex line and details screen |

Station names are kept as typed (`*case preserve`). Names Survex can't take are cleaned
(`1.2` becomes `1_2`), and two names that would clean to the same thing get different Survex
names, so Survex never joins stations by mistake.

## Not yet

- Real-world coordinates (`*cs`, `*fix` against a grid): needs PROJ in place of the stand-in.
- Extended elevation from Survex's `extend` program; the lineplot's profile still unfolds the
  legs itself.
- Only English messages are bundled.
