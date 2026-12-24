package jp.nuits.echomuse.skills

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.AlarmClock
import android.util.Log
import android.view.KeyEvent
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import jp.nuits.echomuse.weather.WeatherReport
import jp.nuits.echomuse.weather.WeatherSources
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** What skills need from the Echo Muse app itself. */
interface SkillHost {
    fun showHome()
    fun showCard(card: DisplayCard)

    /** Blocks until a choice is tapped. Null: closed, replaced or timed out. */
    fun askCard(card: DisplayCard, seconds: Int): Int?

    /** Null when the place name is unknown. */
    fun setWeatherPlace(name: String?): WeatherReport?
    fun weatherUrl(): String

    /** Puts the week on a card. Null when the place is unknown or there is no forecast yet. */
    fun showWeather(place: String?): WeatherReport?
    fun timerStarted(seconds: Int, label: String?)

    /** Null when the picture is on screen, otherwise why it is not. */
    fun showImage(path: String, caption: String, seconds: Int?): String?

    /** Null when the PDF is on screen, otherwise why it is not. */
    fun showDocument(path: String, title: String): String?

    /** Null when the sound is about to play, otherwise why it is not. */
    fun playSound(path: String, title: String): String?
    fun stopSound()

    /** Something from YouTube has started. Lets the user play it again from the history. */
    fun videoPlayed(videoId: String, title: String, withPicture: Boolean)
}

/**
 * Runs a [SkillAction] with Android intents. Called on an IO thread.
 * Starting activities from the background needs the SYSTEM_ALERT_WINDOW app-op
 * (`adb shell appops set jp.nuits.echomuse SYSTEM_ALERT_WINDOW allow`).
 */
