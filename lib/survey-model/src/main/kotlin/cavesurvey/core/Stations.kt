package cavesurvey.core

/** Station names for new shots, worked out from the shots so far. */
object Stations {
    private val LETTERS = Regex("^(.*\\d)([a-z]+)$")
    private val NUMBER = Regex("^(.*?)(\\d+)$")

    /** The next leg's stations: from the last leg's to-station, to the next number after it. */
    fun next(shots: List<Shot>): Pair<String, String> {
        val last = shots.lastOrNull { it.isLeg && !it.deleted } ?: return "0" to "1"
        val from = last.to!!
        return from to nextName(from, shots)
    }

    /**
     * "7" gives "8", "A12" gives "A13", "A07" gives "A08", and a name ending in lowercase letters after a number
     * steps the letters instead: "A15a" gives "A15b", "A15z" gives "A15aa", "A15az" gives
     * "A15ba". Skips names already used. Any other name gets a number added ("entrance"
     * gives "entrance1").
     */
    fun nextName(name: String, shots: List<Shot>): String {
        val used = shots.flatMap { listOfNotNull(it.from, it.to) }.toSet()
        val letters = LETTERS.find(name)
        if (letters != null) {
            val prefix = letters.groupValues[1]
            var suffix = nextLetters(letters.groupValues[2])
            while (prefix + suffix in used) suffix = nextLetters(suffix)
            return prefix + suffix
        }
        val m = NUMBER.find(name)
        if (m != null) {
            val prefix = m.groupValues[1]
            val digits = m.groupValues[2]
            // Count on with as many digits as the name had ("A07" gives "A08", "A09" gives "A10"),
            // and with no limit on its size, so a very long number can't overflow.
            var num = java.math.BigInteger(digits) + java.math.BigInteger.ONE
            fun named() = prefix + num.toString().padStart(digits.length, '0')
            while (named() in used) num += java.math.BigInteger.ONE
            return named()
        }
        var n = 1L
        while (name + n in used) n++
        return name + n
    }

    /** Counts in lowercase letters the way spreadsheet columns do: a, b ... z, aa, ab ... az, ba. */
    internal fun nextLetters(s: String): String {
        val chars = s.toCharArray()
        var i = chars.size - 1
        while (i >= 0) {
            if (chars[i] != 'z') { chars[i] = chars[i] + 1; return String(chars) }
            chars[i] = 'a'
            i--
        }
        return "a" + String(chars)
    }
}
