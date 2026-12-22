package cavesurvey.core.sketch

import cavesurvey.core.plot.normalizeBearing
import java.io.File

/**
 * The bearing a survey's projected profile sketch faces, in degrees (the direction the viewer
 * looks). Kept in the survey's `sketches/projected-facing.txt`, so the sketch, its export and
 * the lineplot agree. Chosen once, when the projected sketch is first opened, and changed
 * only when the person picks another bearing, so the drawing never turns by itself as shots
 * are added.
 */
object ProjectedFacing {
    const val FILE = "projected-facing.txt"

    /** The saved bearing, or null when none has been chosen yet. */
    fun load(surveyFolder: File): Double? {
        val f = File(File(surveyFolder, "sketches"), FILE)
        if (!f.isFile) return null
        val v = runCatching {
            f.readLines().firstNotNullOfOrNull { l ->
                val t = l.trim()
                if (t.startsWith("facing=")) t.removePrefix("facing=").trim().toDoubleOrNull() else null
            }
        }.getOrNull()
        return v?.takeIf { it.isFinite() }?.let(::normalizeBearing)
    }

    fun save(surveyFolder: File, facing: Double) {
        val dir = File(surveyFolder, "sketches").apply { mkdirs() }
        val text = "# cave-survey projected profile: the compass bearing the view looks along, degrees\n" +
            "facing=${ItemCodec.num(normalizeBearing(facing), 1)}\n"
        cavesurvey.core.durable.Durable.replace(File(dir, FILE), text.toByteArray(Charsets.UTF_8))
    }
}
