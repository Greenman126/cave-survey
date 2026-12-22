package cavesurvey.core.survex

/** One message cavern printed, such as an error on a line of the .svx file. */
data class CavernMessage(
    val level: Level,
    val text: String,
    /** The .svx line it points at, if it points at one. */
    val line: Int?,
    val column: Int?,
) {
    enum class Level { ERROR, WARNING, INFO }
}

/** One traverse of a loop as the .err file lists it. */
data class ErrTraverse(
    /** Station labels along the traverse, from the .err file (with the survey prefix). */
    val stations: List<String>,
    val length: Double,
    val legs: Int,
    /** How far cavern moved the end of the traverse to close the loop, in metres. */
    val moved: Double,
    /** [moved] as a percentage of [length], or null for a traverse with no length. */
    val percent: Double?,
    val e: Double?,
    val h: Double?,
    val v: Double?,
)

/** Reads cavern's printed output and its .err file. Cavern is run in English, so the wording is known. */
object CavernReport {
    private val located = Regex("""^(.*?):(\d+)(?::(\d+))?: (error|warning|info): (.*)$""")
    private val unlocated = Regex("""^\S+: (error|warning|info): (.*)$""")

    /**
     * The errors, warnings and notes in cavern's output. Messages that point at [svxName]
     * get its line and column. The source line and the ^~~ marker cavern prints under a
     * message are dropped; lines that follow a message without a location of their own (like
     * the list of stations not attached to a fixed point) are added to it.
     */
    fun messages(output: String, svxName: String): List<CavernMessage> {
        val out = ArrayList<CavernMessage>()
        var last: CavernMessage? = null
        var expectingSource = false
        for (raw in output.lines()) {
            val line = raw.trimEnd()
            val m = located.matchEntire(line)
            if (m != null) {
                val file = m.groupValues[1]
                val ours = file == svxName || file.endsWith("/$svxName")
                val level = level(m.groupValues[4])
                val text = m.groupValues[5]
                val msg = CavernMessage(level, text, if (ours) m.groupValues[2].toInt() else null,
                    if (ours) m.groupValues[3].toIntOrNull() else null)
                // "info" lines right after a warning that lists stations belong to it.
                if (level == CavernMessage.Level.INFO && last != null && last.level != CavernMessage.Level.INFO &&
                    last.text.endsWith(":")) {
                    val joined = last.copy(text = last.text + " " + text)
                    out[out.size - 1] = joined
                    last = joined
                } else {
                    out += msg
                    last = msg
                }
                expectingSource = msg.line != null
                continue
            }
            val u = unlocated.matchEntire(line)
            if (u != null) {
                val msg = CavernMessage(level(u.groupValues[1]), u.groupValues[2], null, null)
                out += msg
                last = msg
                expectingSource = false
                continue
            }
            if (line.isBlank()) { last = null; expectingSource = false; continue }
            if (expectingSource) {
                // The source line, then the ^~~~ marker under it.
                if (line.trimStart().startsWith("^")) expectingSource = false
                continue
            }
            val prev = last
            if (prev != null && prev.level != CavernMessage.Level.INFO &&
                (line.startsWith("The following") || prev.text.endsWith(":"))) {
                val joined = prev.copy(text = prev.text + "\n" + line.trim())
                out[out.size - 1] = joined
                last = joined
            }
        }
        return out
    }

    private fun level(s: String) = when (s) {
        "error" -> CavernMessage.Level.ERROR
        "warning" -> CavernMessage.Level.WARNING
        else -> CavernMessage.Level.INFO
    }

    private val original = Regex(
        """^Original length\s+([\d.]+)m \(\s*(\d+) legs?\), moved\s+([\d.]+)m \(\s*[\d.]+m/leg\)\. Error\s+(?:([\d.]+)%|N/A)\s*$""")
    private val hv = Regex("""^H: ([\d.]+|nan|inf) V: ([\d.]+|nan|inf)$""")

    /** The traverses in cavern's .err file, in file order. Blocks it can't read are skipped. */
    fun errFile(text: String): List<ErrTraverse> {
        val out = ArrayList<ErrTraverse>()
        val blocks = text.split(Regex("\n\\s*\n")).map { it.lines().filter { l -> l.isNotBlank() } }
        for (lines in blocks) {
            if (lines.size < 2) continue
            val m = original.matchEntire(lines[1].trim()) ?: continue
            val stations = lines[0].split(Regex(" [-=] ")).map { it.trim() }.filter { it.isNotEmpty() }
            val e = lines.getOrNull(2)?.trim()?.toDoubleOrNull()
            val hvm = lines.getOrNull(3)?.trim()?.let { hv.matchEntire(it) }
            out += ErrTraverse(
                stations = stations,
                length = m.groupValues[1].toDouble(),
                legs = m.groupValues[2].toInt(),
                moved = m.groupValues[3].toDouble(),
                percent = m.groupValues[4].takeIf { it.isNotEmpty() }?.toDouble(),
                e = e,
                h = hvm?.groupValues?.get(1)?.toDoubleOrNull(),
                v = hvm?.groupValues?.get(2)?.toDoubleOrNull(),
            )
        }
        return out
    }
}
