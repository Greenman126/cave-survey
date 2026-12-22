package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.atan

/**
 * Reads a Survex .svx file. Each `*begin` block that holds shots becomes its own survey, with
 * that block's date, team, units and declination, so a file of several trips comes in as one
 * survey per trip. Station names are kept as written.
 *
 * Normal data in any column order is read, with backsights, `*units`, `*calibrate`, `*flags`
 * and `*case`. Passage (LRUD) data becomes splays. Splays are found the ways Survex and
 * TopoDroid write them: anonymous stations (`-`, `.`, `..`), or `*flags splay` with a made-up
 * station name like TopoDroid's `1a`. Diving, cartesian and other data styles are skipped and
 * counted, and so are `*include`, `*fix` and `*equate`, which have no place in one survey yet.
 */
object SurvexImport {
    private val LENGTH_QUANTITIES = setOf("tape", "length", "backtape", "backlength", "left", "right", "up", "down")
    private val ANGLE_QUANTITIES = setOf("compass", "bearing", "backcompass", "backbearing", "clino", "gradient", "backclino", "backgradient")

    private fun canonical(q: String) = when (q) {
        "length" -> "tape"; "backlength" -> "backtape"
        "bearing" -> "compass"; "backbearing" -> "backcompass"
        "gradient" -> "clino"; "backgradient" -> "backclino"
        else -> q
    }

    /** A unit: how many metres or degrees one of it is, or percent for a clino. */
    private data class Unit(val factor: Double, val percent: Boolean = false, val name: String)

    private val METRES = Unit(1.0, name = "metres")
    private val DEGREES = Unit(1.0, name = "degrees")

    private fun lengthUnit(word: String): Unit? = when (word.lowercase()) {
        "metres", "meters", "metric", "metre", "meter", "m" -> METRES
        "feet", "foot", "ft" -> Unit(Lengths.METRES_PER_FOOT, name = "feet")
        "yards", "yard", "yds" -> Unit(3 * Lengths.METRES_PER_FOOT, name = "yards")
        else -> null
    }

    private fun angleUnit(word: String): Unit? = when (word.lowercase()) {
        "degrees", "degree", "degs", "deg" -> DEGREES
        "grads", "gons", "grad", "gon" -> Unit(0.9, name = "grads")
        "minutes" -> Unit(1.0 / 60.0, name = "minutes")
        "mils" -> Unit(360.0 / 6400.0, name = "mils")
        "percent", "percentage" -> Unit(1.0, percent = true, name = "percent")
        else -> null
    }

    private class Settings {
        var units = HashMap<String, Unit>()
        var calib = HashMap<String, Pair<Double, Double>>()
        var style = "normal"
        var order: List<String> = listOf("from", "to", "tape", "compass", "clino")
        var declination: Double? = null
        var flags = HashSet<String>()
        var date: LocalDate? = null
        var team = ArrayList<String>()
        var sketcher: String? = null
        var instrument: String? = null
        var title: String? = null
        var case = "preserve"

        fun unit(q: String) = units[q] ?: if (q in LENGTH_QUANTITIES) METRES else DEGREES

        fun copy() = Settings().also {
            it.units = HashMap(units); it.calib = HashMap(calib); it.style = style; it.order = order
            it.declination = declination; it.flags = HashSet(flags); it.date = date
            it.team = ArrayList(team); it.sketcher = sketcher; it.instrument = instrument; it.case = case
            // A title belongs to its own block.
        }
    }

    private class Raw(
        val from: String?, val to: String?, val metres: Double, val azimuth: Double, val clino: Double,
        val comment: String?, val flags: Set<ShotFlag>, val splay: Boolean,
    )

    private class Block(val name: String?, val path: String, var settings: Settings) {
        val shots = ArrayList<Raw>()
        val passage = LinkedHashMap<String, List<Double?>>()
        /** The settings when the first shot was read: they give the survey's date, units and team. */
        var first: Settings? = null
        val notes = ArrayList<String>()
        var skipped = 0
        fun hasData() = shots.isNotEmpty() || passage.isNotEmpty()
    }

