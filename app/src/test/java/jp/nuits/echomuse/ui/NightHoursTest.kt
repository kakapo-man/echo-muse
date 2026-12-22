package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NightHoursTest {
    private fun NightHours.at(vararg minutes: Int) = minutes.map(::covers)

    @Test
    fun crossesMidnight() {
        val times = intArrayOf(22 * 60 + 59, 23 * 60, 0, 6 * 60 + 59, 7 * 60, 12 * 60)
        assertEquals(listOf(false, true, true, true, false, false), NightHours().at(*times))
        assertFalse(NightHours(enabled = false).at(*times).any { it })
    }

    @Test
    fun mayAlsoLieWithinOneDay() {
        assertEquals(listOf(false, true, false, false), NightHours(true, 60, 300).at(59, 60, 300, 23 * 60))
    }

    @Test
    fun timesMoveByHalfAnHourAndNeverMeet() {
        assertEquals("23:30", NightHours.text(NightHours().moveStart(1).start))
        assertEquals("0:00", NightHours.text(NightHours().moveStart(2).start))
        assertEquals("6:30", NightHours.text(NightHours().moveEnd(-1).end))
        assertEquals(7 * 60 + 30, NightHours(true, 6 * 60 + 30, 7 * 60).moveStart(1).start)
        assertEquals(22 * 60 + 30, NightHours(true, 23 * 60, 23 * 60 + 30).moveEnd(-1).end)
    }
}
