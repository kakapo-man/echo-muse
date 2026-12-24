package jp.nuits.echomuse.weather

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Finds the place and downloads the forecast. Blocking; call on an IO thread. */
class WeatherRepository(
    private val placeFile: File,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build(),
) {
    /** Forecast for the saved place, or for the place the internet connection appears to be in. */
    @Synchronized
    fun load(): WeatherReport {
        val place = loadPlace() ?: locateByIp().also(::savePlace)
        return report(place)
    }

    /** Switches to a named place. Returns null when the name is unknown; the old place is kept then. */
    @Synchronized
    fun setPlace(name: String): WeatherReport? {
        val found = WeatherSources.parseGeocode(get(WeatherSources.geocodeUrl(name))) ?: return null
        val place = withYahooPage(found)
        val report = report(place)
        savePlace(place)
        return report
    }

    /** The forecast of another place, which is not kept. Null when the name is unknown. */
    fun look(name: String): WeatherReport? =
        WeatherSources.parseGeocode(get(WeatherSources.geocodeUrl(name)))?.let(::report)

    /** Goes back to the automatic location. */
    @Synchronized
    fun useCurrentLocation(): WeatherReport {
        val place = locateByIp()
        val report = report(place)
        savePlace(place)
        return report
    }

    private fun report(place: WeatherPlace) =
        WeatherReport(place, WeatherSources.parseForecast(get(WeatherSources.forecastUrl(place))))

    /** The Echo has no GPS or network location provider, so the IP address is the only automatic source. */
    private fun locateByIp(): WeatherPlace = withYahooPage(
        WeatherSources.parseIpLocation(get(WeatherSources.IP_LOCATION_URL)) ?: throw IOException("no location for this IP"),
    )

    /** Adds the Yahoo city page and its Japanese city name. The forecast works without it. */
    private fun withYahooPage(place: WeatherPlace): WeatherPlace = try {
        val code = WeatherSources.parseMunicipality(get(WeatherSources.municipalityUrl(place)))
        val pages = code?.let {
            WeatherSources.yahooCityCandidates(get(WeatherSources.yahooPrefectureUrl(it)), it)
        }.orEmpty()
        pages.firstNotNullOfOrNull { url ->
            // A city is listed under one area only; the others answer 404.
            val html = try { get(url) } catch (_: IOException) { return@firstNotNullOfOrNull null }
            WeatherSources.yahooCityName(html)?.let { city ->
                place.copy(yahooUrl = url, name = if (place.manual) place.name else city)
            }
        } ?: place
    } catch (e: Exception) {
        Log.w(TAG, "no Yahoo page for this place: ${e.javaClass.simpleName}")
        place
    }

    private fun loadPlace(): WeatherPlace? = try {
        if (placeFile.isFile) WeatherPlace.fromJson(JSONObject(placeFile.readText())) else null
    } catch (_: Exception) {
        null
    }

    private fun savePlace(place: WeatherPlace) {
        placeFile.parentFile?.mkdirs()
        placeFile.writeText(place.toJson().toString())
    }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }

    private companion object {
        const val TAG = "EchoMuseWeather"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/146 Mobile Safari/537.36"
    }
}