    fun read(text: String, fileName: String): List<ImportedSurvey> {
        val lines = text.split('\n').map { it.trimEnd('\r') }
        // The app's own Survex files start with the survey's name and "Written by Cave Survey".
        val appFile = lines.take(5).any { it.startsWith("; Written by Cave Survey") }
        val appName = if (appFile) lines.firstOrNull()?.removePrefix(";")?.trim()?.takeIf { it.isNotEmpty() } else null
        val appCave = if (appFile) lines.take(5).firstOrNull { it.startsWith("; Cave: ") }?.removePrefix("; Cave: ")?.trim() else null

        val fileNotes = LinkedHashSet<String>()
        val top = Block(null, "", Settings())
        val blocks = ArrayList<Block>()
        blocks += top
        val stack = ArrayList<Block>()
        var cur = top

        for ((i, rawLine) in lines.withIndex()) {
            val lineNo = i + 1
            var line = rawLine
            var comment: String? = null
            val semi = commentStart(line)
            if (semi >= 0) {
                comment = line.substring(semi + 1).trim().ifEmpty { null }
                line = line.substring(0, semi)
            }
            // The app writes shots it was told to leave out as "; excluded: from to tape compass clino".
            if (appFile && line.isBlank() && comment != null && comment.startsWith("excluded: ")) {
                val body = comment.removePrefix("excluded: ")
                val semi2 = body.indexOf(" ; ")
                val data = if (semi2 >= 0) body.substring(0, semi2) else body
                val c = if (semi2 >= 0) body.substring(semi2 + 3).trim().ifEmpty { null } else null
                dataLine(cur, tokens(data), c, lineNo, excluded = true)
                continue
            }
            val t = line.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("*")) {
                val tok = tokens(t.substring(1))
                if (tok.isEmpty()) continue
                val s = cur.settings
                when (val cmd = tok[0].lowercase()) {
                    "begin" -> {
                        val name = tok.getOrNull(1)
                        val path = listOfNotNull(cur.path.ifEmpty { null }, name).joinToString(".")
                        val b = Block(name, path, s.copy())
                        stack += cur
                        blocks += b
                        cur = b
                    }
                    "end" -> {
                        if (stack.isEmpty()) fileNotes += "Line $lineNo: *end without *begin was ignored."
                        else cur = stack.removeAt(stack.size - 1)
                    }
                    "units" -> units(s, tok.drop(1), lineNo, fileNotes)
                    "calibrate" -> calibrate(s, tok.drop(1), lineNo, fileNotes)
                    "data" -> data(s, tok.drop(1), lineNo, fileNotes)
                    "flags" -> {
                        var not = false
                        for (f in tok.drop(1).map { it.lowercase() }) {
                            if (f == "not") { not = true; continue }
                            if (not) s.flags -= f else s.flags += f
                            not = false
                        }
                    }
                    "declination" -> {
                        val v = tok.getOrNull(1)
                        when {
                            v == null -> {}
                            v.equals("reset", true) -> s.declination = null
                            v.equals("auto", true) ->
                                fileNotes += "Line $lineNo: *declination auto (worked out from a location) can't be used; set the declination in the survey's details."
                            else -> v.toDoubleOrNull()?.let { d ->
                                val u = tok.getOrNull(2)?.let { angleUnit(it) } ?: DEGREES
                                s.declination = d * u.factor
                            }
                        }
                    }
                    "date" -> tok.getOrNull(1)?.let { d ->
                        val parsed = parseDate(d)
                        if (parsed == null) fileNotes += "Line $lineNo: couldn't read the date \"$d\"."
                        else s.date = parsed
                    }
                    "team" -> tok.getOrNull(1)?.let { person ->
                        val p = person.trim()
                        if (p.isNotEmpty()) {
                            if (s.team.none { it.equals(p, true) }) s.team += p
                            if (tok.drop(2).any { it.equals("pictures", true) } && s.sketcher == null) s.sketcher = p
                        }
                    }
                    "instrument" -> tok.lastOrNull()?.takeIf { tok.size >= 2 }?.let { s.instrument = it }
                    "title" -> tok.getOrNull(1)?.let { s.title = it }
                    "case" -> tok.getOrNull(1)?.lowercase()?.let { c ->
                        s.case = when (c) { "toupper", "upper" -> "upper"; "tolower", "lower" -> "lower"; else -> "preserve" }
                    }
                    "include" -> fileNotes += "Line $lineNo: *include ${tok.getOrNull(1) ?: ""} was not followed. Import that file on its own."
                    "fix", "equate", "entrance", "export", "cs" -> fileNotes += "*$cmd lines aren't kept: the app has no place for them yet."
                    "alias", "sd", "require", "infer", "truncate", "solve", "ref", "prefix", "default" -> {}
                    "set" -> fileNotes += "Line $lineNo: *set changes Survex's special characters; names on later lines may read differently."
                    else -> fileNotes += "Line $lineNo: *$cmd isn't known and was skipped."
                }
                continue
            }
            dataLine(cur, tokens(t), comment, lineNo, excluded = false)
        }
        if (stack.isNotEmpty()) fileNotes += "The file ended inside a *begin block (no matching *end)."

