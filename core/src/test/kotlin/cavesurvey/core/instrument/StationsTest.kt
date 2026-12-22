package cavesurvey.core.instrument

import cavesurvey.core.Shot
import cavesurvey.core.ShotKind
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class StationsTest {
    private var id = 0L
    private fun leg(from: String, to: String?, deleted: Boolean = false) = Shot(
        id = ++id, time = Instant.EPOCH, kind = ShotKind.SHOT, from = from, to = to,
        distance = 5.0, azimuth = 0.0, clino = 0.0, roll = null, source = null, index = null,
        comment = null, flags = emptySet(), extend = null, deleted = deleted,
    )

    @Test
    fun numbersStillCountUp() {
        assertEquals("8", Stations.nextName("7", emptyList()))
        assertEquals("A13", Stations.nextName("A12", emptyList()))
        assertEquals("entrance1", Stations.nextName("entrance", emptyList()))
        assertEquals("A1", Stations.nextName("A", emptyList()))
    }

    @Test
    fun aTrailingLowercaseLetterStepsTheLetter() {
        assertEquals("A15b", Stations.nextName("A15a", emptyList()))
        assertEquals("A15c", Stations.nextName("A15b", emptyList()))
        assertEquals("1b", Stations.nextName("1a", emptyList()))
        assertEquals("A15ac", Stations.nextName("A15ab", emptyList()))
    }

    @Test
    fun zRollsOverLikeSpreadsheetColumns() {
        assertEquals("A15aa", Stations.nextName("A15z", emptyList()))
        assertEquals("A15ba", Stations.nextName("A15az", emptyList()))
        assertEquals("A15aaa", Stations.nextName("A15zz", emptyList()))
    }

    @Test
    fun uppercaseOrWordEndingsKeepTheOldRule() {
        // An uppercase letter after a number isn't stepped; a number is added as before.
        assertEquals("A15B1", Stations.nextName("A15B", emptyList()))
    }

    @Test
    fun usedNamesAreSkipped() {
        val shots = listOf(leg("A15a", "A15b"), leg("A15b", "A15c"))
        assertEquals("A15d", Stations.nextName("A15a", shots))
        assertEquals("A16", Stations.nextName("A14", listOf(leg("A14", "A15"))))
    }

    @Test
    fun nextLegFromALetteredStation() {
        val shots = listOf(leg("A14", "A15"), leg("A15", "A15a"))
        assertEquals("A15a" to "A15b", Stations.next(shots))
    }
}
