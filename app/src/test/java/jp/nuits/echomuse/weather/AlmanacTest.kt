package jp.nuits.echomuse.weather

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class AlmanacTest {
    @Test fun knownDay() {
        val day = LocalDate.of(2026, 12, 21)
        assertEquals(11 to 13, Almanac.lunarDate(day))
        assertEquals("大安", Almanac.rokuyo(day))
        val age = Almanac.moonAge(Instant.parse("2026-12-21T09:17:00Z"))
        assertEquals(12.35, age, 0.1)
        assertEquals("🌔", Almanac.moonPicture(age))
    }

    @Test fun moonPicturesGoAround() {
        assertEquals(listOf("🌑", "🌓", "🌕", "🌗", "🌑"), listOf(0.2, 7.4, 14.8, 22.1, 29.4).map(Almanac::moonPicture))
    }

    /** First days of the months, from the ICU calendar for the same time zone (Korea). A leap month repeats its number. */
    @Test fun monthsBeginAsInAnotherCalendar() {
        MONTHS.trim().split(Regex("\\s+")).forEach {
            val (date, month) = it.split("/")
            assertEquals(date, month.toInt() to 1, Almanac.lunarDate(LocalDate.parse(date)))
        }
    }

    private companion object {
        const val MONTHS = """
        2025-01-29/1 2025-02-28/2 2025-03-29/3 2025-04-28/4 2025-05-27/5
        2025-06-25/6 2025-07-25/6 2025-08-23/7 2025-09-22/8 2025-10-21/9
        2025-11-20/10 2025-12-20/11 2026-01-19/12 2026-02-17/1 2026-03-19/2
        2026-04-17/3 2026-05-17/4 2026-06-15/5 2026-07-14/6 2026-08-13/7
        2026-09-11/8 2026-10-11/9 2026-11-09/10 2026-12-09/11 2027-01-08/12
        2027-02-07/1 2027-03-08/2 2027-04-07/3 2027-05-06/4 2027-06-05/5
        2027-07-04/6 2027-08-02/7 2027-09-01/8 2027-09-30/9 2027-10-29/10
        2027-11-28/11 2027-12-28/12 2028-01-27/1 2028-02-25/2 2028-03-26/3
        2028-04-25/4 2028-05-24/5 2028-06-23/5 2028-07-22/6 2028-08-20/7
        2028-09-19/8 2028-10-18/9 2028-11-16/10 2028-12-16/11 2029-01-15/12
        2029-02-13/1 2029-03-15/2 2029-04-14/3 2029-05-13/4 2029-06-12/5
        2029-07-12/6 2029-08-10/7 2029-09-08/8 2029-10-08/9 2029-11-06/10
        2029-12-05/11 2030-01-04/12 2030-02-03/1 2030-03-04/2 2030-04-03/3
        2030-05-02/4 2030-06-01/5 2030-07-01/6 2030-07-30/7 2030-08-29/8
        2030-09-27/9 2030-10-27/10 2030-11-25/11 2030-12-25/12 2031-01-23/1
        2031-02-22/2 2031-03-23/3 2031-04-22/3 2031-05-21/4 2031-06-20/5
        2031-07-19/6 2031-08-18/7 2031-09-17/8 2031-10-16/9 2031-11-15/10
        2031-12-14/11 2032-01-13/12 2032-02-11/1 2032-03-12/2 2032-04-10/3
        2032-05-09/4 2032-06-08/5 2032-07-07/6 2032-08-06/7 2032-09-05/8
        2032-10-04/9 2032-11-03/10 2032-12-03/11
        """
    }
}
