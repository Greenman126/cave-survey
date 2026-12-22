package cavesurvey.core.importer

import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.formats.ExportData
import cavesurvey.core.SurveyInfo
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * One shot read from another program's file. Lengths are in the survey's unit
 * ([SurveyInfo.lengthUnit]) and angles in degrees, azimuth 0 to 360 and inclination negative
 * for down. A splay has no [to].
 */
data class ImportedShot(
    val from: String?,
    val to: String?,
    val distance: Double,
    val azimuth: Double,
    val clino: Double,
    val comment: String? = null,
    val flags: Set<ShotFlag> = emptySet(),
    /** "left", "right" or "vertical" for the extended profile, when the file says. */
    val extend: String? = null,
) {
    val isLeg get() = !from.isNullOrEmpty() && !to.isNullOrEmpty()
}

/** One survey read from a file, ready to become a new survey folder. */
data class ImportedSurvey(
    val info: SurveyInfo,
    val shots: List<ImportedShot>,
    /** Things the person should know: what was left out or changed on the way in. */
    val notes: List<String> = emptyList(),
) {
    /** Legs between two stations, counting a leg shot several times or both ways once. */
    val legCount get() = shots.filter { it.isLeg }.map { setOf(it.from, it.to) }.distinct().size
    val splayCount get() = shots.count { !it.isLeg }
}

enum class ImportFormat(val label: String) {
    SURVEX("Survex"),
    COMPASS("Compass"),
    TOPODROID("TopoDroid archive"),
}

/** What one file held: one survey or several (a Compass file often holds a whole cave). */
data class ImportResult(val format: ImportFormat, val fileName: String, val surveys: List<ImportedSurvey>)

/** A file that can't be imported, with a reason a person can act on. */
class ImportException(message: String) : Exception(message)

/** Reads survey files made by other programs. Nothing here touches the survey folders. */
object SurveyImport {
    /** Files bigger than this are refused, so a wrong pick can't fill the tablet's memory. */
    const val LARGEST_FILE = 50L * 1024 * 1024

    /** Readings made by an import are marked with this as their source. */
    fun source(format: ImportFormat) = "imported from ${format.label}"

