# Survey folders and files

Every survey is a folder in `Documents/CaveSurvey/`:

| File | Holds | Written |
|---|---|---|
| `survey.txt` | Name, date, team, units, declination, instrument, comment, and `archived=yes` for an archived survey | Replaced whole on change; older copies in `backups/` |
| `shots.log` | Every reading, edit, delete and restore, one line each | Appended and synced line by line; never rewritten |
| `survey.svx` | The current shots as Survex data | Replaced whole 2 seconds after the last change (at most 10 seconds behind), when the app leaves the screen, and when a survey is closed or opened behind `shots.log` |
| `sketches/plan-1.log`, `profile-1.log` | Every sketch stroke and edit, one line each | Appended and synced line by line; trimmed after each SVG snapshot |
| `sketches/plan-1.svg`, `profile-1.svg` | The whole sketch, viewable in any browser | Replaced whole every 50 changes and on close (see `docs/SKETCH.md`) |
| `backups/` | The last 20 copies of `survey.txt` and of each sketch SVG, and dated zips of the folder | Automatically, and a zip each time a survey is closed |

With SD card backup on, a copy of each survey folder (without `backups/`) is kept in
`CaveSurvey/` on the card; see `docs/CARD-BACKUP.md`.

## shots.log

    # cave-survey shots.log v1
    1 2026-12-21T14:03:12.345Z reading kind=manual from=0 to=1 dist=4.312 az=231.4 inc=-12.6 crc=cb1ce073
    2 2026-12-21T14:05:40.101Z edit shot=1 to=1a comment=pit%20on%20left crc=15ff9cce
    3 2026-12-21T14:06:02.009Z delete shot=1 crc=b5d9202a
    4 2026-12-21T14:09:15.220Z lrud station=1 l=1.2 r= u=3 d=0.5 crc=…

- Each line starts with its entry number and UTC time, then the kind of entry.
- `reading` is a measurement: `kind` (shot, scan or manual), stations, `dist` in the
  survey's unit (`length=` in `survey.txt`: feet for new surveys unless metres is picked,
  metres for surveys made before feet became the default; no `length=` means metres), `az` and `inc` in degrees
  (`inc` negative for down), and for instrument readings `src` (which device), `idx` (its
  shot number, used to skip readings sent twice), `roll`, `dip` and `raw` (packet bytes).
- `edit`, `delete` and `restore` point at a reading by its number with `shot=`. An empty
  value in an edit clears that field.
- `lrud` is a passage size typed in for a station: `station=A3 l=4.2 r= u=7 d=1.5`, in the
  survey's unit. The newest one for a station replaces any before it. An empty side was not
  typed, so the app estimates it from the station's splays; all four empty puts the station
  back to splays alone. Builds older than this one read an `lrud` line as damaged and skip it.
- Spaces, `%`, `=` and line breaks inside values are written as `%20`, `%25`, `%3D` and so on.
- `crc=` is the CRC-32 of everything before ` crc=`. A line that fails it is skipped with
  a warning and the rest of the file is read normally. Nothing is ever deleted from the file.

The current shot list is worked out by reading the file from the top. Entry numbers are
never reused, even after damage.

## Archived surveys

Press and hold a survey on the Surveys screen to archive it. Archiving only writes
`archived=yes` into `survey.txt` (its old copy goes to `backups/` as usual); the folder, its
shots and sketches stay where they are. Archived surveys are hidden from the list and left
out of the all-surveys stats, but they are still checked at start-up and still copied to
the SD card, and the card copy carries the flag (a restored archived survey comes back
archived). **Archived (n)** at the bottom of the list shows them; press and hold one to
unarchive it, or to delete it for good after a second question. Only an archived survey can
be deleted: its folder is renamed to a hidden `.deleting-…` name in one step, then removed.
The SD card copy is never deleted.
