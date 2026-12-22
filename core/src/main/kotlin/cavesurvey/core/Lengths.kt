package cavesurvey.core

/**
 * Lengths in a survey's own unit. Shots are stored in the unit `survey.txt` names (`length=`),
 * and `survey.svx` tells Survex the same with `*units tape`. Positions worked out from the
 * shots (the lineplot, Survex's results) are in metres and are shown in the survey's unit.
 */
object Lengths {
    const val METRES_PER_FOOT = 0.3048
    const val FEET = "feet"
    const val METRES = "metres"

    /**
     * New surveys record in feet. A `survey.txt` that names no unit is read as metres, as the
     * app wrote before, so older surveys keep their numbers and their unit.
     */
    const val NEW_SURVEY_UNIT = FEET

    fun isFeet(unit: String) = unit == FEET

    /** "ft" or "m", for labels. */
    fun short(unit: String) = if (isFeet(unit)) "ft" else "m"

    /** A length in metres, given in [unit]. */
    fun fromMetres(metres: Double, unit: String) = if (isFeet(unit)) metres / METRES_PER_FOOT else metres

    /** A length in [unit], given in metres. */
    fun toMetres(value: Double, unit: String) = if (isFeet(unit)) value * METRES_PER_FOOT else value

    /** The longest shot accepted when typing one in: 500 m, or 1640 ft. */
    fun longestShot(unit: String) = if (isFeet(unit)) 1640.0 else 500.0
}
