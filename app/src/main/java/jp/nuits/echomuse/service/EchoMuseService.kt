package jp.nuits.echomuse.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.graphics.Bitmap
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import jp.nuits.echomuse.skills.AppSkillExecutor
import jp.nuits.echomuse.skills.AppSkills
import jp.nuits.echomuse.skills.CardAnswer
import jp.nuits.echomuse.skills.CardKind
import jp.nuits.echomuse.skills.DisplayCard
import jp.nuits.echomuse.skills.InfoCards
import jp.nuits.echomuse.skills.SkillHost
import jp.nuits.echomuse.ui.NightHours
import jp.nuits.echomuse.weather.WeatherReport
import jp.nuits.echomuse.weather.WeatherRepository
import jp.nuits.echomuse.weather.WeatherSources
import jp.nuits.echomuse.wallpaper.WallpaperRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import jp.nuits.echomuse.audio.AndroidMic24kCapture
import jp.nuits.echomuse.audio.AndroidPcm24kTrack
import jp.nuits.echomuse.audio.EarconPlayer
import jp.nuits.echomuse.ble.AndroidBlePairingServer
import android.widget.Toast
import kotlinx.coroutines.withContext
import jp.nuits.echomuse.audio.SoundPlayer
import jp.nuits.echomuse.audio.VoiceNote
import jp.nuits.echomuse.protocol.BrowserTask
import jp.nuits.echomuse.protocol.MessageLog
import jp.nuits.echomuse.protocol.MuseActivity
import jp.nuits.echomuse.protocol.OfficeFile
import jp.nuits.echomuse.protocol.OfficeReader
import jp.nuits.echomuse.protocol.OptionQuestion
import jp.nuits.echomuse.protocol.SharedEntry
import jp.nuits.echomuse.protocol.SharedItem
import jp.nuits.echomuse.protocol.SharedLog
import jp.nuits.echomuse.protocol.TalkLine
import jp.nuits.echomuse.protocol.TalkLog
import jp.nuits.echomuse.protocol.VmFiles
import jp.nuits.echomuse.protocol.ChatFeed
import jp.nuits.echomuse.protocol.ChatInbox
import jp.nuits.echomuse.protocol.CallCaptions
import jp.nuits.echomuse.protocol.ChatMessage
import jp.nuits.echomuse.protocol.ChatSend
import jp.nuits.echomuse.protocol.AuthRejectionGate
import jp.nuits.echomuse.protocol.AvatarAssets
import jp.nuits.echomuse.protocol.AvatarSync
import jp.nuits.echomuse.protocol.CallSilenceTimer
import jp.nuits.echomuse.protocol.DeviceDescription
import jp.nuits.echomuse.protocol.GadgetIdentity
import jp.nuits.echomuse.protocol.GadgetStateStore
import jp.nuits.echomuse.protocol.LinkOutcome
import jp.nuits.echomuse.protocol.LinkSession
import jp.nuits.echomuse.protocol.WakeGate
import jp.nuits.echomuse.protocol.RotationGate
import jp.nuits.echomuse.protocol.MuseApi
import jp.nuits.echomuse.protocol.MuseVmEntry
import jp.nuits.echomuse.protocol.NoiseHeader
import jp.nuits.echomuse.protocol.RealtimeVoiceCall
import jp.nuits.echomuse.protocol.SavedPairing
import jp.nuits.echomuse.protocol.ServerHosts
import jp.nuits.echomuse.protocol.VoiceCallEvent
import jp.nuits.echomuse.protocol.VoicePcmSource
import jp.nuits.echomuse.rtc.RealtimeVideoCall
import jp.nuits.echomuse.rtc.VideoCallEvent
import jp.nuits.echomuse.video.AndroidH264SurfaceDecoder
import jp.nuits.echomuse.ui.MainActivity
import jp.nuits.echomuse.wakeword.PreRollFrameBuffer
import jp.nuits.echomuse.wakeword.WakeSensitivity
import jp.nuits.echomuse.wakeword.WakeWordDetector
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class ScreenStage {
    SETUP,
    STANDBY,
    CALL,
}

enum class CallPhase {
    IDLE,
    CONNECTING,
    WAKING_VM,
    LISTENING,
    THINKING,
    SPEAKING,
}

enum class ErrorSeverity {
    NONE,
    NETWORK_WARNING,
    AUTH_REQUIRED,
}

/** A picture from Muse shown over the whole screen. */
class ShownImage(val bitmap: Bitmap?, val caption: String, val id: Long, /** Shown instead of a picture. */ val document: ShownDocument? = null)

/** A PDF on this device, or a page made from another file. [ratio]: width to height of the first page. */
class ShownDocument(val file: File, val title: String, val pages: Int, val ratio: Float, /** Shown instead of [file]. */ val html: String? = null,
    /** On Muse's machine. */ val path: String = "") {
    val isSlides: Boolean get() = ratio > 1.2f
}

/** How Muse answers in a call: aloud, the same without the sound, or as whole texts that need no waiting. */
enum class CallVoice { ON, MUTED, SILENT }

/** A request spoken on the standby screen and sent to the chat without a call. */
enum class VoiceNoteState { NONE, RECORDING, SENDING, WAITING, NOTHING_HEARD, FAILED }

data class EchoMuseUiState(
    val initialized: Boolean = false,
    val hasMicPermission: Boolean = false,
    val bleName: String = "MuseGadget------",
    val nodeId: String = "gadget-------",
    val hasSdkToken: Boolean = false,
    val sdkTokenFingerprint: String = "未設定",
    val sdkTokenMasked: String = "",
    val isPaired: Boolean = false,
    val pairedOwnerKey: String = "",
    val pairedUsername: String = "",
    val museName: String = "Muse",
    val linkConnected: Boolean = false,
    val linkStatusText: String = "未ペアリング",
    val pairingWindowOpen: Boolean = false,
    val pairingRemainingSec: Int = 0,
    val pairingStatusText: String = "",
    val wakeWordEnabled: Boolean = true,
    val wakeSensitivity: WakeSensitivity = WakeSensitivity.DEFAULT,
    val wakeListeningActive: Boolean = false,
    val hardwareMicMuted: Boolean = false,
    val micRms: Int = 0,
    val lastWakeScore: Float = 0f,
    val callPhase: CallPhase = CallPhase.IDLE,
    /** What Muse has said in the running call, as it says it. */
    val callLines: List<TalkLine> = emptyList(),
    /** In a silent call: Muse writes an answer that appears when it is complete. */
    val composing: Boolean = false,
    val callStartedAtMs: Long = 0L,
    /** What was said here, also before this call. */
    val talk: List<TalkLine> = emptyList(),
    /** Pictures, sounds and videos to open again, newest first. */
    val shared: List<SharedEntry> = emptyList(),
    val hangupSeconds: Int = 0,
    val pinnedNotice: String = "",
    /** Newest first, kept until the app restarts. The first [unreadMessages] have not been opened yet. */
    val chatMessages: List<ChatMessage> = emptyList(),
    val unreadMessages: Int = 0,
    /** Name of an idle act of Muse to show now, from adb. */
    val previewAct: String? = null,
    /** A clip of Muse's room to show now, from adb. */
    val previewRoom: String? = null,
    val voiceNote: VoiceNoteState = VoiceNoteState.NONE,
    val approvalPending: Boolean = false,
    /** Null while Muse is not working. */
    val activity: MuseActivity? = null,
    val card: DisplayCard? = null,
    val cardAnswer: CardAnswer? = null,
    val image: ShownImage? = null,
    /** What Muse does in its browser for someone at this device. */
    val browser: BrowserTask? = null,
    val activityHere: Boolean = false,
    val weather: WeatherReport? = null,
    /** Pictures for the standby background, newest first. */
    val wallpapers: List<File> = emptyList(),
    val nightDimEnabled: Boolean = false,
    val nightHours: NightHours = NightHours(),
    /** The crab robot lives in Muse's room. */
    val roomCrab: Boolean = true,
    val videoCallEnabled: Boolean = false,
    val callVoice: CallVoice = CallVoice.ON,
    val avatarAssets: AvatarAssets = AvatarAssets(),
    val liveVideoActive: Boolean = false,
    val liveVideoWidth: Int = 0,
    val liveVideoHeight: Int = 0,
    val videoTransport: String = "",
    val errorSeverity: ErrorSeverity = ErrorSeverity.NONE,
    val errorMessage: String = "",
    val setupOverrideStep: Int? = null, // null = automatic, 1 = Token step, 2 = BLE Pairing step
    val postHangupGuardUntilElapsedMs: Long = 0L,
) {
    /** Muse still works on something asked for at this device. */
    val workingHere: Boolean get() = (activity != null && activityHere) || browser?.finished == false

    val effectiveStage: ScreenStage
        get() = when {
            callPhase != CallPhase.IDLE -> ScreenStage.CALL
            setupOverrideStep != null -> ScreenStage.SETUP
            !hasSdkToken || !isPaired -> ScreenStage.SETUP
            else -> ScreenStage.STANDBY
        }

    val effectiveSetupStep: Int
        get() = setupOverrideStep ?: if (!hasSdkToken) 1 else if (!isPaired) 2 else 3
}

@SuppressLint("StaticFieldLeak")
object EchoMuseRuntime {
    private const val TAG = "EchoMuse"
    private val runtimeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled background coroutine exception", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + runtimeExceptionHandler)
    private val _state = MutableStateFlow(EchoMuseUiState())
    val state: StateFlow<EchoMuseUiState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var store: GadgetStateStore? = null
    private var bleServer: AndroidBlePairingServer? = null
    private var pairingCountdownJob: Job? = null
    private data class OwnedControlSession(
        val ownerKey: String,
        val session: LinkSession,
    )

    private var linkLoopJob: Job? = null
    private var linkStopDeferred: CompletableDeferred<Unit>? = null
    private val activeControlLink = AtomicReference<OwnedControlSession?>(null)
    @Volatile
    private var activeLinkOwnerKey: String = ""
    @Volatile
    private var avatarSyncOwnerKey: String = ""
    private var tokenRotateJob: Job? = null
    private var audioLoopJob: Job? = null

    private val callLock = Any()
    private var nextCallGen: Long = 0L
    @Volatile
    private var activeCallGen: Long = 0L
    @Volatile
    private var activeCallOwnerKey: String = ""
    private var activeCallJob: Job? = null
    private var activeCallTrack: AndroidPcm24kTrack? = null

    private data class PendingEndCall(
        val ownerKey: String,
        val callId: String,
        val bodyBytes: ByteArray,
        val createdAtElapsedMs: Long,
        var attempts: Int = 0,
    )
    private val pendingEndCallsLock = Any()
    private val pendingEndCalls = ArrayDeque<PendingEndCall>()
    private val endCallFlushMutex = Mutex()

    private data class CachedVmTarget(
        val ownerKey: String,
        val vmId: String,
        val vmAuthToken: String,
        val noiseHost: String,
        val apiRoot: String,
        val cachedAtElapsedMs: Long,
    )

    private class PrewarmedVoiceLink(
        val target: CachedVmTarget,
        val session: LinkSession,
        val stopSignal: CompletableDeferred<Unit>,
        val job: Job,
        val createdAtElapsedMs: Long,
    )

    private const val VM_CACHE_MAX_AGE_MS = 25 * 60_000L
    private const val PREWARM_MAX_AGE_MS = 25 * 60_000L
    private const val POST_HANGUP_GUARD_MS = 1_000L
    private const val WAKE_CHIME_MUTE_MS = 340L
    private const val READY_CHIME_MUTE_MS = 190L
    private const val PENDING_END_CALL_TTL_MS = 10 * 60_000L
    private const val AVATAR_SYNC_INTERVAL_MS = 10_000L
    private const val CALL_AVATAR_SYNC_INTERVAL_MS = 2_000L

    private val prewarmLock = Any()
    @Volatile
    private var cachedVmTarget: CachedVmTarget? = null
    private var prewarmedVoiceLink: PrewarmedVoiceLink? = null
    private var prewarmLauncherJob: Job? = null

    @Volatile
    private var currentVoiceCall: RealtimeVoiceCall? = null
    @Volatile
    private var currentVideoCall: RealtimeVideoCall? = null
    private var avatarSyncJob: Job? = null
    private var avatarSyncLoopJob: Job? = null
    private val h264Decoder = AndroidH264SurfaceDecoder(
        onFirstFrameRendered = { w, h ->
            Log.i(TAG, "First live H.264 character frame rendered (${w}x${h})")
            _state.update { s ->
                if (isCallActive && s.callPhase != CallPhase.IDLE) {
                    s.copy(liveVideoActive = true, liveVideoWidth = w, liveVideoHeight = h)
                } else s
            }
        },
        onVideoSizeChanged = { w, h ->
            _state.update { s ->
                if (isCallActive && s.callPhase != CallPhase.IDLE) {
                    s.copy(liveVideoWidth = w, liveVideoHeight = h)
                } else s
            }
        },
    )
    private val preRollBuffer = PreRollFrameBuffer()
    private val detectorResetRequested = AtomicBoolean(false)

    private val isCallActive: Boolean
        get() = activeCallGen != 0L

    private fun isCallGenActive(gen: Long): Boolean =
        gen != 0L && activeCallGen == gen

