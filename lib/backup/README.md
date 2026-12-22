# backup: copy surveys to a card or folder

Package `cavesurvey.core.backup`. Depends on [survey-store](../survey-store), [durable](../durable).

`CardBackup(card).backup(surveyFolder)` copies a survey folder (without its `backups/`) to a removable card, safely: new files go into a temporary folder that is swapped in only when complete, with a manifest of sizes and CRCs. `backupAll(root)`, `list(tabletFolders)` (what's on the card and how it compares), `restore(dir, root)`.

`CardFolder` is the small interface it writes through (list, read, create, delete, rename, free space). The app's Android version (Storage Access Framework) is `app/.../backup/SafCardFolder.kt`; for a plain folder see the example in docs/REUSE.md.

## Example

A complete example that compiles and runs (it is part of the tests) is in [docs/REUSE.md](../../docs/REUSE.md#backup-safe-copies-to-a-card-or-folder).

## Gotchas

- A card that is full or taken out reports a `CardProblem` in plain words; nothing on the tablet is touched.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:backup:publishToMavenLocal` and depend on `cavesurvey:backup:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
