package jp.nuits.echomuse.weather

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** Where the forecast is for. [manual] places were chosen by the user and are never replaced by the IP lookup. */
data class WeatherPlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val manual: Boolean = false,
    val yahooUrl: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("latitude", latitude).put("longitude", longitude)
        .put("manual", manual).put("yahoo_url", yahooUrl)

    companion object {
        fun fromJson(json: JSONObject): WeatherPlace? {
            val lat = json.optDouble("latitude")
            val lon = json.optDouble("longitude")
            if (lat.isNaN() || lon.isNaN()) return null
            return WeatherPlace(
                json.optString("name"), lat, lon, json.optBoolean("manual"),
                json.optString("yahoo_url").takeIf(WeatherSources::isYahooUrl).orEmpty(),
            )
        }
    }
}

data class HourForecast(val time: LocalDateTime, val temperature: Double, val rainPercent: Int, val code: Int)

data class DayForecast(
    val date: LocalDate, val max: Double, val min: Double, val code: Int,
    val sunrise: LocalTime? = null, val sunset: LocalTime? = null, val rainPercent: Int? = null,
)

data class Forecast(val hours: List<HourForecast>, val days: List<DayForecast>) {
    /** The current hour and the following ones, across midnight. */
    fun upcoming(now: LocalDateTime, count: Int): List<HourForecast> {
        val hour = now.withMinute(0).withSecond(0).withNano(0)
        return hours.filter { !it.time.isBefore(hour) }.take(count)
    }

    /** Highest chance of rain from [now] to the end of the day; the daily value also counts hours already past. */
    fun rainPercentFrom(now: LocalDateTime): Int =
        upcoming(now, 24).filter { it.time.toLocalDate() == now.toLocalDate() }.maxOfOrNull { it.rainPercent } ?: 0

    /** Weather around [now]; the daily code is the day's worst and may already be over. */
    fun codeAt(now: LocalDateTime): Int? = upcoming(now, 1).firstOrNull()?.code

    /** Forecast for this very minute, between the two hours around it. */
    fun temperatureAt(now: LocalDateTime): Double? {
        val (a, b) = upcoming(now, 2).takeIf { it.size == 2 } ?: return null
        return a.temperature + (b.temperature - a.temperature) * now.minute / 60.0
    }

    /** Today, tomorrow and the six days after. The weather is what most of the day is like, and today only what is still to come. */
    fun week(now: LocalDateTime): List<DayForecast> {
        val today = now.toLocalDate()
        return days.filter { !it.date.isBefore(today) }.take(8).map { day ->
            val from = if (day.date == today) now.withMinute(0).withSecond(0).withNano(0) else day.date.atTime(6, 0)
            val left = hours.filter { it.time.toLocalDate() == day.date && !it.time.isBefore(from) && it.code >= 0 }
            if (left.isEmpty()) return@map day
            day.copy(
                code = mainCode(left.map { if (it.code >= 51 && it.rainPercent < unlikely) 3 else it.code }),
                rainPercent = if (day.date == today) left.maxOf { it.rainPercent } else day.rainPercent,
            )
        }
    }

    /** Highest chance of rain in each quarter of [date]; null for the quarters that are over or unknown. */
    fun rainBlocks(date: LocalDate, now: LocalDateTime): List<Int?> = (0..3).map { quarter ->
        val end = date.atStartOfDay().plusHours(quarter * 6 + 6L)
        if (!end.isAfter(now)) null
        else hours.filter { !it.time.isBefore(end.minusHours(6)) && it.time.isBefore(end) }.maxOfOrNull { it.rainPercent }
    }

    /** The code comes from a single calculation and may say rain where the chance is next to nothing. */
    private val unlikely get() = 20

    /** Rain and snow count from three hours on, or half of a shorter rest; otherwise the sky seen most often. */
    private fun mainCode(codes: List<Int>): Int {
        val (wet, dry) = codes.partition { it >= 51 }
        val chosen = if (wet.isNotEmpty() && (wet.size >= 3 || wet.size * 2 >= codes.size)) wet else dry
        val counts = chosen.groupingBy { it }.eachCount()
        return counts.keys.maxWith(compareBy({ counts.getValue(it) }, { it }))
    }

    fun day(date: LocalDate): DayForecast? = days.firstOrNull { it.date == date }
}

data class WeatherReport(val place: WeatherPlace, val forecast: Forecast)

/** URLs and response readers of the public services used. Pure Kotlin, so it can be unit tested. */
object WeatherSources {
    const val IP_LOCATION_URL = "https://ipwho.is/?fields=success,country_code,city,latitude,longitude"
    const val YAHOO_TOP = "https://weather.yahoo.co.jp/weather/"

    fun forecastUrl(place: WeatherPlace): String =
        "https://api.open-meteo.com/v1/forecast?" + coordinates(place, "latitude", "longitude") +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max" +
            "&timezone=Asia%2FTokyo&forecast_days=9&past_days=1" // a spare day, for a forecast from before midnight