    /**
     * Works out the format from the file's name, or from what it holds when the name doesn't
     * say: a zip is a TopoDroid archive, Survex has `*begin` or `*data`, Compass has `SURVEY NAME:`.
     */
    fun detect(fileName: String, bytes: ByteArray): ImportFormat? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        when (ext) {
            "svx" -> return ImportFormat.SURVEX
            "dat" -> return ImportFormat.COMPASS
            "zip", "tdz" -> return ImportFormat.TOPODROID
        }
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return ImportFormat.TOPODROID
        val head = decode(bytes.copyOf(minOf(bytes.size, 64 * 1024)))
        if (Regex("(?im)^\\s*SURVEY NAME:").containsMatchIn(head)) return ImportFormat.COMPASS
        if (Regex("(?im)^\\s*\\*\\s*(begin|data|units|end|title)\\b").containsMatchIn(head)) return ImportFormat.SURVEX
        return null
    }

    fun read(fileName: String, bytes: ByteArray): ImportResult {
        if (bytes.size > LARGEST_FILE) throw ImportException("$fileName is too big to be a survey file (over 50 MB).")
        if (bytes.isEmpty()) throw ImportException("$fileName is empty.")
        val format = detect(fileName, bytes)
            ?: throw ImportException("$fileName isn't a Survex (.svx), Compass (.dat) or TopoDroid archive (.zip) file.")
        val base = fileName.substringBeforeLast('.').ifBlank { fileName }
        val surveys = when (format) {
            ImportFormat.SURVEX -> SurvexImport.read(decode(bytes), base)
            ImportFormat.COMPASS -> CompassImport.read(decode(bytes), base)
            ImportFormat.TOPODROID -> TopoDroidImport.read(bytes, base)
        }
        val usable = surveys.mapNotNull { usableShots(it) }
        if (usable.isEmpty()) throw ImportException("$fileName holds no shots the app can read.")
        return ImportResult(format, fileName, usable)
    }

    /**
     * Leaves out shots whose numbers can't be stored (not a number, infinite, or a negative
     * length, as "NaN" or "1e999" in a damaged file give), with a note saying how many; null
     * when nothing is left. Without this, such a shot made saving the import fail.
     */
    private fun usableShots(survey: ImportedSurvey): ImportedSurvey? {
        // A declination that isn't a number can't be saved either; the survey comes in without one.
        val s = survey.info.declination?.takeIf { !it.isFinite() }?.let {
            survey.copy(info = survey.info.copy(declination = null), notes = survey.notes + "The declination couldn't be read, so none was set.")
        } ?: survey
        val ok = s.shots.filter { it.distance.isFinite() && it.distance >= 0 && it.azimuth.isFinite() && it.clino.isFinite() }
        if (ok.size == s.shots.size) return s
        if (ok.isEmpty()) return null
        val n = s.shots.size - ok.size
        return s.copy(shots = ok, notes = s.notes + "$n shot${if (n == 1) "" else "s"} with numbers that can't be read (such as NaN, or too big) left out.")
    }

    /** UTF-8 when the bytes are valid UTF-8, otherwise the Windows character set Compass and Walls use. */
    fun decode(bytes: ByteArray): String {
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, charset("windows-1252"))
        }
        return text.removePrefix("\uFEFF")
    }

    /** An angle in degrees brought into 0 (inclusive) to 360 (exclusive). */
    internal fun normAz(a: Double): Double {
        val r = ((a % 360.0) + 360.0) % 360.0
        return if (r >= 360.0 - 1e-9) 0.0 else r
    }

    /** The same shot taken the other way: from its far end back to its start. */
    internal fun reversed(azimuth: Double, clino: Double) = normAz(azimuth + 180.0) to -clino

    /**
     * Four splays for a station's passage size (left, right, up, down), since the app keeps
     * splays rather than LRUD. [passage] is the direction the passage runs there, in degrees.
     * Missing or negative sizes are skipped. The export code works LRUD back out of them.
     */
    internal fun lrudSplays(station: String, passage: Double, left: Double?, right: Double?, up: Double?, down: Double?): List<ImportedShot> =
        buildList {
            fun ok(v: Double?) = v != null && v.isFinite() && v >= 0.0
            if (ok(left)) add(ImportedShot(station, null, left!!, normAz(passage - 90.0), 0.0, "LRUD left"))
            if (ok(right)) add(ImportedShot(station, null, right!!, normAz(passage + 90.0), 0.0, "LRUD right"))
            if (ok(up)) add(ImportedShot(station, null, up!!, normAz(passage), 90.0, "LRUD up"))
            if (ok(down)) add(ImportedShot(station, null, down!!, normAz(passage), -90.0, "LRUD down"))
        }

    /**
     * The way the passage runs at each station, in degrees, worked out exactly as the app's
     * LRUD estimate does it (see [ExportData]), so passage sizes that come in as splays give the
     * same sizes back. Stations no leg reaches are left out.
     */
    internal fun passages(shots: List<ImportedShot>): Map<String, Double> {
        val asShots = shots.mapIndexed { i, s ->
            Shot(id = i + 1L, time = java.time.Instant.EPOCH, kind = ShotKind.MANUAL, from = s.from, to = s.to,
                distance = s.distance, azimuth = s.azimuth, clino = s.clino, roll = null, source = null, index = null,
                comment = null, flags = s.flags, extend = null, deleted = false)
        }
        return ExportData(SurveyInfo(name = "import"), asShots).facing
    }

    /** The way the passage runs at [station], in degrees; 0 when no leg reaches it. */
    internal fun passageAt(station: String, shots: List<ImportedShot>): Double = passages(shots)[station] ?: 0.0

    /**
     * Adds passage-size splays after the first shot that names each station. Stations that
     * already have splays of their own are left alone, since TopoDroid and the app write LRUD
     * worked out from those same splays.
     */
    internal fun withLrud(shots: List<ImportedShot>, lrud: Map<String, List<Double?>>, notes: MutableList<String>): List<ImportedShot> {
        if (lrud.isEmpty()) return shots
        val hasSplays = shots.filter { !it.isLeg && it.from != null }.mapNotNull { it.from }.toSet()
        val add = LinkedHashMap<String, List<ImportedShot>>()
        var skipped = 0
        val passage = passages(shots)
        for ((station, v) in lrud) {
            if (station in hasSplays) { skipped++; continue }
            val made = lrudSplays(station, passage[station] ?: 0.0, v[0], v[1], v[2], v[3])
            if (made.isNotEmpty()) add[station] = made
        }
        val out = ArrayList<ImportedShot>(shots.size + add.size * 4)
        val done = HashSet<String>()
        for (s in shots) {
            out += s
            for (st in listOfNotNull(s.from, s.to)) {
                val extra = add[st] ?: continue
                if (done.add(st)) out += extra
            }
        }
        for ((st, extra) in add) if (done.add(st)) out += extra
        if (add.isNotEmpty()) notes += "Passage sizes (LRUD) at ${add.size} station${if (add.size == 1) "" else "s"} came in as splays."
        if (skipped > 0) notes += "LRUD at $skipped station${if (skipped == 1) "" else "s"} with splays of their own was left out, since the splays already show it."
        return out
    }
}
