// Copied from docs/REUSE.md ("survey-model: shots, the shot log and station names") by ReuseGuideTest. Edit the guide, not this file.
@file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "unused", "UnusedImport")

package cavesurvey.core.reuse.examples.example3

import cavesurvey.core.*
import java.time.Instant

fun example(dir: java.io.File) {
    // shots.log is a list of entries: readings, edits, deletes. Replaying them gives the shots.
    val t = Instant.parse("2026-12-22T10:00:00Z")
    val entries = listOf(
        LogEntry.Reading(1, t, ShotKind.MANUAL, 4.31, 231.4, -12.6, from = "1", to = "2"),
        LogEntry.Reading(2, t, ShotKind.MANUAL, 4.33, 51.6, 12.4, from = "2", to = "1"),   // backsight
        LogEntry.Reading(3, t, ShotKind.SHOT, 1.20, 140.0, 0.0, from = "2"),                // splay
        LogEntry.Reading(4, t, ShotKind.MANUAL, 6.02, 198.0, -3.5, from = "2", to = "3"),
        LogEntry.Edit(5, t, 1, mapOf("comment" to "tight crawl")),
    )
    val shots = ShotReducer.reduce(entries).shots
    check(shots[0].comment == "tight crawl")

    // The next leg's station names (from the last leg's end), and a single name's successor.
    check(Stations.next(shots) == ("3" to "4"))
    check(Stations.nextName("A07", shots) == "A08")
    check(Stations.nextName("A15a", shots) == "A15b")

    // One shot-log line: the entry's text plus a CRC, so a damaged line is spotted.
    val line = LineCodec.seal(entries[0].body())
    check(LogEntry.parse(LineCodec.unseal(line.toByteArray())!!) == entries[0])

    // Backsights: which shot read which leg backwards, and whether they agree.
    val info = SurveyInfo("Upper Passage", lengthUnit = Lengths.METRES)
    val checks = Backsights.checks(shots, info)
    check(checks.isNotEmpty() && Backsights.agree(checks.values.toList()) == true)

    // survey.txt
    val text = info.toText()
    check(SurveyInfo.parse(text.toByteArray()) == info)
}