    fun geocodeUrl(name: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?count=1&language=ja&countryCode=JP&name=" +
            URLEncoder.encode(name, "UTF-8")

    /** Geospatial Information Authority of Japan: coordinates to municipality code. */
    fun municipalityUrl(place: WeatherPlace): String =
        "https://mreversegeocoder.gsi.go.jp/reverse-geocoder/LonLatToAddress?" + coordinates(place, "lat", "lon")

    private fun coordinates(place: WeatherPlace, lat: String, lon: String) =
        String.format(Locale.ROOT, "%s=%.4f&%s=%.4f", lat, place.latitude, lon, place.longitude)

    fun parseIpLocation(body: String): WeatherPlace? {
        val json = JSONObject(body)
        if (!json.optBoolean("success") || json.optString("country_code") != "JP") return null
        return WeatherPlace.fromJson(json)?.copy(name = json.optString("city"))
    }

    fun parseGeocode(body: String): WeatherPlace? {
        val hit = JSONObject(body).optJSONArray("results")?.optJSONObject(0) ?: return null
        return WeatherPlace.fromJson(hit)?.copy(manual = true)
    }

    /** Five digits; the service drops the leading zero for some prefectures. */
    fun parseMunicipality(body: String): String? =
        JSONObject(body).optJSONObject("results")?.optString("muniCd")
            ?.takeIf { Regex("\\d{4,5}").matches(it) }?.padStart(5, '0')

    fun yahooPrefectureUrl(municipality: String) = "$YAHOO_TOP" + "jp/${municipality.take(2)}/"

    /** Yahoo's city pages are /jp/<prefecture>/<area>/<municipality>.html; the prefecture page lists the areas. */
    fun yahooCityCandidates(prefectureHtml: String, municipality: String): List<String> {
        val pref = municipality.take(2)
        return Regex("/weather/jp/$pref/(\\d+)\\.html").findAll(prefectureHtml)
            .map { it.groupValues[1] }.distinct()
            .map { "${YAHOO_TOP}jp/$pref/$it/$municipality.html" }.toList()
    }

    /** "岐阜市の天気 - Yahoo!天気・災害" -> "岐阜市" */
    fun yahooCityName(html: String): String? =
        Regex("<title>([^<]{1,30}?)の天気").find(html)?.groupValues?.get(1)

    fun isYahooUrl(url: String) = url.startsWith(YAHOO_TOP)

    fun parseForecast(body: String): Forecast {
        val json = JSONObject(body)
        val h = json.getJSONObject("hourly")
        val d = json.getJSONObject("daily")
        val hours = h.getJSONArray("time").indices().mapNotNull { i ->
            val temp = h.getJSONArray("temperature_2m").optDouble(i)
            if (temp.isNaN()) return@mapNotNull null
            HourForecast(
                LocalDateTime.parse(h.getJSONArray("time").getString(i)), temp,
                h.getJSONArray("precipitation_probability").optInt(i, 0),
                h.getJSONArray("weather_code").optInt(i, -1),
            )
        }
        val days = d.getJSONArray("time").indices().mapNotNull { i ->
            val max = d.getJSONArray("temperature_2m_max").optDouble(i)
            val min = d.getJSONArray("temperature_2m_min").optDouble(i)
            if (max.isNaN() || min.isNaN()) return@mapNotNull null
            DayForecast(
                LocalDate.parse(d.getJSONArray("time").getString(i)), max, min,
                d.getJSONArray("weather_code").optInt(i, -1),
                clockTime(d.optJSONArray("sunrise"), i), clockTime(d.optJSONArray("sunset"), i),
                d.optJSONArray("precipitation_probability_max")?.optInt(i, -1)?.takeIf { it >= 0 },
            )
        }
        return Forecast(hours, days)
    }

    private fun JSONArray.indices() = 0 until length()

    private fun clockTime(times: JSONArray?, i: Int): LocalTime? =
        times?.optString(i)?.takeIf { it.length == 16 }?.let { LocalDateTime.parse(it).toLocalTime() }

    /** WMO weather code to a short Japanese word. */
    enum class Sky { CLEAR, PARTLY, CLOUDY, RAIN, SNOW, THUNDER }

    /** Which picture stands for a weather code; null when the service sent none. */
    fun sky(code: Int): Sky? = when (code) {
        0, 1 -> Sky.CLEAR
        2 -> Sky.PARTLY
        3, 45, 48 -> Sky.CLOUDY
        in 51..67, in 80..82 -> Sky.RAIN
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.THUNDER
        else -> null
    }

    /** At most four characters, for narrow columns. */
    fun describeShort(code: Int): String = if (code == 2) "晴時々曇" else describe(code)

    fun describe(code: Int): String = when (code) {
        0, 1 -> "晴れ"
        2 -> "晴れ時々くもり"
        3 -> "くもり"
        45, 48 -> "霧"
        51, 53, 55, 56, 57 -> "小雨"
        61, 63, 65, 66, 67 -> "雨"
        71, 73, 75, 77, 85, 86 -> "雪"
        80, 81, 82 -> "にわか雨"
        95, 96, 99 -> "雷雨"
        else -> "--"
    }
}
