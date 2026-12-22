// Copied from docs/REUSE.md ("durable: write files that survive a crash") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example1

import cavesurvey.core.durable.Durable
import java.io.File

fun example(dir: java.io.File) {
    val settings = File(dir, "settings.txt")
    // Write a temporary file, sync it, then rename it over the old one: a power cut leaves
    // the old file or the new one, never half of one. The old version goes to backups/.
    Durable.replace(settings, "units=feet\n".toByteArray(), backupDir = File(dir, "backups"), keepBackups = 5)
    Durable.replace(settings, "units=metres\n".toByteArray(), backupDir = File(dir, "backups"), keepBackups = 5)
    check(Durable.backupsOf("settings.txt", File(dir, "backups")).size == 1)

    // Append and sync before returning: once this returns, the line is on the storage chip.
    Durable.append(File(dir, "events.log"), "started\n".toByteArray())
}