        val withData = blocks.filter { it.hasData() }
        return withData.map { b ->
            val single = withData.size == 1
            build(b, fileName, single, appName, appCave, fileNotes.toList())
        }
    }

    private fun dataLine(b: Block, tok: List<String>, comment: String?, lineNo: Int, excluded: Boolean) {
        val s = b.settings
        if (tok.isEmpty()) return
        if (s.style != "normal" && s.style != "passage") { b.skipped++; return }
        if (b.first == null) b.first = s.copy()
        fun station(v: String) = when (s.case) { "upper" -> v.uppercase(); "lower" -> v.lowercase(); else -> v }
        if (s.style == "passage") {
            val values = HashMap<String, String>()
            for ((k, name) in s.order.withIndex()) values[name] = tok.getOrNull(k) ?: break
            val st = values["station"] ?: run { b.skipped++; return }
            fun side(q: String): Double? {
                val v = values[q]?.toDoubleOrNull() ?: return null
                if (v < 0) return null
                return correct(s, q, v) * s.unit(q).factor
            }
            b.passage[station(st)] = listOf(side("left"), side("right"), side("up"), side("down"))
            return
        }
        val values = HashMap<String, String>()
        var k = 0
        for (name in s.order) {
            if (name == "ignoreall") break
            val v = tok.getOrNull(k++) ?: break
            if (name != "ignore") values[name] = v
        }
        val needed = s.order.takeWhile { it != "ignoreall" }.size
        if (tok.size < needed || values["from"] == null || values["to"] == null) {
            b.notes += "Line $lineNo was too short to be a shot and was skipped."
            return
        }
        val from = station(values["from"]!!)
        val to = station(values["to"]!!)
        val tapes = listOfNotNull(values["tape"]?.toDoubleOrNull()?.let { correct(s, "tape", it) * s.unit("tape").factor },
            values["backtape"]?.toDoubleOrNull()?.let { correct(s, "backtape", it) * s.unit("backtape").factor })
        if (tapes.isEmpty()) { b.notes += "Line $lineNo has no length and was skipped."; return }
        val metres = tapes.average()
        val fore = reading(s, values["compass"], values["clino"], "compass", "clino")
        val back = reading(s, values["backcompass"], values["backclino"], "backcompass", "backclino")
        if (fore == null && back == null) {
            b.notes += "Line $lineNo has no usable compass and clino and was skipped."
            return
        }
        val flags = buildSet {
            if ("duplicate" in s.flags) add(ShotFlag.DUPLICATE)
            if ("surface" in s.flags) add(ShotFlag.SURFACE)
            if (excluded) add(ShotFlag.EXCLUDED)
        }
        val splay = "splay" in s.flags || isAnon(from) || isAnon(to)
        // A shot from an anonymous point to a station is a splay at that station, the other way round.
        if (isAnon(from) && !isAnon(to)) {
            for (r in listOfNotNull(fore, back)) {
                val (az, cl) = SurveyImport.reversed(r.first, r.second)
                b.shots += Raw(to, null, metres, az, cl, comment, flags, true)
            }
            return
        }
        val toName = if (isAnon(to)) null else to
        fore?.let { b.shots += Raw(from, toName, metres, it.first, it.second, comment, flags, splay) }
        back?.let {
            // A backsight is read from the far station back to this one.
            if (toName == null) {
                val (az, cl) = SurveyImport.reversed(it.first, it.second)
                b.shots += Raw(from, null, metres, az, cl, comment, flags, true)
            } else b.shots += Raw(toName, from, metres, it.first, it.second, if (fore == null) comment else null, flags, splay)
        }
    }

    /** Azimuth and inclination in degrees, or null when the line has neither. */
    private fun reading(s: Settings, compass: String?, clino: String?, cq: String, iq: String): Pair<Double, Double>? {
        if (compass == null && clino == null) return null
        val inc: Double? = when (clino?.lowercase()) {
            null, "-" -> null
            "up", "u", "+v" -> 90.0
            "down", "d", "-v" -> -90.0
            "level" -> 0.0
            else -> clino.toDoubleOrNull()?.let { v ->
                val c = correct(s, iq, v)
                val u = s.unit(iq)
                if (u.percent) Math.toDegrees(atan(c / 100.0)) else c * u.factor
            }
        }
        val az: Double? = compass?.takeIf { it != "-" }?.toDoubleOrNull()?.let { correct(s, cq, it) * s.unit(cq).factor }
        if (az == null && inc == null) return null
        val vertical = inc != null && abs(abs(inc) - 90.0) < 1e-9
        if (az == null && !vertical) return null
        return SurveyImport.normAz(az ?: 0.0) to (inc ?: 0.0)
    }

    private fun correct(s: Settings, q: String, v: Double): Double {
        val (zero, scale) = s.calib[q] ?: return v
        return (v - zero) * scale
    }

    private fun isAnon(name: String) = name == "-" || name == "." || name == ".." || name == "..."

    private fun units(s: Settings, args: List<String>, lineNo: Int, notes: MutableSet<String>) {
        if (args.size == 1 && args[0].equals("reset", true)) { s.units.clear(); return }
        if (args.size < 2) return
        val unitWord = args.last()
        val factor = if (args.size >= 3) args[args.size - 2].toDoubleOrNull() else null
        val quantities = args.dropLast(if (factor != null) 2 else 1).map { canonical(it.lowercase()) }
        for (q in quantities) {
            val u = when (q) {
                in LENGTH_QUANTITIES -> lengthUnit(unitWord)
                in ANGLE_QUANTITIES.map { canonical(it) } -> angleUnit(unitWord)
                else -> continue
            }
            if (u == null) { notes += "Line $lineNo: unit \"$unitWord\" isn't known; ${q} was read as ${s.unit(q).name}."; continue }
            if (u.percent && q !in setOf("clino", "backclino")) continue
            s.units[q] = if (factor != null) u.copy(factor = u.factor * factor) else u
        }
    }

    private fun calibrate(s: Settings, args: List<String>, lineNo: Int, notes: MutableSet<String>) {
        val qs = args.takeWhile { it.toDoubleOrNull() == null && !it.equals("reset", true) }.map { canonical(it.lowercase()) }
        val rest = args.drop(qs.size)
        if (rest.firstOrNull()?.equals("reset", true) == true) { for (q in qs) s.calib.remove(q); return }
        val zero = rest.firstOrNull()?.toDoubleOrNull() ?: return
        // An optional unit word, then an optional scale.
        val scale = rest.drop(1).firstNotNullOfOrNull { it.toDoubleOrNull() } ?: 1.0
        for (q in qs) {
            if (q == "declination") {
                // The old way to give declination: a calibration subtracted from every bearing.
                s.declination = -zero
                notes += "Line $lineNo: *calibrate declination was read as a declination of ${-zero} degrees."
            } else s.calib[q] = zero to scale
        }
    }

    private fun data(s: Settings, args: List<String>, lineNo: Int, notes: MutableSet<String>) {
        val style = args.firstOrNull()?.lowercase() ?: return
        when (style) {
            "default" -> { s.style = "normal"; s.order = listOf("from", "to", "tape", "compass", "clino") }
            "normal" -> {
                val order = args.drop(1).map { canonical(it.lowercase()) }
                if (order.isEmpty()) { s.style = "normal"; s.order = listOf("from", "to", "tape", "compass", "clino"); return }
                if ("newline" in order || "station" in order) {
                    s.style = "unsupported"
                    notes += "Line $lineNo: normal data spread over two lines per shot can't be read yet; those shots were skipped."
                    return
                }
                s.style = "normal"; s.order = order
            }
            "passage" -> { s.style = "passage"; s.order = args.drop(1).map { it.lowercase() } }
            else -> {
                s.style = "unsupported"
                notes += "*data $style shots (line $lineNo on) can't be read yet and were skipped."
            }
        }
    }

    private fun build(b: Block, fileName: String, single: Boolean, appName: String?, appCave: String?, fileNotes: List<String>): ImportedSurvey {
        val s = b.first ?: b.settings
        val notes = ArrayList<String>()
        val tape = s.unit("tape")
        val unit = if (tape.name == "metres") Lengths.METRES else Lengths.FEET
        fun len(m: Double) = Lengths.fromMetres(m, unit)
        // Splays written with a made-up station name (TopoDroid's "1a"): the real station is the one legs reach.
        val legStations = b.shots.filter { !it.splay && it.to != null }.flatMap { listOfNotNull(it.from, it.to) }.toSet()
        var shots = b.shots.map { r ->
            when {
                !r.splay || r.to == null -> ImportedShot(r.from, r.to.takeIf { !r.splay }, len(r.metres), r.azimuth, r.clino, r.comment, r.flags)
                r.to in legStations && r.from !in legStations -> {
                    val (az, cl) = SurveyImport.reversed(r.azimuth, r.clino)
                    ImportedShot(r.to, null, len(r.metres), az, cl, r.comment, r.flags)
                }
                else -> ImportedShot(r.from, null, len(r.metres), r.azimuth, r.clino, r.comment, r.flags)
            }
        }
        shots = SurveyImport.withLrud(shots, b.passage.mapValues { (_, v) -> v.map { it?.let(::len) } }, notes)
        if (b.skipped > 0) notes += "${b.skipped} line${if (b.skipped == 1) "" else "s"} in a data style the app can't read were skipped."
        notes += b.notes
        notes += fileNotes
        val name = s.title?.takeIf { it.isNotBlank() }
            ?: (if (single && appName != null) appName else null)
            ?: b.path.takeIf { it.isNotEmpty() }
            ?: fileName
        val date = s.date ?: LocalDate.now().also { notes += "The file gives no date, so today's date was used." }
        if (tape.name == "yards") notes += "Lengths were in yards and came in as feet."
        val info = SurveyInfo(
            name = name.trim().ifEmpty { "Imported survey" },
            date = date,
            team = s.team.joinToString(", "),
            lengthUnit = unit,
            declination = s.declination,
            instrument = s.instrument ?: "",
            comment = "Imported from $fileName.svx",
            cave = if (single) appCave ?: "" else "",
            sketcher = s.sketcher ?: "",
        )
        return ImportedSurvey(info, shots, notes.distinct())
    }

    /** Where a `;` comment starts, outside double quotes; -1 when there is none. */
    private fun commentStart(line: String): Int {
        var quoted = false
        for ((i, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted
            else if (c == ';' && !quoted) return i
        }
        return -1
    }

    /** Words split on spaces and tabs; text in double quotes is one word. */
    private fun tokens(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var any = false
        for (c in s) {
            when {
                c == '"' -> { quoted = !quoted; any = true }
                (c == ' ' || c == '\t') && !quoted -> { if (any) out += sb.toString(); sb.setLength(0); any = false }
                else -> { sb.append(c); any = true }
            }
        }
        if (any) out += sb.toString()
        return out
    }

    /** yyyy.mm.dd, yyyy.mm or yyyy; a range like 2026.12.20-2026.12.21 gives its first day. */
    internal fun parseDate(d: String): LocalDate? {
        val first = d.split('-').first()
        val p = first.split('.').map { it.toIntOrNull() ?: return null }
        return try {
            when (p.size) {
                3 -> LocalDate.of(p[0], p[1], p[2])
                2 -> LocalDate.of(p[0], p[1], 1)
                1 -> LocalDate.of(p[0], 1, 1)
                else -> null
            }
        } catch (_: Exception) { null }
    }
}
