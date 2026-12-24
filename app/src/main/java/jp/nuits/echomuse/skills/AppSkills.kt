package jp.nuits.echomuse.skills

import jp.nuits.echomuse.protocol.OfficeFile
import jp.nuits.echomuse.protocol.OfficeReader
import jp.nuits.echomuse.protocol.SharedEntry
import jp.nuits.echomuse.weather.WeatherReport
import org.json.JSONArray
import org.json.JSONObject

/**
 * Commands that let Muse operate other apps on the Echo Show 5
 * (clock alarms/timers/stopwatch, YouTube playback through NewPipe, media keys).
 *
 * This file is pure Kotlin so the parameter rules can be unit tested;
 * [AppSkillExecutor] turns a parsed [SkillAction] into Android intents.
 */
sealed interface SkillAction {
    data class SetAlarm(val hour: Int, val minute: Int, val label: String?) : SkillAction
    data class StartTimer(val seconds: Int, val label: String?) : SkillAction
    data object ShowAlarms : SkillAction
    data object ShowTimers : SkillAction
    data object ShowStopwatch : SkillAction
    data class PlayYouTube(val query: String, val video: Boolean = false) : SkillAction
    data class Media(val command: MediaCommand) : SkillAction
    data object ShowHome : SkillAction
    data class ShowCard(val card: DisplayCard) : SkillAction
    data class AskCard(val card: DisplayCard) : SkillAction

    /** [name] is null for the automatic location. */
    data class SetWeatherPlace(val name: String?) : SkillAction
    data object OpenWeather : SkillAction

    /** The week on a card; [place] is null for the place of the standby screen. */
    data class ShowWeather(val place: String?) : SkillAction

    /** [path] is a file on Muse's own machine; [seconds] is null until the user closes it. */
    data class ShowImage(val path: String, val caption: String, val seconds: Int?) : SkillAction
    data class ShowDocument(val path: String, val title: String) : SkillAction
    data class PlaySound(val path: String, val title: String) : SkillAction

    /** At most one is given, in percent; with neither the volume is only reported. */
    data class Volume(val percent: Int?, val change: Int?) : SkillAction
    data class PlayMusic(val app: MusicApp, val query: String) : SkillAction
}

/** A panel Muse puts on the screen. With [choices] it waits for a tap on one of them. */
data class DisplayCard(
    val title: String,
    val body: String = "",
    val items: List<String> = emptyList(),
    val choices: List<String> = emptyList(),
    /** Items, by index, that open something when tapped. */
    val links: Map<Int, SharedEntry> = emptyMap(),
    val id: Long = 0L,
    val kind: CardKind = CardKind.PLAIN,
    /** For [CardKind.WEATHER]. */
    val weather: WeatherReport? = null,
    /** For [CardKind.TIMER], in the time of SystemClock.elapsedRealtime. */
    val endsAtMs: Long = 0L,
)

/** How a card was closed: [choice] is null when the user closed it without choosing. */
data class CardAnswer(val cardId: Long, val choice: Int?)

enum class MediaCommand(val wire: String) {
    PLAY("play"), PAUSE("pause"), TOGGLE("toggle"), NEXT("next"), PREVIOUS("previous"), STOP("stop");

    companion object {
        fun fromWire(value: String): MediaCommand? = entries.firstOrNull { it.wire == value }
    }
}

/** Percent to and from Android's few volume steps. */
object VolumeScale {
    fun percent(index: Int, max: Int): Int = Math.round(index * 100f / max)

    fun index(current: Int, max: Int, action: SkillAction.Volume): Int {
        val change = action.change
        if (change == null) return action.percent?.let { toIndex(it, max) } ?: current
        val target = toIndex((percent(current, max) + change).coerceIn(0, 100), max)
        // A small change must still be heard.
        return if (target == current && change != 0) (current + Integer.signum(change)).coerceIn(0, max) else target
    }

    private fun toIndex(percent: Int, max: Int): Int =
        if (percent == 0) 0 else Math.round(percent * max / 100f).coerceAtLeast(1)
}

/** Either a valid action or an `invalid_params` message for Muse. */
sealed interface ParseResult {
    data class Ok(val action: SkillAction) : ParseResult
    data class Invalid(val message: String) : ParseResult
}

