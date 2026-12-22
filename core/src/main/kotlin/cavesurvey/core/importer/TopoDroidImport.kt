package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream

/**
 * Reads a TopoDroid archive: the zip TopoDroid makes with Archive (in TopoDroid's `zip`
 * folder), holding a `manifest` and `survey.sql`, its own copy of every shot in the survey.
 * TopoDroid's Survex and Compass exports can be imported too, with those formats' readers,
 * but the archive keeps more: every shot of a three-shot leg, splays as taken, and flags.
 *
 * TopoDroid stores lengths in metres and angles in degrees whatever it shows. Shots come in in
 * feet, the unit new surveys use here. Deleted shots and shots with no station are left out,
 * and so are TopoDroid's sketches, photos and audio notes.
 */
object TopoDroidImport {
    private const val BIGGEST_ENTRY = 50L * 1024 * 1024

    fun read(zip: ByteArray, fileName: String): List<ImportedSurvey> {
        var manifest: String? = null
        var sql: String? = null
        var sketches = 0
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    when {
                        name == "manifest" -> manifest = String(readEntry(zin), Charsets.UTF_8)
                        name == "survey.sql" -> sql = String(readEntry(zin), Charsets.UTF_8)
                        name.endsWith(".tdr") || name.endsWith(".th2") -> sketches++
                    }
                }
            }
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("$fileName couldn't be opened as a zip file (${e.message ?: "unreadable"}).")
        }
        val body = sql ?: throw ImportException(
            "$fileName isn't a TopoDroid archive: it has no survey.sql. Use TopoDroid's Archive, or export Survex or Compass from TopoDroid.")
        val dbVersion = manifest?.lines()?.getOrNull(1)?.trim()?.toIntOrNull() ?: 99
        val notes = ArrayList<String>()
        if (sketches > 0) notes += "TopoDroid's sketches ($sketches file${if (sketches == 1) "" else "s"}) were not brought in; only the shots were."
        return listOfNotNull(survey(body, dbVersion, fileName, manifest?.lines()?.getOrNull(2)?.trim(), notes))
    }

    private fun readEntry(zin: ZipInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = zin.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > BIGGEST_ENTRY) throw ImportException("A file inside the archive is too big to be survey data.")
        }
        return out.toByteArray()
    }

    private class Row(val id: Long, val from: String, val to: String, val dist: Double, val bearing: Double, val clino: Double,
                      val extend: Long, val flag: Long, val leg: Long, val status: Long, val comment: String)

    internal fun survey(sql: String, dbVersion: Int, fileName: String, manifestName: String?, notes: MutableList<String>): ImportedSurvey? {
        var name = manifestName ?: fileName
        var date: LocalDate? = null
        var team = ""
        var declination: Double? = null
        var comment = ""
        val rows = ArrayList<Row>()
        for (line in sql.lines()) {
            val t = line.trim()
            if (!t.startsWith("INSERT", ignoreCase = true)) continue
            val words = t.split(' ', limit = 4)
            if (words.size < 4) continue
            val table = words[2]
            val v = values(words[3]) ?: continue
            when (table) {
                "surveys" -> {
                    name = v.str(1).ifEmpty { name }
                    date = v.str(2).let { SurvexImport.parseDate(it.trim()) }
                    team = v.str(3)
                    var k = 4
                    if (dbVersion > 14) {
                        declination = v.num(4)?.takeIf { it > -360.0 && it < 360.0 }
                        k = 5
                    }
                    comment = v.str(k)
                }
                "shots" -> {
                    if (v.size < 16) continue
                    rows += Row(v.long(1) ?: continue, v.str(2).trim(), v.str(3).trim(),
                        v.num(4) ?: continue, v.num(5) ?: continue, v.num(6) ?: continue,
                        v.long(11) ?: 1, v.long(12) ?: 0, v.long(13) ?: 0, v.long(14) ?: 0, v.str(15))
                }
            }
        }
        rows.sortBy { it.id }
        val unit = Lengths.NEW_SURVEY_UNIT
        fun len(m: Double) = Lengths.fromMetres(m, unit)
        val shots = ArrayList<ImportedShot>()
        var lastLeg: Pair<String, String>? = null
        var deleted = 0
        var blank = 0
        for (r in rows) {
            if (r.status != 0L) { deleted++; continue }
            val flags = buildSet {
                if (r.flag and 1L != 0L) add(ShotFlag.SURFACE)
                if (r.flag and 2L != 0L) add(ShotFlag.DUPLICATE)
                if (r.flag and 4L != 0L) add(ShotFlag.EXCLUDED)
            }
            val c = r.comment.trim().ifEmpty { null }
            val az = SurveyImport.normAz(r.bearing)
            when {
                r.from.isNotEmpty() && r.to.isNotEmpty() -> {
                    val extend = when (r.extend) { -1L -> "left"; 0L -> "vertical"; 1L -> "right"; else -> null }
                    shots += ImportedShot(r.from, r.to, len(r.dist), az, r.clino, c, flags, extend)
                    lastLeg = r.from to r.to
                }
                r.from.isNotEmpty() -> { shots += ImportedShot(r.from, null, len(r.dist), az, r.clino, c, flags); lastLeg = null }
                r.to.isNotEmpty() -> {
                    // A splay with only a To station was taken towards that station.
                    val (a, cl) = SurveyImport.reversed(az, r.clino)
                    shots += ImportedShot(r.to, null, len(r.dist), a, cl, c, flags); lastLeg = null
                }
                // The other shots of a leg have no stations and follow the leg's first shot.
                r.leg == 1L && lastLeg != null -> shots += ImportedShot(lastLeg.first, lastLeg.second, len(r.dist), az, r.clino, c, flags)
                r.leg == 3L && lastLeg != null -> shots += ImportedShot(lastLeg.second, lastLeg.first, len(r.dist), az, r.clino, c, flags)
                else -> { blank++; lastLeg = null }
            }
        }
        if (deleted > 0) notes += "$deleted shot${if (deleted == 1) "" else "s"} TopoDroid had deleted or marked as overshoots were left out."
        if (blank > 0) notes += "$blank shot${if (blank == 1) "" else "s"} with no station were left out."
        if (shots.isEmpty()) return null
        val info = SurveyInfo(
            name = name.replace('_', ' ').trim().ifEmpty { fileName },
            date = date ?: LocalDate.now().also { notes += "The archive gives no date, so today's date was used." },
            team = team.trim(),
            lengthUnit = unit,
            declination = declination,
            comment = listOf(comment.trim(), "Imported from TopoDroid archive $fileName").filter { it.isNotEmpty() }.joinToString(". "),
        )
        notes += "TopoDroid keeps metres; lengths came in as feet."
        return ImportedSurvey(info, shots, notes.distinct())
    }

    /** The values in `( 1, "a", 2.5 )`, with TopoDroid's escape character turned back into a double quote. */
    private class Values(private val items: List<Any>) {
        val size get() = items.size
        fun str(i: Int) = (items.getOrNull(i) as? String) ?: (items.getOrNull(i) as? Double)?.toString() ?: ""
        fun num(i: Int) = items.getOrNull(i) as? Double ?: (items.getOrNull(i) as? String)?.toDoubleOrNull()
        fun long(i: Int) = num(i)?.toLong()
    }

    private fun values(s: String): Values? {
        val open = s.indexOf('(')
        val close = s.lastIndexOf(')')
        if (open < 0 || close <= open) return null
        val body = s.substring(open + 1, close)
        val items = ArrayList<Any>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i] == ' ' || body[i] == ',')) i++
            if (i >= body.length) break
            if (body[i] == '"') {
                val end = body.indexOf('"', i + 1).let { if (it < 0) body.length else it }
                items += body.substring(i + 1, end).replace('\u001b', '"')
                i = end + 1
            } else {
                var end = body.indexOf(',', i)
                if (end < 0) end = body.length
                val word = body.substring(i, end).trim()
                items += word.toDoubleOrNull() ?: word
                i = end
            }
        }
        return Values(items)
    }
}
