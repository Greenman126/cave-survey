package cavesurvey.core.formats

import cavesurvey.core.Lengths
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.Extend
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Every shot as a spreadsheet row, as recorded: legs, repeated legs, splays and BRIC4 scan
 * shots, in the order taken. Lengths are in the survey's unit and the header names it.
 * Deleted shots are left out; excluded ones are kept and marked.
 */
object CsvExport {
    fun write(info: SurveyInfo, shots: List<Shot>): String {
        val unit = Lengths.short(info.lengthUnit)
        val angle = if (info.angleUnit == "grads") "grad" else "deg"
        val sb = StringBuilder()
        fun row(vararg cells: String) { sb.append(cells.joinToString(",") { cell(it) }).append("\r\n") }
        row("From", "To", "Length ($unit)", "Azimuth ($angle)", "Inclination ($angle)",
            "Type", "Flags", "Extend", "Comment", "Time (UTC)", "Instrument")
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)
        for (s in shots) {
            if (s.deleted || !s.distance.isFinite() || !s.azimuth.isFinite() || !s.clino.isFinite()) continue
            val type = when {
                s.kind == ShotKind.SCAN -> "scan"
                s.isLeg -> "leg"
                s.from.isNullOrBlank() -> "no station"
                else -> "splay"
            }
            val flags = buildList {
                if (ShotFlag.EXCLUDED in s.flags) add("excluded")
                if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
                if (ShotFlag.SURFACE in s.flags) add("surface")
            }.joinToString(" ")
            row(s.from?.trim() ?: "", if (s.isLeg) s.to!!.trim() else "",
                fmt(s.distance, 3), fmt(s.azimuth, 2), fmt(s.clino, 2),
                type, flags, (if (s.isLeg) Extend.parse(s.extend)?.code else null) ?: "",
                s.comment ?: "", time.format(s.time), s.source ?: "by hand")
        }
        return sb.toString()
    }

    private fun cell(v: String): String {
        // A cell starting with = + - or @ would run as a formula in a spreadsheet; numbers are safe.
        val safe = if (v.isNotEmpty() && v[0] in "=+@" || (v.startsWith("-") && v.toDoubleOrNull() == null)) "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}

/**
 * A Walls survey file (.srv). Each leg is one line with its foresight and, when the leg was
 * also shot back the other way, its backsight after a slash, as read. Splays are Walls wall
 * shots to `-`. Each station's LRUD (typed, or else estimated from the splays) goes on its own
 * line with the way the passage faces there, so Walls draws the walls square to it.
 *
 * Walls allows unprefixed station names of up to 8 characters without `: ; , #` or spaces;
 * longer or odd names are shortened and listed at the top.
 */
object WallsExport {
    fun write(data: ExportData, appVersion: String): String {
        val info = data.info
        val names = StationNamer(8) { it.code in 33..126 && it !in ":;,#" }
        val body = StringBuilder()
        fun line(t: String) { body.append(t).append("\r\n") }
        // Name stations in the order they appear so short names stay readable.
        data.stations().forEach { names.name(it) }
        val wrote = HashSet<String>()
        fun lrudLine(station: String) {
            if (!wrote.add(station)) return
            val l = data.lrud[station] ?: return
            fun v(x: Double?) = x?.let { fmt(it, 1) } ?: "--"
            val facing = data.facing[station]?.let { "," + fmt(norm(data.degrees(it)), 1) } ?: ""
            line("${names.name(station)}\t<${v(l.left)},${v(l.right)},${v(l.up)},${v(l.down)}$facing>")
        }
        val splaysDone = HashSet<String>()
        fun splaysAt(station: String) {
            if (!splaysDone.add(station)) return
            for (s in data.splays[station].orEmpty()) {
                line("${names.name(station)}\t-\t${fmt(s.distance, 2)}\t${fmt(norm(data.degrees(s.azimuth)), 1)}\t${signed(data.degrees(s.clino))}" +
                    comment(s.comment))
            }
        }
        for (leg in data.legs) {
            lrudLine(leg.from)
            splaysAt(leg.from)
            val az = fmt(data.degrees(leg.fore.azimuth), 1) +
                (leg.back?.let { "/" + fmt(data.degrees(it.azimuth), 1) } ?: "")
            val inc = signed(data.degrees(leg.fore.clino)) +
                (leg.back?.let { "/" + signed(data.degrees(it.clino)) } ?: "")
            val notes = buildList {
                if (leg.shotCount > 1) add("mean of ${leg.shotCount} shots")
                if (ShotFlag.DUPLICATE in leg.flags) add("duplicate")
                if (ShotFlag.SURFACE in leg.flags) add("surface")
                leg.comment?.let { add(it) }
            }
            line("${names.name(leg.from)}\t${names.name(leg.to)}\t${fmt(leg.distance, 2)}\t$az\t$inc" +
                comment(notes.joinToString("; ").ifEmpty { null }))
        }
        // Stations reached last, and any with only splays.
        for (st in data.stations()) { lrudLine(st); splaysAt(st) }

        val out = StringBuilder()
        fun head(t: String) { out.append(t).append("\r\n") }
        head("; " + clean(info.name))
        if (info.cave.isNotBlank()) head("; Cave: " + clean(info.cave.trim()))
        head("; Written by Cave Survey $appVersion from the survey's shots.")
        if (info.team.isNotBlank()) head("; Team: " + clean(info.team))
        if (info.sketcher.isNotBlank()) head("; Sketcher: " + clean(info.sketcher.trim()))
        if (info.instrument.isNotBlank()) head("; Instrument: " + clean(info.instrument))
        for (c in info.commentLines()) head("; " + clean(c))
        head("; Legs shot more than once are averaged. LRUD is as typed in, or else estimated from the splays.")
        for ((app, w) in names.renamed) head("; Station \"${clean(app)}\" is written as $w")
        val units = buildString {
            append("#Units ")
            append(if (Lengths.isFeet(info.lengthUnit)) "Feet" else "Meters")
            append(" Order=DAV A=D V=D")
            info.declination?.let { append(" Decl=").append(fmt(it, 2)) }
        }
        head(units)
        head("#Date " + info.date)
        out.append(body)
        return out.toString()
    }

    private fun signed(v: Double) = fmt(v, 1).let { if (it.startsWith("-")) it else "+$it" }
    private fun norm(a: Double) = ((a % 360.0) + 360.0) % 360.0
    private fun comment(c: String?) = c?.let { "\t;" + clean(it) } ?: ""
    private fun clean(s: String) = s.replace('\r', ' ').replace('\n', ' ')
}

/**
 * A Compass survey data file (.dat), as Fountainware's format description gives it: lengths and
 * passage sizes in decimal feet and angles in degrees, whatever the notebook used (the FORMAT
 * string records that). Backsight columns hold the shots taken back the other way, as read, or
 * -999 where there were none. Each station's LRUD (typed, or else estimated from the splays)
 * goes on the leg leaving it, -9.90 for a side not known. A station no leg leaves, such as the
 * end of a passage, gets a zero-length shot to itself to carry its LRUD, as Compass allows.
 * Compass has no splays, so they are left out.
 */
object CompassExport {
    const val NO_LRUD = -9.90
    const val NO_BACKSIGHT = -999.0

    fun write(data: ExportData, appVersion: String): String {
        val info = data.info
        val names = StationNamer(12) { it.code in 33..126 }
        data.stations().forEach { names.name(it) }
        val feet = Lengths.isFeet(info.lengthUnit)
        fun ft(v: Double) = if (feet) v else v / Lengths.METRES_PER_FOOT
        val sb = StringBuilder()
        fun line(t: String) { sb.append(t).append("\r\n") }
        // The first line of a Compass survey is the cave's name.
        line(ascii(info.cave.trim().ifEmpty { info.name }).take(80))
        line("SURVEY NAME: " + surveyName(info.name))
        val d = info.date
        val comment = listOf(info.sketcher.trim().takeIf { it.isNotEmpty() }?.let { "Sketcher: $it" } ?: "",
            info.commentLines().joinToString(" / "), "Cave Survey $appVersion").filter { it.isNotBlank() }.joinToString(" - ")
        line("SURVEY DATE: ${d.monthValue} ${d.dayOfMonth} ${d.year}  COMMENT:" + ascii(comment).take(80))
        line("SURVEY TEAM:")
        line(ascii(info.team).take(100))
        // Bearing, length, passage, inclination units; LRUD order; shot order; backsights; LRUD at from-station.
        val format = (if (info.angleUnit == "grads") "R" else "D") + (if (feet) "DD" else "MM") +
            (if (info.angleUnit == "grads") "R" else "D") + "LRUD" + "LADad" + "B" + "F"
        line("DECLINATION: ${fmt(info.declination ?: 0.0, 2)}  FORMAT: $format  CORRECTIONS: 0.00 0.00 0.00")
        line("")
        line(columns(
            "FROM", "TO", "LENGTH", "BEARING", "INC", "LEFT", "UP", "DOWN", "RIGHT", "AZM2", "INC2", "FLAGS COMMENTS"))
        line("")
        val renamedNote = names.renamed.entries.joinToString("; ") { "${it.key} is ${it.value}" }
        var first = true
        fun side(x: Double?) = x?.let { fmt(ft(it), 2) } ?: fmt(NO_LRUD, 2)
        val leaving = data.legs.map { it.from }.toSet()
        val endsDone = HashSet<String>()
        for (leg in data.legs) {
            val l = data.lrud[leg.from]
            val back = leg.back
            val flags = buildString {
                if (ShotFlag.DUPLICATE in leg.flags) append('L')
                if (ShotFlag.SURFACE in leg.flags && 'L' !in this) append('L')
            }
            val notes = buildList {
                if (leg.shotCount > 1) add("mean of ${leg.shotCount} shots")
                if (ShotFlag.DUPLICATE in leg.flags) add("duplicate")
                if (ShotFlag.SURFACE in leg.flags) add("surface")
                leg.comment?.let { add(it) }
                if (first && renamedNote.isNotEmpty()) add("stations renamed: $renamedNote")
            }.joinToString("; ")
            first = false
            line(columns(
                names.name(leg.from), names.name(leg.to),
                fmt(ft(leg.distance), 2), fmt(data.degrees(leg.fore.azimuth), 2), fmt(data.degrees(leg.fore.clino), 2),
                side(l?.left), side(l?.up), side(l?.down), side(l?.right),
                back?.let { fmt(data.degrees(it.azimuth), 2) } ?: fmt(NO_BACKSIGHT, 2),
                back?.let { fmt(data.degrees(it.clino), 2) } ?: fmt(NO_BACKSIGHT, 2)) +
                (if (flags.isNotEmpty()) " #|$flags#" else "") +
                (if (notes.isNotEmpty()) " " + ascii(notes).take(80) else ""))
            // The LRUD of a station no leg leaves, on a zero-length shot just after it is reached.
            val end = data.lrud[leg.to]
            if (end != null && leg.to !in leaving && endsDone.add(leg.to)) {
                line(columns(
                    names.name(leg.to), names.name(leg.to), fmt(0.0, 2), fmt(0.0, 2), fmt(0.0, 2),
                    side(end.left), side(end.up), side(end.down), side(end.right),
                    fmt(NO_BACKSIGHT, 2), fmt(NO_BACKSIGHT, 2)) + " LRUD only")
            }
        }
        sb.append('\u000c').append("\r\n")
        return sb.toString()
    }

    /** Up to 12 printable characters with no spaces. */
    fun surveyName(name: String): String =
        ascii(name).map { if (it.code in 33..126) it else '_' }.joinToString("").trim('_').take(12).ifEmpty { "SURVEY" }

    private fun ascii(s: String) = s.replace('\r', ' ').replace('\n', ' ').replace('\u000c', ' ')
}

/**
 * The Compass data columns: two right-aligned 12-wide station names, nine right-aligned
 * 8-wide numbers and anything after, one space apart, as `String.format("%12s %12s %8s ... ")`.
 */
private fun columns(vararg cells: String): String = buildString {
    cells.forEachIndexed { i, c ->
        if (i > 0) append(' ')
        if (i >= 11) append(c) else append(c.padStart(if (i < 2) 12 else 8))
    }
}
