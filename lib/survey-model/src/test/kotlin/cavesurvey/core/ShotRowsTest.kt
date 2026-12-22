package cavesurvey.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ShotRowsTest {
    private var id = 0L
    private fun shot(from: String, to: String?, d: Double, az: Double, cl: Double, deleted: Boolean = false) = Shot(
        id = ++id, time = Instant.EPOCH, kind = ShotKind.SHOT, from = from, to = to, distance = d, azimuth = az,
        clino = cl, roll = null, source = "bric4-1", index = id, comment = null, flags = emptySet(), extend = null,
        deleted = deleted)

    @Test
    fun threeShotsOfALegAreOneRowWithTheirAverage() {
        val rows = ShotRow.of(listOf(
            shot("0", "1", 4.0, 85.0, -6.0),
            shot("1", "2", 5.00, 359.0, -10.0), shot("1", "2", 5.02, 1.0, -10.2), shot("1", "2", 4.98, 0.0, -9.8),
            shot("2", null, 3.0, 70.0, -20.0),
            shot("2", "3", 6.0, 120.0, 0.0), shot("2", "3", 6.0, 120.0, 0.0, deleted = true),
        ))
        assertEquals(listOf("Single", "Leg", "Single", "Single", "Single"), rows.map { it::class.simpleName })
        val leg = assertIs<ShotRow.Leg>(rows[1])
        assertEquals(3, leg.shots.size)
        assertEquals(5.0, leg.distance, 1e-9)
        assertEquals(0.0, (leg.azimuth + 180) % 360 - 180, 1e-9)   // 359, 1 and 0 average to north
        assertEquals(-10.0, leg.clino, 1e-9)
        assertEquals("1", leg.from); assertEquals("2", leg.to)
    }
}
