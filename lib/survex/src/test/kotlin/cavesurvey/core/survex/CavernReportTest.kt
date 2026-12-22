package cavesurvey.core.survex

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Parsing cavern's output, from text captured from Survex 1.4.24. */
class CavernReportTest {
    @Test
    fun messagesKeepTheirLineAndDropTheSourceEcho() {
        val out = """
            Survex 1.4.24
            Copyright (C) 1990-2026 Olly Betts
            survey.svx:8:5: error: Expecting numeric field, found "bad"
             3 4 bad 0 0
                 ^~~
            survey.svx:4:1: info: Survey has no fixed points. Therefore I've fixed t.1 at (0,0,0)
            /data/app/x/lib/arm64/libcavern.so: warning: Survey not all connected to fixed stations
            The following survey stations are not attached to a fixed point:
            survey.svx:6: info: t.a

            Survey contains 7 survey stations, joined by 5 legs.
        """.trimIndent()
        val m = CavernReport.messages(out, "survey.svx")
        assertEquals(3, m.size, m.toString())
        assertEquals(CavernMessage.Level.ERROR, m[0].level)
        assertEquals(8, m[0].line)
        assertEquals(5, m[0].column)
        assertEquals("Expecting numeric field, found \"bad\"", m[0].text)
        assertEquals(CavernMessage.Level.INFO, m[1].level)
        assertEquals(CavernMessage.Level.WARNING, m[2].level)
        assertNull(m[2].line)
        assertTrue("not attached" in m[2].text && "t.a" in m[2].text, m[2].text)
    }

    @Test
    fun errFileTraverses() {
        val err = """
            t.1 - t.2 - t.3 - t.4 - t.1
            Original length  40.20m (  4 legs), moved   0.20m ( 0.05m/leg). Error   0.50%
            0.700403
            H: 0.918281 V: 0.000000

            t.5 = t.6 - t.7
            Original length   0.00m (  1 legs), moved   0.00m ( 0.00m/leg). Error    N/A
            0.000000
            H: 0.000000 V: 0.000000
        """.trimIndent()
        val t = CavernReport.errFile(err)
        assertEquals(2, t.size)
        assertEquals(listOf("t.1", "t.2", "t.3", "t.4", "t.1"), t[0].stations)
        assertEquals(40.2, t[0].length)
        assertEquals(4, t[0].legs)
        assertEquals(0.2, t[0].moved)
        assertEquals(0.5, t[0].percent)
        assertEquals(0.700403, t[0].e)
        assertEquals(listOf("t.5", "t.6", "t.7"), t[1].stations)
        assertNull(t[1].percent)
    }
}
