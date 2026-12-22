# Importing surveys

**Import** on the survey list reads a survey file from another program and makes a new
survey from it. An import never changes a survey already in the app: each survey is written
whole into a hidden `.import-…` folder and then renamed to a free folder name, so a crash
part-way leaves nothing half-made in the list, and a name already in use gets `-2`, `-3`.
Before anything is saved the app shows what the file holds, with any notes on what was left
out. Imported shots are marked with where they came from (`src=imported from Survex` in
`shots.log`, the Instrument column of the CSV export).

| File | Becomes |
|---|---|
| Survex `.svx` | One survey per `*begin` block that holds shots, with that block's `*date`, `*team` (`pictures` is the sketcher), `*units`, `*declination` and `*instrument`. Normal data in any column order, backsights (as shots taken back the other way), `*calibrate`, `*flags duplicate/surface/splay`, `*case`. Splays: `-`, `.`, `..` stations, or a made-up station under `*flags splay` (TopoDroid's `1a`). Passage data becomes LRUD splays. The app's own Survex files come back exactly, excluded shots included. |
| Compass `.dat` | One survey per survey in the file (they are separated by form feeds), named by `SURVEY NAME` with the cave from the first line. Compass stores feet and degrees; surveys whose FORMAT says metres come in as metres, the rest as feet. Backsights become shots the other way (turned round first if the file stored them corrected), LRUD becomes four splays, `CORRECTIONS` are applied, flag `L` is duplicate, `X` and `P` are excluded. |
| TopoDroid archive `.zip` | TopoDroid's own backup (Archive, in TopoDroid's `zip` folder): `manifest` and `survey.sql`. Every shot as TopoDroid holds it: the extra shots of a leg stay as repeated legs, splays as taken (a splay with only a To station is turned round), surface/duplicate/commented flags, left/right/vertical extend. Deleted and overshoot shots and shots with no station are left out; sketches, photos and audio are not brought in. TopoDroid keeps metres; the survey comes in in feet, the unit new surveys use. |

TopoDroid's Survex and Compass exports also import, through the readers above, but the
archive keeps more (every shot of a three-shot leg, splays as taken, flags).

Not read yet: `*include` (import that file on its own), `*fix`, `*equate`, `*entrance`,
`*declination auto`, and Survex diving, cartesian, cylpolar and two-line data. Each is listed
in the notes on the import screen.

Passage sizes are kept as splays because the app records splays, not LRUD. The splays point
square to the passage as the export code works it out, so Walls, Compass and the survey
sheet get the same LRUD back.
