package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import java.time.LocalDate
import kotlin.math.abs

/**
 * Reads a Compass survey data file (.dat). A file holds one or more surveys, separated by a
 * form feed; each becomes its own survey in the app, named by its SURVEY NAME and with its
 * date, team and declination.
 *
 * Compass keeps every length in decimal feet and every angle in degrees, whatever the FORMAT
 * line says the notebook used. Surveys whose notebook was in metres come in as metres, the rest
 * as feet. Backsights become shots taken back the other way, LRUD becomes four splays per
 * station, and the CORRECTIONS line is applied to the readings.
 */
object CompassImport {
    const val MISSING = -900.0

    fun read(text: String, fileName: String): List<ImportedSurvey> =
        text.split('\u000c').mapNotNull { chunk -> survey(chunk, fileName) }

    private fun survey(chunk: String, fileName: String): ImportedSurvey? {
        val lines = chunk.split('\n').map { it.trimEnd('\r') }.dropWhile { it.isBlank() }
        if (lines.none { it.trimStart().startsWith("SURVEY NAME:", ignoreCase = true) }) return null
        val notes = ArrayList<String>()
        val cave = lines.first().trim()
        var name = ""
        var date: LocalDate? = null
        var comment = ""
        var team = ""
        var declination = 0.0
        var format = ""
        var corr = doubleArrayOf(0.0, 0.0, 0.0)
        var corr2 = doubleArrayOf(0.0, 0.0)
        var dataStart = -1
        var i = 1
        while (i < lines.size) {
            val l = lines[i].trim()
            val upper = l.uppercase()
            when {
                upper.startsWith("SURVEY NAME:") -> name = l.substring(12).trim()
                upper.startsWith("SURVEY DATE:") -> {
                    val at = upper.indexOf("COMMENT:")
                    val datePart = if (at >= 0) l.substring(12, at) else l.substring(12)
                    if (at >= 0) comment = l.substring(at + 8).trim()
                    date = parseDate(datePart)
                    if (date == null) notes += "Couldn't read the date \"${datePart.trim()}\"."
                }
                upper.startsWith("SURVEY TEAM:") -> {
                    val rest = l.substring(12).trim()
                    team = rest.ifEmpty { lines.getOrNull(i + 1)?.trim().orEmpty().also { i++ } }
                }
                upper.startsWith("DECLINATION:") -> {
                    declination = after(l, "DECLINATION:")?.toDoubleOrNull() ?: 0.0
                    format = after(l, "FORMAT:") ?: ""
                    numbersAfter(l, "CORRECTIONS:", 3)?.let { corr = it }
                    numbersAfter(l, "CORRECTIONS2:", 2)?.let { corr2 = it }
                }
                upper.startsWith("FROM") && " TO" in upper -> { dataStart = i + 1; break }
            }
            i++
        }
        if (dataStart < 0) return null

        val metres = format.getOrNull(1)?.uppercaseChar() == 'M'
        val unit = if (metres) Lengths.METRES else Lengths.FEET
        fun len(feet: Double) = if (metres) feet * Lengths.METRES_PER_FOOT else feet
        // 11 characters: no backsights noted. 12 or 13: the 12th says B (backsights) or N.
        // 15: a five-item shot order, so the backsight letter is the 14th. The last letter of
        // 13 and 15 says whether LRUD is at the From (F) or To (T) station.
        val backsights = when (format.length) {
            12, 13 -> format[11].uppercaseChar() == 'B'
            15 -> format[13].uppercaseChar() == 'B'
            else -> null
        }
        val lrudAtTo = (format.length == 13 || format.length == 15) && format.last().uppercaseChar() == 'T'

        val shots = ArrayList<ImportedShot>()
        val lrud = LinkedHashMap<String, List<Double?>>()
        var turned = 0
        for (k in dataStart until lines.size) {
            val raw = lines[k]
            if (raw.isBlank()) continue
            val row = parseRow(raw, backsights) ?: run { notes += "A line that isn't a shot was skipped: ${raw.trim().take(40)}"; null } ?: continue
            if (row.from == row.to && row.length == 0.0) {
                // A zero-length shot from a station to itself only carries that station's LRUD.
                val sides = listOf(row.left, row.right, row.up, row.down).map { v -> v.takeIf { it >= 0.0 }?.let(::len) }
                if (row.from !in lrud && sides.any { it != null }) lrud[row.from] = sides
                continue
            }
            val length = len(row.length + corr[2])
            val flags = buildSet {
                if ('X' in row.flags || 'P' in row.flags) add(ShotFlag.EXCLUDED)
                if ('L' in row.flags) add(ShotFlag.DUPLICATE)
            }
            val fore = if (row.bearing > MISSING && row.inc > MISSING) (SurveyImport.normAz(row.bearing + corr[0]) to (row.inc + corr[1]))
                else if (row.inc > MISSING && abs(abs(row.inc) - 90.0) < 1e-9) (0.0 to row.inc) else null
            var back = if (row.bearing2 != null && row.bearing2 > MISSING && row.inc2 != null && row.inc2 > MISSING)
                (SurveyImport.normAz(row.bearing2 + corr2[0]) to (row.inc2 + corr2[1])) else null
            if (fore != null && back != null) {
                // Backsights are kept as read, about opposite the foresight. A file that stored
                // them already turned round gives a back bearing near the fore bearing.
                val diff = abs(((back.first - fore.first) % 360.0 + 540.0) % 360.0 - 180.0)
                val vertical = abs(abs(fore.second) - 90.0) < 1e-9
                if (!vertical && diff < 90.0) { back = SurveyImport.reversed(back.first, back.second); turned++ }
            }
            if (fore == null && back == null) { notes += "Shot ${row.from} to ${row.to} has no bearing and was skipped."; continue }
            val c = row.comment.ifBlank { null }
            fore?.let { shots += ImportedShot(row.from, row.to, length, it.first, it.second, c, flags) }
            back?.let { shots += ImportedShot(row.to, row.from, length, it.first, it.second, if (fore == null) c else null, flags) }
            val at = if (lrudAtTo) row.to else row.from
            val sides = listOf(row.left, row.right, row.up, row.down).map { v -> v.takeIf { it >= 0.0 }?.let(::len) }
            if (at !in lrud && sides.any { it != null }) lrud[at] = sides
        }
        if (turned > 0) notes += "$turned backsight${if (turned == 1) " was" else "s were"} stored already turned round and came in as read."
        val withLrud = SurveyImport.withLrud(shots, lrud, notes)
        if (shots.isEmpty()) return null

        // The app's own Compass files put "Sketcher: …" and "Cave Survey <version>" in the comment.
        val parts = comment.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        val sketcher = parts.firstOrNull { it.startsWith("Sketcher: ") }?.removePrefix("Sketcher: ")?.trim() ?: ""
        val surveyComment = parts.filterNot { it.startsWith("Sketcher: ") || it.startsWith("Cave Survey ") }.joinToString(" - ")
        val info = SurveyInfo(
            // Compass names have no spaces; underscores usually stand for them.
            name = name.replace('_', ' ').trim().ifEmpty { fileName },
            date = date ?: LocalDate.now().also { notes += "The survey gives no date, so today's date was used." },
            team = team,
            lengthUnit = unit,
            declination = declination.takeIf { it != 0.0 },
            comment = listOf(surveyComment, "Imported from $fileName.dat").filter { it.isNotBlank() }.joinToString(". "),
            cave = cave,
            sketcher = sketcher,
        )
        return ImportedSurvey(info, withLrud, notes.distinct())
    }

