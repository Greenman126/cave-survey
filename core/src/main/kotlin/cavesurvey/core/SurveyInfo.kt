package cavesurvey.core

import java.io.File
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

    fun toText(): String {
        val sb = StringBuilder()
        sb.append(SurveyInfoFile.HEADER).append('\n')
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

/** Reads and writes `survey.txt`, falling back to the newest good backup if it is damaged. */
class SurveyInfoFile(private val folder: File) {
    companion object {
        const val NAME = "survey.txt"
        const val HEADER = "# cave-survey survey.txt v1"
    }

    val file get() = File(folder, NAME)
    private val backups get() = File(folder, SurveyFolder.BACKUPS)

    fun write(info: SurveyInfo) =
        Durable.replace(file, info.toText().toByteArray(Charsets.UTF_8), backupDir = backups)

    data class Loaded(val info: SurveyInfo?, val fromBackup: File?, val problem: String?)

    fun read(): Loaded {
        val main = file
        val problem = when {
            !main.exists() -> "survey.txt is missing"
            else -> SurveyInfo.parse(main.readBytes())?.let { return Loaded(it, null, null) }
                ?: "survey.txt is damaged"
        }
        for (b in Durable.backupsOf(NAME, backups).asReversed()) {
            val info = SurveyInfo.parse(b.readBytes())
            if (info != null) return Loaded(info, b, problem)
        }
        return Loaded(null, null, problem)
    }
}
