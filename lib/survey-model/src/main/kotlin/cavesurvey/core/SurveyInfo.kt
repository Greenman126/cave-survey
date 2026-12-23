package cavesurvey.core

import java.time.LocalDate

/** What `survey.txt` holds. */
data class SurveyInfo(
    val name: String,
    val date: LocalDate = LocalDate.now(),
    val team: String = "",
    /** "metres" or "feet". */
    val lengthUnit: String = "metres",
    /** "degrees" or "grads". */
    val angleUnit: String = "degrees",
    /** Magnetic declination in degrees, or null if not set. */
    val declination: Double? = null,
    val instrument: String = "",
    val comment: String = "",
    /** The cave the survey is in, for the survey sheet and exports. Empty in older surveys. */
    val cave: String = "",
    /** Who drew the sketches. Empty in older surveys. */
    val sketcher: String = "",
    /** Hidden from the survey list. The survey and its files are kept as they are. */
    val archived: Boolean = false,
) {
    /** "Cave: …" and "Sketcher: …" for whichever are filled in, for the title lines of exports. */
    fun caveAndSketcher(): List<String> = buildList {
        cave.trim().takeIf { it.isNotEmpty() }?.let { add("Cave: $it") }
        sketcher.trim().takeIf { it.isNotEmpty() }?.let { add("Sketcher: $it") }
    }

    /** The survey comment's lines, trimmed, without empty ones, for exports that take a line at a time. */
    fun commentLines(): List<String> = comment.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun toText(): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        fun kv(k: String, v: String) { sb.append(k).append('=').append(LineCodec.encodeValue(v)).append('\n') }
        kv("name", name)
        kv("date", date.toString())
        kv("team", team)
        kv("length", lengthUnit)
        kv("angles", angleUnit)
        kv("declination", declination?.let { LineCodec.num(it) } ?: "")
        kv("instrument", instrument)
        kv("comment", comment)
        // Added after v1 shipped; older copies of the app skip keys they don't know.
        kv("cave", cave)
        kv("sketcher", sketcher)
        // Only archived surveys carry the key, so archiving changes nothing else in the file.
        if (archived) kv("archived", "yes")
        val body = sb.toString()
        return body + "crc=" + LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) + "\n"
    }

    companion object {
        /** The first line of `survey.txt`. */
        const val HEADER = "# cave-survey survey.txt v1"

        /** Parses `survey.txt`, or returns null if it is damaged. */
        fun parse(bytes: ByteArray): SurveyInfo? {
            val text = String(bytes, Charsets.UTF_8)
            val at = text.lastIndexOf("crc=")
            if (at < 0) return null
            val body = text.substring(0, at)
            val given = text.substring(at + 4).trim()
            if (LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) != given) return null
            val f = HashMap<String, String>()
            try {
                for (line in body.lines()) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    val eq = line.indexOf('=')
                    if (eq <= 0) return null
                    f[line.substring(0, eq)] = LineCodec.decodeValue(line.substring(eq + 1))
                }
                return SurveyInfo(
                    name = f["name"] ?: return null,
                    date = LocalDate.parse(f["date"] ?: return null),
                    team = f["team"] ?: "",
                    lengthUnit = f["length"] ?: "metres",
                    angleUnit = f["angles"] ?: "degrees",
                    declination = f["declination"]?.takeIf { it.isNotEmpty() }?.toDouble(),
                    instrument = f["instrument"] ?: "",
                    comment = f["comment"] ?: "",
                    cave = f["cave"] ?: "",
                    sketcher = f["sketcher"] ?: "",
                    archived = f["archived"] == "yes",
                )
            } catch (e: Exception) {
                return null
            }
        }
    }
}
