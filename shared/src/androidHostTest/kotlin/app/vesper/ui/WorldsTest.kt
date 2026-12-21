package app.vesper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lantern's art (drawn in the tasks card). */
class WorldsTest {
    @Test fun theLanternIsPurpleAndWhiteNeverPink() {
        val used = LANTERN_ROWS.joinToString("").filter { it != '.' }.toSet()
        for (ch in used) {
            val rgb = lanternRgb(ch)
            val r = rgb shr 16 and 0xFF; val b = rgb and 0xFF
            assertTrue("$ch is drawn", rgb >= 0)
            assertTrue("$ch leans red (pink)", r <= b)
        }
        assertEquals(LANTERN_H, LANTERN_ROWS.size)
        assertTrue(LANTERN_ROWS.all { it.length == LANTERN_W })
    }
}
