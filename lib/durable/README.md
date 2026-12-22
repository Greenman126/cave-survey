# durable: crash-safe file writes

Package `cavesurvey.core.durable`. Depends on nothing but the Kotlin standard library.

The only two ways the app writes files, so that pulling the battery or killing the app can never leave a half-written file in place of a good one.

- `Durable.append(file, bytes)`: appends in one write and forces it to the storage chip (fsync) before returning. Used for logs that only grow.
- `Durable.replace(file, bytes, backupDir, keepBackups)`: writes a temporary file next to the target, syncs it, then renames it over the old one atomically (and syncs the folder). With `backupDir` it keeps the last `keepBackups` copies, newest last (`Durable.backupsOf`).
- Temporary files have `Durable.TMP_MARK` (`.tmp-`) in their names; a reader that finds one after a crash can delete it.

## Example

```kotlin
import cavesurvey.core.durable.Durable
import java.io.File

val f = File(dir, "settings.txt")
Durable.replace(f, "units=feet\n".toByteArray(), backupDir = File(dir, "backups"), keepBackups = 5)
Durable.append(File(dir, "events.log"), "started\n".toByteArray())
```

## Gotchas

- Needs a file system with atomic rename (any normal Linux, macOS, Windows or Android storage). On Android this means minSdk 26 or newer.
- `append` writes all the bytes in one call; keep each record on one line and add your own checksum if you need to detect a torn last line (see `LineCodec` in survey-model).

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:durable:publishToMavenLocal` and depend on `cavesurvey:durable:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