    private const val DEVICE_GUIDE_MD = """# Amazon Echo Show 5 (2nd Gen)

A bedside and desk smart display running Echo Muse on LineageOS 18.1 with a 960x480 touchscreen, dual-microphone array, speaker, and local Hey Muse wake-word detection.

- Supports hands-free realtime voice conversations and live captions on screen.
- Supports `device.health` to inspect uptime, memory, Wi-Fi and wake-word status.
- Supports `display.card` to pin or clear a short reminder or status note on the ambient clock screen.
- Supports `alarm.set` / `timer.start` (Clock app, no UI), `alarm.show`, `timer.show` and `stopwatch.show` (the stopwatch must be started by tapping Start).
- Supports `youtube.play` to search YouTube and play the top result: sound only by default, with this screen kept; set `video` to true only when the user asks to see the video. And `media.control` (play, pause, toggle, next, previous, stop) for whatever is playing.
- Supports `music.play` for Apple Music and Amazon Music, only when the user names one of them. Both are heavy on this 1 GB device; `youtube.play` is the default for music.
- Supports `display.home` to bring this Muse screen back after another app was opened.
- Supports `display.show` for a card with text or a list, and `display.ask` for a question with tap buttons (waits up to 60 seconds). Prefer them when content is easier to read than to hear. A tap can come from anyone at the screen and does not replace Muse's own approval steps.
- Supports `display.show_image` to show a picture from your machine full screen, e.g. one you just made for the user. Use it whenever the user asks to see a picture on this device.
- Supports `document.show` to show a document, with a Print button on screen: PDF, .xlsx, .docx, .csv or text. This device cannot open PowerPoint or Google files: whenever you make or change slides for someone who asked at this device, also export them to PDF and call `document.show` with it without being asked. For files in Google Drive, download or export them first (Sheets to .xlsx, Docs and Slides to PDF). Save an .xlsx with its calculated values, not only the formulas. Keep the originals for changes the user asks for, then show the new version.
- Supports `voice.configure` for the speaker volume, and `sound.play` to play a short sound or spoken announcement you saved as a file; `media.control` stop ends it early.
- Information cards: this screen shows one card at a time, and a new one replaces the old one. Decide from the conversation what helps to see, and show it without being asked: `weather.show` for any question about the weather, `display.show` with `kind` train (departures or a route), shopping (a list) or schedule (appointments). Then say only the important part instead of reading the card aloud.
- The standby screen shows an hourly weather chart; a tap on it opens the same card as `weather.show`. `weather.set_place` changes its city and `weather.open` opens the detailed Yahoo! Japan page."""

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        synchronized(this) {
            if (appContext == null) {
                appContext = ctx
                store = GadgetStateStore(File(ctx.filesDir, "musegadget"))
                messageLog = MessageLog(File(ctx.filesDir, "chat-messages.json"))
                talkStore = MessageLog(File(ctx.filesDir, "talk-lines.json"))
                sharedLog = SharedLog(File(ctx.filesDir, "shared-items.json"))
                weatherRepository = WeatherRepository(File(ctx.filesDir, "weather-place.json"))
                wallpaperRepository = WallpaperRepository(File(ctx.filesDir, "wallpapers"))
                val videoCall = uiPrefs(ctx).getBoolean(PREF_VIDEO_CALL, false)
                val voice = uiPrefs(ctx).getString(PREF_CALL_VOICE, null)
                    ?.let { name -> CallVoice.values().find { it.name == name } } ?: CallVoice.ON
                EarconPlayer.quiet = voice != CallVoice.ON
                val night = uiPrefs(ctx).run {
                    val usual = NightHours()
                    NightHours(getBoolean(PREF_NIGHT, usual.enabled), getInt(PREF_NIGHT_START, usual.start), getInt(PREF_NIGHT_END, usual.end))
                }
                _state.update { it.copy(videoCallEnabled = videoCall, callVoice = voice, nightHours = night, roomCrab = uiPrefs(ctx).getBoolean(PREF_ROOM_CRAB, true)) }
            }
        }
        refreshStateFromDisk()
        _state.value.pairedOwnerKey.let { owner ->
            if (_state.value.talk.isEmpty()) {
                val saved = talkStore?.load(owner).orEmpty().map(MessageLog::line)
                _state.update { if (it.pairedOwnerKey == owner) it.copy(talk = TalkLog.merge(saved, it.talk)) else it }
            }
            if (_state.value.chatMessages.isEmpty()) addChatMessages(messageLog?.load(owner).orEmpty(), owner)
        }
        ensureBackgroundLoops()
    }

    init {
        scope.launch {
            var last = ""
            state.collect {
                val now = "${it.callPhase}${if (it.workingHere) " working" else ""}${if (it.composing) " composing" else ""}"
                if (now != last) Log.i(TAG, "call phase $now")
                last = now
            }
        }
    }

    fun refreshPermissions() {
        val ctx = appContext ?: return
        val hasMic = ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        _state.update { it.copy(hasMicPermission = hasMic) }
        if (hasMic) {
            ensureAudioLoop()
        }
    }

    fun attachVideoSurface(surface: Surface?) {
        h264Decoder.attachSurface(surface)
        if (surface != null) {
            currentVideoCall?.requestKeyframe()
        }
    }

    fun toggleVideoCallMode() {
        val enabled = _state.updateAndGet { it.copy(videoCallEnabled = !it.videoCallEnabled) }.videoCallEnabled
        appContext?.let { uiPrefs(it).edit().putBoolean(PREF_VIDEO_CALL, enabled).apply() }
    }

    /** Works at once, also while Muse speaks, and stays for later calls. */
    fun setCallVoice(voice: CallVoice) {
        _state.update { it.copy(callVoice = voice) }
        EarconPlayer.quiet = voice != CallVoice.ON
        val call = synchronized(callLock) {
            activeCallTrack?.setQuiet(voice != CallVoice.ON)
            currentVoiceCall.takeIf { activeCallTrack != null }
        }
        if (voice == CallVoice.SILENT) call?.dropSound()
        keepCallOpen()
        appContext?.let { uiPrefs(it).edit().putString(PREF_CALL_VOICE, voice.name).apply() }
        Log.i(TAG, "call voice: $voice")
    }

    private const val PREF_CALL_VOICE = "call_voice"
    private const val PREF_VIDEO_CALL = "video_call"
    private const val PREF_NIGHT = "night"
    private const val PREF_NIGHT_START = "night_start"
    private const val PREF_NIGHT_END = "night_end"
    private const val PREF_ROOM_CRAB = "room_crab"
    private const val PREF_CHAT_READ_AT = "chat_read_at"
    private fun uiPrefs(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    /** Closes the card on screen; [choice] is the tapped button, or null for the close button. */
    fun closeCard(cardId: Long, choice: Int?) {
        _state.update { if (it.card?.id == cardId) it.copy(card = null, cardAnswer = CardAnswer(cardId, choice)) else it }
    }

    private val nextCardId = AtomicLong(0L)

    private suspend fun awaitChoice(cardId: Long, seconds: Int): Int? {
        val closed = withTimeoutOrNull(seconds * 1000L) { state.first { it.card?.id != cardId } }
        if (closed == null) closeCard(cardId, null)
        return closed?.cardAnswer?.takeIf { it.cardId == cardId }?.choice
    }

    /** Questions already on screen: each arrives more than once. The value is the card's id. */
    private val askedOptions = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var optionAnsweredAtMs = 0L

    /** Muse's own question with choices, which it asks without the `display.ask` skill. */
    private fun askOption(question: OptionQuestion) {
        if (askedOptions.putIfAbsent(question.widgetId, 0L) != null) return
        Log.i(TAG, "question with ${question.options.size} choices")
        scope.launch {
            val cardId = skillHost.putCard(DisplayCard(
                title = sanitizeDisplayText(question.question), choices = question.options.map(::sanitizeDisplayText)))
            askedOptions[question.widgetId] = cardId
            val choice = awaitChoice(cardId, OPTION_SECONDS) ?: return@launch
            try {
                val link = activeControlLink.get()?.takeIf { it.session.isReadyAndOpen } ?: throw java.io.IOException("not connected")
                val pairing = store?.loadPairing()?.takeIf { it.ownerKey() == link.ownerKey } ?: throw java.io.IOException("not paired")
                optionAnsweredAtMs = System.currentTimeMillis()
                keepCallOpen()
                ChatSend.option(link.session, pairing.nodeId, question, choice)
                Log.i(TAG, "choice sent")
            } catch (e: Exception) {
                if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                Log.w(TAG, "choice: ${e.message}")
                skillHost.showCard(DisplayCard("送れたか確かめられませんでした", "スマホの Muse アプリで確認してください。"))
            }
        }
    }

    private const val OPTION_SECONDS = 10 * 60

    /** The timer started last. The clock app does not tell when it is stopped there. */
    @Volatile
    private var lastTimer: DisplayCard? = null

    private fun weatherCard(report: WeatherReport) =
        DisplayCard("${report.place.name}の天気", kind = CardKind.WEATHER, weather = report)

    fun showWeather() {
        _state.value.weather?.let { skillHost.putCard(weatherCard(it)) }
    }

    /** The timers may be changed there, and then the card would be wrong. */
    fun openTimers(cardId: Long) {
        lastTimer = null
        closeCard(cardId, null)
        scope.launch { executeDeviceCommand("timer.show", JSONObject()) }
    }

    @Volatile
    private var lastKeywordId = ""

    /** Shows at once what the user has just asked about here. Muse still answers, and may replace the card. */
    private fun showForKeyword(line: TalkLine) {
        if (!line.fromUser || line.id == lastKeywordId || System.currentTimeMillis() - line.atMs > 60_000L) return
        lastKeywordId = line.id
        val s = _state.value
        if (s.card?.choices?.isNotEmpty() == true) return // a question waits for its answer
        val kind = InfoCards.keyword(line.text, s.weather?.place?.name.orEmpty()) ?: return
        Log.i(TAG, "keyword card $kind")
        when (kind) {
            CardKind.WEATHER -> showWeather()
            CardKind.TIMER -> lastTimer?.takeIf { it.endsAtMs > SystemClock.elapsedRealtime() }?.let { timer ->
                val id = skillHost.putCard(timer)
                scope.launch {
                    delay(timer.endsAtMs - SystemClock.elapsedRealtime())
                    closeCard(id, null)
                }
            }
            else -> Unit
        }
    }

    private val skillHost = object : SkillHost {
        override fun showHome() = wakeDisplayAndBringToFront()

        override fun showCard(card: DisplayCard) {
            putCard(card)
        }

        /** [toFront] false: leaves the app on screen alone. */
        fun putCard(card: DisplayCard, toFront: Boolean = true): Long {
            val id = nextCardId.incrementAndGet()
            _state.update { it.copy(card = card.copy(id = id)) }
            if (toFront) wakeDisplayAndBringToFront()
            return id
        }

        override fun askCard(card: DisplayCard, seconds: Int): Int? {
            val id = putCard(card)
            return runBlocking { awaitChoice(id, seconds) }
        }

        override fun setWeatherPlace(name: String?): WeatherReport? {
            val repo = weatherRepository ?: return null
            val report = if (name == null) repo.useCurrentLocation() else repo.setPlace(name)
            if (report != null) _state.update { it.copy(weather = report) }
            return report
        }

        override fun weatherUrl(): String = weatherPageUrl()

        override fun showWeather(place: String?): WeatherReport? {
            val report = (if (place == null) _state.value.weather else weatherRepository?.look(place)) ?: return null
            putCard(weatherCard(report))
            return report
        }

        override fun timerStarted(seconds: Int, label: String?) {
            val timer = DisplayCard(label ?: "タイマー", kind = CardKind.TIMER, endsAtMs = SystemClock.elapsedRealtime() + seconds * 1000L)
            lastTimer = timer
            // The clock app is still starting: coming to the front now would stop it before it sets the timer.
            val id = putCard(timer, toFront = false)
            // The clock app rings then.
            scope.launch {
                delay(seconds * 1000L)
                closeCard(id, null)
            }
        }

        override fun showImage(path: String, caption: String, seconds: Int?): String? =
            runBlocking { showVmImage(path, caption, seconds) }.also { if (it == null) remember(SharedItem.Kind.IMAGE, path, caption) }

        override fun showDocument(path: String, title: String): String? =
            runBlocking { showDocumentFile(path, title) }.also { if (it == null) remember(SharedItem.Kind.DOCUMENT, path, title) }

        override fun playSound(path: String, title: String): String? =
            runBlocking { playVmSound(path) }.also { if (it == null) remember(SharedItem.Kind.SOUND, path, title) }

        override fun videoPlayed(videoId: String, title: String, withPicture: Boolean) {
            remember(if (withPicture) SharedItem.Kind.VIDEO else SharedItem.Kind.MUSIC, videoId, title)
            endCallForMusic()
        }

        override fun stopSound() {
            soundPlayer?.stop()
        }
    }

    /** The call that ends for music, and hears nothing until then. */
    @Volatile
    private var musicCallGen = 0L

    /** Muse would take the singing for the user: once it has answered, the call ends. */
    private fun endCallForMusic() {
        val gen = activeCallGen
        if (gen == 0L) return
        musicCallGen = gen
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            var quietSince = started
            while (activeCallGen == gen) {
                delay(250)
                val now = SystemClock.elapsedRealtime()
                val st = _state.value
                if (st.callPhase != CallPhase.LISTENING || st.workingHere) quietSince = now
                if (now - quietSince >= MUSIC_CALL_QUIET_MS || now - started >= MUSIC_CALL_MAX_MS) {
                    if (activeCallGen == gen) hangupCall("music")
                    break
                }
            }
        }
    }

    private const val MUSIC_CALL_QUIET_MS = 3_000L
    private const val MUSIC_CALL_MAX_MS = 60_000L

    private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

    /** Decoded no larger than needed: this device has about 1 GB of memory. */
    private fun decodeForScreen(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        val w = options.outWidth
        val h = options.outHeight
        // A long page stays as wide as the screen, to be read by scrolling. 4096: the largest the graphics chip surely draws.
        var s = 1
        while ((w / (s * 2) >= 960 && h / (s * 2) >= 480) || maxOf(w, h) / s > 4096 || w.toLong() * h / (s * s) > 8_000_000L) s *= 2
        options.inSampleSize = s
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private var browserJob: Job? = null
    private var browserEndJob: Job? = null

    @Synchronized
    private fun followBrowser(task: BrowserTask) {
        val before = _state.value.browser
        // Old tasks come again with the history.
        if (before?.id != task.id && (task.finished || System.currentTimeMillis() - task.updatedAtMs > BROWSER_QUIET_MS)) return
        _state.update { it.copy(browser = task) }
        if (_state.value.image?.id == BROWSER_IMAGE_ID && task.screenshot != before?.screenshot) enlargeBrowser()
        if (browserJob?.isActive != true) browserJob = scope.launch { pollBrowser() }
        browserEndJob?.cancel()
        browserEndJob = scope.launch {
            delay(if (task.finished) BROWSER_DONE_MS else BROWSER_QUIET_MS)
            endBrowser()
        }
    }

    /** Asks for the task again when the feed brings nothing new. */
    private suspend fun pollBrowser() {
        while (true) {
            val before = _state.value.browser
            delay(BROWSER_POLL_MS)
            if (_state.value.browser != before || before?.finished != false) continue
            val link = activeControlLink.get()?.takeIf { it.session.isReadyAndOpen } ?: continue
            try {
                ChatFeed.history(link.session, 30).filter { it.optJSONObject("payload")?.optString("kind") == "browser_task" }
                    .forEach { handleChatEvent(it, link.ownerKey) }
            } catch (e: java.io.IOException) {
                Log.w(TAG, "browser task: ${e.message}")
            }
        }
    }

    @Synchronized
    private fun endBrowser() {
        _state.update { it.copy(browser = null) }
        browserJob?.cancel()
    }

    /** Shows the page Muse looks at; while it is open, it follows Muse. */
    fun enlargeBrowser() {
        val task = _state.value.browser ?: return
        val path = task.screenshot ?: return
        val opening = _state.value.image?.id != BROWSER_IMAGE_ID
        scope.launch {
            val picture = try {
                decodeForScreen(readVmFile(path, MAX_IMAGE_BYTES))
            } catch (e: java.io.IOException) {
                Log.w(TAG, "browser picture: ${e.message}")
                null
            } ?: return@launch
            // Closed again, or a newer page is on its way.
            _state.update { s ->
                if (s.browser?.id != task.id || s.browser.screenshot != path || (!opening && s.image?.id != BROWSER_IMAGE_ID)) s
                else s.copy(image = ShownImage(picture, task.title, BROWSER_IMAGE_ID))
            }
        }
    }

    private const val BROWSER_IMAGE_ID = -1L
    private const val BROWSER_DONE_MS = 8_000L
    private const val BROWSER_QUIET_MS = 180_000L
    private const val BROWSER_POLL_MS = 6_000L

    /** Null when the document is on screen, otherwise why it is not. */
    private suspend fun showDocumentFile(path: String, title: String): String? {
        val ctx = appContext ?: return "service not ready"
        val dir = File(ctx.cacheDir, "documents").apply { mkdirs() }
        val id = nextCardId.incrementAndGet()
        // Stays until the next document: the print screen reads it.
        val file = File(dir, "$id.pdf")
        val shown = try {
            val name = title.ifEmpty { path.substringAfterLast('/').substringBeforeLast('.') }
            val bytes = readVmFile(path, MAX_PDF_BYTES)
            if (OfficeFile.isPdf(path)) {
                file.writeBytes(bytes)
                measurePdf(file, name)
            } else ShownDocument(file, name, 1, 1f, OfficeReader.html(path, bytes), path)
        } catch (e: java.io.IOException) {
            file.delete()
            return e.message ?: "download failed"
        } catch (e: SecurityException) {
            file.delete()
            return "the PDF is locked"
        }
        dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
        _state.update { it.copy(image = ShownImage(null, "", id, shown), card = if (it.card?.id == convertCardId) null else it.card) }
        lastDocument = path.trimStart('/') to SystemClock.elapsedRealtime()
        Log.i(TAG, "document of ${shown.pages} pages")
        wakeDisplayAndBringToFront()
        return null
    }

    private fun measurePdf(file: File, title: String): ShownDocument =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                if (pdf.pageCount == 0) throw java.io.IOException("the PDF is empty")
                pdf.openPage(0).use { ShownDocument(file, title, pdf.pageCount, it.width.toFloat() / it.height) }
            }
        }

    private const val MAX_PDF_BYTES = 20 * 1024 * 1024

    @Volatile
    private var convertCardId = 0L

    /** Path of the PDF opened last, and when. */
    @Volatile
    private var lastDocument: Pair<String, Long>? = null

    /** Tables and texts are read here. Slides are shown as a PDF, which Muse makes when the user wants it. */
    private fun openDocument(path: String, title: String) {
        if (OfficeFile.isPdf(path) || OfficeReader.canRead(path)) {
            scope.launch {
                val problem = showDocumentFile(path, title) ?: return@launch
                // What this device cannot make out, Muse may still turn into a PDF.
                if (OfficeFile.isPdf(path) || problem == "no file at this path") documentProblem(problem)
                else { Log.w(TAG, "document not shown: $problem"); offerPdf(path, title) }
            }
        } else offerPdf(path, title)
    }

    private fun offerPdf(path: String, title: String) {
        val name = title.ifEmpty { path.substringAfterLast('/') }
        val kind = OfficeFile.kind(path)
        if (kind == null) {
            skillHost.showCard(DisplayCard(name, "この種類のファイルは Echo では開けません。スマホの Muse アプリで見てください。"))
            return
        }
        scope.launch {
            val id = skillHost.putCard(DisplayCard(name,
                "${kind}ができています。Muse に PDF にしてもらうと、ここで見たり印刷したりできます。", choices = listOf("PDF にして見る")))
            convertCardId = id
            if (awaitChoice(id, OPTION_SECONDS) != null) askForPdf(path)
        }
    }

    fun requestPdf(document: ShownDocument) {
        appContext?.let { Toast.makeText(it, "Muse に PDF を頼みました。できると表示されます", Toast.LENGTH_LONG).show() }
        scope.launch { askForPdf(document.path) }
    }

    private suspend fun askForPdf(path: String) {
        try {
            val link = activeControlLink.get()?.takeIf { it.session.isReadyAndOpen } ?: throw java.io.IOException("not connected")
            val pairing = store?.loadPairing()?.takeIf { it.ownerKey() == link.ownerKey } ?: throw java.io.IOException("not paired")
            ChatSend.text(link.session, pairing.nodeId, OfficeFile.request(path))
            Log.i(TAG, "asked for a PDF")
        } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            Log.w(TAG, "asking for a PDF: ${e.message}")
            skillHost.showCard(DisplayCard("頼めませんでした", "少し待って、履歴からもう一度開いてください。"))
        }
    }

    private suspend fun documentProblem(problem: String) {
        Log.w(TAG, "document not shown: $problem")
        withContext(Dispatchers.Main) {
            val reason = if (problem == "no file at this path") "Muse 側のファイルがなくなっています" else "開けませんでした。少し待って、もう一度押してください"
            appContext?.let { Toast.makeText(it, reason, Toast.LENGTH_LONG).show() }
        }
    }

    private var sharedLog: SharedLog? = null
    private var messageLog: MessageLog? = null
    private var talkStore: MessageLog? = null

    @Volatile
    private var activeSilenceTimer: CallSilenceTimer? = null

    /** Set while a request is being recorded; the audio loop feeds it. */
    @Volatile
    private var voiceNote: VoiceNote? = null

    @Volatile
    private var noteSentAtMs = Long.MAX_VALUE
    private var noteStateJob: Job? = null

    /** The button beside the talk button: starts a recording, or sends it without waiting for silence. */
    fun toggleVoiceNote() {
        val note = voiceNote
        if (note != null) {
            finishVoiceNote(note, if (note.heardSpeech) VoiceNote.Progress.DONE else VoiceNote.Progress.NOTHING_HEARD)
            return
        }
        val s = _state.value
        if (isCallActive || !s.isPaired || !s.hasMicPermission || s.voiceNote == VoiceNoteState.SENDING) return
        soundPlayer?.stop()
        voiceNote = VoiceNote(RealtimeVoiceCall.SAMPLE_RATE)
        showNoteState(VoiceNoteState.RECORDING)
    }

    fun cancelVoiceNote() {
        if (voiceNote == null) return
        voiceNote = null
        showNoteState(VoiceNoteState.NONE)
    }

    private fun finishVoiceNote(note: VoiceNote, end: VoiceNote.Progress) {
        synchronized(this) {
            if (voiceNote !== note) return
            voiceNote = null
        }
        if (end == VoiceNote.Progress.DONE) scope.launch { sendVoiceNote(note.wav()) }
        else showNoteState(VoiceNoteState.NOTHING_HEARD, clearAfterMs = 4_000L)
    }

    private suspend fun sendVoiceNote(wav: ByteArray) {
        showNoteState(VoiceNoteState.SENDING)
        try {
            val link = activeControlLink.get()?.takeIf { it.session.isReadyAndOpen } ?: throw java.io.IOException("not connected")
            val pairing = store?.loadPairing()?.takeIf { it.ownerKey() == link.ownerKey } ?: throw java.io.IOException("not paired")
            noteSentAtMs = System.currentTimeMillis()
            showNoteState(VoiceNoteState.WAITING, clearAfterMs = 120_000L)
            ChatSend.voice(link.session, pairing.nodeId, wav)
            Log.i(TAG, "voice note of ${wav.size} bytes sent")
        } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            Log.w(TAG, "voice note: ${e.message}")
            showNoteState(VoiceNoteState.FAILED, clearAfterMs = 8_000L)
        }
    }

    private fun showNoteState(next: VoiceNoteState, clearAfterMs: Long? = null) {
        synchronized(this) {
            noteStateJob?.cancel()
            _state.update { it.copy(voiceNote = next) }
            noteStateJob = clearAfterMs?.let {
                scope.launch {
                    delay(it)
                    _state.update { s -> if (s.voiceNote == next) s.copy(voiceNote = VoiceNoteState.NONE) else s }
                }
            }
        }
    }

    /** The user touches the call screen, e.g. to read back: do not hang up yet. */
    fun keepCallOpen() {
        activeSilenceTimer?.speech()
    }

    private fun addTalk(events: List<JSONObject>, ownerKey: String) {
        val device = store?.loadPairing()?.nodeId
        val lines = events.mapNotNull { TalkLog.parse(it, device) }.map { it.copy(text = sanitizeDisplayText(it.text)) }
        if (lines.isEmpty()) return
        if (events.size == 1) Log.i(TAG, "talk line, user=${lines[0].fromUser}")
        val talk = _state.updateAndGet {
            if (it.pairedOwnerKey == ownerKey) it.copy(talk = TalkLog.merge(it.talk, lines)) else it
        }.takeIf { it.pairedOwnerKey == ownerKey }?.talk ?: return
        talkStore?.save(ownerKey, talk.map(MessageLog::message))
        lines.lastOrNull { it.fromUser }?.let(::showForKeyword)
        if (lines.any { !it.fromUser && it.atMs >= noteSentAtMs }) {
            _state.update { if (it.voiceNote == VoiceNoteState.WAITING) it.copy(voiceNote = VoiceNoteState.NONE) else it }
        }
    }

    private var talkReloadJob: Job? = null

    /** The stored rows of a call are complete only after it. */
    private fun ensureTalkReload() {
        if (talkReloadJob?.isActive == true) return
        talkReloadJob = scope.launch {
            state.map { it.callPhase == CallPhase.IDLE }.distinctUntilChanged().drop(1).collectLatest { ended ->
                if (!ended) return@collectLatest
                delay(2_000L)
                val link = activeControlLink.get()?.takeIf { it.session.isReadyAndOpen } ?: return@collectLatest
                loadChatHistory(link.session, link.ownerKey)
            }
        }
    }

    private fun remember(kind: SharedItem.Kind, ref: String, title: String, atMs: Long = System.currentTimeMillis()) {
        val ownerKey = _state.value.pairedOwnerKey
        sharedLog?.add(ownerKey, listOf(SharedItem(kind, ref, title, atMs)))
        refreshShared(ownerKey)
    }

    private fun thumbDir(): File? = appContext?.let { File(it.cacheDir, "thumbs") }

    private fun thumbFile(ref: String): File? = thumbDir()?.let { dir ->
        val name = java.security.MessageDigest.getInstance("SHA-256").digest(ref.toByteArray()).joinToString("") { "%02x".format(it) }
        File(dir, name)
    }

    private fun refreshShared(ownerKey: String) {
        val entries = sharedLog?.items(ownerKey).orEmpty().map { item ->
            SharedEntry(item, if (item.kind == SharedItem.Kind.IMAGE) thumbFile(item.ref)?.takeIf { it.exists() } else null)
        }
        _state.update { if (it.pairedOwnerKey == ownerKey) it.copy(shared = entries) else it }
    }

    private fun saveThumb(ref: String, bitmap: Bitmap) {
        val file = thumbFile(ref) ?: return
        try {
            file.parentFile?.mkdirs()
            val scale = THUMB_PX / minOf(bitmap.width, bitmap.height).toFloat()
            val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            val temp = File(file.path + ".tmp")
            temp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            temp.renameTo(file)
        } catch (e: java.io.IOException) {
            Log.w(TAG, "thumbnail: ${e.message}")
        }
    }

    /** Small copies for pictures that were never opened on this device, and removal of those no longer listed. */
    private suspend fun completeThumbs(ownerKey: String) {
        val images = sharedLog?.items(ownerKey).orEmpty().filter { it.kind == SharedItem.Kind.IMAGE }
        val wanted = images.mapNotNull { thumbFile(it.ref)?.name }.toSet()
        thumbDir()?.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        images.take(THUMBS_TO_FETCH).filter { thumbFile(it.ref)?.exists() == false }.forEach { item ->
            try {
                decodeForScreen(readVmFile(item.ref, MAX_IMAGE_BYTES))?.let { saveThumb(item.ref, it) }
            } catch (e: java.io.IOException) {
                Log.w(TAG, "thumbnail: ${e.message}")
            }
        }
        refreshShared(ownerKey)
    }

    private const val THUMB_PX = 120
    private const val THUMBS_TO_FETCH = 8

    /** Shows or plays something from the history again. A second tap stops a sound. */
    fun openShared(item: SharedItem) {
        if (item.kind == SharedItem.Kind.SOUND && soundPlayer?.isPlaying == true) {
            soundPlayer?.stop()
            return
        }
        // The call would hear it.
        val fromYouTube = item.kind == SharedItem.Kind.VIDEO || item.kind == SharedItem.Kind.MUSIC
        if (fromYouTube && _state.value.callPhase != CallPhase.IDLE) hangupCall("open_video")
        if (item.kind == SharedItem.Kind.DOCUMENT) {
            if (OfficeFile.isPdf(item.ref) || OfficeReader.canRead(item.ref)) appContext?.let { Toast.makeText(it, "開いています…", Toast.LENGTH_LONG).show() }
            openDocument(item.ref, item.title)
            return
        }
        if (item.kind == SharedItem.Kind.MUSIC) appContext?.let { Toast.makeText(it, "曲を準備しています…", Toast.LENGTH_LONG).show() }
        val started = SystemClock.elapsedRealtime()
        scope.launch {
            val problem = when (item.kind) {
                SharedItem.Kind.IMAGE -> showVmImage(item.ref, item.title, null)
                SharedItem.Kind.SOUND -> playVmSound(item.ref)
                SharedItem.Kind.DOCUMENT -> null
                SharedItem.Kind.VIDEO, SharedItem.Kind.MUSIC -> try {
                    val executor = appSkillExecutor()
                    if (item.kind == SharedItem.Kind.VIDEO) { executor?.openVideo(item.ref); null }
                    else if (executor?.playSoundOf(item.ref) == null) "does not play" else null
                } catch (e: Exception) {
                    e.javaClass.simpleName
                }
            }
            Log.i(TAG, "history ${item.kind} -> ${problem ?: "ok"} (${SystemClock.elapsedRealtime() - started} ms)")
            if (problem != null) withContext(Dispatchers.Main) {
                val reason = if (problem == "no file at this path") "Muse 側のファイルがなくなっています" else "開けませんでした。少し待って、もう一度押してください"
                appContext?.let { Toast.makeText(it, reason, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private suspend fun present(p: ChatInbox.Update.Presentation) {
        if (p.imagePath != null) {
            remember(SharedItem.Kind.IMAGE, p.imagePath, p.title, p.atMs)
            showVmImage(p.imagePath, p.title, null)?.let { Log.w(TAG, "picture not shown: $it") }
        } else if (p.filePath != null) {
            remember(SharedItem.Kind.DOCUMENT, p.filePath, p.title, p.atMs)
            // Muse also attaches to its answer what it has just shown with document.show.
            val again = lastDocument?.let { (path, at) -> path == p.filePath.trimStart('/') && SystemClock.elapsedRealtime() - at < 60_000L } ?: false
            if (!again) openDocument(p.filePath, p.title)
        } else if (p.text.isNotEmpty()) {
            skillHost.showCard(DisplayCard(p.title.ifEmpty { _state.value.museName }, sanitizeDisplayText(p.text)))
        }
    }

    /** The message of the [java.io.IOException] thrown is meant for Muse. */
    private suspend fun readVmFile(path: String, maxBytes: Int): ByteArray {
        val session = activeControlLink.get()?.session?.takeIf { it.isReadyAndOpen } ?: throw java.io.IOException("not connected")
        return try {
            withTimeoutOrNull(50_000L) { VmFiles.read(session, path, maxBytes) } ?: throw java.io.IOException("download timed out")
        } catch (e: VmFiles.HttpException) {
            throw java.io.IOException(if (e.status == 404) "no file at this path" else "download refused with HTTP ${e.status}")
        }
    }

    private const val MAX_SOUND_BYTES = 4 * 1024 * 1024
    private val soundPlayer by lazy { appContext?.let { SoundPlayer(it) } }

    private suspend fun playVmSound(path: String): String? {
        val player = soundPlayer ?: return "service not ready"
        val bytes = try {
            readVmFile(path, MAX_SOUND_BYTES)
        } catch (e: java.io.IOException) {
            return e.message ?: "download failed"
        }
        val sound = player.prepare(bytes) ?: return "the file is not a playable MP3, WAV, OGG or M4A"
        scope.launch {
            // Not over Muse's own words.
            withTimeoutOrNull(15_000L) { state.first { it.callPhase != CallPhase.SPEAKING } }
            Log.i(TAG, "sound of ${sound.duration} ms")
            player.start(sound)
        }
        return null
    }

    /** Null when the picture is on screen, otherwise why it is not. */
    private suspend fun showVmImage(path: String, caption: String, seconds: Int?): String? {
        val bytes = try {
            readVmFile(path, MAX_IMAGE_BYTES)
        } catch (e: java.io.IOException) {
            return e.message ?: "download failed"
        }
        val bitmap = decodeForScreen(bytes) ?: return "the file is not a JPEG, PNG or WebP picture"
        saveThumb(path, bitmap)
        val id = nextCardId.incrementAndGet()
        _state.update { it.copy(image = ShownImage(bitmap, caption, id)) }
        wakeDisplayAndBringToFront()
        if (seconds != null) scope.launch { delay(seconds * 1000L); closeImage(id) }
        return null
    }

    fun closeImage(id: Long) = _state.update { if (it.image?.id == id) it.copy(image = null) else it }

    /** Takes the place of the microphone in a call held for testing: a request, then silence. */
    @Volatile
    private var testSpeech: java.util.Queue<ByteArray>? = null

    private suspend fun callWithTestSpeech() {
        val wav = File(appContext!!.filesDir, "voice-note-test.wav").readBytes()
        val frames = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
        testSpeech = frames
        try {
            startVoiceCall()
            withTimeoutOrNull(30_000L) { state.first { it.callPhase == CallPhase.LISTENING } } ?: return
            for (from in 44 until wav.size - RealtimeVoiceCall.FRAME_BYTES step RealtimeVoiceCall.FRAME_BYTES) {
                frames.add(wav.copyOfRange(from, from + RealtimeVoiceCall.FRAME_BYTES))
            }
            state.first { it.callPhase == CallPhase.IDLE }
        } finally {
            hangupCall("test")
            testSpeech = null
        }
    }

    /** Runs a Muse command from `adb shell am broadcast` for testing without talking to Muse. */
    internal fun runSkillFromAdmin(name: String, params: String) {
        scope.launch {
            val result = try {
                if (name == "chat.event") handleChatEvent(JSONObject(params), null)
                else if (name == "chat.keyword") System.currentTimeMillis().let {
                    showForKeyword(TalkLine("test-$it", true, JSONObject(params).optString("text"), it))
                }
                else if (name == "call.voice_file") callWithTestSpeech()
                else if (name == "chat.voice_file") sendVoiceNote(File(appContext!!.filesDir, "voice-note-test.wav").readBytes())
                else executeDeviceCommand(name, JSONObject(params))
            } catch (_: org.json.JSONException) {
                "params is not a JSON object"
            }
            Log.i(TAG, "admin skill $name -> $result")
        }
    }

    /** `#hour` skips the ads above the hourly forecast. */
    fun weatherPageUrl(): String = _state.value.weather?.place?.yahooUrl?.ifEmpty { null }?.let { "$it#hour" }
        ?: WeatherSources.YAHOO_TOP

    private var chatFeedJob: Job? = null

    private fun ensureChatFeedLoop() {
        if (chatFeedJob?.isActive == true) return
        chatFeedJob = scope.launch {
            while (isActive) {
                val link = activeControlLink.get()
                val session = link?.session?.takeIf { it.isReadyAndOpen }
                if (link != null && session != null) {
                    try {
                        loadChatHistory(session, link.ownerKey)
                        ChatFeed.follow(session) { handleChatEvent(it, link.ownerKey) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "chat feed: ${e.message}")
                    }
                    _state.update { it.copy(approvalPending = false, activity = null) } // the next snapshot says it again
                }
                delay(5_000L)
            }
        }
    }

    private val chatInbox = ChatInbox { store?.loadPairing()?.nodeId }

    private fun handleChatEvent(event: JSONObject, ownerKey: String?) {
        if (ownerKey != null) addTalk(listOf(event), ownerKey)
        val (update, question) = synchronized(chatInbox) {
            chatInbox.feed(event, System.currentTimeMillis()) to
                // A question that belongs to the phone stays there.
                if (chatInbox.lastUserHere) OptionQuestion.parse(event, chatInbox.lastText) else null
        }
        question?.let(::askOption)
        OptionQuestion.answered(event)?.let { askedOptions[it] }?.let { closeCard(it, null) }
        if (update == null) return
        when (update) {
            is ChatInbox.Update.Approval -> _state.update {
                if (ownerKey != null && it.pairedOwnerKey != ownerKey) it else it.copy(approvalPending = update.pending)
            }
            is ChatInbox.Update.Status -> _state.updateAndGet {
                if (ownerKey != null && it.pairedOwnerKey != ownerKey) it
                else it.copy(
                    approvalPending = update.needsApproval,
                    activity = update.activity?.let { a -> a.copy(text = sanitizeDisplayText(a.text).trim()) },
                    activityHere = update.fromHere,
                )
            }.let { Log.i(TAG, "activity ${update.activity?.code ?: "none"} fromHere=${update.fromHere} call=${it.callPhase}") }
            is ChatInbox.Update.Message -> {
                // What Muse says in a call is already on the call screen; a reminder is not.
                // The answer to a tapped choice is written, not spoken, also in a call.
                val afterChoice = !update.scheduled && _state.value.callPhase != CallPhase.IDLE &&
                    System.currentTimeMillis() - optionAnsweredAtMs < 120_000L
                val shown = update.scheduled || afterChoice || _state.value.callPhase == CallPhase.IDLE
                if (afterChoice) _state.update { s ->
                    val line = MessageLog.line(update.message).let { it.copy(text = sanitizeDisplayText(it.text), written = true) }
                    if (ownerKey != null && s.pairedOwnerKey != ownerKey) s else s.copy(talk = TalkLog.merge(s.talk, listOf(line)))
                }
                Log.i(TAG, "chat message from Muse, scheduled=${update.scheduled} shown=$shown")
                if (shown) addChatMessages(listOf(update.message), ownerKey)
                // The answer to a voice note names no device, so it comes this way.
                if (!update.scheduled) _state.update {
                    if (it.voiceNote == VoiceNoteState.WAITING) it.copy(voiceNote = VoiceNoteState.NONE) else it
                }
            }
            is ChatInbox.Update.Presentation -> {
                // Pictures asked for on the phone stay off this screen: anyone in the room can see it.
                val shown = update.fromHere ?: (update.imagePath != null && _state.value.callPhase != CallPhase.IDLE)
                Log.i(TAG, "presentation kind=${update.kind} image=${update.imagePath != null} fromHere=${update.fromHere} shown=$shown")
                if (shown) scope.launch { present(update) }
            }
            is ChatInbox.Update.Browser -> {
                val task = update.task
                Log.i(TAG, "browser task step=${task.steps} finished=${task.finished} picture=${task.screenshot != null} fromHere=${update.fromHere}")
                if (update.fromHere) followBrowser(task)
            }
            ChatInbox.Update.Answer -> Log.i(TAG, "chat answer to the owner, not shown")
        }
    }

    private const val MAX_CHAT_MESSAGES = 50

    /** Messages newer than the last time the list was opened count as unread. */
    private fun addChatMessages(messages: List<ChatMessage>, ownerKey: String?) {
        val shown = messages.map { it.copy(text = sanitizeDisplayText(it.text).trim()) }.filter { it.text.isNotEmpty() }
        val readAt = appContext?.let { uiPrefs(it).getLong(PREF_CHAT_READ_AT, 0L) } ?: 0L
        _state.update { s ->
            if (ownerKey != null && s.pairedOwnerKey != ownerKey) return@update s
            val all = MessageLog.merge(s.chatMessages, shown, MAX_CHAT_MESSAGES)
            s.copy(chatMessages = all, unreadMessages = all.count { it.atMs > readAt })
        }
        // Without an owner it is a sample from adb.
        if (ownerKey != null && shown.isNotEmpty()) {
            _state.value.takeIf { it.pairedOwnerKey == ownerKey }?.let { messageLog?.save(ownerKey, it.chatMessages) }
        }
    }

    private fun markChatRead(atMs: Long) {
        appContext?.let { uiPrefs(it).edit().putLong(PREF_CHAT_READ_AT, atMs).apply() }
    }

    /** Fills the list after a restart, and with what arrived while the Echo was offline. */
    private suspend fun loadChatHistory(session: LinkSession, ownerKey: String) {
        try {
            val events = ChatFeed.history(session)
            addTalk(events, ownerKey)
            val updates = synchronized(chatInbox) { events.mapNotNull { chatInbox.feed(it, 0L) } }
            val messages = updates.filterIsInstance<ChatInbox.Update.Message>().map { it.message }
            sharedLog?.add(ownerKey, updates.filterIsInstance<ChatInbox.Update.Presentation>().mapNotNull { p ->
                if (p.fromHere != true) null
                else p.imagePath?.let { SharedItem(SharedItem.Kind.IMAGE, it, p.title, p.atMs) }
                    ?: p.filePath?.let { SharedItem(SharedItem.Kind.DOCUMENT, it, p.title, p.atMs) }
            })
            refreshShared(ownerKey)
            scope.launch { completeThumbs(ownerKey) }
            Log.i(TAG, "chat history: ${events.size} events, ${messages.size} new messages")
            // The first history ever is old news.
            val firstTime = appContext?.let { !uiPrefs(it).contains(PREF_CHAT_READ_AT) } ?: false
            if (firstTime) markChatRead(System.currentTimeMillis())
            addChatMessages(messages, ownerKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "chat history: ${e.message}")
        }
    }

    /** Lists the latest messages in full, with pictures, sounds and videos to open again, and marks them as read. */
    fun openChatMessages() {
        _state.value.chatMessages.firstOrNull()?.let { markChatRead(it.atMs) }
        val id = nextCardId.incrementAndGet()
        _state.update { s ->
            val rows = (MessageLog.chat(s.chatMessages, s.talk).map { it to null } + s.shared.map { ChatMessage(it.item.title.ifEmpty { "無題" }, it.item.atMs) to it })
                .sortedByDescending { it.first.atMs }
            val card = DisplayCard(
                title = "${s.museName} の履歴",
                body = if (rows.isEmpty()) "まだありません" else "",
                items = rows.map { (message, _) -> (if (message.fromUser) "あなた  " else "") + "${message.timeLabel()}\n${message.text}" },
                links = rows.mapIndexedNotNull { i, (_, item) -> item?.let { i to it } }.toMap(),
                id = id,
            )
            s.copy(unreadMessages = 0, card = card)
        }
    }

    private var weatherRepository: WeatherRepository? = null
    private var weatherLoopJob: Job? = null

    private fun ensureWeatherLoop() {
        val repo = weatherRepository ?: return
        if (weatherLoopJob?.isActive == true) return
        weatherLoopJob = scope.launch {
            while (isActive) {
                val ok = try {
                    val report = repo.load()
                    _state.update { it.copy(weather = report) }
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "weather update failed: ${e.javaClass.simpleName}")
                    false
                }
                delay(if (ok) 30 * 60_000L else 2 * 60_000L)
            }
        }
    }

    private var wallpaperRepository: WallpaperRepository? = null
    private var wallpaperLoopJob: Job? = null

    /** Looks for new pictures once a day, and again soon when that fails. */
    private fun ensureWallpaperLoop() {
        val repo = wallpaperRepository ?: return
        if (wallpaperLoopJob?.isActive == true) return
        wallpaperLoopJob = scope.launch {
            while (isActive) {
                var ok = true
                try {
                    _state.update { it.copy(wallpapers = repo.saved()) }
                    val today = LocalDate.now()
                    if (!repo.isFresh(today)) {
                        repo.refresh(today)
                        _state.update { it.copy(wallpapers = repo.saved()) }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "wallpaper update failed: ${e.javaClass.simpleName}")
                    ok = false
                }
                delay(if (ok) 60 * 60_000L else 5 * 60_000L)
            }
        }
    }

    internal fun attachStoreForTest(testStore: GadgetStateStore?, initialState: EchoMuseUiState? = null) {
        linkStopDeferred?.complete(Unit)
        linkLoopJob?.cancel()
        linkLoopJob = null
        avatarSyncJob?.cancel()
        avatarSyncJob = null
        clearPrewarmedVoiceLink(clearVmCache = true)
        clearPendingEndCalls()
        activeControlLink.set(null)
        activeLinkOwnerKey = ""
        avatarSyncOwnerKey = ""
        activeCallOwnerKey = ""
        store = testStore
        if (initialState != null) {
            _state.value = initialState
        }
    }

    fun refreshStateFromDisk() = refreshStateFromDiskInternal(null)

    internal fun refreshStateFromDiskInternal(
        onDuringDiskLoadForTest: (() -> Unit)? = null,
        onBeforeAvatarReconcileForTest: (() -> Unit)? = null,
    ) {
        val st = store ?: return
        val baseDir = st.dir
        val ident = st.loadOrCreateIdentity()
        val token = try { st.loadSdkToken() } catch (_: Exception) { null }
        val initialPairing = st.loadPairing()
        onBeforeAvatarReconcileForTest?.invoke()
        val (reconciledOwner, cachedAvatar) = AvatarSync.reconcileAndLoadCache(baseDir) {
            st.loadPairing()?.ownerKey() ?: ""
        }
        val pairing = if ((initialPairing?.ownerKey() ?: "") == reconciledOwner) {
            initialPairing
        } else {
            st.loadPairing()
        }
        val ownerKey = pairing?.ownerKey() ?: ""
        val effectiveCachedAvatar = if (cachedAvatar.ownerKey == ownerKey) cachedAvatar else AvatarAssets()
        val hasMic = appContext?.let {
            it.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        } ?: _state.value.hasMicPermission
        val masked = if (!token.isNullOrBlank() && token.length >= 16) {
            "${token.take(9)}••••${token.takeLast(4)}"
        } else {
            ""
        }
        onDuringDiskLoadForTest?.invoke()

        _state.update { prev ->
            if ((st.loadPairing()?.ownerKey() ?: "") != ownerKey) {
                return@update prev
            }
            val sameOwner = ownerKey.isNotEmpty() && prev.pairedOwnerKey == ownerKey
            val hasLiveSession = ownerKey.isNotEmpty() && hasLiveControlSession(ownerKey)
            val effectiveConnected = sameOwner && hasLiveSession && prev.linkConnected
            val effectiveName = if (sameOwner) prev.museName else "Muse"
            prev.copy(
                initialized = true,
                hasMicPermission = hasMic,
                bleName = ident.bleName,
                nodeId = ident.nodeId,
                hasSdkToken = !token.isNullOrBlank(),
                sdkTokenFingerprint = GadgetStateStore.sdkTokenFingerprint(token),
                sdkTokenMasked = masked,
                isPaired = pairing != null,
                pairedOwnerKey = ownerKey,
                pairedUsername = pairing?.username ?: "",
                museName = effectiveName,
                linkConnected = effectiveConnected,
                avatarAssets = if (!sameOwner) {
                    effectiveCachedAvatar
                } else if (prev.avatarAssets.ownerKey == ownerKey && prev.avatarAssets.hasAnyMedia) {
                    prev.avatarAssets
                } else if (effectiveCachedAvatar.hasAnyMedia) {
                    effectiveCachedAvatar
                } else {
                    prev.avatarAssets
                },
                pinnedNotice = if (sameOwner) prev.pinnedNotice else "",
                card = if (sameOwner) prev.card else null,
                image = if (sameOwner) prev.image else null,
                browser = if (sameOwner) prev.browser else null,
                chatMessages = if (sameOwner) prev.chatMessages else emptyList(),
                unreadMessages = if (sameOwner) prev.unreadMessages else 0,
                approvalPending = sameOwner && prev.approvalPending,
                activity = if (sameOwner) prev.activity else null,
                callLines = if (sameOwner) prev.callLines else emptyList(),
                talk = if (sameOwner) prev.talk else emptyList(),
                shared = if (sameOwner) prev.shared else emptyList(),
                linkStatusText = if (pairing == null) {
                    "未ペアリング"
                } else if (effectiveConnected) {
                    "$effectiveName 接続済み"
                } else {
                    "$effectiveName 接続待機中"
                },
                errorSeverity = if (pairing != null && prev.errorSeverity == ErrorSeverity.AUTH_REQUIRED) ErrorSeverity.NONE else prev.errorSeverity,
                errorMessage = if (pairing != null && prev.errorSeverity == ErrorSeverity.AUTH_REQUIRED) "" else prev.errorMessage,
            )
        }
    }

    fun setSdkToken(rawToken: String): Result<Unit> {
        val st = store ?: return Result.failure(IllegalStateException("Not initialized"))
        return try {
            st.saveSdkToken(rawToken)
            refreshStateFromDisk()
            _state.update {
                it.copy(
                    setupOverrideStep = if (!it.isPaired) 2 else it.setupOverrideStep,
                    errorSeverity = ErrorSeverity.NONE,
                    errorMessage = "",
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun openSetupStep(step: Int?) {
        _state.update { it.copy(setupOverrideStep = step) }
        if (step == null && _state.value.pairingWindowOpen) {
            stopBlePairing()
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        _state.update { it.copy(wakeWordEnabled = enabled) }
        detectorResetRequested.set(true)
    }

    fun setWakeSensitivity(next: WakeSensitivity) {
        if (_state.value.wakeSensitivity == next) return
        _state.update { it.copy(wakeSensitivity = next) }
        restartAudioLoop()
    }

    fun setNightHours(hours: NightHours) {
        _state.update { it.copy(nightHours = hours) }
        appContext?.let {
            uiPrefs(it).edit().putBoolean(PREF_NIGHT, hours.enabled)
                .putInt(PREF_NIGHT_START, hours.start).putInt(PREF_NIGHT_END, hours.end).apply()
        }
    }

    fun setRoomCrab(lives: Boolean) {
        _state.update { it.copy(roomCrab = lives) }
        appContext?.let { uiPrefs(it).edit().putBoolean(PREF_ROOM_CRAB, lives).apply() }
    }

    fun toggleNightDim() {
        _state.update { it.copy(nightDimEnabled = !it.nightDimEnabled) }
    }

    fun startBlePairing(timeoutSec: Int = 600) {
        val ctx = appContext ?: return
        val st = store ?: return
        stopBlePairing()

        val server = AndroidBlePairingServer(
            context = ctx,
            store = st,
            onStatusUpdate = { msg ->
                _state.update { it.copy(pairingStatusText = msg) }
            },
            onProvisionCommitted = {
                handleProvisionCommitted()
            },
            onPairedSuccess = { saved ->
                handlePairingCompleted(expectedOwnerKey = saved.ownerKey())
            },
            onClosed = ::handleBleServerClosed,
        )
        try {
            val ident: GadgetIdentity = server.start(timeoutSec)
            bleServer = server
            _state.update {
                it.copy(
                    bleName = ident.bleName,
                    pairingWindowOpen = true,
                    pairingRemainingSec = timeoutSec,
                    pairingStatusText = "BLEアドバタイズ開始中...",
                )
            }
            pairingCountdownJob?.cancel()
            pairingCountdownJob = scope.launch {
                var rem = timeoutSec
                while (rem > 0 && isActive && _state.value.pairingWindowOpen) {
                    delay(1000L)
                    rem -= 1
                    _state.update { s -> if (s.pairingWindowOpen) s.copy(pairingRemainingSec = rem) else s }
                }
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    pairingWindowOpen = false,
                    pairingStatusText = "BLE開始エラー: ${e.message}",
                )
            }
        }
    }

    internal fun handleBleServerClosed(reason: String) {
        pairingCountdownJob?.cancel()
        _state.update {
            it.copy(
                pairingWindowOpen = false,
                pairingRemainingSec = 0,
                pairingStatusText = if (reason.isNotEmpty()) reason else it.pairingStatusText,
            )
        }
    }

    fun stopBlePairing() {
        pairingCountdownJob?.cancel()
        bleServer?.stop()
        bleServer = null
        _state.update { it.copy(pairingWindowOpen = false, pairingRemainingSec = 0) }
    }

    private fun prunePendingEndCallsLocked(now: Long = SystemClock.elapsedRealtime()): String {
        val st = store
        if (st != null) {
            val liveOwner = st.loadPairing()?.ownerKey() ?: ""
            if (liveOwner.isEmpty()) {
                pendingEndCalls.clear()
            } else {
                pendingEndCalls.removeIf {
                    now - it.createdAtElapsedMs > PENDING_END_CALL_TTL_MS || it.ownerKey != liveOwner
                }
            }
            return liveOwner
        }
        pendingEndCalls.removeIf { now - it.createdAtElapsedMs > PENDING_END_CALL_TTL_MS }
        return ""
    }

    internal fun pendingEndCallCountForTest(ownerKey: String? = null): Int =
        synchronized(pendingEndCallsLock) {
            if (ownerKey == null) pendingEndCalls.size
            else pendingEndCalls.count { it.ownerKey == ownerKey }
        }

    private fun evictStaleOwnerResources(newOwnerKey: String) {
        if (newOwnerKey.isEmpty() || (avatarSyncOwnerKey.isNotEmpty() && avatarSyncOwnerKey != newOwnerKey)) {
            avatarSyncJob?.cancel()
            avatarSyncJob = null
            avatarSyncOwnerKey = ""
        }
        if (isCallActive && activeCallOwnerKey != newOwnerKey) {
            hangupCall("owner_switched")
        }
        synchronized(pendingEndCallsLock) {
            if (store != null) {
                prunePendingEndCallsLocked()
            } else if (newOwnerKey.isEmpty()) {
                pendingEndCalls.clear()
            } else {
                pendingEndCalls.removeIf { it.ownerKey != newOwnerKey }
            }
        }
        val liveOwner = store?.loadPairing()?.ownerKey() ?: newOwnerKey
        val cachedOwner = cachedVmTarget?.ownerKey
        val prewarmOwner = synchronized(prewarmLock) { prewarmedVoiceLink?.target?.ownerKey }
        if (liveOwner.isEmpty() ||
            (cachedOwner != null && cachedOwner != liveOwner) ||
            (prewarmOwner != null && prewarmOwner != liveOwner)
        ) {
            clearPrewarmedVoiceLink(clearVmCache = true)
        }
    }

    private fun hasLiveControlSession(ownerKey: String? = null): Boolean {
        val cur = activeControlLink.get() ?: return false
        if (!cur.session.isReadyAndOpen) {
            activeControlLink.compareAndSet(cur, null)
            return false
        }
        return ownerKey == null || cur.ownerKey == ownerKey
    }

    internal fun handleProvisionCommitted() {
        val ownerKey = store?.loadPairing()?.ownerKey() ?: return
        evictStaleOwnerResources(ownerKey)
        activeControlLink.updateAndGet { cur ->
            val liveOwner = store?.loadPairing()?.ownerKey() ?: ""
            if (liveOwner.isNotEmpty() && cur?.ownerKey == liveOwner && cur.session.isReadyAndOpen) cur else null
        }
        refreshStateFromDisk()
        if (store?.pairingMatchesOwner(ownerKey) != true) return
        val alreadyConnected = hasLiveControlSession(ownerKey)
        if (!alreadyConnected && (activeLinkOwnerKey != ownerKey || linkLoopJob?.isActive != true)) {
            restartLinkLoop(forOwnerKey = ownerKey, clearVmCache = cachedVmTarget?.ownerKey != ownerKey)
        }
    }

    internal fun handlePairingCompleted(
        expectedOwnerKey: String? = null,
        onDuringDiskLoadForTest: (() -> Unit)? = null,
    ) {
        val st = store
        val current = st?.loadPairing() ?: return
        val ownerKey = current.ownerKey()
        if (ownerKey.isEmpty() || (expectedOwnerKey != null && expectedOwnerKey != ownerKey)) return
        evictStaleOwnerResources(ownerKey)
        activeControlLink.updateAndGet { cur ->
            val liveOwner = st.loadPairing()?.ownerKey() ?: ""
            if (liveOwner.isNotEmpty() && cur?.ownerKey == liveOwner && cur.session.isReadyAndOpen) cur else null
        }
        refreshStateFromDiskInternal(onDuringDiskLoadForTest)
        if (!st.pairingMatchesOwner(ownerKey)) return
        _state.update { prev ->
            if (!prev.isPaired || prev.pairedOwnerKey != ownerKey || !st.pairingMatchesOwner(ownerKey)) {
                prev
            } else {
                prev.copy(
                    pairingWindowOpen = false,
                    pairingRemainingSec = 0,
                    setupOverrideStep = 3,
                    errorSeverity = ErrorSeverity.NONE,
                    errorMessage = "",
                )
            }
        }
        if (!st.pairingMatchesOwner(ownerKey)) return
        val alreadyConnected = hasLiveControlSession(ownerKey)
        if (!alreadyConnected && (activeLinkOwnerKey != ownerKey || linkLoopJob?.isActive != true)) {
            restartLinkLoop(forOwnerKey = ownerKey, clearVmCache = cachedVmTarget?.ownerKey != ownerKey)
        }
    }

    fun unpairDevice() {
        hangupCall("unpair")
        stopBlePairing()
        activeControlLink.set(null)
        activeLinkOwnerKey = ""
        linkStopDeferred?.complete(Unit)
        linkLoopJob?.cancel()
        linkLoopJob = null
        avatarSyncJob?.cancel()
        avatarSyncJob = null
        avatarSyncOwnerKey = ""
        val st = store
        st?.unpair()
        cancelVoiceNote()
        sharedLog?.clear()
        messageLog?.clear()
        talkStore?.clear()
        thumbDir()?.deleteRecursively()
        if (st != null) {
            synchronized(pendingEndCallsLock) { prunePendingEndCallsLocked() }
            AvatarSync.reconcileAndLoadCache(st.dir) { st.loadPairing()?.ownerKey() ?: "" }
        } else {
            clearPendingEndCalls()
            appContext?.let { AvatarSync.clearCache(File(it.filesDir, "musegadget")) }
        }
        clearPrewarmedVoiceLink(clearVmCache = true)
        refreshStateFromDisk()
        _state.update { prev ->
            if (st != null && st.loadPairing() != null) prev
            else prev.copy(
                isPaired = false,
                pairedOwnerKey = "",
                pairedUsername = "",
                linkConnected = false,
                linkStatusText = "未ペアリング",
                museName = "Muse",
                avatarAssets = AvatarAssets(),
                pinnedNotice = "",
                card = null,
                image = null,
                browser = null,
                chatMessages = emptyList(),
                unreadMessages = 0,
                approvalPending = false,
                activity = null,
                callLines = emptyList(),
                composing = false,
                talk = emptyList(),
                shared = emptyList(),
                setupOverrideStep = 2,
            )
        }
    }

    fun reconnectNow() {
        _state.update { it.copy(errorSeverity = ErrorSeverity.NONE, errorMessage = "") }
        restartLinkLoop()
    }

    fun applyUiPreview(mode: String) {
        if (mode.startsWith("room-")) { // room-read, room-tea-night
            _state.update { it.copy(previewRoom = mode.removePrefix("room-")) }
            return
        }
        when (mode) {
            "standby" -> {
                hangupCall("ui_preview")
                _state.update {
                    it.copy(
                        hasSdkToken = true,
                        isPaired = true,
                        linkConnected = true,
                        linkStatusText = "Muse 接続済み",
                        wakeWordEnabled = true,
                        callPhase = CallPhase.IDLE,
                        hangupSeconds = 0,
                        setupOverrideStep = null,
                        errorSeverity = ErrorSeverity.NONE,
                    )
                }
            }
            "sleep", "eat", "exercise" -> _state.update { it.copy(previewAct = mode.uppercase()) }
            "speaking" -> _state.update {
                it.copy(
                    callPhase = CallPhase.SPEAKING,
                    callLines = listOf(TalkLine("", false, "おはようございます。今日の東京は晴れで最高気温は14度です。午前10時から設計レビューの予定が入っています。準備しておきたい資料や確認事項はありますか？", System.currentTimeMillis())),
                    callStartedAtMs = System.currentTimeMillis(),
                )
            }
            "thinking" -> _state.update { it.copy(callPhase = CallPhase.THINKING, callLines = emptyList()) }
            "listening" -> _state.update {
                it.copy(
                    callPhase = CallPhase.LISTENING,
                    callLines = emptyList(),
                composing = false,
                    callStartedAtMs = System.currentTimeMillis(),
                    micRms = 1100,
                )
            }
            "reset" -> {
                hangupCall("ui_preview")
                _state.update {
                    it.copy(
                        callPhase = CallPhase.IDLE,
                        hangupSeconds = 0,
                        callLines = emptyList(),
                composing = false,
                        setupOverrideStep = null,
                        errorSeverity = ErrorSeverity.NONE,
                        errorMessage = "",
                        previewAct = null,
                        previewRoom = null,
                    )
                }
                refreshStateFromDisk()
            }
        }
    }

    fun startVoiceCall() {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed < _state.value.postHangupGuardUntilElapsedMs) {
            return
        }
        val st = store ?: return
        val pairing = st.loadPairing()
        if (pairing == null) {
            _state.update { it.copy(setupOverrideStep = if (it.hasSdkToken) 2 else 1) }
            return
        }
        if (!_state.value.hasMicPermission) {
            _state.update {
                it.copy(
                    errorSeverity = ErrorSeverity.NETWORK_WARNING,
                    errorMessage = "マイク権限が許可されていません",
                )
            }
            return
        }

        val callGen: Long
        synchronized(callLock) {
            if (activeCallGen != 0L) {
                return
            }
            if (SystemClock.elapsedRealtime() < _state.value.postHangupGuardUntilElapsedMs) {
                return
            }
            callGen = ++nextCallGen
            activeCallGen = callGen
            activeCallOwnerKey = pairing.ownerKey()
        }
        cancelVoiceNote()

        // Discard pre-wake audio so the spoken "Hey Muse" wake phrase (and local wake chime)
        // is never transmitted to Muse as a user chat utterance.
        preRollBuffer.startCapture(
            includePreRoll = false,
            muteUntilElapsedMs = SystemClock.elapsedRealtime() + WAKE_CHIME_MUTE_MS,
        )
        detectorResetRequested.set(true)
        soundPlayer?.stop()
        wakeDisplayAndBringToFront()
        EarconPlayer.playWakeChime()

        _state.update { s ->
            if (isCallGenActive(callGen)) {
                s.copy(
                    callPhase = CallPhase.CONNECTING,
                    hangupSeconds = 0,
                    callLines = emptyList(),
                composing = false,
                    callStartedAtMs = System.currentTimeMillis(),
                    liveVideoActive = false,
                    videoTransport = "",
                    errorSeverity = ErrorSeverity.NONE,
                    errorMessage = "",
                )
            } else s
        }

        val launchedJob = scope.launch {
            val pm = appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "echomuse:voicecall")?.apply {
                acquire(310_000L)
            }
            @Suppress("DEPRECATION")
            val screenWl = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "echomuse:callscreen",
            )?.apply {
                acquire(310_000L)
            }
            var track: AndroidPcm24kTrack? = null
            var voiceLinkStop: CompletableDeferred<Unit>? = null
            val callStartMs = SystemClock.elapsedRealtime()
            try {
                val ownerKey = pairing.ownerKey()
                val apiRoot = ServerHosts.apiRoot(pairing.apiUrlV2)
                flushPendingEndCalls(ownerKey)

                suspend fun openFreshVoiceSession(allowCache: Boolean): Pair<LinkSession, CompletableDeferred<Unit>>? {
                    if (!isCallGenActive(callGen)) return null
                    var targetVmId = ""
                    var targetToken = ""
                    var targetNoiseHost = ServerHosts.noiseHost(pairing.noiseHost)

                    val cached = cachedVmTarget
                    if (allowCache &&
                        cached != null &&
                        cached.ownerKey == ownerKey &&
                        (SystemClock.elapsedRealtime() - cached.cachedAtElapsedMs) < VM_CACHE_MAX_AGE_MS
                    ) {
                        targetVmId = cached.vmId
                        targetToken = cached.vmAuthToken
                        targetNoiseHost = cached.noiseHost
                        Log.i(TAG, "startVoiceCall: using cached VM target $targetVmId (skip GET /vms)")
                    } else {
                        var (vms, status) = MuseApi.fetchVmsWithStatus(pairing.accessToken, apiRoot)
                        if (!isCallGenActive(callGen)) return null
                        if (status == 401) {
                            val (updated, _) = rotateDeviceTokenWithStatus(pairing)
                            if (!isCallGenActive(callGen) || !st.pairingMatchesOwner(ownerKey)) return null
                            if (!updated) {
                                _state.update { s ->
                                    if (isCallGenActive(callGen)) s.copy(
                                        errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                        errorMessage = "トークンを更新できませんでした。しばらくして再試行してください。",
                                    ) else s
                                }
                                return null
                            }
                            val refreshed = st.loadPairing()?.takeIf { it.ownerKey() == ownerKey } ?: return null
                            val retry = MuseApi.fetchVmsWithStatus(refreshed.accessToken, apiRoot)
                            vms = retry.first
                            status = retry.second
                        }
                        if (!isCallGenActive(callGen)) return null
                        if (vms.isEmpty()) {
                            _state.update { s ->
                                if (isCallGenActive(callGen)) {
                                    s.copy(
                                        errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                        errorMessage = if (isNetworkOnline()) "Muse VM一覧を取得できませんでした (HTTP ${status ?: "接続失敗"})" else "Wi-Fiが切断されています",
                                    )
                                } else s
                            }
                            return null
                        }
                        val targetVm: MuseVmEntry = MuseApi.selectVm(vms, pairing.preferredVmId) ?: vms.first()
                        targetVmId = MuseApi.vmSessionId(targetVm)
                        targetToken = targetVm.vmAuthToken
                        if (targetVmId.isEmpty()) {
                            _state.update { s ->
                                if (isCallGenActive(callGen)) {
                                    s.copy(
                                        errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                        errorMessage = "接続先Muse VM IDが解決できませんでした",
                                    )
                                } else s
                            }
                            return null
                        }
                        cacheVmTarget(ownerKey, targetVmId, targetToken, targetNoiseHost, apiRoot)
                    }

                    val dummyDesc = buildDeviceDescription(pairing.nodeId)
                    for (attempt in 1..2) {
                        if (!isCallGenActive(callGen)) return null
                        val stopDef = CompletableDeferred<Unit>()
                        val candidate = LinkSession(
                            noiseHost = targetNoiseHost,
                            vmId = targetVmId,
                            vmAuthToken = targetToken,
                            device = dummyDesc,
                            registerDevice = false,
                            appId = "hatch-web",
                            ownerGuard = { st.pairingMatchesOwner(ownerKey) },
                        )
                        val sessJob = launch {
                            val outcome = candidate.run(stopDef)
                            if (outcome == LinkOutcome.UNREACHABLE && attempt == 1 && isCallGenActive(callGen)) {
                                _state.update { s ->
                                    if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) {
                                        s.copy(callPhase = CallPhase.WAKING_VM)
                                    } else s
                                }
                                wakeGate.request(ownerKey, targetVmId) {
                                    if (!isCallGenActive(callGen)) return@request null
                                    val current = st.loadPairing()?.takeIf { it.ownerKey() == ownerKey } ?: return@request null
                                    MuseApi.wakeVm(current.accessToken, targetVmId, ServerHosts.apiRoot(current.apiUrlV2))
                                }
                            }
                        }
                        try {
                            candidate.waitTransportReady(20_000L)
                            if (!isCallGenActive(callGen)) {
                                stopDef.complete(Unit)
                                sessJob.cancel()
                                return null
                            }
                            return candidate to stopDef
                        } catch (e: CancellationException) {
                            stopDef.complete(Unit)
                            sessJob.cancel()
                            throw e
                        } catch (_: Exception) {
                            stopDef.complete(Unit)
                            sessJob.join()
                            if (!isCallGenActive(callGen)) return null
                            if (attempt == 1) {
                                _state.update { s ->
                                    if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) {
                                        s.copy(callPhase = CallPhase.WAKING_VM)
                                    } else s
                                }
                                delay(4000L)
                                if (!isCallGenActive(callGen)) return null
                                val latestAccess = st.loadPairing()?.takeIf { it.ownerKey() == ownerKey }?.accessToken ?: return null
                                val refreshedVms = MuseApi.fetchVmsWithStatus(latestAccess, apiRoot).first
                                val updated = MuseApi.selectVm(refreshedVms, targetVmId)
                                if (updated != null) {
                                    targetVmId = MuseApi.vmSessionId(updated).ifEmpty { targetVmId }
                                    targetToken = updated.vmAuthToken
                                    cacheVmTarget(ownerKey, targetVmId, targetToken, targetNoiseHost, apiRoot)
                                }
                            }
                        }
                    }
                    _state.update { s ->
                        if (isCallGenActive(callGen)) {
                            s.copy(
                                errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                errorMessage = "Muse VMへの接続がタイムアウトしました。しばらくして再試行してください。",
                            )
                        } else s
                    }
                    return null
                }

                if (!isCallGenActive(callGen)) return@launch
                val createdTrack = AndroidPcm24kTrack()
                synchronized(callLock) {
                    if (!isCallGenActive(callGen)) {
                        createdTrack.release()
                        return@launch
                    }
                    track = createdTrack
                    activeCallTrack = createdTrack
                    createdTrack.setQuiet(_state.value.callVoice != CallVoice.ON)
                }

                val pcmSource = object : VoicePcmSource {
                    override suspend fun nextFrame(): ByteArray? {
                        while (isCallGenActive(callGen)) {
                            val frame = preRollBuffer.pollTriggeredFrame()
                            if (frame != null) return frame
                            delay(10L)
                        }
                        return null
                    }

                    override fun backlogBytes(): Int? {
                        val b = preRollBuffer.backlogBytes()
                        return if (b > RealtimeVoiceCall.FRAME_BYTES) b else null
                    }
                }

                val silenceTimer = CallSilenceTimer { seconds ->
                    if (isCallGenActive(callGen)) {
                        _state.update { if (isCallGenActive(callGen)) it.copy(hangupSeconds = seconds) else it }
                        Log.i(TAG, "Silence countdown: $seconds")
                    }
                }
                val captions = CallCaptions { _state.value.callVoice == CallVoice.SILENT }
                fun showCaptions() {
                    val now = captions.shown()
                    val hiding = captions.hiding()
                    _state.update { s ->
                        if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) s.copy(callLines = now, composing = hiding) else s // the phase follows the sound
                    }
                }
                activeSilenceTimer = silenceTimer
                var readyReceived = false

                fun buildCall(session: LinkSession, usedPrewarmed: Boolean): RealtimeVoiceCall =
                    RealtimeVoiceCall(
                        session = session,
                        deviceId = pairing.nodeId,
                        screen = true,
                        halfDuplex = true,
                        silenceTimer = silenceTimer,
                        quiet = { _state.value.callVoice == CallVoice.SILENT },
                        busyElsewhere = { _state.value.workingHere },
                        trace = { Log.i(TAG, "voice $it") },
                        overallTimeoutSec = 300.0,
                        onRemoteCleanupFailed = { failedCallId, bodyBytes ->
                            enqueuePendingEndCall(ownerKey, failedCallId, bodyBytes)
                        },
                        onEvent = { ev ->
                            if (!isCallGenActive(callGen)) return@RealtimeVoiceCall
                            when (ev) {
                                is VoiceCallEvent.Ready -> {
                                    readyReceived = true
                                    val elapsed = SystemClock.elapsedRealtime() - callStartMs
                                    Log.i(TAG, "VoiceCall READY in ${elapsed}ms (prewarmed=$usedPrewarmed)")
                                    preRollBuffer.muteUntil(SystemClock.elapsedRealtime() + READY_CHIME_MUTE_MS)
                                    EarconPlayer.playReadyChime()
                                    _state.update { s ->
                                        if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) {
                                            s.copy(callPhase = CallPhase.LISTENING)
                                        } else s
                                    }
                                }
                                is VoiceCallEvent.WorkingChanged -> {
                                    _state.update { s ->
                                        if (!isCallGenActive(callGen) || s.callPhase == CallPhase.IDLE) s
                                        else if (ev.working && s.callPhase != CallPhase.SPEAKING) s.copy(callPhase = CallPhase.THINKING)
                                        else if (!ev.working && s.callPhase == CallPhase.THINKING) s.copy(callPhase = CallPhase.LISTENING)
                                        else s
                                    }
                                }
                                is VoiceCallEvent.TranscriptDelta -> {
                                    val text = captions.delta(ev.responseId, sanitizeDisplayText(ev.text), System.currentTimeMillis())
                                    silenceTimer.reply(text, toRead = _state.value.callVoice == CallVoice.SILENT)
                                    showCaptions()
                                }
                                is VoiceCallEvent.TranscriptDone -> {
                                    val cleaned = sanitizeDisplayText(ev.text)
                                    if (cleaned.isNotEmpty()) {
                                        silenceTimer.reply(cleaned, toRead = _state.value.callVoice == CallVoice.SILENT)
                                        captions.done(cleaned, System.currentTimeMillis())
                                        showCaptions()
                                        if (_state.value.callVoice == CallVoice.SILENT) Log.i(TAG, "quiet answer complete")
                                    }
                                }
                                is VoiceCallEvent.AudioLevel -> {
                                    if (!ev.speaking && !ev.thinking && captions.stopped(System.currentTimeMillis())) showCaptions()
                                    _state.update { s ->
                                        if (!isCallGenActive(callGen) || s.callPhase == CallPhase.IDLE) s
                                        else {
                                            val nextPhase = when {
                                                ev.speaking -> CallPhase.SPEAKING
                                                ev.thinking -> CallPhase.THINKING
                                                s.callPhase == CallPhase.SPEAKING || s.callPhase == CallPhase.THINKING -> CallPhase.LISTENING
                                                else -> s.callPhase
                                            }
                                            s.copy(micRms = ev.micRms, callPhase = nextPhase)
                                        }
                                    }
                                }
                                is VoiceCallEvent.PlaybackFlushed -> {
                                    _state.update { s ->
                                        if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) {
                                            s.copy(callPhase = CallPhase.LISTENING)
                                        } else s
                                    }
                                }
                                is VoiceCallEvent.InputSuppressed -> Unit
                            }
                        },
                    )

                val useVideoCall = _state.value.videoCallEnabled
                h264Decoder.resetSession()

                suspend fun runOnSession(session: LinkSession, usedPrewarmed: Boolean) {
                    if (!isCallGenActive(callGen)) return
                    if (useVideoCall) {
                        val vcall = RealtimeVideoCall(
                            session = session,
                            deviceId = pairing.nodeId,
                            videoSink = h264Decoder,
                            halfDuplex = true,
                            silenceTimer = silenceTimer,
                            overallTimeoutSec = 300.0,
                            onRemoteCleanupFailed = { failedCallId, bodyBytes ->
                                enqueuePendingEndCall(ownerKey, failedCallId, bodyBytes)
                            },
                            onEvent = { ev ->
                                if (!isCallGenActive(callGen)) return@RealtimeVideoCall
                                when (ev) {
                                    is VideoCallEvent.Connected -> {
                                        readyReceived = true
                                        val elapsed = SystemClock.elapsedRealtime() - callStartMs
                                        Log.i(TAG, "VideoCall READY in ${elapsed}ms via ${ev.transport} (prewarmed=$usedPrewarmed)")
                                        preRollBuffer.muteUntil(SystemClock.elapsedRealtime() + READY_CHIME_MUTE_MS)
                                        EarconPlayer.playReadyChime()
                                        _state.update { s ->
                                            if (isCallGenActive(callGen) && s.callPhase != CallPhase.IDLE) {
                                                s.copy(callPhase = CallPhase.LISTENING, videoTransport = ev.transport)
                                            } else s
                                        }
                                    }
                                    is VideoCallEvent.VideoFrame -> {
                                        _state.update { s ->
                                            if (isCallGenActive(callGen) &&
                                                s.callPhase != CallPhase.IDLE &&
                                                (s.liveVideoWidth != ev.width || s.liveVideoHeight != ev.height)
                                            ) {
                                                s.copy(liveVideoWidth = ev.width, liveVideoHeight = ev.height)
                                            } else s
                                        }
                                    }
                                    is VideoCallEvent.AudioLevel -> {
                                        _state.update { s ->
                                            if (!isCallGenActive(callGen) || s.callPhase == CallPhase.IDLE) s
                                            else {
                                                val nextPhase = if (ev.speaking) CallPhase.SPEAKING else CallPhase.LISTENING
                                                s.copy(micRms = ev.micRms, callPhase = nextPhase)
                                            }
                                        }
                                    }
                                }
                            },
                        )
                        synchronized(callLock) {
                            if (!isCallGenActive(callGen)) return
                            currentVideoCall = vcall
                        }
                        val reason = vcall.run(pcmSource, track!!)
                        Log.i(TAG, "Call finished: $reason")
                    } else {
                        val vcall = buildCall(session, usedPrewarmed)
                        synchronized(callLock) {
                            if (!isCallGenActive(callGen)) return
                            currentVoiceCall = vcall
                        }
                        val reason = vcall.run(pcmSource, track!!)
                        Log.i(TAG, "Call finished: $reason")
                    }
                }

                val prewarmed = takePrewarmedVoiceLink(ownerKey)
                if (prewarmed != null) {
                    voiceLinkStop = prewarmed.stopSignal
                    Log.i(TAG, "startVoiceCall: fast-path prewarmed Noise session (${SystemClock.elapsedRealtime() - callStartMs}ms, video=$useVideoCall)")
                    try {
                        runOnSession(prewarmed.session, usedPrewarmed = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (readyReceived || !isCallGenActive(callGen)) throw e
                        Log.w(TAG, "Prewarmed session failed before Ready (${e.message}); retrying with fresh session")
                        synchronized(callLock) {
                            if (isCallGenActive(callGen)) {
                                currentVoiceCall = null
                                currentVideoCall = null
                            }
                        }
                        voiceLinkStop?.complete(Unit)
                        voiceLinkStop = null
                        cachedVmTarget = null
                        val fresh = openFreshVoiceSession(allowCache = false) ?: return@launch
                        voiceLinkStop = fresh.second
                        runOnSession(fresh.first, usedPrewarmed = false)
                    }
                } else {
                    val fresh = openFreshVoiceSession(allowCache = true) ?: return@launch
                    voiceLinkStop = fresh.second
                    Log.i(TAG, "startVoiceCall: fresh Noise transport ready in ${SystemClock.elapsedRealtime() - callStartMs}ms (video=$useVideoCall)")
                    runOnSession(fresh.first, usedPrewarmed = false)
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                if (isCallGenActive(callGen)) {
                    _state.update {
                        it.copy(
                            errorSeverity = ErrorSeverity.NETWORK_WARNING,
                            errorMessage = "通話エラー: ${e.message ?: "切断されました"}",
                        )
                    }
                }
            } finally {
                var endedAsActiveCall = false
                synchronized(callLock) {
                    if (activeCallGen == callGen) {
                        endedAsActiveCall = true
                        activeCallGen = 0L
                        activeCallOwnerKey = ""
                        activeCallJob = null
                        currentVoiceCall = null
                        currentVideoCall = null
                        activeCallTrack = null
                    }
                }
                voiceLinkStop?.complete(Unit)
                try {
                    track?.release()
                } catch (_: Exception) {
                }
                if (endedAsActiveCall) {
                    h264Decoder.resetSession()
                    preRollBuffer.reset()
                    detectorResetRequested.set(true)
                    EarconPlayer.playEndChime()
                    _state.update {
                        it.copy(
                            callPhase = CallPhase.IDLE,
                            hangupSeconds = 0,
                            micRms = 0,
                            liveVideoActive = false,
                            videoTransport = "",
                            postHangupGuardUntilElapsedMs = SystemClock.elapsedRealtime() + POST_HANGUP_GUARD_MS,
                        )
                    }
                    if (_state.value.isPaired && _state.value.linkConnected) {
                        ensurePrewarmedVoiceLink(delayMs = 500L)
                        triggerAvatarSync(delayMs = 1_500L)
                    }
                }
                try {
                    if (screenWl?.isHeld == true) screenWl.release()
                } catch (_: Exception) {
                }
                try {
                    if (wl?.isHeld == true) wl.release()
                } catch (_: Exception) {
                }
            }
        }
        synchronized(callLock) {
            if (activeCallGen == callGen) {
                activeCallJob = launchedJob
            } else {
                launchedJob.cancel()
            }
        }
    }

    private fun wakeDisplayAndBringToFront() {
        val ctx = appContext ?: return
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            @Suppress("DEPRECATION")
            val pulse = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "echomuse:wakeword_wakeup",
            )
            pulse?.acquire(10_000L)
        } catch (_: Exception) {
        }
        try {
            val launch = Intent(ctx, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            ctx.startActivity(launch)
        } catch (_: Exception) {
        }
    }

    fun bargeInCall() {
        val voice = currentVoiceCall
        val video = currentVideoCall
        if (voice == null && video == null) return
        scope.launch {
            try {
                voice?.bargeIn()
                video?.bargeIn()
            } catch (_: Exception) {
            }
        }
    }

    fun hangupCall(reason: String = "user_hangup") {
        soundPlayer?.stop()
        var jobToCancel: Job? = null
        var voiceToStop: RealtimeVoiceCall? = null
        var videoToStop: RealtimeVideoCall? = null
        var trackToRelease: AndroidPcm24kTrack? = null
        var wasActive = false
        val guardUntil = SystemClock.elapsedRealtime() + POST_HANGUP_GUARD_MS

        synchronized(callLock) {
            if (activeCallGen != 0L || _state.value.callPhase != CallPhase.IDLE) {
                wasActive = true
                activeCallGen = 0L
                activeCallOwnerKey = ""
                jobToCancel = activeCallJob
                activeCallJob = null
                voiceToStop = currentVoiceCall
                currentVoiceCall = null
                videoToStop = currentVideoCall
                currentVideoCall = null
                trackToRelease = activeCallTrack
                activeCallTrack = null
            }
        }

        preRollBuffer.reset()
        detectorResetRequested.set(true)
        h264Decoder.resetSession()

        _state.update {
            it.copy(
                callPhase = CallPhase.IDLE,
                hangupSeconds = 0,
                micRms = 0,
                liveVideoActive = false,
                videoTransport = "",
                postHangupGuardUntilElapsedMs = guardUntil,
            )
        }

        if (wasActive) {
            EarconPlayer.playEndChime()
        }

        val tr = trackToRelease
        if (tr != null) {
            scope.launch {
                try {
                    tr.release()
                } catch (_: Exception) {
                }
            }
        }
        voiceToStop?.requestHangup(reason)
        videoToStop?.requestHangup(reason)
        jobToCancel?.cancel()

        if (wasActive && _state.value.isPaired && _state.value.linkConnected) {
            ensurePrewarmedVoiceLink(delayMs = 700L)
            triggerAvatarSync(delayMs = 1_500L)
        }
    }

    private fun clearPendingEndCalls() {
        synchronized(pendingEndCallsLock) {
            pendingEndCalls.clear()
        }
    }

    internal fun enqueuePendingEndCall(
        ownerKey: String,
        callId: String,
        bodyBytes: ByteArray,
        autoFlush: Boolean = true,
    ) {
        if (ownerKey.isEmpty()) return
        val st = store
        if (st != null && !st.pairingMatchesOwner(ownerKey)) return
        val now = SystemClock.elapsedRealtime()
        val queued = synchronized(pendingEndCallsLock) {
            if (st != null && !st.pairingMatchesOwner(ownerKey)) {
                pendingEndCalls.removeIf { it.ownerKey != (st.loadPairing()?.ownerKey() ?: "") }
                false
            } else {
                pendingEndCalls.removeIf {
                    now - it.createdAtElapsedMs > PENDING_END_CALL_TTL_MS ||
                        it.ownerKey != ownerKey ||
                        it.callId == callId
                }
                while (pendingEndCalls.size >= 4) {
                    pendingEndCalls.removeFirst()
                }
                pendingEndCalls.addLast(
                    PendingEndCall(
                        ownerKey = ownerKey,
                        callId = callId,
                        bodyBytes = bodyBytes,
                        createdAtElapsedMs = now,
                    )
                )
                true
            }
        }
        if (!queued) return
        Log.w(TAG, "Queued fallback /voice/end-call cleanup for call_id=$callId")
        if (autoFlush) {
            scope.launch {
                flushPendingEndCalls(ownerKey)
            }
        }
    }

    internal suspend fun flushPendingEndCalls(
        ownerKey: String,
        onBeforeSnapshotLockForTest: (() -> Unit)? = null,
        requestTimeoutMs: Long = 5_000L,
    ) = endCallFlushMutex.withLock {
        if (ownerKey.isEmpty()) return@withLock
        val st = store
        if (st != null && !st.pairingMatchesOwner(ownerKey)) {
            synchronized(pendingEndCallsLock) { prunePendingEndCallsLocked() }
            return@withLock
        }
        val link = activeControlLink.get() ?: return@withLock
        if (link.ownerKey != ownerKey) return@withLock
        val ctrlSession = link.session
        if (!ctrlSession.isReadyAndOpen) return@withLock
        onBeforeSnapshotLockForTest?.invoke()
        val now = SystemClock.elapsedRealtime()
        val snapshot = synchronized(pendingEndCallsLock) {
            val liveOwner = prunePendingEndCallsLocked(now)
            if (st != null && liveOwner != ownerKey) {
                emptyList()
            } else {
                pendingEndCalls.filter { it.ownerKey == ownerKey }
            }
        }
        for (item in snapshot) {
            if (item.ownerKey != link.ownerKey) continue
            if (st != null && !st.pairingMatchesOwner(ownerKey)) break
            if (activeControlLink.get() !== link || !ctrlSession.isReadyAndOpen) break
            var done = false
            try {
                val (status, resp) = ctrlSession.request(
                    method = "POST",
                    path = "/voice/end-call",
                    body = item.bodyBytes,
                    headers = listOf(NoiseHeader("Content-Type", "application/json")),
                    timeoutMs = requestTimeoutMs,
                )
                if (status in 200..299) {
                    val json = runCatching { JSONObject(String(resp, Charsets.UTF_8)) }.getOrNull()
                    val res = json?.optJSONObject("result")
                    if (json?.optBoolean("ok", false) == true && res?.optBoolean("ok", false) == true) {
                        done = true
                        Log.i(TAG, "Fallback /voice/end-call acknowledged for call_id=${item.callId}")
                    }
                } else if (status in 400..499) {
                    done = true
                }
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Fallback /voice/end-call timed out for call_id=${item.callId}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Fallback /voice/end-call retry failed for call_id=${item.callId}: ${e.message}")
            }
            synchronized(pendingEndCallsLock) {
                prunePendingEndCallsLocked()
                val match = pendingEndCalls.firstOrNull { it.callId == item.callId && it.ownerKey == ownerKey }
                if (match != null) {
                    if (done || match.attempts + 1 >= 3) {
                        pendingEndCalls.remove(match)
                    } else {
                        match.attempts += 1
                    }
                }
            }
        }
    }

    private fun sanitizeDisplayText(raw: String): String =
        buildString(raw.length) {
            for (ch in OptionQuestion.withoutMarkers(raw)) {
                if (ch == '\n' || ch == '\t' || ch.code >= 0x20) append(ch)
            }
        }

    private fun ensureBackgroundLoops() {
        ensureLinkLoop()
        ensureTokenRotationLoop()
        ensureAvatarSyncLoop()
        ensureWeatherLoop()
        ensureWallpaperLoop()
        ensureChatFeedLoop()
        ensureTalkReload()
        if (_state.value.hasMicPermission) {
            ensureAudioLoop()
        }
    }

    private fun ensureAvatarSyncLoop() {
        if (avatarSyncLoopJob?.isActive == true) return
        avatarSyncLoopJob = scope.launch {
            // Interrupt the standby delay on call entry, not on every mic level or phase change.
            state.map { it.callPhase != CallPhase.IDLE }.distinctUntilChanged().collectLatest { inCall ->
                val interval = if (inCall) CALL_AVATAR_SYNC_INTERVAL_MS else AVATAR_SYNC_INTERVAL_MS
                while (isActive) {
                    delay(interval)
                    val current = state.value
                    if (current.isPaired && current.linkConnected) triggerAvatarSync()
                }
            }
        }
    }

    @Synchronized
    private fun triggerAvatarSync(delayMs: Long = 0L) {
        val st = store ?: return
        if (appContext == null) return
        if (avatarSyncJob?.isActive == true) return
        avatarSyncJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val pairing = st.loadPairing() ?: return@launch
            val link = activeControlLink.get() ?: return@launch
            val ownerKey = pairing.ownerKey()
            val session = link.session
            if (link.ownerKey != ownerKey || !session.isReadyAndOpen) return@launch
            avatarSyncOwnerKey = ownerKey
            val synced = AvatarSync.sync(session, st.dir, ownerKey) { updated ->
                if (st.pairingMatchesOwner(ownerKey)) {
                    _state.update { s ->
                        if (s.pairedOwnerKey == ownerKey || s.pairedOwnerKey.isEmpty()) s.copy(avatarAssets = updated) else s
                    }
                }
            }
            if (st.pairingMatchesOwner(ownerKey) && _state.value.avatarAssets != synced) {
                _state.update { s ->
                    if (s.pairedOwnerKey == ownerKey || s.pairedOwnerKey.isEmpty()) s.copy(avatarAssets = synced) else s
                }
            }
        }
    }

    private fun restartLinkLoop(forOwnerKey: String = store?.loadPairing()?.ownerKey() ?: "", clearVmCache: Boolean = false) {
        clearPrewarmedVoiceLink(clearVmCache = clearVmCache)
        val oldStop = linkStopDeferred
        linkStopDeferred = null
        oldStop?.complete(Unit)
        linkLoopJob?.cancel()
        linkLoopJob = null
        activeControlLink.set(null)
        _state.update { s ->
            if (s.isPaired && s.linkConnected) {
                s.copy(
                    linkConnected = false,
                    linkStatusText = "${s.museName} 再接続中...",
                )
            } else {
                s
            }
        }
        activeLinkOwnerKey = forOwnerKey
        ensureLinkLoop()
    }

    private fun cacheVmTarget(
        ownerKey: String,
        vmId: String,
        vmAuthToken: String,
        noiseHost: String,
        apiRoot: String,
    ) {
        cachedVmTarget = CachedVmTarget(
            ownerKey = ownerKey,
            vmId = vmId,
            vmAuthToken = vmAuthToken,
            noiseHost = noiseHost,
            apiRoot = apiRoot,
            cachedAtElapsedMs = SystemClock.elapsedRealtime(),
        )
    }

    private fun clearPrewarmedVoiceLink(clearVmCache: Boolean) {
        synchronized(prewarmLock) {
            prewarmLauncherJob?.cancel()
            prewarmLauncherJob = null
            prewarmedVoiceLink?.let { link ->
                link.stopSignal.complete(Unit)
                link.job.cancel()
            }
            prewarmedVoiceLink = null
            if (clearVmCache) {
                cachedVmTarget = null
            }
        }
    }

    private fun takePrewarmedVoiceLink(ownerKey: String): PrewarmedVoiceLink? {
        synchronized(prewarmLock) {
            prewarmLauncherJob?.cancel()
            prewarmLauncherJob = null
            val existing = prewarmedVoiceLink ?: return null
            prewarmedVoiceLink = null
            val ageMs = SystemClock.elapsedRealtime() - existing.createdAtElapsedMs
            if (existing.target.ownerKey == ownerKey &&
                ageMs < PREWARM_MAX_AGE_MS &&
                existing.session.isReadyAndOpen
            ) {
                return existing
            }
            existing.stopSignal.complete(Unit)
            existing.job.cancel()
            return null
        }
    }

    private fun ensurePrewarmedVoiceLink(delayMs: Long = 0L) {
        val st = store ?: return
        val pairing = st.loadPairing() ?: return
        val target = cachedVmTarget ?: return
        if (isCallActive || !isNetworkOnline()) return
        if (target.ownerKey != pairing.ownerKey()) return

        synchronized(prewarmLock) {
            val existing = prewarmedVoiceLink
            if (existing != null &&
                existing.target.ownerKey == target.ownerKey &&
                existing.target.vmId == target.vmId &&
                existing.job.isActive &&
                (SystemClock.elapsedRealtime() - existing.createdAtElapsedMs) < PREWARM_MAX_AGE_MS
            ) {
                return
            }
            prewarmLauncherJob?.cancel()
            prewarmLauncherJob = scope.launch {
                if (delayMs > 0L) delay(delayMs)
                if (isCallActive || !isNetworkOnline()) return@launch
                val curTarget = cachedVmTarget ?: return@launch
                val curPairing = st.loadPairing() ?: return@launch
                val ownerKey = curPairing.ownerKey()
                if (curTarget.ownerKey != ownerKey) return@launch

                val stopDef = CompletableDeferred<Unit>()
                val candidate = LinkSession(
                    noiseHost = curTarget.noiseHost,
                    vmId = curTarget.vmId,
                    vmAuthToken = curTarget.vmAuthToken,
                    device = buildDeviceDescription(curPairing.nodeId),
                    registerDevice = false,
                    appId = "hatch-web",
                    ownerGuard = { st.pairingMatchesOwner(ownerKey) },
                )
                val startedAt = SystemClock.elapsedRealtime()
                lateinit var holder: PrewarmedVoiceLink
                val runJob = scope.launch(start = CoroutineStart.LAZY) {
                    val outcome = candidate.run(stopDef)
                    var shouldRewarm = false
                    synchronized(prewarmLock) {
                        if (prewarmedVoiceLink === holder) {
                            prewarmedVoiceLink = null
                            shouldRewarm = outcome == LinkOutcome.CLOSED &&
                                _state.value.linkConnected &&
                                !isCallActive &&
                                (SystemClock.elapsedRealtime() - startedAt) >= 15_000L
                        }
                    }
                    if (shouldRewarm) {
                        ensurePrewarmedVoiceLink(delayMs = 5_000L)
                    }
                }
                holder = PrewarmedVoiceLink(
                    target = curTarget,
                    session = candidate,
                    stopSignal = stopDef,
                    job = runJob,
                    createdAtElapsedMs = startedAt,
                )
                synchronized(prewarmLock) {
                    prewarmedVoiceLink?.let { prev ->
                        prev.stopSignal.complete(Unit)
                        prev.job.cancel()
                    }
                    prewarmedVoiceLink = holder
                }
                runJob.start()
                try {
                    candidate.waitTransportReady(20_000L)
                    Log.i(TAG, "Voice Noise session prewarmed in ${SystemClock.elapsedRealtime() - startedAt}ms (vm=${curTarget.vmId})")
                } catch (e: CancellationException) {
                    synchronized(prewarmLock) {
                        if (prewarmedVoiceLink === holder) {
                            prewarmedVoiceLink = null
                        }
                    }
                    stopDef.complete(Unit)
                    runJob.cancel()
                    throw e
                } catch (_: Exception) {
                    synchronized(prewarmLock) {
                        if (prewarmedVoiceLink === holder) {
                            prewarmedVoiceLink = null
                        }
                    }
                    stopDef.complete(Unit)
                    runJob.cancel()
                }
            }
        }
    }

    internal fun handleControlRegistered(
        ownerKey: String,
        pairingUsername: String,
        vmId: String,
        vmAuthToken: String,
        noiseHost: String,
        apiRoot: String,
        session: LinkSession,
        resolvedMuseName: String?,
    ) {
        val st = store
        if (ownerKey.isEmpty() || !session.isReadyAndOpen) return
        if (st != null && !st.pairingMatchesOwner(ownerKey)) return
        val link = activeControlLink.updateAndGet { cur ->
            when {
                cur == null -> OwnedControlSession(ownerKey, session)
                cur.ownerKey == ownerKey && cur.session === session -> cur
                cur.ownerKey == ownerKey && cur.session.isReadyAndOpen && cur.session.sessionSeq > session.sessionSeq -> cur
                else -> OwnedControlSession(ownerKey, session)
            }
        }
        if (link == null || link.session !== session || !session.isReadyAndOpen) {
            if (link?.session === session && !session.isReadyAndOpen) {
                activeControlLink.compareAndSet(link, null)
            }
            return
        }
        if (st != null && !st.pairingMatchesOwner(ownerKey)) {
            activeControlLink.compareAndSet(link, null)
            return
        }
        cacheVmTarget(ownerKey, vmId, vmAuthToken, noiseHost, apiRoot)
        val diskAvatar = if (st != null) {
            val (liveOwner, loaded) = AvatarSync.reconcileAndLoadCache(st.dir) {
                st.loadPairing()?.ownerKey() ?: ""
            }
            if (liveOwner == ownerKey) loaded else return
        } else {
            AvatarAssets()
        }
        val name = resolvedMuseName?.takeIf { it.isNotBlank() } ?: "Muse"
        _state.update { prev ->
            if (activeControlLink.get() !== link || !session.isReadyAndOpen || (st != null && !st.pairingMatchesOwner(ownerKey))) {
                prev
            } else {
                val sameOwner = prev.pairedOwnerKey == ownerKey
                prev.copy(
                    isPaired = true,
                    pairedOwnerKey = ownerKey,
                    pairedUsername = pairingUsername,
                    museName = name,
                    linkConnected = true,
                    linkStatusText = "$name 接続済み",
                    avatarAssets = if (!sameOwner) {
                        diskAvatar
                    } else if (prev.avatarAssets.ownerKey == ownerKey && prev.avatarAssets.hasAnyMedia) {
                        prev.avatarAssets
                    } else {
                        diskAvatar
                    },
                    pinnedNotice = if (sameOwner) prev.pinnedNotice else "",
                card = if (sameOwner) prev.card else null,
                image = if (sameOwner) prev.image else null,
                browser = if (sameOwner) prev.browser else null,
                chatMessages = if (sameOwner) prev.chatMessages else emptyList(),
                unreadMessages = if (sameOwner) prev.unreadMessages else 0,
                approvalPending = sameOwner && prev.approvalPending,
                activity = if (sameOwner) prev.activity else null,
                    callLines = if (sameOwner) prev.callLines else emptyList(),
                talk = if (sameOwner) prev.talk else emptyList(),
                shared = if (sameOwner) prev.shared else emptyList(),
                    errorSeverity = ErrorSeverity.NONE,
                    errorMessage = "",
                )
            }
        }
        val hasPendingEndCalls = synchronized(pendingEndCallsLock) {
            pendingEndCalls.any { it.ownerKey == ownerKey }
        }
        if (hasPendingEndCalls) {
            scope.launch {
                flushPendingEndCalls(ownerKey)
            }
        }
        if (!isCallActive) ensurePrewarmedVoiceLink()
        triggerAvatarSync()
    }

    private fun ensureLinkLoop() {
        if (appContext == null) return
        if (linkLoopJob?.isActive == true) return
        linkLoopJob = scope.launch {
            var backoffMs = 2000L
            val authGate = AuthRejectionGate()
            while (isActive) {
                val st = store
                val pairing = st?.loadPairing()
                if (st == null || pairing == null) {
                    activeLinkOwnerKey = ""
                    _state.update { it.copy(linkConnected = false, linkStatusText = "未ペアリング") }
                    delay(3000L)
                    continue
                }
                val ownerKey = pairing.ownerKey()
                activeLinkOwnerKey = ownerKey
                if (!isNetworkOnline()) {
                    if (st.pairingMatchesOwner(ownerKey)) {
                        _state.update {
                            it.copy(
                                linkConnected = false,
                                linkStatusText = "Wi-Fi未接続",
                                errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                errorMessage = "Wi-Fiが切断されています",
                            )
                        }
                    }
                    delay(4000L)
                    continue
                }

                val apiRoot = ServerHosts.apiRoot(pairing.apiUrlV2)
                val (vms, status) = MuseApi.fetchVmsWithStatus(pairing.accessToken, apiRoot)
                if (!isActive || !st.pairingMatchesOwner(ownerKey)) continue
                if (authGate.onFetchStatus(ownerKey, status)) {
                    val rotResult = rotateDeviceTokenWithStatus(pairing)
                    val waitMs = authGate.delayAfterRefreshMs(ownerKey, rotResult.first, rotResult.second)
                    if (isActive && waitMs > 0L && st.pairingMatchesOwner(ownerKey)) {
                        _state.update {
                            it.copy(
                                linkConnected = false,
                                linkStatusText = "認証更新待機中",
                                errorSeverity = ErrorSeverity.NETWORK_WARNING,
                                errorMessage = if (rotResult.first) {
                                    "サーバーでトークンが拒否されました。しばらくして再試行します。"
                                } else {
                                    "トークン更新に一時失敗しました。再試行します。"
                                },
                            )
                        }
                        delay(waitMs)
                    }
                    continue
                }
                val chosen = MuseApi.selectVm(vms, pairing.preferredVmId)
                val vmId = chosen?.let { MuseApi.vmSessionId(it) } ?: ""
                if (chosen == null || vmId.isEmpty()) {
                    if (st.pairingMatchesOwner(ownerKey)) {
                        _state.update { it.copy(linkConnected = false, linkStatusText = "VM取得待機中") }
                    }
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
                    continue
                }

                val stopDef = CompletableDeferred<Unit>()
                linkStopDeferred = stopDef
                val noiseHost = ServerHosts.noiseHost(pairing.noiseHost)
                val sessionStartMs = SystemClock.elapsedRealtime()
                lateinit var session: LinkSession
                session = LinkSession(
                    noiseHost = noiseHost,
                    vmId = vmId,
                    vmAuthToken = chosen.vmAuthToken,
                    device = buildDeviceDescription(pairing.nodeId),
                    registerDevice = true,
                    ownerGuard = { st.pairingMatchesOwner(ownerKey) },
                    onRegistered = { resolvedMuseName ->
                        handleControlRegistered(
                            ownerKey = ownerKey,
                            pairingUsername = pairing.username,
                            vmId = vmId,
                            vmAuthToken = chosen.vmAuthToken,
                            noiseHost = noiseHost,
                            apiRoot = apiRoot,
                            session = session,
                            resolvedMuseName = resolvedMuseName,
                        )
                    },
                    onCommand = { cmdName, params ->
                        if (!st.pairingMatchesOwner(ownerKey)) {
                            JSONObject().put("ok", false).put("error", "unpaired")
                        } else {
                            val started = SystemClock.elapsedRealtime()
                            executeDeviceCommand(cmdName, params, ownerKey).also {
                                val result = if (it.optBoolean("ok")) "ok" else it.optString("error")
                                Log.i(TAG, "command $cmdName -> $result (${SystemClock.elapsedRealtime() - started} ms)")
                            }
                        }
                    },
                )

                val outcome = runControlSession(ownerKey, session, stopDef)
                Log.i(TAG, "link ended: $outcome after ${(SystemClock.elapsedRealtime() - sessionStartMs) / 1000} s")
                if (!isActive) break
                if (!st.pairingMatchesOwner(ownerKey)) continue

                when (outcome) {
                    LinkOutcome.UNPAIRED -> {
                        if (st.unpairIfOwner(ownerKey)) {
                            handleAuthUnpaired("remote_unpair", "Muse側からペアリングが解除されました")
                        }
                    }
                    LinkOutcome.UNREACHABLE -> {
                        wakeGate.request(ownerKey, vmId) {
                            val current = st.loadPairing()?.takeIf { it.ownerKey() == ownerKey } ?: return@request null
                            MuseApi.wakeVm(current.accessToken, vmId, ServerHosts.apiRoot(current.apiUrlV2))
                                .also { Log.i(TAG, "asked Muse's computer to wake: ${it?.status}") }
                        }
                        delay(5000L)
                    }
                    LinkOutcome.STOPPED -> delay(500L)
                    else -> {
                        val livedMs = SystemClock.elapsedRealtime() - sessionStartMs
                        backoffMs = if (livedMs >= 30_000L) 1500L else (backoffMs * 2).coerceAtMost(60_000L)
                        delay(backoffMs)
                    }
                }
            }
        }
    }

    private fun ensureTokenRotationLoop() {
        if (tokenRotateJob?.isActive == true) return
        tokenRotateJob = scope.launch {
            while (isActive) {
                delay(60_000L)
                val pairing = store?.loadPairing() ?: continue
                val ageSec = (System.currentTimeMillis() / 1000L) - pairing.accessTokenSavedAt
                if (ageSec >= 3 * 3600L && isNetworkOnline()) {
                    rotateDeviceTokenWithStatus(pairing)
                }
            }
        }
    }

    private val wakeGate = WakeGate(SystemClock::elapsedRealtime)
    private val rotationGate = RotationGate(SystemClock::elapsedRealtime)

    internal suspend fun runControlSession(
        ownerKey: String,
        session: LinkSession,
        stopDef: CompletableDeferred<Unit>,
    ): LinkOutcome {
        val st = store
        val outcome = try {
            session.run(stopDef)
        } finally {
            activeControlLink.updateAndGet { cur ->
                if (cur != null && (cur.session === session || !cur.session.isReadyAndOpen)) null else cur
            }
        }
        if (!currentCoroutineContext().isActive) return outcome
        if (st != null && !st.pairingMatchesOwner(ownerKey)) return outcome
        _state.update { s ->
            if (hasLiveControlSession(ownerKey)) s
            else s.copy(
                linkConnected = false,
                linkStatusText = if (s.isPaired) "${s.museName} 再接続中..." else "未ペアリング",
            )
        }
        return outcome
    }

    internal fun handleAuthUnpaired(hangupReason: String, message: String) {
        val st = store
        val stillPaired = st?.loadPairing() != null
        if (!stillPaired) {
            stopBlePairing()
            linkStopDeferred?.complete(Unit)
            activeControlLink.set(null)
            if (st != null) {
                synchronized(pendingEndCallsLock) { prunePendingEndCallsLocked() }
                AvatarSync.reconcileAndLoadCache(st.dir) { st.loadPairing()?.ownerKey() ?: "" }
            } else {
                clearPendingEndCalls()
                appContext?.let { AvatarSync.clearCache(File(it.filesDir, "musegadget")) }
            }
            clearPrewarmedVoiceLink(clearVmCache = true)
            avatarSyncJob?.cancel()
            avatarSyncJob = null
            avatarSyncOwnerKey = ""
            hangupCall(hangupReason)
        }
        refreshStateFromDisk()
        _state.update { s ->
            if (s.isPaired || st?.loadPairing() != null) s else s.copy(
                pairedOwnerKey = "",
                pairedUsername = "",
                linkConnected = false,
                linkStatusText = "未ペアリング",
                avatarAssets = AvatarAssets(),
                museName = "Muse",
                pinnedNotice = "",
                card = null,
                image = null,
                browser = null,
                chatMessages = emptyList(),
                unreadMessages = 0,
                approvalPending = false,
                activity = null,
                callLines = emptyList(),
                composing = false,
                talk = emptyList(),
                shared = emptyList(),
                setupOverrideStep = if (s.hasSdkToken) 2 else 1,
                errorSeverity = ErrorSeverity.AUTH_REQUIRED,
                pairingStatusText = message,
                errorMessage = message,
            )
        }
    }

    private suspend fun rotateDeviceTokenWithStatus(pairing: SavedPairing): Pair<Boolean, Int?> =
        rotationGate.run(pairing.refreshToken) {
            val st = store ?: return@run false to null
            val result = st.rotate(pairing) {
                MuseApi.refreshDeviceToken(
                    refreshToken = pairing.refreshToken,
                    deviceId = pairing.nodeId,
                    apiRoot = ServerHosts.apiRoot(pairing.apiUrlV2),
                    sdkToken = try { st.loadSdkToken() } catch (_: Exception) { null },
                )
            }
            if (result.first || result.second == 401) clearPrewarmedVoiceLink(clearVmCache = true)
            if (result.second == 401 && st.loadPairing() == null) {
                handleAuthUnpaired("refresh_rejected", "デバイストークンが拒否されました。再ペアリングしてください。")
            }
            result
        }

    private fun buildDeviceDescription(nodeId: String): DeviceDescription {
        val healthCmd = JSONObject()
            .put("description", "Report uptime, free memory, Wi-Fi state, and Hey Muse wake-word status on Echo Show 5.")
            .put("required", JSONObject())
            .put("optional", JSONObject())
        val cardCmd = JSONObject()
            .put("description", "Show or clear a short text note on the Echo Show 5 ambient standby display.")
            .put("required", JSONObject().put("text", JSONObject().put("type", "string").put("description", "Note text to pin on screen, or empty string to clear.")))
            .put("optional", JSONObject())
        return DeviceDescription(
            nodeId = nodeId,
            displayName = "Echo Show 5",
            version = MuseApi.APP_VERSION,
            modelId = "echo-show-5-cronos",
            modelName = "Amazon Echo Show 5 2nd Gen",
            guide = DEVICE_GUIDE_MD,
            commands = mapOf(
                "device.health" to healthCmd,
                "display.card" to cardCmd,
            ) + AppSkills.specs(),
        )
    }

    internal fun executeDeviceCommand(
        name: String,
        params: JSONObject,
        ownerKey: String? = null,
        onBeforeStateUpdateForTest: (() -> Unit)? = null,
    ): JSONObject {
        return when (name) {
            "device.health" -> {
                val rt = Runtime.getRuntime()
                val s = _state.value
                val payload = JSONObject()
                    .put("uptime_seconds", SystemClock.elapsedRealtime() / 1000L)
                    .put("jvm_used_mb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024))
                    .put("wake_word_enabled", s.wakeWordEnabled)
                    .put("wake_listening_active", s.wakeListeningActive)
                    .put("hardware_mic_muted", s.hardwareMicMuted)
                JSONObject().put("ok", true).put("payload", payload)
            }
            "display.card" -> {
                val st = store
                if (ownerKey != null && st != null && !st.pairingMatchesOwner(ownerKey)) {
                    return JSONObject().put("ok", false).put("error", "unpaired")
                }
                val text = sanitizeDisplayText(params.optString("text", "")).trim().take(200)
                onBeforeStateUpdateForTest?.invoke()
                var accepted = true
                _state.update { prev ->
                    val ownerValid = ownerKey == null ||
                        ((st == null || st.pairingMatchesOwner(ownerKey)) &&
                            (prev.pairedOwnerKey == ownerKey || (st == null && prev.pairedOwnerKey.isEmpty())))
                    if (!ownerValid) {
                        accepted = false
                        prev
                    } else {
                        prev.copy(pinnedNotice = text)
                    }
                }
                if (!accepted) {
                    JSONObject().put("ok", false).put("error", "unpaired")
                } else {
                    JSONObject().put("ok", true).put("payload", JSONObject().put("pinned", text))
                }
            }
            in AppSkills.names -> {
                if (ownerKey != null && store?.pairingMatchesOwner(ownerKey) == false) {
                    return JSONObject().put("ok", false).put("error", "unpaired")
                }
                val executor = appSkillExecutor()
                    ?: return JSONObject().put("ok", false).put("error", "failed: service not ready")
                executor.run(name, params)
            }
            else -> JSONObject().put("ok", false).put("error", "unknown command: $name")
        }
    }

    @Volatile
    private var skillExecutor: AppSkillExecutor? = null

    private fun appSkillExecutor(): AppSkillExecutor? {
        skillExecutor?.let { return it }
        val ctx = appContext ?: return null
        return synchronized(this) {
            skillExecutor ?: AppSkillExecutor(ctx, skillHost)
                .also { skillExecutor = it }
        }
    }

    private fun restartAudioLoop() {
        val prev = audioLoopJob
        audioLoopJob = null
        ensureAudioLoop(waitForPrevious = prev)
    }

    private fun ensureAudioLoop(waitForPrevious: Job? = null) {
        if (audioLoopJob?.isActive == true) return
        audioLoopJob = scope.launch {
            if (waitForPrevious != null) {
                try {
                    waitForPrevious.cancelAndJoin()
                } catch (_: Exception) {
                }
            }
            while (isActive) {
                if (!_state.value.hasMicPermission) {
                    _state.update { it.copy(wakeListeningActive = false) }
                    delay(2000L)
                    continue
                }
                var record: AudioRecord? = null
                var detector: WakeWordDetector? = null
                try {
                    val sensitivity = _state.value.wakeSensitivity
                    detector = WakeWordDetector(sensitivity)
                    record = AndroidMic24kCapture().openRecord()
                    record.startRecording()

                    val frameShorts = ShortArray(RealtimeVoiceCall.FRAME_SAMPLES) // 960 samples @ 24 kHz = 40 ms
                    var zeroFrames = 0
                    var consecutiveReadErrors = 0

                    while (isActive && _state.value.hasMicPermission) {
                        var readTotal = 0
                        var readErr = 0
                        while (readTotal < frameShorts.size && isActive) {
                            val n = record.read(frameShorts, readTotal, frameShorts.size - readTotal)
                            if (n < 0) {
                                readErr = n
                                break
                            }
                            if (n == 0) {
                                delay(10L)
                                break
                            }
                            readTotal += n
                        }
                        if (readErr < 0) {
                            consecutiveReadErrors += 1
                            if (consecutiveReadErrors >= 5 || readErr == AudioRecord.ERROR_DEAD_OBJECT) {
                                throw IllegalStateException("AudioRecord read failed ($readErr)")
                            }
                            delay(20L)
                            continue
                        }
                        consecutiveReadErrors = 0
                        if (readTotal <= 0) continue

                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (AndroidMic24kCapture.isPureDigitalSilence(frameShorts, readTotal)) {
                            zeroFrames = (zeroFrames + 1).coerceAtMost(1000)
                        } else {
                            zeroFrames = 0
                        }
                        val hwMuted = zeroFrames >= 15 // >= 0.6s pure zero samples from privacy FPGA gate

                        val callActive = isCallActive
                        if (callActive) {
                            // Muse must not hear the sound it plays as the user's voice.
                            val pcmBytes = testSpeech?.let { it.poll() ?: ByteArray(readTotal * 2) } ?: if (soundPlayer?.isPlaying == true || (musicCallGen != 0L && musicCallGen == activeCallGen)) ByteArray(readTotal * 2)
                                else AndroidMic24kCapture.shortsToLittleEndianBytes(frameShorts, readTotal)
                            preRollBuffer.pushFrame(pcmBytes, nowElapsed)
                        }

                        if (detectorResetRequested.compareAndSet(true, false)) {
                            detector.reset()
                        }

                        val inCooldown = nowElapsed < _state.value.postHangupGuardUntilElapsedMs
                        val curState = _state.value
                        voiceNote?.let { note ->
                            val progress = if (hwMuted) VoiceNote.Progress.NOTHING_HEARD else note.feed(frameShorts, readTotal)
                            if (progress != VoiceNote.Progress.LISTENING) finishVoiceNote(note, progress)
                        }
                        val shouldDetect = !callActive &&
                            voiceNote == null &&
                            !inCooldown &&
                            curState.wakeWordEnabled &&
                            curState.isPaired &&
                            curState.effectiveStage == ScreenStage.STANDBY &&
                            !hwMuted

                        var woke = false
                        if (shouldDetect) {
                            woke = detector.feed24k(frameShorts, readTotal)
                        }

                        val cur = _state.value
                        if (woke || cur.wakeListeningActive != shouldDetect || cur.hardwareMicMuted != hwMuted) {
                            val score = if (woke) detector.takePeakScore() else 0f
                            _state.update { s ->
                                s.copy(
                                    wakeListeningActive = shouldDetect,
                                    hardwareMicMuted = hwMuted,
                                    lastWakeScore = if (score > 0f) score else s.lastWakeScore,
                                )
                            }
                        }

                        if (woke && !isCallActive) {
                            detector.reset()
                            startVoiceCall()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Audio capture loop restarting after error: ${e.message}")
                    _state.update { it.copy(wakeListeningActive = false) }
                    delay(1500L)
                } finally {
                    try {
                        record?.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        record?.release()
                    } catch (_: Exception) {
                    }
                    try {
                        detector?.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun isNetworkOnline(): Boolean {
        val ctx = appContext ?: return false
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

class EchoMuseService : Service() {
    companion object {
        const val CHANNEL_ID = "echomuse_resident"
        const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            // From Android 14 on, a microphone service without the permission ends the app. MainActivity asks, then starts it.
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val intent = Intent(context, EchoMuseService::class.java)
            context.startForegroundService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (e: SecurityException) { // Android started it again by itself, with nothing on the screen
            Log.w("EchoMuse", "the service may not use the microphone now, opening the screen", e)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            stopSelf()
        }
        EchoMuseRuntime.initialize(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        EchoMuseRuntime.initialize(this)
        EchoMuseRuntime.refreshPermissions()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Echo Muse 常駐サービス",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Hey Muse ウェイクワード待受と Muse 接続を維持します"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Echo Muse")
            .setContentText("Muse スマートディスプレイ待受中")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}

class AdminCommandReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SET_TOKEN = "jp.nuits.echomuse.ACTION_SET_TOKEN"
        const val ACTION_START_PAIRING = "jp.nuits.echomuse.ACTION_START_PAIRING"
        const val ACTION_STOP_PAIRING = "jp.nuits.echomuse.ACTION_STOP_PAIRING"
        const val ACTION_START_CALL = "jp.nuits.echomuse.ACTION_START_CALL"
        const val ACTION_HANGUP = "jp.nuits.echomuse.ACTION_HANGUP"
        const val ACTION_RUN_SKILL = "jp.nuits.echomuse.ACTION_RUN_SKILL"
        const val ACTION_TOGGLE_WAKEWORD = "jp.nuits.echomuse.ACTION_TOGGLE_WAKEWORD"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent?.action ?: return
        EchoMuseRuntime.initialize(context)
        when (act) {
            ACTION_SET_TOKEN -> {
                val tok = intent.getStringExtra("token") ?: ""
                val res = EchoMuseRuntime.setSdkToken(tok)
                resultCode = if (res.isSuccess) 0 else 1
                resultData = if (res.isSuccess) {
                    "OK: ${EchoMuseRuntime.state.value.sdkTokenFingerprint}"
                } else {
                    "ERROR: ${res.exceptionOrNull()?.message}"
                }
            }
            ACTION_START_PAIRING -> {
                EchoMuseRuntime.openSetupStep(2)
                EchoMuseRuntime.startBlePairing()
                resultCode = 0
                resultData = "OK: BLE advertising as ${EchoMuseRuntime.state.value.bleName}"
            }
            ACTION_STOP_PAIRING -> {
                EchoMuseRuntime.stopBlePairing()
                resultCode = 0
                resultData = "OK: stopped"
            }
            ACTION_START_CALL -> {
                EchoMuseRuntime.startVoiceCall()
                resultCode = 0
                resultData = "OK: starting call"
            }
            ACTION_HANGUP -> {
                EchoMuseRuntime.hangupCall()
                resultCode = 0
                resultData = "OK: hangup"
            }
            ACTION_TOGGLE_WAKEWORD -> {
                val next = !EchoMuseRuntime.state.value.wakeWordEnabled
                EchoMuseRuntime.setWakeWordEnabled(next)
                resultCode = 0
                resultData = "OK: wakeWordEnabled=$next"
            }
            ACTION_RUN_SKILL -> {
                EchoMuseRuntime.runSkillFromAdmin(
                    intent.getStringExtra("name").orEmpty(), intent.getStringExtra("params") ?: "{}",
                )
                resultCode = 0
                resultData = "OK: see logcat tag EchoMuse"
            }
            "jp.nuits.echomuse.ACTION_PREVIEW_UI" -> {
                val mode = intent.getStringExtra("mode") ?: "reset"
                EchoMuseRuntime.applyUiPreview(mode)
                resultCode = 0
                resultData = "OK: preview=$mode"
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            // From Android 14 on, the microphone service may only start behind a visible screen: MainActivity starts it.
            if (android.os.Build.VERSION.SDK_INT < 34) EchoMuseService.start(context)
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Log.w("EchoMuse", "could not open the screen after the start", e)
            }
        }
    }
}