    private class Row(
        val from: String, val to: String, val length: Double, val bearing: Double, val inc: Double,
        val left: Double, val up: Double, val down: Double, val right: Double,
        val bearing2: Double?, val inc2: Double?, val flags: String, val comment: String,
    )

    private fun parseRow(line: String, backsights: Boolean?): Row? {
        // Flags are written #|...# and the comment is the rest of the line.
        var text = line
        var flags = ""
        val f = text.indexOf("#|")
        if (f >= 0) {
            val end = text.indexOf('#', f + 2)
            flags = if (end > f) text.substring(f + 2, end).uppercase() else ""
            val rest = if (end > f) text.substring(end + 1) else ""
            text = text.substring(0, f) + " " + rest
        }
        val tok = text.trim().split(Regex("\\s+"))
        if (tok.size < 9) return null
        val nums = tok.drop(2).map { it.toDoubleOrNull() }
        if (nums.take(7).any { it == null }) return null
        val hasBack = when (backsights) {
            true -> nums.size >= 9 && nums[7] != null && nums[8] != null
            false -> false
            null -> nums.size >= 9 && nums[7] != null && nums[8] != null
        }
        val used = 2 + 7 + if (hasBack) 2 else 0
        val comment = tok.drop(used).joinToString(" ")
        return Row(tok[0], tok[1], nums[0]!!, nums[1]!!, nums[2]!!, nums[3]!!, nums[4]!!, nums[5]!!, nums[6]!!,
            if (hasBack) nums[7] else null, if (hasBack) nums[8] else null, flags, comment)
    }

    /** The word after [key] on the line. */
    private fun after(line: String, key: String): String? {
        val at = line.uppercase().indexOf(key)
        if (at < 0) return null
        return line.substring(at + key.length).trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun numbersAfter(line: String, key: String, count: Int): DoubleArray? {
        val upper = line.uppercase()
        // CORRECTIONS: is also the start of CORRECTIONS2:, so look for the key with its colon and a space or end.
        var at = -1
        var from = 0
        while (true) {
            val k = upper.indexOf(key, from)
            if (k < 0) break
            if (key == "CORRECTIONS:" && k > 0 && upper[k - 1].isLetter()) { from = k + 1; continue }
            at = k; break
        }
        if (at < 0) return null
        val words = line.substring(at + key.length).trim().split(Regex("\\s+"))
        val n = words.take(count).map { it.toDoubleOrNull() ?: return null }
        return if (n.size == count) n.toDoubleArray() else null
    }

    /** "12 21 2026", month first; two-digit years are read as 19xx or 20xx. */
    internal fun parseDate(s: String): LocalDate? {
        val p = s.trim().split(Regex("[\\s/.-]+")).mapNotNull { it.toIntOrNull() }
        if (p.size < 3) return null
        val y = when {
            p[2] >= 100 -> p[2]
            p[2] >= 50 -> 1900 + p[2]
            else -> 2000 + p[2]
        }
        return try { LocalDate.of(y, p[0], p[1]) } catch (_: Exception) { null }
    }
}
