package cavesurvey.core.plot

/**
 * Which way a leg runs on the extended profile, seen walking from the shot's from-station to
 * its to-station. Stored in `shots.log` as the shot's `extend` value ("left", "right",
 * "vertical"); no value means the leg follows the passage before it.
 */
enum class Extend(val code: String, val sign: Double) {
    RIGHT("right", 1.0), LEFT("left", -1.0), VERTICAL("vertical", 0.0);

    /** The same leg seen from its other end. */
    fun reversed(): Extend = when (this) { RIGHT -> LEFT; LEFT -> RIGHT; VERTICAL -> VERTICAL }

    companion object {
        /** Reads a stored value, also the TopoDroid and Survex spellings; null for none or unknown. */
        fun parse(value: String?): Extend? = when (value?.trim()?.lowercase()) {
            "right", "r", "eright" -> RIGHT
            "left", "l", "eleft" -> LEFT
            "vertical", "v" -> VERTICAL
            else -> null
        }

        fun of(sign: Double): Extend = when {
            sign > 0 -> RIGHT
            sign < 0 -> LEFT
            else -> VERTICAL
        }
    }
}

/** How a leg shot is drawn on the extended profile, and whether someone chose it. */
data class ShotExtend(val extend: Extend, val chosen: Boolean)
