package cavesurvey.core.formats

import cavesurvey.core.Extend
import cavesurvey.core.LineCodec
import cavesurvey.core.Shot
import cavesurvey.core.ShotFlag
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo

/**
 * Writes the current shots as a Survex .svx file: a third readable copy of the survey that
 * opens in Survex, Aven and TopoDroid. Each shot is written as its own line for now; the
 * BRIC4 phase adds averaging of the three shots that make a leg.
 */
object SvxWriter {
    fun write(info: SurveyInfo, shots: List<Shot>, appVersion: String = "dev"): String =
        build(info, shots, appVersion).text

    /**
     * The .svx text together with what is needed to read Survex's answers back: which shot is
     * on which line, and which app station each Survex station name stands for.
     *
     * With [legsOnly], only what changes station positions is written: no splays, comments,
     * team or app version. Cavern gets this version, so editing a comment or adding a splay
     * gives the same text and needs no new run. The app draws splays itself.
     */
    fun build(info: SurveyInfo, shots: List<Shot>, appVersion: String = "dev", legsOnly: Boolean = false): SvxOutput {
        val sb = StringBuilder()
        val block = svxName(info.name, "survey")!!
        val names = StationNames()
        val shotLines = HashMap<Int, Long>()
        var line = 1
        fun appendLine(text: String) { sb.append(text).append('\n'); line++ }
        if (!legsOnly) {
            appendLine("; " + info.name.replace('\n', ' '))
            if (info.cave.isNotBlank()) appendLine("; Cave: " + info.cave.trim().replace('\n', ' '))
            // The survey comment, a line of its own for each line typed.
            for (c in info.commentLines()) appendLine("; $c")
            appendLine("; Written by Cave Survey $appVersion. The app rewrites this file on every save; edit the survey in the app.")
        }
        // Survex makes names lower case unless told otherwise; keep them as typed.
        appendLine("*case preserve")
        appendLine("*begin $block")
        appendLine("*date " + info.date.toString().replace('-', '.'))
        if (!legsOnly) {
            // Survex's role for whoever draws the sketches is "pictures".
            val sketcher = info.sketcher.trim()
            val team = info.team.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            fun teamLine(person: String, role: String) =
                appendLine("*team \"" + person.replace("\"", "'").replace('\n', ' ') + "\"" + role)
            for (person in team) teamLine(person, if (person.equals(sketcher, ignoreCase = true)) " pictures" else "")
            if (sketcher.isNotEmpty() && team.none { it.equals(sketcher, ignoreCase = true) }) teamLine(sketcher, " pictures")
        }
        val tape = if (info.lengthUnit == "feet") "feet" else "metres"
        val angle = if (info.angleUnit == "grads") "grads" else "degrees"
        appendLine("*units tape $tape")
        appendLine("*units compass clino $angle")
        info.declination?.let { appendLine("*declination " + LineCodec.num(it) + " degrees") }
        appendLine("*alias station - ..")
        appendLine("*data normal from to tape compass clino")
        val live = shots.filter { !it.deleted }
        for (s in live) {
            if (legsOnly && (s.isSplay || s.kind == ShotKind.SCAN || s.from.isNullOrBlank() ||
                    s.to.isNullOrBlank() || ShotFlag.EXCLUDED in s.flags)) continue
            val from = s.from?.let { names.svx(it) }
            if (from == null) {
                appendLine("; no station yet: " + measure(s))
                continue
            }
            val to = if (s.isSplay || s.kind == ShotKind.SCAN) "-" else names.svx(s.to!!) ?: "-"
            val comment = s.comment?.takeIf { !legsOnly }?.let { " ; " + it.replace('\n', ' ').replace('\r', ' ') } ?: ""
            val text = "$from $to ${measure(s)}$comment"
            if (ShotFlag.EXCLUDED in s.flags) {
                appendLine("; excluded: $text")
                continue
            }
            val flags = buildList {
                if (to == "-") add("splay")
                if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
                if (ShotFlag.SURFACE in s.flags) add("surface")
            }
            if (flags.isNotEmpty()) appendLine("*flags " + flags.joinToString(" "))
            shotLines[line] = s.id
            appendLine(text)
            if (flags.isNotEmpty()) appendLine("*flags " + flags.joinToString(" ") { "not $it" })
        }
        appendLine("*end $block")
        if (!legsOnly) extendSpec(live, block, names).forEach(::appendLine)
        return SvxOutput(sb.toString(), block, shotLines, names.toApp)
    }

    /**
     * Gives each app station a Survex name. Two app names that clean to the same Survex name
     * (say "1.2" and "1_2") get different ones, so Survex never joins stations by mistake.
     */
    private class StationNames {
        private val toSvx = HashMap<String, String>()
        val toApp = LinkedHashMap<String, String>()

        fun svx(appName: String): String? {
            val key = appName.trim()
            if (key.isEmpty()) return null
            toSvx[key]?.let { return it }
            val base = svxName(key, null) ?: return null
            var candidate = base
            var n = 2
            while (candidate in toApp || candidate == "-") candidate = "${base}_${n++}"
            toSvx[key] = candidate
            toApp[candidate] = key
            return candidate
        }
    }

    /**
     * The legs whose extended profile direction was set in the app, as comment lines. Cavern
     * has no command for this; Survex's extend program reads the same lines, without the
     * leading "; ", from a spec file. A vertical leg has no spec command and is only noted.
     */
    private fun extendSpec(live: List<Shot>, block: String, names: StationNames): List<String> {
        val seen = HashSet<Set<String>>()
        val lines = ArrayList<String>()
        for (s in live) {
            if (!s.isLeg || ShotFlag.EXCLUDED in s.flags) continue
            val e = Extend.parse(s.extend) ?: continue
            val from = names.svx(s.from!!) ?: continue
            val to = names.svx(s.to!!) ?: continue
            if (!seen.add(setOf(from, to))) continue
            lines += when (e) {
                Extend.LEFT -> "; *eleft $block.$from $block.$to"
                Extend.RIGHT -> "; *eright $block.$from $block.$to"
                Extend.VERTICAL -> "; vertical $block.$from $block.$to"
            }
        }
        if (lines.isEmpty()) return lines
        return listOf(
            ";",
            "; Extended profile directions set in the app, each from the first station to the second.",
            "; For Survex's extend program, save the *e lines without \"; \" as a spec file and run",
            "; extend --specfile=FILE with the .3d file.",
        ) + lines
    }

    private fun measure(s: Shot) =
        "${LineCodec.num(s.distance, 3)} ${LineCodec.num(s.azimuth, 2)} ${LineCodec.num(s.clino, 2)}"

    /** Survex names allow letters, digits, `_` and `-`; anything else becomes `_`. */
    fun svxName(name: String, fallback: String?): String? {
        val cleaned = name.trim().map { if (it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-') it else '_' }
            .joinToString("")
        return cleaned.ifEmpty { fallback }
    }
}

/** What [SvxWriter.build] makes. */
data class SvxOutput(
    val text: String,
    /** The `*begin` name: every station label Survex reports starts with this and a dot. */
    val block: String,
    /** Line number (from 1) of each shot's data line. */
    val shotLines: Map<Int, Long>,
    /** Survex station name (without [block]) to the station name as typed in the app. */
    val stationNames: Map<String, String>,
)