class AppSkillExecutor(
    private val context: Context,
    private val host: SkillHost,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build(),
) {
    private val musicPlayer = MusicAppPlayer(context)
    private val newPipe = NewPipePlayer(context)

    fun run(name: String, params: JSONObject): JSONObject =
        when (val parsed = AppSkills.parse(name, params)) {
            is ParseResult.Invalid -> fail("invalid_params: ${parsed.message}")
            is ParseResult.Ok -> try {
                execute(parsed.action)
            } catch (e: ActivityNotFoundException) {
                fail("unsupported: required app is not installed")
            } catch (e: SecurityException) {
                Log.w(TAG, "skill $name refused", e)
                fail("failed: Android did not allow this; a permission is missing on the device")
            } catch (e: Exception) {
                Log.w(TAG, "skill $name failed", e)
                fail("failed: ${e.javaClass.simpleName}")
            }
        }

    private fun execute(action: SkillAction): JSONObject = when (action) {
        is SkillAction.SetAlarm -> {
            start(Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, action.hour)
                putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                action.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            })
            ok(JSONObject().put("time", "%02d:%02d".format(action.hour, action.minute)))
        }
        is SkillAction.StartTimer -> {
            start(Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, action.seconds)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                action.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            })
            host.timerStarted(action.seconds, action.label)
            ok(JSONObject().put("seconds", action.seconds))
        }
        SkillAction.ShowAlarms -> {
            start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            ok()
        }
        SkillAction.ShowTimers -> {
            start(Intent(AlarmClock.ACTION_SHOW_TIMERS))
            ok()
        }
        SkillAction.ShowStopwatch -> {
            start(Intent(Intent.ACTION_MAIN).apply {
                setClassName(DESKCLOCK_PACKAGE, "$DESKCLOCK_PACKAGE.DeskClock")
                putExtra(DESKCLOCK_TAB_EXTRA, DESKCLOCK_TAB_STOPWATCH)
            })
            ok(JSONObject().put("note", "Stopwatch screen is open; the user taps Start."))
        }
        is SkillAction.PlayYouTube -> playYouTube(action.query, action.video)
        is SkillAction.PlaySound -> host.playSound(action.path, action.title)?.let { fail("failed: $it") } ?: ok()
        is SkillAction.Volume -> volume(action)
        is SkillAction.Media -> {
            if (action.command == MediaCommand.STOP || action.command == MediaCommand.PAUSE) host.stopSound()
            mediaKey(action.command)
            ok(JSONObject().put("action", action.command.wire))
        }
        SkillAction.ShowHome -> {
            host.showHome()
            ok()
        }
        is SkillAction.ShowCard -> {
            host.showCard(action.card)
            ok()
        }
        is SkillAction.AskCard -> {
            val choice = host.askCard(action.card, AppSkills.ASK_SECONDS)
            ok(JSONObject().put("answered", choice != null).apply {
                if (choice != null) put("choice", action.card.choices[choice])
            })
        }
        is SkillAction.ShowImage ->
            host.showImage(action.path, action.caption, action.seconds)?.let { fail("failed: $it") } ?: ok()
        is SkillAction.ShowDocument -> host.showDocument(action.path, action.title)?.let { fail("failed: $it") } ?: ok()
        is SkillAction.SetWeatherPlace -> host.setWeatherPlace(action.name)?.let { ok(summary(it)) }
            ?: fail("failed: place not found")
        is SkillAction.PlayMusic -> if (action.app == MusicApp.APPLE) openAppleMusic(action.query) else {
            val playing = musicPlayer.play(action.app, action.query)
            host.showHome()
            if (playing == null) fail("failed: ${action.app.wire} music did not start playing")
            else ok(JSONObject().put("title", playing.title).put("artist", playing.artist))
        }
        is SkillAction.ShowWeather -> host.showWeather(action.place)?.let { ok(week(it)) }
            ?: fail("failed: no forecast for this place")
        SkillAction.OpenWeather -> {
            start(weatherIntent(context, host.weatherUrl()))
            ok()
        }
    }

    private fun summary(report: WeatherReport): JSONObject {
        val json = JSONObject().put("place", report.place.name)
        val now = LocalDateTime.now()
        report.forecast.day(now.toLocalDate())?.let {
            json.put("weather_now", WeatherSources.describe(report.forecast.codeAt(now) ?: it.code)).put("max_c", it.max).put("min_c", it.min)
                .put("rain_percent_rest_of_day", report.forecast.rainPercentFrom(now))
        }
        return json
    }

    private fun week(report: WeatherReport) = summary(report).put("days", JSONArray().apply {
        report.forecast.week(LocalDateTime.now()).forEach {
            put(JSONObject().put("date", it.date.toString()).put("weather", WeatherSources.describe(it.code))
                .put("max_c", it.max).put("min_c", it.min).put("rain_percent", it.rainPercent ?: JSONObject.NULL))
        }
    })

    private fun playYouTube(query: String, video: Boolean): JSONObject {
        val request = Request.Builder()
            .url(YouTubeSearch.searchUrl(query))
            .header("User-Agent", DESKTOP_UA)
            .header("Accept-Language", "ja-JP,ja;q=0.9")
            .build()
        val html = http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return fail("failed: YouTube search returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val hit = YouTubeSearch.firstHit(html) ?: return fail("failed: no video found for that search")
        val withPicture = if (video) { openVideo(hit.videoId); true } else {
            playSoundOf(hit.videoId) ?: return fail("failed: NewPipe could not play \"${hit.title}\"")
        }
        // A video that was on screen before has no use there any more.
        if (!withPicture) host.showHome()
        host.videoPlayed(hit.videoId, hit.title, withPicture)
        return ok(JSONObject().put("title", hit.title).put("video_id", hit.videoId).put("mode", if (withPicture) "video" else "sound_only"))
    }

    /** Whether the picture had to be shown after all; null when it does not play. */
    fun playSoundOf(videoId: String): Boolean? {
        musicPlayer.closeOthers(keep = null)
        return when (newPipe.playSound(videoId)) {
            NewPipePlayer.Outcome.PLAYING -> false
            NewPipePlayer.Outcome.FAILED -> null
            NewPipePlayer.Outcome.NO_ACCESS -> { openVideo(videoId); true }
        }
    }

    fun openVideo(videoId: String) {
        musicPlayer.closeOthers(keep = null)
        newPipe.close()
        start(Intent(Intent.ACTION_VIEW, Uri.parse(YouTubeSearch.watchUrl(videoId))).apply { setPackage(NewPipePlayer.PACKAGE) })
    }

    private fun openAppleMusic(query: String): JSONObject {
        val body = http.newCall(Request.Builder().url(AppleMusicSearch.searchUrl(query)).build()).execute().use { resp ->
            if (!resp.isSuccessful) return fail("failed: Apple Music search returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val hit = AppleMusicSearch.firstHit(body) ?: return fail("failed: no song found for that search")
        musicPlayer.closeOthers(keep = MusicApp.APPLE)
        start(Intent(Intent.ACTION_VIEW, Uri.parse(hit.url)).apply { setPackage(MusicApp.APPLE.packageName) })
        return ok(
            JSONObject().put("title", hit.title).put("artist", hit.artist)
                .put("playing", false).put("note", "The song page is open; the user taps the song to play it."),
        )
    }

    /** Muse's voice, chimes and music all follow the music volume. */
    private fun volume(action: SkillAction.Volume): JSONObject {
        val audio = context.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val target = VolumeScale.index(current, max, action)
        if (target != current) audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return ok(JSONObject().put("volume", VolumeScale.percent(audio.getStreamVolume(AudioManager.STREAM_MUSIC), max)))
    }

    private fun mediaKey(command: MediaCommand) {
        val code = when (command) {
            MediaCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaCommand.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaCommand.STOP -> KeyEvent.KEYCODE_MEDIA_STOP
        }
        val audio = context.getSystemService(AudioManager::class.java)
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun start(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun ok(payload: JSONObject = JSONObject()) = JSONObject().put("ok", true).put("payload", payload)

    private fun fail(error: String) = JSONObject().put("ok", false).put("error", error)

    companion object {
        private const val TAG = "EchoMuseSkills"
        private const val YAHOO_WEATHER_PACKAGE = "jp.co.yahoo.android.weather.type1"

        /** The Yahoo! weather app when it is installed, otherwise the city's web page. */
        fun weatherIntent(context: Context, url: String): Intent =
            context.packageManager.getLaunchIntentForPackage(YAHOO_WEATHER_PACKAGE)
                ?: Intent(Intent.ACTION_VIEW, Uri.parse(url))

        const val DESKCLOCK_PACKAGE = "com.android.deskclock"
        const val DESKCLOCK_TAB_EXTRA = "deskclock.select.tab"
        const val DESKCLOCK_TAB_STOPWATCH = 3
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    }
}