object AppSkills {
    const val ALARM_SET = "alarm.set"
    const val ALARM_SHOW = "alarm.show"
    const val TIMER_START = "timer.start"
    const val TIMER_SHOW = "timer.show"
    const val STOPWATCH_SHOW = "stopwatch.show"
    const val YOUTUBE_PLAY = "youtube.play"
    const val MEDIA_CONTROL = "media.control"
    const val DISPLAY_HOME = "display.home"
    const val DISPLAY_SHOW = "display.show"
    const val DISPLAY_ASK = "display.ask"
    const val DISPLAY_SHOW_IMAGE = "display.show_image"
    const val DOCUMENT_SHOW = "document.show"
    const val WEATHER_SET_PLACE = "weather.set_place"
    const val WEATHER_SHOW = "weather.show"
    const val WEATHER_OPEN = "weather.open"
    const val MUSIC_PLAY = "music.play"
    const val SOUND_PLAY = "sound.play"
    const val VOICE_CONFIGURE = "voice.configure"

    /** How long a question stays on screen, and the longer limit Muse is told to wait for the result. */
    const val ASK_SECONDS = 60
    private const val ASK_TIMEOUT_MS = (ASK_SECONDS + 10) * 1000
    private const val MAX_TITLE = 80
    private const val MAX_BODY = 1000
    private const val MAX_ITEMS = 20
    private const val MAX_ITEM = 120
    private const val MAX_CHOICE = 24
    private const val MAX_PATH = 1024

    const val MAX_TIMER_SECONDS = 24 * 60 * 60
    private const val MAX_LABEL = 60
    private const val MAX_QUERY = 120

    val names: Set<String> = setOf(
        ALARM_SET, ALARM_SHOW, TIMER_START, TIMER_SHOW, STOPWATCH_SHOW, YOUTUBE_PLAY, MEDIA_CONTROL, DISPLAY_HOME,
        DISPLAY_SHOW, DISPLAY_ASK, DISPLAY_SHOW_IMAGE, DOCUMENT_SHOW, WEATHER_SET_PLACE, WEATHER_SHOW, WEATHER_OPEN, MUSIC_PLAY,
        SOUND_PLAY, VOICE_CONFIGURE,
    )

