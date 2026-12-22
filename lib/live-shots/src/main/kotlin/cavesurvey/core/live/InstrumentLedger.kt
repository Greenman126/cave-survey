package cavesurvey.core.live

import cavesurvey.core.durable.Durable
import java.io.File

/**
 * Which survey each instrument last sent readings into, kept in the app's own files (not in
 * a survey folder). The memory catch-up uses it: after a BRIC4 has been used for another
 * survey, reopening an older survey must not pull the other survey's shots into it.
 *
 *     bric4-1234=/storage/emulated/0/Documents/CaveSurvey/Entrance series
 */
class InstrumentLedger(private val file: File) {
    private val map = LinkedHashMap<String, String>()

    init {
        try {
            if (file.exists()) file.readLines().forEach { l ->
                val i = l.indexOf('=')
                if (i > 0) map[l.substring(0, i)] = l.substring(i + 1)
            }
        } catch (_: Exception) {
            // A damaged ledger only costs a catch-up; it never touches survey data.
        }
    }

    @Synchronized fun lastSurvey(source: String): String? = map[source]

    @Synchronized fun knows(source: String): Boolean = source in map

    /** Notes that [source] sent a reading into [survey]. Writes only when it changes. */
    @Synchronized fun noteReading(source: String, survey: File) {
        if (map[source] == survey.path) return
        map[source] = survey.path
        try {
            file.parentFile?.mkdirs()
            Durable.replace(file, map.entries.joinToString("") { "${it.key}=${it.value}\n" }.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
        }
    }
}
