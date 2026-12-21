package jp.nuits.echomuse.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WeatherTest {
    @Test
    fun forecastSkipsMissingHoursAndCrossesMidnight() {
        val f = WeatherSources.parseForecast(
            """{"hourly":{"time":["2026-12-21T22:00","2026-12-21T23:00","2026-12-22T00:00","2026-12-22T01:00"],
            "temperature_2m":[5.1,4.0,null,-1.2],"precipitation_probability":[0,30,40,null],"weather_code":[0,3,61,71]},
            "daily":{"time":["2026-12-21"],"weather_code":[3],"temperature_2m_max":[10.2],"temperature_2m_min":[1.0]}}""",
        )
        val next = f.upcoming(LocalDateTime.of(2026, 12, 21, 23, 45), 5)
        assertEquals(listOf(23, 1), next.map { it.time.hour })
        assertEquals(listOf(30, 0), next.map { it.rainPercent })
        assertEquals(30, f.rainPercentFrom(LocalDateTime.of(2026, 12, 21, 22, 10)))
        assertEquals(3, f.codeAt(LocalDateTime.of(2026, 12, 21, 23, 45)))
        assertEquals(10.2, f.day(LocalDate.of(2026, 12, 21))!!.max, 0.0)
        assertNull(f.day(LocalDate.of(2026, 12, 22)))
    }

    @Test
    fun everyDescribedCodeHasAPicture() {
        val missing = (0..99).filter { WeatherSources.describe(it) != "--" && WeatherSources.sky(it) == null }
        assertEquals(emptyList<Int>(), missing)
        assertNull(WeatherSources.sky(-1))
    }

    @Test
    fun locationMustBeInJapan() {
        val ok = WeatherSources.parseIpLocation("""{"success":true,"country_code":"JP","city":"Tokyo","latitude":35.68,"longitude":139.76}""")!!
        assertEquals(WeatherPlace("Tokyo", 35.68, 139.76), ok)
        assertNull(WeatherSources.parseIpLocation("""{"success":true,"country_code":"US","latitude":1,"longitude":2}"""))
        assertNull(WeatherSources.parseIpLocation("""{"success":false}"""))
        assertNull(WeatherSources.parseGeocode("""{"generationtime_ms":0.1}"""))
    }

    @Test
    fun yahooCityPages() {
        assertEquals("01101", WeatherSources.parseMunicipality("""{"results":{"muniCd":"1101"}}"""))
        assertNull(WeatherSources.parseMunicipality("{}"))
        assertEquals(
            listOf("https://weather.yahoo.co.jp/weather/jp/13/4410/13101.html", "https://weather.yahoo.co.jp/weather/jp/13/4420/13101.html"),
            WeatherSources.yahooCityCandidates(
                """<a href="/weather/jp/13/4410.html"><a href="/weather/jp/13/4410.html"><a href="/weather/jp/13/4420.html"><a href="/weather/jp/14/4610.html">""",
                "13101",
            ),
        )
        assertEquals("千代田区", WeatherSources.yahooCityName("<title>千代田区の天気 - Yahoo!天気・災害</title>"))
        assertNull(WeatherSources.yahooCityName("<title>Yahoo!天気・災害</title>"))
    }

    @Test
    fun savedPlaceRoundTripsAndDropsForeignUrls() {
        val place = WeatherPlace("名古屋市", 35.1, 136.9, true, "https://weather.yahoo.co.jp/weather/jp/23/5110/23100.html")
        assertEquals(place, WeatherPlace.fromJson(place.toJson()))
        assertEquals("", WeatherPlace.fromJson(place.copy(yahooUrl = "https://example.com/").toJson())!!.yahooUrl)
        assertNull(WeatherPlace.fromJson(JSONObject()))
    }

    @Test fun temperatureBetweenTwoHours() {
        val six = java.time.LocalDateTime.of(2026, 12, 21, 18, 0)
        val forecast = Forecast(listOf(HourForecast(six, 9.0, 0, 0), HourForecast(six.plusHours(1), 7.0, 0, 0)), emptyList())
        assertEquals(8.0, forecast.temperatureAt(six.plusMinutes(30))!!, 1e-9)
        assertEquals(null, forecast.temperatureAt(six.plusHours(1)))
    }
}