    /** `commands_v2` entries for link.register. Descriptions stay under 300 bytes. */
    fun specs(): Map<String, JSONObject> = mapOf(
        ALARM_SET to spec(
            "Set an alarm in the Echo Show 5 Clock app at a local time (24h). Returns the time that was set.",
            required = mapOf("hour" to prop("integer", "Hour 0-23"), "minute" to prop("integer", "Minute 0-59")),
            optional = mapOf("label" to prop("string", "Short alarm label")),
        ),
        ALARM_SHOW to spec("Open the alarm list in the Clock app on screen."),
        TIMER_START to spec(
            "Start a countdown timer in the Echo Show 5 Clock app and show the remaining time on a card. 1 to 86400 seconds.",
            required = mapOf("seconds" to prop("integer", "Timer length in seconds, 1-86400")),
            optional = mapOf("label" to prop("string", "Short timer label")),
        ),
        TIMER_SHOW to spec("Open the running timers in the Clock app on screen."),
        STOPWATCH_SHOW to spec(
            "Open the stopwatch screen of the Clock app. It cannot be started remotely: tell the user to tap Start on the screen.",
        ),
        YOUTUBE_PLAY to spec(
            "Search YouTube and play the top result on the Echo Show 5. Use for requests to play a song, artist or video. Sound only unless video is true. Returns the title. A voice call ends after your reply, so keep it short.",
            required = mapOf("query" to prop("string", "Search words, e.g. song and artist")),
            optional = mapOf("video" to prop("boolean", "true only when the user asks to see the video; default false")),
            timeoutMs = 45_000,
        ),
        MEDIA_CONTROL to spec(
            "Control what is playing on the Echo Show 5 (e.g. YouTube in NewPipe).",
            required = mapOf("action" to prop("string", "One of play, pause, toggle, next, previous, stop")),
        ),
        DISPLAY_HOME to spec("Bring the Echo Muse screen back to the front, closing the view of other apps."),
        DISPLAY_SHOW to spec(
            "Show a card with a title and text and/or a list on the Echo Show 5. Use it without being asked whenever you talk about trains, shopping or a schedule, with the matching kind. A new card replaces the old one.",
            required = mapOf("title" to prop("string", "Card title, up to $MAX_TITLE characters")),
            optional = mapOf(
                "body" to prop("string", "Text, up to $MAX_BODY characters; line breaks allowed"),
                "items" to prop("array", "List of up to $MAX_ITEMS strings. For train and schedule: time | what | note, e.g. 10:00 | 歯医者 | 駅前"),
                "kind" to prop("string", "Layout: train, shopping, schedule or plain (default)"),
            ),
        ),
        DISPLAY_ASK to spec(
            "Show a question with 2-4 tap buttons and wait up to $ASK_SECONDS s. Returns answered and choice. Anyone at the screen can tap: this does not replace your own approval step for sending mail, payments etc.",
            required = mapOf(
                "question" to prop("string", "Question, up to $MAX_TITLE characters"),
                "choices" to prop("array", "2 to 4 different button labels, up to $MAX_CHOICE characters each"),
            ),
            optional = mapOf("body" to prop("string", "Details shown under the question")),
            timeoutMs = ASK_TIMEOUT_MS,
        ),
        DISPLAY_SHOW_IMAGE to spec(
            "Show a picture full screen (960x480, landscape fits best) on the Echo Show 5. Save it as JPEG, PNG or WebP under 8 MB on your machine first and pass its path. The user can zoom, scroll and close it.",
            required = mapOf("path" to prop("string", "Path of the picture file on your machine")),
            optional = mapOf(
                "caption" to prop("string", "Short text under the picture"),
                "duration_ms" to prop("integer", "Close after 1000-3600000 ms; omit to keep it until closed"),
            ),
            timeoutMs = 60_000,
        ),
        DOCUMENT_SHOW to spec(
            "Show a document full screen on the Echo Show 5, with a Print button for the user: PDF, xlsx, docx, csv, txt or md, under 20 MB. Slides must be exported to PDF on your machine first.",
            required = mapOf("path" to prop("string", "Path of the file on your machine")),
            optional = mapOf("title" to prop("string", "Name of the document")),
            timeoutMs = 60_000,
        ),
        WEATHER_SET_PLACE to spec(
            "Set the place of the weather chart on the standby screen. Omit place to detect the current city from the internet connection. Returns the place and today's forecast.",
            optional = mapOf("place" to prop("string", "Japanese city name, e.g. 名古屋市")),
            timeoutMs = 60_000,
        ),
        MUSIC_PLAY to spec(
            "Use only when the user names Apple Music or Amazon Music; otherwise use youtube.play. apple: opens the song page, and the user must tap Play. amazon: starts by itself within a minute, maybe with a similar song. Tell the user the returned title.",
            required = mapOf(
                "service" to prop("string", "apple or amazon"),
                "query" to prop("string", "Search words, e.g. song and artist"),
            ),
            timeoutMs = 60_000,
        ),
        SOUND_PLAY to spec(
            "Play a sound file saved on your machine on the speaker, e.g. a chime or spoken announcement you made. MP3, WAV, OGG or M4A, under 4 MB, cut at 60 s. Not for songs: use youtube.play. Success means it is about to play.",
            required = mapOf("path" to prop("string", "Path of the file on your machine, e.g. workspace/chime.mp3")),
            optional = mapOf("title" to prop("string", "Short name; the user can replay the sound from a list")),
            timeoutMs = 60_000,
        ),
        VOICE_CONFIGURE to spec(
            "Set the speaker volume of your voice and music. Give volume, or change for louder/quieter (e.g. 20 or -20). With neither, reports the current volume. Alarm volume is separate. At 0 you cannot be heard.",
            optional = mapOf(
                "volume" to prop("integer", "0 to 100; kept across restarts"),
                "change" to prop("integer", "-100 to 100, added to the current volume"),
            ),
        ),
        WEATHER_SHOW to spec(
            "Show the weather of today, tomorrow and the week on a card and return it. Use it whenever the user asks about the weather, also without being asked to show it.",
            optional = mapOf("place" to prop("string", "Japanese city name; omit for the user's own place")),
            timeoutMs = 30_000,
        ),
        WEATHER_OPEN to spec("Open the detailed Yahoo! Japan weather page for the place of the weather chart."),
    )

