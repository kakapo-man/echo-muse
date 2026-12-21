package jp.nuits.echomuse.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Age of the moon and the six-day cycle (rokuyo) of the old Japanese calendar, computed here.
 * Formulas: Meeus, "Astronomical Algorithms", chapters 25 and 49; good to about a minute for new moons.
 */
object Almanac {
    private val JST = ZoneOffset.ofHours(9)
    private val ROKUYO = listOf("大安", "赤口", "先勝", "友引", "先負", "仏滅")
    private val MOONS = listOf("🌑", "🌒", "🌓", "🌔", "🌕", "🌖", "🌗", "🌘")
    private const val MONTH_DAYS = 29.530588861

    fun rokuyo(date: LocalDate): String = lunarDate(date).let { (month, day) -> ROKUYO[(month + day) % 6] }

    /** Days since the last new moon. */
    fun moonAge(at: Instant): Double {
        val jd = at.toEpochMilli() / 86_400_000.0 + 2440587.5
        var k = indexNear(jd) + 1
        while (newMoon(k) > jd) k--
        return jd - newMoon(k)
    }

    fun moonPicture(age: Double): String = MOONS[(age / MONTH_DAYS * 8).roundToInt() % 8]

    /** Month and day of the old calendar; a leap month has the number of the month before it. */
    fun lunarDate(date: LocalDate): Pair<Int, Int> {
        var k = indexNear(date.toEpochDay() + 2440587.5) + 1
        while (firstDay(k) > date) k--
        val day = (date.toEpochDay() - firstDay(k).toEpochDay()).toInt() + 1
        // The month with the winter solstice is always the eleventh.
        var from = k
        while (!hasSolstice(from)) from--
        var to = k + 1
        while (!hasSolstice(to)) to++
        val leap = if (to - from == 13) (from + 1 until to).first { solarTerm(it) == solarTerm(it + 1) } else Int.MAX_VALUE
        val passed = k - from - if (k >= leap) 1 else 0
        return (10 + passed) % 12 + 1 to day
    }

    private fun hasSolstice(k: Int) = solarTerm(k) == 8 && solarTerm(k + 1) >= 9

    /** Which twelfth of its yearly path the sun is in when the month [k] begins. */
    private fun solarTerm(k: Int): Int {
        val jd = firstDay(k).atStartOfDay().toEpochSecond(JST) / 86_400.0 + 2440587.5
        return floor(sunLongitude(jd) / 30).toInt()
    }

    private fun firstDay(k: Int): LocalDate =
        Instant.ofEpochMilli(((newMoon(k) - 2440587.5) * 86_400_000).toLong()).atOffset(JST).toLocalDate()

    private fun indexNear(jd: Double) = floor((jd - 2451550.1) / MONTH_DAYS).toInt()

    private fun s(degrees: Double) = sin(Math.toRadians(degrees))

    private fun sunLongitude(jd: Double): Double {
        val t = (jd + DELTA_T - 2451545.0) / 36525
        val m = 357.52911 + 35999.05029 * t
        val l = 280.46646 + 36000.76983 * t + 0.0003032 * t * t +
            (1.914602 - 0.004817 * t) * s(m) + 0.019993 * s(2 * m) + 0.000289 * s(3 * m) -
            0.00569 - 0.00478 * s(125.04 - 1934.136 * t)
        return ((l % 360) + 360) % 360
    }

    /** Julian day (UT) of the new moon number [k], counted from January 2000. */
    private fun newMoon(k: Int): Double {
        val t = k / 1236.85
        val e = 1 - 0.002516 * t
        val m = 2.5534 + 29.10535670 * k
        val n = 201.5643 + 385.81693528 * k + 0.0107582 * t * t
        val f = 160.7108 + 390.67050284 * k - 0.0016118 * t * t
        return 2451550.09766 + MONTH_DAYS * k + 0.00015437 * t * t -
            0.40720 * s(n) + 0.17241 * e * s(m) + 0.01608 * s(2 * n) + 0.01039 * s(2 * f) +
            0.00739 * e * s(n - m) - 0.00514 * e * s(n + m) + 0.00208 * e * e * s(2 * m) -
            0.00111 * s(n - 2 * f) - 0.00057 * s(n + 2 * f) + 0.00056 * e * s(2 * n + m) -
            0.00042 * s(3 * n) + 0.00042 * e * s(m + 2 * f) + 0.00038 * e * s(m - 2 * f) -
            0.00024 * e * s(2 * n - m) - 0.00017 * s(124.7746 - 1.56375588 * k) +
            0.000325 * s(299.77 + 0.107408 * k) + 0.000165 * s(251.88 + 0.016321 * k) +
            0.000164 * s(251.83 + 26.651886 * k) + 0.000126 * s(349.42 + 36.412478 * k) +
            0.000110 * s(84.66 + 18.206239 * k) - DELTA_T
    }

    /** Clocks run about 70 seconds behind the uniform time of the formulas. */
    private const val DELTA_T = 70 / 86_400.0
}
