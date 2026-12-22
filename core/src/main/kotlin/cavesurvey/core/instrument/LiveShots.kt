package cavesurvey.core.instrument

import cavesurvey.core.RecordResult
import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyFolder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Station names for new shots, worked out from the shots so far. */
object Stations {
    /** The next leg's stations: from the last leg's to-station, to the next number after it. */
    fun next(shots: List<Shot>): Pair<String, String> {
        val last = shots.lastOrNull { it.isLeg && !it.deleted } ?: return "0" to "1"
        val from = last.to!!
        return from to nextName(from, shots)
    }

    /**
     * "7" gives "8", "A12" gives "A13", and a name ending in lowercase letters after a number
     * steps the letters instead: "A15a" gives "A15b", "A15z" gives "A15aa", "A15az" gives
     * "A15ba". Skips names already used. Any other name gets a number added ("entrance"
     * gives "entrance1").
     */
    fun nextName(name: String, shots: List<Shot>): String {
        val used = shots.flatMap { listOfNotNull(it.from, it.to) }.toSet()
        val letters = Regex("^(.*\\d)([a-z]+)$").find(name)
        if (letters != null) {
            val prefix = letters.groupValues[1]
            var suffix = nextLetters(letters.groupValues[2])
            while (prefix + suffix in used) suffix = nextLetters(suffix)
            return prefix + suffix
        }
        val m = Regex("^(.*?)(\\d+)$").find(name)
        if (m != null) {
            val prefix = m.groupValues[1]
            var num = m.groupValues[2].toLong() + 1
            while (prefix + num in used) num++
            return prefix + num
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

/**
 * Turns instrument readings into shots, as TopoDroid does: every reading is saved first as a
 * splay from the current station; when [LEG_SHOTS] normal shots in a row agree, they become
 * the next leg. Scan shots are always splays.
 *
 * The reading itself is stored before anything else, so if the app stops between that and
 * naming the leg, the reading is still there, as a splay that can be renamed.
 */
class LiveShots(private val survey: SurveyFolder) {

    /** What happened to one reading, for the screen. */
    data class Result(val outcome: SaveOutcome, val shot: Shot? = null, val madeLeg: Pair<String, String>? = null,
                      val notSavedReason: String? = null)

    fun record(reading: InstrumentReading): Result {
        val r = inSurveyUnits(reading, survey.info.lengthUnit, survey.info.angleUnit)
        val shots = survey.shots
        val (station, nextStation) = Stations.next(shots)
        val comment = r.problems.takeIf { it.isNotEmpty() }?.joinToString("; ", prefix = "BRIC4 warning: ")
        val run = if (r.scan) emptyList() else matchingRun(shots, station, r)
        val makesLeg = run.size == LEG_SHOTS - 1
        val res = survey.record(
            kind = if (r.scan) ShotKind.SCAN else ShotKind.SHOT,
            distance = r.distance, azimuth = r.azimuth, clino = r.clino,
            from = station, to = if (makesLeg) nextStation else null,
            source = r.source, index = r.index, roll = r.roll, dip = r.dip, comment = comment, raw = r.raw,
        )
        return when (res) {
            is RecordResult.Duplicate -> Result(SaveOutcome.ALREADY_HAD)
            is RecordResult.Pending -> Result(SaveOutcome.NOT_SAVED_YET, res.shot, notSavedReason = res.error.message)
            is RecordResult.Saved -> {
                if (makesLeg) {
                    // The earlier shots of the leg get its to-station too. Each edit is its own
                    // line in shots.log; the readings are already safe either way.
                    for (s in run) survey.edit(s.id, mapOf("to" to nextStation))
                }
                Result(SaveOutcome.SAVED, res.shot, if (makesLeg) station to nextStation else null)
            }
        }
    }

    /**
     * The newest shots, up to [LEG_SHOTS] - 1, that could make a leg with [r]: normal
     * instrument splays from [station], in a row at the end of the list, each agreeing with
     * [r]. Empty if the run is broken by anything else.
     */
    private fun matchingRun(shots: List<Shot>, station: String, r: InstrumentReading): List<Shot> {
        val k = if (survey.info.angleUnit == "grads") 360.0 / 400.0 else 1.0
        val recent = shots.filter { !it.deleted }.takeLast(LEG_SHOTS - 1)
        if (recent.size < LEG_SHOTS - 1) return emptyList()
        val ok = recent.all { s ->
            s.kind == ShotKind.SHOT && s.isSplay && s.from == station && s.source == r.source &&
                agree(s.distance, s.azimuth * k, s.clino * k, r.distance, r.azimuth * k, r.clino * k)
        }
        return if (ok) recent else emptyList()
    }

    companion object {
        const val METRES_PER_FOOT = 0.3048

        /**
         * Instruments send metres and degrees. Shots are stored in the survey's own units
         * (survey.svx tells Survex which), so a feet survey gets feet. The packets in `raw`
         * keep the instrument's original values.
         */
        fun inSurveyUnits(r: InstrumentReading, lengthUnit: String, angleUnit: String): InstrumentReading {
            val d = if (lengthUnit == "feet") r.distance / METRES_PER_FOOT else r.distance
            val k = if (angleUnit == "grads") 400.0 / 360.0 else 1.0
            return r.copy(distance = d, azimuth = r.azimuth * k, clino = r.clino * k)
        }

        /** TopoDroid's default: three agreeing shots make a leg. */
        const val LEG_SHOTS = 3
        /** TopoDroid's default closeness: the shots' vectors differ by under 5% of their length. */
        const val CLOSENESS = 0.05

        fun agree(d1: Double, a1: Double, c1: Double, d2: Double, a2: Double, c2: Double): Boolean {
            val v1 = vector(d1, a1, c1); val v2 = vector(d2, a2, c2)
            val diff = sqrt((0..2).sumOf { (v1[it] - v2[it]).let { d -> d * d } })
            val len = (d1 + d2) / 2
            return len > 0 && diff / len < CLOSENESS
        }

        private fun vector(d: Double, az: Double, cl: Double): DoubleArray {
            val a = Math.toRadians(az); val c = Math.toRadians(cl)
            return doubleArrayOf(d * cos(c) * sin(a), d * cos(c) * cos(a), d * sin(c))
        }
    }
}

/**
 * The [InstrumentHost] for an open survey: saves readings through [LiveShots] and finds the
 * newest saved reading for the memory catch-up. Screens hear about changes through the
 * callbacks.
 */
class SurveyInstrumentHost(
    private val survey: SurveyFolder,
    private val onRecorded: (LiveShots.Result) -> Unit,
    private val stateChanged: (LinkState) -> Unit,
    private val notice: (String) -> Unit,
    /** Which survey each device last sent readings into; null in tests that don't need it. */
    private val ledger: InstrumentLedger? = null,
) : InstrumentHost {
    private val live = LiveShots(survey)

    override fun record(reading: InstrumentReading): SaveOutcome {
        val r = live.record(reading)
        if (r.outcome == SaveOutcome.SAVED) ledger?.noteReading(reading.source, survey.folder)
        onRecorded(r)
        return r.outcome
    }

    /**
     * Catching up is safe when this survey is the last one the device sent readings into.
     * If the ledger has never seen the device (a new install), the survey's own shots from it
     * are the only guide, so it is allowed.
     */
    private fun mayCatchUp(source: String): Boolean {
        val l = ledger ?: return true
        return !l.knows(source) || l.lastSurvey(source) == survey.folder.path
    }

    override fun lastSavedIndex(source: String): Long? =
        if (!mayCatchUp(source)) null
        else survey.shots.filter { it.source == source && !it.unsaved }.mapNotNull { it.index }.maxOrNull()

    override fun lastSavedTime(source: String, beforeIndex: Long?): ByteArray? =
        survey.shots.asSequence()
            .filter { it.source == source && !it.unsaved }
            .filter { beforeIndex == null || (it.index != null && it.index < beforeIndex) }
            .mapNotNull { Bric4Assembler.timeFromRaw(it.raw) }
            .maxWithOrNull { a, b -> Bric4.compareTimes(a, b) }

    /**
     * Looks for missing shot numbers among the newest [GAP_WINDOW] saved readings from
     * [source]. A gap there is most likely a shot lost just before the app stopped, so the
     * catch-up starts before it. Older gaps were dealt with while the link was up.
     */
    override fun catchUpTime(source: String): ByteArray? {
        if (!mayCatchUp(source)) return null
        val saved = survey.shots.filter { it.source == source && !it.unsaved }.mapNotNull { it.index }.toSortedSet()
        val recent = saved.toList().takeLast(GAP_WINDOW)
        val gap = if (recent.isEmpty()) null else (recent.first()..recent.last()).firstOrNull { it !in saved }
        return if (gap != null) lastSavedTime(source, gap) else lastSavedTime(source)
    }

    override fun onState(state: LinkState) = stateChanged(state)
    override fun onNotice(text: String) = notice(text)

    companion object {
        const val GAP_WINDOW = 20
    }
}
