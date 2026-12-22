package cavesurvey.core

/**
 * Writes the current shots as a Survex .svx file: a third readable copy of the survey that
 * opens in Survex, Aven and TopoDroid. Each shot is written as its own line for now; the
 * BRIC4 phase adds averaging of the three shots that make a leg.
 */
object SvxWriter {
    fun write(info: SurveyInfo, shots: List<Shot>, appVersion: String = "dev"): String {
        val sb = StringBuilder()
        val block = svxName(info.name, "survey")
        sb.append("; ").append(info.name).append('\n')
        sb.append("; Written by Cave Survey ").append(appVersion)
            .append(". The app rewrites this file on every save; edit the survey in the app.\n")
        sb.append("*begin ").append(block).append('\n')
        sb.append("*date ").append(info.date.toString().replace('-', '.')).append('\n')
        for (person in info.team.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            sb.append("*team \"").append(person.replace("\"", "'")).append("\"\n")
        }
        val tape = if (info.lengthUnit == "feet") "feet" else "metres"
        val angle = if (info.angleUnit == "grads") "grads" else "degrees"
        sb.append("*units tape ").append(tape).append('\n')
        sb.append("*units compass clino ").append(angle).append('\n')
        info.declination?.let { sb.append("*declination ").append(LineCodec.num(it)).append(" degrees\n") }
        sb.append("*alias station - ..\n")
        sb.append("*data normal from to tape compass clino\n")
        val live = shots.filter { !it.deleted }
        for (s in live) {
            val from = s.from?.let { svxName(it, null) }
            if (from == null) {
                sb.append("; no station yet: ").append(measure(s)).append('\n')
                continue
            }
            val to = if (s.isSplay || s.kind == ShotKind.SCAN) "-" else svxName(s.to!!, null) ?: "-"
            val line = "$from $to ${measure(s)}" + (s.comment?.let { " ; " + it.replace('\n', ' ') } ?: "")
            if (ShotFlag.EXCLUDED in s.flags) {
                sb.append("; excluded: ").append(line).append('\n')
                continue
            }
            val flags = buildList {
                if (to == "-") add("splay")
                if (ShotFlag.DUPLICATE in s.flags) add("duplicate")
                if (ShotFlag.SURFACE in s.flags) add("surface")
            }
            if (flags.isNotEmpty()) sb.append("*flags ").append(flags.joinToString(" ")).append('\n')
            sb.append(line).append('\n')
            if (flags.isNotEmpty()) sb.append("*flags ").append(flags.joinToString(" ") { "not $it" }).append('\n')
        }
        sb.append("*end ").append(block).append('\n')
        return sb.toString()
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
