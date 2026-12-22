package cavesurvey.core

/**
 * Passage size at a station: how far it is to the left and right walls, square to the way the
 * passage runs, and to the roof and floor. In the survey's length unit; null where not known.
 */
data class Lrud(val left: Double?, val right: Double?, val up: Double?, val down: Double?) {
    val isEmpty: Boolean get() = left == null && right == null && up == null && down == null

    /** Each side from this one, or from [other] where this one has none. */
    fun or(other: Lrud?): Lrud = if (other == null) this
        else Lrud(left ?: other.left, right ?: other.right, up ?: other.up, down ?: other.down)

    /** Left, right, up, down. */
    val sides: List<Double?> get() = listOf(left, right, up, down)

    companion object {
        val NONE = Lrud(null, null, null, null)
        fun of(sides: List<Double?>) = Lrud(sides[0], sides[1], sides[2], sides[3])
    }
}