    fun parse(name: String, params: JSONObject): ParseResult = when (name) {
        ALARM_SET -> {
            val hour = intParam(params, "hour")
            val minute = intParam(params, "minute")
            when {
                hour == null || hour !in 0..23 -> ParseResult.Invalid("hour must be an integer 0-23")
                minute == null || minute !in 0..59 -> ParseResult.Invalid("minute must be an integer 0-59")
                else -> ParseResult.Ok(SkillAction.SetAlarm(hour, minute, label(params)))
            }
        }
        ALARM_SHOW -> ParseResult.Ok(SkillAction.ShowAlarms)
        TIMER_START -> {
            val seconds = intParam(params, "seconds")
            if (seconds == null || seconds !in 1..MAX_TIMER_SECONDS) {
                ParseResult.Invalid("seconds must be an integer 1-$MAX_TIMER_SECONDS")
            } else {
                ParseResult.Ok(SkillAction.StartTimer(seconds, label(params)))
            }
        }
        TIMER_SHOW -> ParseResult.Ok(SkillAction.ShowTimers)
        STOPWATCH_SHOW -> ParseResult.Ok(SkillAction.ShowStopwatch)
        YOUTUBE_PLAY -> {
            val query = cleanText(params.optString("query", ""), MAX_QUERY)
            if (query.isEmpty()) ParseResult.Invalid("query must not be empty") else ParseResult.Ok(SkillAction.PlayYouTube(query, params.optBoolean("video", false)))
        }
        MEDIA_CONTROL -> {
            val cmd = MediaCommand.fromWire(params.optString("action", "").trim().lowercase())
            if (cmd == null) {
                ParseResult.Invalid("action must be one of ${MediaCommand.entries.joinToString { it.wire }}")
            } else {
                ParseResult.Ok(SkillAction.Media(cmd))
            }
        }
        DISPLAY_HOME -> ParseResult.Ok(SkillAction.ShowHome)
        DISPLAY_SHOW -> {
            val kind = if (params.isNull("kind")) CardKind.PLAIN else CardKind.fromWire(params.optString("kind").trim().lowercase())
            val card = DisplayCard(
                title = cleanText(params.optString("title", ""), MAX_TITLE),
                body = cleanBody(params.optString("body", "")),
                items = strings(params, "items", MAX_ITEM).orEmpty().take(MAX_ITEMS),
                kind = kind ?: CardKind.PLAIN,
            )
            when {
                kind == null -> ParseResult.Invalid("kind must be one of ${CardKind.forMuse.joinToString { it.wire }}")
                card.title.isEmpty() -> ParseResult.Invalid("title must not be empty")
                card.body.isEmpty() && card.items.isEmpty() -> ParseResult.Invalid("body or items is needed")
                else -> ParseResult.Ok(SkillAction.ShowCard(card))
            }
        }
        DISPLAY_ASK -> {
            val question = cleanText(params.optString("question", ""), MAX_TITLE)
            val choices = strings(params, "choices", MAX_CHOICE).orEmpty()
            when {
                question.isEmpty() -> ParseResult.Invalid("question must not be empty")
                choices.size !in 2..4 || choices.distinct().size != choices.size ->
                    ParseResult.Invalid("choices must be 2 to 4 different strings")
                else -> ParseResult.Ok(
                    SkillAction.AskCard(DisplayCard(question, cleanBody(params.optString("body", "")), choices = choices)),
                )
            }
        }
        DISPLAY_SHOW_IMAGE -> {
            val path = params.optString("path", "").trim()
            val ms = if (params.isNull("duration_ms")) 0 else intParam(params, "duration_ms")
            when {
                path.trim('/').isEmpty() || path.length > MAX_PATH -> ParseResult.Invalid("path must be 1 to $MAX_PATH characters")
                ms == null || (ms != 0 && ms !in 1_000..3_600_000) -> ParseResult.Invalid("duration_ms must be 1000-3600000")
                else -> ParseResult.Ok(
                    SkillAction.ShowImage(path, cleanText(params.optString("caption", ""), MAX_TITLE), (ms / 1000).takeIf { it > 0 }),
                )
            }
        }
        DOCUMENT_SHOW -> {
            val path = params.optString("path", "").trim()
            when {
                path.trim('/').isEmpty() || path.length > MAX_PATH -> ParseResult.Invalid("path must be 1 to $MAX_PATH characters")
                !OfficeFile.isPdf(path) && !OfficeReader.canRead(path) -> ParseResult.Invalid("export the file to PDF first")
                else -> ParseResult.Ok(SkillAction.ShowDocument(path, cleanText(params.optString("title", ""), MAX_TITLE)))
            }
        }
        WEATHER_SET_PLACE -> ParseResult.Ok(
            SkillAction.SetWeatherPlace(if (params.isNull("place")) null else cleanText(params.optString("place"), MAX_LABEL).ifEmpty { null }),
        )
        MUSIC_PLAY -> {
            val query = cleanText(params.optString("query", ""), MAX_QUERY)
            val app = MusicApp.fromWire(params.optString("service", "").trim().lowercase())
            when {
                query.isEmpty() -> ParseResult.Invalid("query must not be empty")
                app == null -> ParseResult.Invalid("service must be apple or amazon")
                else -> ParseResult.Ok(SkillAction.PlayMusic(app, query))
            }
        }
        SOUND_PLAY -> {
            val path = params.optString("path", "").trim()
            if (path.trim('/').isEmpty() || path.length > MAX_PATH) ParseResult.Invalid("path must be 1 to $MAX_PATH characters")
            else ParseResult.Ok(SkillAction.PlaySound(path, cleanText(params.optString("title", ""), MAX_TITLE).ifEmpty { path.substringAfterLast('/') }))
        }
        VOICE_CONFIGURE -> {
            val volume = intParam(params, "volume")
            val change = intParam(params, "change")
            when {
                !params.isNull("volume") && volume !in 0..100 -> ParseResult.Invalid("volume must be an integer 0-100")
                !params.isNull("change") && change !in -100..100 -> ParseResult.Invalid("change must be an integer -100 to 100")
                volume != null && change != null -> ParseResult.Invalid("give volume or change, not both")
                else -> ParseResult.Ok(SkillAction.Volume(volume, change))
            }
        }
        WEATHER_SHOW -> ParseResult.Ok(
            SkillAction.ShowWeather(if (params.isNull("place")) null else cleanText(params.optString("place"), MAX_LABEL).ifEmpty { null }),
        )
        WEATHER_OPEN -> ParseResult.Ok(SkillAction.OpenWeather)
        else -> ParseResult.Invalid("unknown command: $name")
    }

