# SD card backup

A copy of every survey kept on the SD card, updated as you go, so a dead or lost tablet
doesn't lose a trip. The surveys in `Documents/CaveSurvey` stay the real record; the card
only ever gets copies.

## Setting it up

Surveys screen › **SD card** › **Pick the SD card**. Android's folder picker opens at the
card (open its side menu if it shows something else); tap **Select** or **Use this folder**.
Writing to a removable card on Android 9 and later is only allowed in a folder picked this
way (the Storage Access Framework), and Android lets the app keep writing there after a
restart. The copies go in a `CaveSurvey` folder inside the picked folder.

If the picked folder is on the tablet's own storage the dialog says so, since that copy would
die with the tablet.

## When copies are made

- The open survey is looked at every 5 seconds and any file that changed is copied: a shot
  reaches the card within about 5 seconds.
- When a survey is closed, and when the app leaves the screen.
- Every survey is brought up to date at start-up, so changes made while the card was out
  are copied once it is back.

The copying runs on its own low-priority thread and only reads the survey folders, so it never
holds up saving a shot and can't change the tablet's copy. Only changed files are written
(`card-backup.txt` records each file's size, time and checksum).

## On the card

    CaveSurvey/
      Upper-Passage/
        survey.txt  shots.log  survey.svx  sketches/...   the same files as on the tablet
        card-backup.txt                                   what was copied, and from which survey

The tablet's own `backups/` folder (older copies and zips) is not copied. A computer can read
the card directly: `survey.svx` opens in Survex and the sketches' SVG files in a browser.

## Keeping the card copy whole

- A file is replaced by writing `name.new` in full, then deleting `name`, then renaming. At
  every moment the card holds one whole copy (`name`, or `name.new` alone if the tablet died
  between the delete and the rename). The next copy finishes such a swap before anything else.
- Nothing on the card is deleted except its own old copies, so a backup of an earlier trip
  stays there even after the survey is gone from the tablet.
- A card folder is only written for the survey it was made for. `shots.log` is only ever added
  to, so the same survey's `shots.log` always starts with what was copied. A different survey
  with the same name (a new tablet, the same card) gets its own folder, `Upper-Passage-2`.
  Two surveys with no shots yet are told apart by their date.

## Card missing, full or locked

The backup pauses and the Surveys screen says so; the open survey shows one notice when it
first happens. Nothing else changes: surveys carry on saving on the tablet. While paused the
app looks for the card every 30 seconds and catches everything up once it is back.

A full card keeps its last good copy. When the card says how much room it has, nothing is
written without 1 MB spare; otherwise a failed write's half copy is removed.

## Restoring

Surveys screen › **SD card** › **Restore a survey** lists the surveys on the card with their
date, number of readings and when they were last copied; ones already on this tablet say so.
**Restore** copies the survey into a new folder in `Documents/CaveSurvey`: it is built in a
hidden `.restoring` folder and moved into place in one step, and it never replaces a folder
that is there (a second copy gets `-2`). The restored survey then opens through the normal
checks, and its next backups carry on in the same card folder.

On a new tablet: put the card in, install the app, pick the same card, then restore.

## Code

- `lib/backup/.../backup/CardBackup.kt`: copying, the safe swap, matching surveys to card folders,
  listing and restoring. Plain Kotlin, tested in `CardBackupTest` against a card made of
  plain files that can be pulled out, filled up or made to fail mid-write (including 300
  rounds of random failures).
- `app/.../backup/SafCardFolder.kt`: the card through `DocumentsContract`.
- `app/.../backup/CardBackupController.kt`: the thread, the timing and the status.
- `app/.../backup/CardBackupUi.kt`: the Surveys screen line and the dialog.

To try on a real tablet: picking the card in the Tab Active2's picker, pulling the card with a
survey open (and putting it back), a nearly full card, and restoring onto a second device.