    /** Accepts a JSON array, or the same array encoded as a string. */
    private fun strings(params: JSONObject, key: String, max: Int): List<String>? {
        val array = when (val v = params.opt(key)) {
            is JSONArray -> v
            is String -> try { JSONArray(v) } catch (_: Exception) { return null }
            else -> return null
        }
        return (0 until array.length()).map { cleanText(array.optString(it), max) }.filter { it.isNotEmpty() }
    }

    private fun cleanBody(raw: String): String =
        raw.filter { it == '\n' || !it.isISOControl() }.trim().take(MAX_BODY)

    /** Accepts integers given as JSON numbers or numeric strings; rejects fractions. */
    internal fun intParam(params: JSONObject, key: String): Int? {
        if (!params.has(key) || params.isNull(key)) return null
        return when (val v = params.get(key)) {
            is Int -> v
            is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else null
            is Number -> v.toDouble().let { d -> if (d == Math.floor(d) && d in -1e9..1e9) d.toInt() else null }
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }

    private fun label(params: JSONObject): String? =
        cleanText(params.optString("label", ""), MAX_LABEL).ifEmpty { null }

    internal fun cleanText(raw: String, max: Int): String =
        raw.filter { !it.isISOControl() }.trim().take(max)

    private fun prop(type: String, description: String) =
        JSONObject().put("type", type).put("description", description)

    private fun spec(
        description: String,
        required: Map<String, JSONObject> = emptyMap(),
        optional: Map<String, JSONObject> = emptyMap(),
        timeoutMs: Int? = null,
    ): JSONObject = JSONObject()
        .put("description", description)
        .put("required", JSONObject().apply { required.forEach { (k, v) -> put(k, v) } })
        .put("optional", JSONObject().apply { optional.forEach { (k, v) -> put(k, v) } })
        .apply { if (timeoutMs != null) put("timeout_ms", timeoutMs) }
}

/** Apple's public catalog search. Apple Music ignores searches from other apps, but opens links to a song. */
object AppleMusicSearch {
    data class Hit(val url: String, val title: String, val artist: String)

    fun searchUrl(query: String): String =
        "https://itunes.apple.com/search?country=jp&lang=ja_jp&entity=song&limit=1&term=" +
            java.net.URLEncoder.encode(query, "UTF-8")

    fun firstHit(body: String): Hit? {
        val song = JSONObject(body).optJSONArray("results")?.optJSONObject(0) ?: return null
        val url = song.optString("trackViewUrl")
        if (!url.startsWith("https://music.apple.com/")) return null
        return Hit(url, song.optString("trackName"), song.optString("artistName"))
    }
}

/** Picks the first regular video (not ads, shorts shelves or channels) from a YouTube results page. */
object YouTubeSearch {
    data class Hit(val videoId: String, val title: String)

    private val renderer = Regex(
        "\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\".{0,4000}?\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"",
        RegexOption.DOT_MATCHES_ALL,
    )

    fun firstHit(html: String): Hit? {
        val m = renderer.find(html) ?: return null
        return Hit(m.groupValues[1], unescapeJson(m.groupValues[2]))
    }

    fun searchUrl(query: String): String =
        "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8") + "&hl=ja&gl=JP"

    fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

    /** How NewPipe names a video to media controllers; 0 is YouTube. */
    fun newPipeMediaId(videoId: String) =
        "//org.schabi.newpipe/item/stream/0?url=" + java.net.URLEncoder.encode(watchUrl(videoId), "UTF-8")

    private fun unescapeJson(s: String): String = try {
        JSONObject("{\"t\":\"$s\"}").getString("t")
    } catch (_: Exception) {
        s
    }
}
