package jp.nuits.echomuse.ui

import android.Manifest
import jp.nuits.echomuse.R
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.widget.ProgressBar
import android.content.res.ColorStateList
import jp.nuits.echomuse.service.ShownImage
import jp.nuits.echomuse.protocol.BrowserTask
import jp.nuits.echomuse.protocol.TalkRow
import jp.nuits.echomuse.protocol.SharedItem
import jp.nuits.echomuse.protocol.MessageLog
import jp.nuits.echomuse.protocol.SharedEntry
import jp.nuits.echomuse.protocol.TalkLog
import jp.nuits.echomuse.protocol.TalkLine
import jp.nuits.echomuse.protocol.ChatMessage
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import kotlin.math.roundToInt
import kotlin.random.Random
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import jp.nuits.echomuse.protocol.MuseActivity
import jp.nuits.echomuse.protocol.AvatarAssets
import jp.nuits.echomuse.protocol.AvatarSync
import jp.nuits.echomuse.protocol.GadgetStateStore
import jp.nuits.echomuse.service.CallPhase
import jp.nuits.echomuse.service.CallVoice
import jp.nuits.echomuse.service.EchoMuseRuntime
import jp.nuits.echomuse.service.EchoMuseService
import jp.nuits.echomuse.service.EchoMuseUiState
import jp.nuits.echomuse.service.ErrorSeverity
import jp.nuits.echomuse.service.ScreenStage
import jp.nuits.echomuse.service.VoiceNoteState
import jp.nuits.echomuse.skills.CardKind
import jp.nuits.echomuse.skills.DisplayCard
import jp.nuits.echomuse.skills.InfoCards
import jp.nuits.echomuse.wakeword.WakeSensitivity
import jp.nuits.echomuse.weather.Almanac
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

class PerimeterFrameView(context: android.content.Context) : View(context) {
    enum class SignalMode {
        OFF,
        CONNECTING,
        LISTENING,
        THINKING,
        SPEAKING,
        WARNING,
        ERROR,
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val strokeWidthPx = dp(9f)
    private var mode: SignalMode = SignalMode.OFF
    private var dimFactor: Float = 1f
    private var countdownEnd = 0L
    private val border = Path()
    private val remainingBorder = Path()
    private val measure = PathMeasure()
    private var phaseStartMs = System.currentTimeMillis()

    fun setCountdown(seconds: Int) {
        if (seconds == 0 && countdownEnd == 0L) return
        if (seconds > 0 && countdownEnd != 0L) return
        countdownEnd = if (seconds == 0) 0L else android.os.SystemClock.uptimeMillis() + seconds * 1000L
        invalidate()
    }

    fun setSignal(newMode: SignalMode, nightDim: Boolean) {
        val changed = mode != newMode || dimFactor != (if (nightDim) 0.55f else 1f)
        mode = newMode
        dimFactor = if (nightDim) 0.55f else 1f
        if (changed) {
            phaseStartMs = System.currentTimeMillis()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mode == SignalMode.OFF) return

        val now = System.currentTimeMillis()
        val t = (now - phaseStartMs) / 1000.0
        val half = strokeWidthPx / 2f
        rect.set(half, half, width - half, height - half)

        val baseColor = when (mode) {
            SignalMode.OFF -> return
            SignalMode.CONNECTING -> 0xFF38BDF8.toInt() // Sky Blue
            SignalMode.LISTENING -> 0xFF00D4FF.toInt() // Bright Cyan
            SignalMode.THINKING -> 0xFFA78BFA.toInt() // Violet
            SignalMode.SPEAKING -> 0xFF34D399.toInt() // Emerald
            SignalMode.WARNING -> 0xFFF59E0B.toInt() // Amber
            SignalMode.ERROR -> 0xFFEF4444.toInt() // Coral Red
        }

        val pulse = when (mode) {
            SignalMode.CONNECTING -> (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 2 * PI / 1.4))).toFloat()
            SignalMode.SPEAKING -> (0.65 + 0.35 * (0.5 + 0.5 * sin(t * 2 * PI / 0.9))).toFloat()
            SignalMode.THINKING -> 0.55f
            else -> 0.95f
        }
        val alpha = (255 * pulse * dimFactor).toInt().coerceIn(40, 255)
        strokePaint.strokeWidth = strokeWidthPx
        strokePaint.color = (baseColor and 0x00FFFFFF) or (alpha shl 24)
        if (countdownEnd != 0L && mode == SignalMode.LISTENING) {
            val fraction = ((countdownEnd - android.os.SystemClock.uptimeMillis()) / 5000f).coerceIn(0f, 1f)
            border.rewind()
            border.addRoundRect(rect, dp(10f), dp(10f), Path.Direction.CW)
            measure.setPath(border, true)
            remainingBorder.rewind()
            measure.getSegment(0f, measure.length * fraction, remainingBorder, true)
            strokePaint.color = 0x40FFD38A
            canvas.drawPath(border, strokePaint)
            strokePaint.color = 0xFFFFD38A.toInt()
            canvas.drawPath(remainingBorder, strokePaint)
            if (fraction > 0f) postInvalidateDelayed(33L)
            return
        }
        canvas.drawRoundRect(rect, dp(10f), dp(10f), strokePaint)

        if (mode == SignalMode.THINKING) {
            val cycle = ((t % 1.2) / 1.2).toFloat()
            val pos = if (cycle < 0.5f) cycle * 2f else (1f - cycle) * 2f
            val bandW = width * 0.28f
            val left = pos * (width - bandW)
            sweepPaint.color = (0xFFC4B5FD.toInt() and 0x00FFFFFF) or ((240 * dimFactor).toInt() shl 24)
            canvas.drawRoundRect(left, 0f, left + bandW, strokeWidthPx * 1.15f, dp(4f), dp(4f), sweepPaint)
        }

        if (mode == SignalMode.CONNECTING || mode == SignalMode.THINKING || mode == SignalMode.SPEAKING) {
            postInvalidateDelayed(33L)
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class StageVisualizerView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var phase: CallPhase = CallPhase.LISTENING
    private var smoothedLevel = 0.15f

    fun updateState(callPhase: CallPhase, micRms: Int) {
        phase = callPhase
        val norm = (micRms / 1800f).coerceIn(0.08f, 1.0f)
        smoothedLevel = smoothedLevel * 0.55f + norm * 0.45f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val t = System.currentTimeMillis() / 1000.0

        when (phase) {
            CallPhase.LISTENING -> {
                paint.color = Color.WHITE
                val barW = dp(9f)
                val gap = dp(9f)
                val maxH = dp(112f).coerceAtMost(height * 0.78f)
                val minH = dp(22f)
                val weights = floatArrayOf(0.55f, 0.85f, 1.0f, 0.82f, 0.52f)
                val totalW = weights.size * barW + (weights.size - 1) * gap
                var x = cx - totalW / 2f
                for (i in weights.indices) {
                    val wave = (0.85 + 0.15 * sin(t * 7.0 + i * 0.9)).toFloat()
                    val h = (minH + (maxH - minH) * smoothedLevel * weights[i] * wave).coerceIn(minH, maxH)
                    canvas.drawRoundRect(x, cy - h / 2f, x + barW, cy + h / 2f, barW / 2f, barW / 2f, paint)
                    x += barW + gap
                }
                postInvalidateDelayed(40L)
            }
            CallPhase.THINKING -> {
                val r = dp(12f)
                val gap = dp(34f)
                for (i in -1..1) {
                    val pulse = (0.35 + 0.65 * (0.5 + 0.5 * sin(t * 5.0 - i * 0.85))).toFloat()
                    val alpha = (255 * pulse).toInt().coerceIn(60, 255)
                    paint.color = (0xFFA78BFA.toInt() and 0x00FFFFFF) or (alpha shl 24)
                    val radius = r * (0.8f + 0.3f * pulse)
                    canvas.drawCircle(cx + i * gap, cy, radius, paint)
                }
                postInvalidateDelayed(40L)
            }
            else -> {
                val r = dp(24f)
                val pulse = (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 4.0))).toFloat()
                paint.color = (0xFF38BDF8.toInt() and 0x00FFFFFF) or ((220 * pulse).toInt() shl 24)
                canvas.drawCircle(cx, cy, r * (0.85f + 0.2f * pulse), paint)
                postInvalidateDelayed(40L)
            }
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class MainActivity : Activity() {
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clockJob: Job? = null

    private lateinit var rootFrame: FrameLayout
    private lateinit var perimeterView: PerimeterFrameView
    private lateinit var dimScrimView: View
    private lateinit var nightView: TextView
    private lateinit var cardPanel: LinearLayout
    private lateinit var weatherView: WeatherView
    private lateinit var calmView: View
    private lateinit var roomView: RoomView
    private var cardClock: TextView? = null
    private var cardCountdown: TextView? = null
    private lateinit var wallpaper: WallpaperFader
    private lateinit var nowPlayingPanel: FrameLayout
    private var columnSpread: Boolean? = null
    private lateinit var nowPlayingArt: ImageView
    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingArtist: TextView
    private lateinit var nowPlayingToggle: TextView
    private val nowPlaying by lazy { NowPlayingSource(this, ::renderNowPlaying) }
    private lateinit var linkStatusView: TextView
    private lateinit var messageView: TextView
    private lateinit var messageScroll: ScrollView
    private lateinit var imagePanel: FrameLayout
    private lateinit var documentPanel: FrameLayout
    private lateinit var documentView: DocumentView
    private lateinit var documentPage: TextView
    private lateinit var documentZoom: TextView
    private lateinit var documentPdf: View
    private var renderedImage: ShownImage? = null
    private lateinit var browserPanel: LinearLayout
    private lateinit var browserSpinner: ProgressBar
    private lateinit var browserOpen: TextView
    private lateinit var browserText: TextView
    private lateinit var imageView: PictureView
    private lateinit var imageClose: View
    private lateinit var imageZoom: TextView
    private lateinit var imageCaption: TextView
    private lateinit var messageBadge: TextView
    private var lastStandby: EchoMuseUiState? = null
    private var stretchUntil = 0L
    private var nextStretch = 0L
    private var celebrating = false
    private var wantedCallClip: File? = null
    private var wantedCallClipAt = 0L
    private var renderedCardId: Long? = null

    // Mode containers
    private lateinit var standbyContainer: FrameLayout
    private lateinit var callContainer: FrameLayout
    private lateinit var setupContainer: FrameLayout
    private lateinit var settingsOverlay: FrameLayout

    // Standby views
    private lateinit var micState: TextView
    private lateinit var talk: TextView
    private lateinit var noteButton: TextView
    private lateinit var walk: StandbyMotion
    private lateinit var clockTextView: TextView
    private lateinit var almanacView: TextView
    private lateinit var dateTextView: TextView
    private lateinit var pinnedNoticeView: TextView
    private lateinit var standbyNightBtn: TextView
    private lateinit var roomBtn: TextView
    private lateinit var standbyPrimaryCard: FrameLayout
    private lateinit var standbyAvatarImage: ImageView
    private lateinit var standbyAvatarVideo: TextureView
    private lateinit var idleActView: IdleActView
    private lateinit var standbyPrimaryTitle: TextView

    private lateinit var callStatus: CallStatusView
    private lateinit var callLiveVideoView: TextureView
    private lateinit var callAvatarImage: ImageView
    private lateinit var stageVisualizer: StageVisualizerView
    private lateinit var captionScrollView: ScrollView
    private lateinit var callApproval: TextView
    private lateinit var pastTalk: LinearLayout
    private lateinit var currentTalk: LinearLayout
    private lateinit var jumpLatestBtn: TextView
    private lateinit var bargeInBtn: TextView
    private lateinit var callName: TextView
    private lateinit var voiceButton: TextView
    private lateinit var voiceOptions: List<TextView>

    // Avatar & live H.264 media state
    private var loadedStillKey: String? = null
    private var loadedStillBitmap: Bitmap? = null
    private lateinit var callAvatarVideo: TextureView
    private var clipPlayer: MediaPlayer? = null
    private var clipTarget: TextureView? = null
    private var playingClip: File? = null
    private var playingAssets: AvatarAssets? = null
    private var resumed = false
    private var callLiveSurface: Surface? = null
    private var lastLiveVideoW: Int = 0
    private var lastLiveVideoH: Int = 0

    // Setup views
    private lateinit var setupStepHeader: TextView
    private lateinit var setupCloseBtn: TextView
    private lateinit var setupTitle: TextView
    private lateinit var setupStatus: TextView
    private lateinit var setupPrimaryBtn: TextView
    private lateinit var setupSecondaryBtn: TextView
    private lateinit var setupHelpTitle: TextView
    private lateinit var setupHelp: TextView

    // Settings views
    private lateinit var tokenStatus: TextView
    private lateinit var pairStatus: TextView
    private lateinit var wakeSwitch: android.widget.Switch
    private lateinit var nightSwitch: android.widget.Switch
    private lateinit var crabSwitch: android.widget.Switch
    private lateinit var nightTimes: List<TextView>
    private lateinit var modeButtons: List<TextView>
    private lateinit var sensitivityButtons: Map<WakeSensitivity, TextView>

    private var userScrolledUp = false
    private var lastAutoScrollResetJob: Job? = null
    private var renderedPast: List<TalkRow>? = null
    private var renderedCurrent: List<TalkRow>? = null

    companion object {
        /** Unused for this long in the night hours: the screen goes dark. */
        private const val NIGHT_IDLE_MS = 60_000L

        /** Unused for this long at other times: a little darker, but still easy to read. */
        private const val CALM_IDLE_MS = 60_000L
        private const val CALM_ALPHA = .35f
        private const val BRIEF_CARD_MS = 120_000L
        private val CARD_FMT = DateTimeFormatter.ofPattern("M/d(E)  H:mm", Locale.JAPANESE)
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val SECONDS_FMT = DateTimeFormatter.ofPattern(" ss")
        private val PICTURES = Regex("[\\uD83C-\\uD83E][\\uDC00-\\uDFFF]")
        private val SUN_FMT = DateTimeFormatter.ofPattern("H:mm")
        private val DATE_FMT = DateTimeFormatter.ofPattern("yy/MM/dd(E)", Locale.JAPANESE)
        private const val REQ_PERMISSIONS = 2001
        private const val STRETCH_MS = 4_900L // the waking clip once
        private const val NIGHT_SLEEP_MS = 30 * 60_000L
        private const val BROWSER_HEIGHT = 60
        private const val DOING_HOLD_MS = 900L
        private const val CLIP_FADE_MS = 250L
        private const val TURN_HOLD_MS = 1_000L
        private const val CLIP_SETTLE_MS = 600L // a pause between two sentences is no reason to switch
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureScreenUnlockedAndAwake()

        EchoMuseRuntime.initialize(this)
        EchoMuseService.start(this)

        buildLayout()
        applyImmersiveFullscreen()
        window.decorView.post { applyImmersiveFullscreen() }
        requestRuntimePermissionsIfNeeded()

        uiScope.launch {
            EchoMuseRuntime.state.collect { st ->
                renderState(st)
            }
        }
        clockJob = uiScope.launch {
            while (isActive) {
                updateClockText()
                if (updateNight(EchoMuseRuntime.state.value)) renderState(EchoMuseRuntime.state.value)
                walk.tick(!dark && !roomView.isOpen && standbyContainer.isShown && hasWindowFocus() && settingsOverlay.visibility != View.VISIBLE,
                    EchoMuseRuntime.state.value.nightDimEnabled)
                updateCalm(EchoMuseRuntime.state.value)
                closeBriefCard(EchoMuseRuntime.state.value)
                weatherView.update(EchoMuseRuntime.state.value.weather, LocalDateTime.now())
                if (resumed && standbyContainer.isShown) {
                    wallpaper.update(EchoMuseRuntime.state.value.wallpapers, System.currentTimeMillis() / 3_600_000L)
                }
                if (resumed && !roomView.isOpen && standbyContainer.isShown && SystemClock.uptimeMillis() >= minOf(nextStretch, idleActUntil)) {
                    renderState(EchoMuseRuntime.state.value)
                }
                // On the second, so that none is skipped.
                delay(1005L - System.currentTimeMillis() % 1000L)
            }
        }
    }

    /** The pages, and beside them what can be done with the document. */
    private fun buildDocumentPanel() = Stage(this).apply {
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(0xFF11172E.toInt())
        documentPage = label("", 18).apply { setTextColor(0xFFB4C1DF.toInt()) }
        documentView = DocumentView(context, onPage = { page ->
            EchoMuseRuntime.state.value.image?.document?.let { if (it.html == null) documentPage.text = "${page + 1} / ${it.pages}" }
        }, onZoom = { enlarged ->
            val name = if (enlarged) "全体" else "拡大"
            if (documentZoom.text.toString() != name) documentZoom.text = name
        })
        addView(documentView, 852, MATCH_PARENT)
        place(roundButton(R.drawable.ic_close, "閉じる") {
            EchoMuseRuntime.state.value.image?.let { EchoMuseRuntime.closeImage(it.id) }
        }, 879, 14, 54, 54)
        fun button(name: String, y: Int, height: Int, action: () -> Unit) = label(name, 20, true).apply {
            background = roundedBg(0xFF2B3A6B.toInt(), 22f)
            setOnClickListener { action() }
        }.also { place(it, 862, y, 88, height) }
        button("▲", 80, 58) { documentView.turn(forward = false) }
        place(documentPage, 856, 140, 100, 30)
        button("▼", 172, 58) { documentView.turn(forward = true) }
        documentZoom = button("拡大", 246, 60) { documentView.toggleZoom() }
        button("印刷", 398, 60) {
            documentView.print()
        }
        documentPdf = button("PDF", 322, 60) { EchoMuseRuntime.state.value.image?.document?.let { EchoMuseRuntime.requestPdf(it) } }
    }

    /** A row under the weather chart while music plays. */
    private fun buildNowPlayingPanel() = FrameLayout(this).apply {
        background = roundedBg(0xFF1B2447.toInt(), 22f)
        isClickable = true
        visibility = View.GONE
        nowPlayingArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg(0x24FFFFFF, 14f)
            outlineProvider = roundedOutline(14f)
            clipToOutline = true
        }
        place(nowPlayingArt, 10, 10, 72, 72)
        fun line(size: Int, bold: Boolean) = label("", size, bold).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        nowPlayingTitle = line(21, true)
        place(nowPlayingTitle, 94, 14, 176, 34)
        nowPlayingArtist = line(16, false).apply { setTextColor(0xFFB4C1DF.toInt()) }
        place(nowPlayingArtist, 94, 48, 176, 28)
        nowPlayingToggle = roundButton(R.drawable.ic_pause, "一時停止") { nowPlaying.togglePlay() }
        val buttons = listOf(
            roundButton(R.drawable.ic_previous, "前の曲") { nowPlaying.previous() },
            nowPlayingToggle,
            roundButton(R.drawable.ic_next, "次の曲") { nowPlaying.next() },
        )
        buttons.forEachIndexed { i, button ->
            button.setPadding(11, 0, 11, 0)
            place(button, 276 + 54 * i, 22, 48, 48)
        }
    }

    private var playingSong: NowPlaying? = null

    private fun renderNowPlaying(now: NowPlaying?) {
        playingSong = now
        nowPlayingPanel.visibility = if (now == null) View.GONE else View.VISIBLE
        spreadColumn()
        if (now == null) {
            nowPlayingArt.setImageDrawable(null)
            return
        }
        nowPlayingTitle.text = now.title
        nowPlayingArtist.text = listOf(now.artist, now.source).filter { it.isNotBlank() }.joinToString("  •  ")
        if (now.art != null) {
            nowPlayingArt.scaleType = ImageView.ScaleType.CENTER_CROP
            nowPlayingArt.setImageBitmap(now.art)
        } else {
            nowPlayingArt.scaleType = ImageView.ScaleType.CENTER
            nowPlayingArt.setImageResource(R.drawable.ic_wave)
        }
        nowPlayingToggle.icon(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play, 26)
        nowPlayingToggle.contentDescription = if (now.playing) "一時停止" else "再生"
    }

    /** The chat line under the portrait: a waiting approval first, otherwise the latest message from Muse. */
    private fun renderMessage(st: EchoMuseUiState) {
        messageBadge.visibility = if (st.unreadMessages > 0) View.VISIBLE else View.GONE
        messageBadge.text = st.unreadMessages.toString()
        messageBadge.contentDescription = "新着${st.unreadMessages}件"
        val messages = MessageLog.chat(st.chatMessages, st.talk).take(20)
        val message = messages.firstOrNull()
        val note = st.voiceNote
        val status = when {
            st.approvalPending -> "許可待ちがあります。スマホの Muse アプリで確認してください"
            note == VoiceNoteState.RECORDING -> "● 聞いています\n話し終わると送ります"
            note == VoiceNoteState.SENDING -> "送っています…"
            note == VoiceNoteState.WAITING && message?.fromUser != true -> "送りました。返事を待っています…"
            note == VoiceNoteState.NOTHING_HEARD -> "声が聞こえませんでした"
            note == VoiceNoteState.FAILED -> "送れませんでした。もう一度お願いします"
            message == null -> "${st.museName} との会話がここに残ります"
            else -> ""
        }
        // The newest first; scrolling down goes back in time.
        val text = SpannableStringBuilder(status)
        if (!st.approvalPending) messages.forEachIndexed { i, m ->
            if (text.isNotEmpty()) text.append("\n")
            val start = text.length
            text.append(if (m.fromUser) "あなた  " else "").append(m.timeLabel()).append("  ").append(m.text.replace(Regex("\\s+"), " "))
            val color = if (m.fromUser) mint else if (i == 0) Color.WHITE else 0xFFB4C1DF.toInt()
            text.setSpan(ForegroundColorSpan(color), start, text.length, 0)
        }
        if (messageView.text.toString() == text.toString()) return
        messageView.text = text
        messageScroll.scrollTo(0, 0)
        messageScroll.background = roundedBg(if (st.approvalPending) 0xFFFFD38A.toInt() else 0x590A1536, 20f)
        messageView.setTextColor(
            if (st.approvalPending) ink else if (message == null) 0xFFB4C1DF.toInt() else Color.WHITE,
        )
    }

    /**
     * Muse at work while it works; a stretch when it finishes and when something new arrives. Now and then it
     * stretches, exercises, has a snack or takes a nap, and at night it sleeps.
     */
    private fun standbyClip(st: EchoMuseUiState): File? {
        val now = SystemClock.uptimeMillis()
        val before = lastStandby
        lastStandby = st
        val assets = st.avatarAssets
        val night = st.nightDimEnabled || LocalDateTime.now().hour < 5
        if (nextStretch == 0L) nextStretch = now + nextPause(night)
        val busy = st.activity != null || st.workingHere || st.voiceNote != VoiceNoteState.NONE
        val news = before != null && (st.unreadMessages > before.unreadMessages ||
            (st.approvalPending && !before.approvalPending) || (st.activity == null && before.activity != null))
        val woke = idleAct == IdleAct.SLEEP && now >= idleActUntil
        if (busy || news || now >= idleActUntil) endIdleAct()
        val preview = st.previewAct?.takeIf { it != before?.previewAct }
        if (preview != null) {
            beginIdleAct(IdleAct.valueOf(preview), assets, night)
        } else if (news || woke || (now >= nextStretch && !busy && idleAct == null)) {
            nextStretch = now + nextPause(night)
            val act = if (news || woke) null else if (night) IdleAct.SLEEP else (IdleAct.values().toList() + null).random()
            if (act != null) beginIdleAct(act, assets, night)
            else if (news || !night) {
                stretchUntil = now + STRETCH_MS
                // A thing Muse has made earns its star and cape.
                celebrating = st.activity == null && before?.activity?.code == AvatarSync.CLIP_MAKING
                standbyAvatarVideo.postDelayed({ if (resumed) renderState(EchoMuseRuntime.state.value) }, STRETCH_MS + 20)
            }
        }
        return when {
            st.activity != null || st.workingHere -> workClip(st.activity, assets)
            now < stretchUntil -> assets.extraClips[AvatarSync.CLIP_LEVEL_UP].takeIf { celebrating } ?: assets.wakingClip
            idleAct == IdleAct.EXERCISE -> assets.wakingClip
            idleAct == IdleAct.SLEEP && idleActView.visibility == View.VISIBLE -> return null // the bed covers it
            else -> null
        } ?: assets.idleClip
    }

    private var idleAct: IdleAct? = null
    private var idleActUntil = Long.MAX_VALUE

    private fun nextPause(night: Boolean): Long =
        if (night) Random.nextLong(20_000, 60_001) else Random.nextLong(120_000, 300_001)

    private fun beginIdleAct(act: IdleAct, assets: AvatarAssets, night: Boolean) {
        endIdleAct()
        val clip = assets.wakingClip
        if (clip == null && act != IdleAct.EAT) return
        val length = if (act == IdleAct.SLEEP && night) NIGHT_SLEEP_MS else act.durationMs
        idleAct = act
        idleActUntil = SystemClock.uptimeMillis() + length
        nextStretch = idleActUntil + nextPause(night)
        if (act != IdleAct.SLEEP) {
            idleActView.start(act, null)
            return
        }
        // The clip begins with Muse's eyes closed.
        uiScope.launch {
            val still = withContext(Dispatchers.IO) { firstPicture(clip!!) }
            if (idleAct != IdleAct.SLEEP) return@launch
            if (still == null) endIdleAct() else idleActView.start(act, still)
            if (resumed) renderState(EchoMuseRuntime.state.value)
        }
    }

    private fun endIdleAct() {
        idleAct = null
        idleActUntil = Long.MAX_VALUE
        idleActView.stop()
    }

    private fun workClip(activity: MuseActivity?, assets: AvatarAssets): File? =
        assets.extraClips[AvatarSync.CLIP_MAKING].takeIf { activity?.code == AvatarSync.CLIP_MAKING } ?: assets.workingClip

    /** In a call the panel covers the conversation, not Muse and the buttons. */
    private fun renderCard(card: DisplayCard?, stage: ScreenStage) {
        val visible = card != null && stage != ScreenStage.SETUP
        cardPanel.visibility = if (visible) View.VISIBLE else View.GONE
        val x = if (stage == ScreenStage.CALL) 358 else if (card == null || card.kind == CardKind.PLAIN) 486 else 16
        val at = cardPanel.layoutParams as FrameLayout.LayoutParams
        if (at.leftMargin != x) {
            at.leftMargin = x
            at.width = 944 - x
            cardPanel.layoutParams = at
        }
        if (card?.id == renderedCardId) return
        renderedCardId = card?.id
        cardPanel.removeAllViews()
        cardClock = null
        cardCountdown = null
        if (card == null) return
        cardPanel.background = roundedBg(if (card.kind == CardKind.PLAIN) 0xFF1B2447.toInt() else 0xFF0C1838.toInt(), 28f, 0x3BFFFFFF, 1)

        fun line(value: String, size: Int, bold: Boolean = false) = label(value, size, bold).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setLineSpacing(4f, 1.05f)
        }
        if (card.kind != CardKind.PLAIN) return fillInfoCard(card)
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(line(card.title, 25, true).apply { maxLines = 3 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(
            roundButton(R.drawable.ic_close, "閉じる") { EchoMuseRuntime.closeCard(card.id, null) },
            LinearLayout.LayoutParams(54, 54).apply { marginStart = 12 },
        )
        cardPanel.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (card.body.isNotEmpty()) content.addView(line(card.body, 21), MATCH_PARENT, WRAP_CONTENT)
        card.items.forEachIndexed { index, item ->
            val link = card.links[index]
            if (link != null) content.addSharedRow(link)
            else content.addView(line("•  $item", 22).apply { setPadding(0, 9, 0, 9) }, MATCH_PARENT, WRAP_CONTENT)
        }
        cardPanel.addView(
            ScrollView(this).apply { addView(content, MATCH_PARENT, WRAP_CONTENT) },
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = 10 },
        )
        card.choices.withIndex().chunked(2).forEach { pair ->
            val buttons = LinearLayout(this)
            pair.forEachIndexed { column, (index, name) ->
                buttons.addView(label(name, 20, true).apply {
                    setTextColor(ink)
                    background = roundedBg(mint, 28f)
                    setPadding(12, 0, 12, 0)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setOnClickListener { EchoMuseRuntime.closeCard(card.id, index) }
                }, LinearLayout.LayoutParams(0, 60, 1f).apply { if (column > 0) marginStart = 12 })
            }
            cardPanel.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = 10 })
        }
    }

    /** The large cards: what it is about and the time on top, then a layout for each kind. */
    private fun fillInfoCard(card: DisplayCard) {
        fun line(value: String, size: Int, bold: Boolean = false, color: Int = Color.WHITE) = label(value, size, bold).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setLineSpacing(4f, 1.05f)
            setTextColor(color)
        }
        val soft = 0xFFB4C1DF.toInt()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(if (card.kind == CardKind.WEATHER) line(card.title, 28, true) else line(card.kind.heading, 20, true, mint), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        cardClock = line("", 20, color = soft).also { header.addView(it) }
        header.addView(
            roundButton(R.drawable.ic_close, "閉じる") { EchoMuseRuntime.closeCard(card.id, null) },
            LinearLayout.LayoutParams(54, 54).apply { marginStart = 16 },
        )
        cardPanel.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        cardPanel.addView(View(this).apply { setBackgroundColor(0x59FFFFFF) }, LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { topMargin = 8 })
        // The weather needs the height; its title is in the first line.
        if (card.kind != CardKind.WEATHER) cardPanel.addView(line(card.title, 30, true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = 14 })
        val rest = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = 14 }

        when (card.kind) {
            CardKind.WEATHER -> card.weather?.let { cardPanel.addView(ForecastView(this, it, LocalDateTime.now()), rest) }
            CardKind.TIMER -> {
                val time = label("", 150).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
                time.tag = card.endsAtMs
                cardCountdown = time
                cardPanel.addView(time, rest)
                cardPanel.addView(label("止める・変える", 20, true).apply {
                    background = roundedBg(0xFF2B3A6B.toInt(), 28f)
                    setPadding(32, 0, 32, 0)
                    setOnClickListener { EchoMuseRuntime.openTimers(card.id) }
                }, LinearLayout.LayoutParams(WRAP_CONTENT, 60).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = 10 })
            }
            else -> {
                val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                if (card.body.isNotEmpty()) content.addView(line(card.body, 22, color = soft).apply { setPadding(0, 0, 0, 10) }, MATCH_PARENT, WRAP_CONTENT)
                if (card.kind == CardKind.SHOPPING) card.items.chunked(2).forEach { pair ->
                    val row = LinearLayout(this)
                    for (i in 0..1) row.addView(line(pair.getOrNull(i)?.let { "•  $it" }.orEmpty(), 27).apply { setPadding(0, 10, 16, 10) },
                        LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    content.addView(row, MATCH_PARENT, WRAP_CONTENT)
                } else card.items.map(InfoCards::cells).forEach { cells ->
                    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 10, 0, 10) }
                    if (cells.size > 1) row.addView(line(cells[0], 28, true, mint), LinearLayout.LayoutParams(140, WRAP_CONTENT).apply { marginEnd = 14 })
                    row.addView(line(if (cells.size > 1) cells[1] else cells.firstOrNull().orEmpty(), 27, true),
                        LinearLayout.LayoutParams(0, WRAP_CONTENT, .7f))
                    cells.getOrNull(2)?.let {
                        row.addView(line(it, 21, color = soft), LinearLayout.LayoutParams(0, WRAP_CONTENT, .4f).apply { marginStart = 14 })
                    }
                    content.addView(row, MATCH_PARENT, WRAP_CONTENT)
                    content.addView(View(this).apply { setBackgroundColor(0x26FFFFFF) }, MATCH_PARENT, 1)
                }
                cardPanel.addView(ScrollView(this).apply { addView(content, MATCH_PARENT, WRAP_CONTENT) }, rest)
            }
        }
        updateCardTime()
    }

    private fun updateCardTime() {
        cardClock?.let { view -> CARD_FMT.format(LocalDateTime.now()).let { if (view.text.toString() != it) view.text = it } }
        cardCountdown?.let { it.text = InfoCards.remaining(it.tag as Long - SystemClock.elapsedRealtime()) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        ensureScreenUnlockedAndAwake()
        applyImmersiveFullscreen()
    }

    private fun ensureScreenUnlockedAndAwake() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        lastUse = SystemClock.uptimeMillis()
        renderState(EchoMuseRuntime.state.value)
        applyImmersiveFullscreen()
        EchoMuseRuntime.refreshPermissions()
        nowPlaying.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::settingsOverlay.isInitialized && settingsOverlay.visibility == View.VISIBLE) {
            settingsOverlay.visibility = View.GONE
            return
        }
        val st = EchoMuseRuntime.state.value
        st.image?.let { return EchoMuseRuntime.closeImage(it.id) }
        when (st.effectiveStage) {
            ScreenStage.CALL -> {
                EchoMuseRuntime.hangupCall("back_button")
                return
            }
            ScreenStage.SETUP -> {
                if (st.setupOverrideStep != null && st.hasSdkToken && st.isPaired) {
                    EchoMuseRuntime.openSetupStep(null)
                    return
                }
            }
            ScreenStage.STANDBY -> {
                // Resident smart-display screen: ignore stray Back gestures so the UI stays visible.
                return
            }
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
        nowPlaying.stop()
        walk.stop()
        releaseClip()
        roomView.close()
    }

    override fun onDestroy() {
        releaseClip()
        EchoMuseRuntime.attachVideoSurface(null)
        callLiveSurface?.release()
        callLiveSurface = null
        clockJob?.cancel()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun applyImmersiveFullscreen() {
        window.insetsController?.let { ctrl ->
            ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun requestRuntimePermissionsIfNeeded() {
        val required = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        val needed = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQ_PERMISSIONS)
        } else {
            EchoMuseRuntime.refreshPermissions()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        EchoMuseService.start(this)
        EchoMuseRuntime.refreshPermissions()
    }

    private fun buildLayout() {
        rootFrame = Stage(this).apply {
            setBackgroundColor(0xFF11172E.toInt())
        }

        standbyContainer = buildStandbyLayout()
        callContainer = buildCallLayout()
        setupContainer = buildSetupLayout()
        settingsOverlay = buildSettingsOverlay()
        cardPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(0xFF1B2447.toInt(), 28f, 0x3BFFFFFF, 1)
            setPadding(24, 18, 24, 18)
            isClickable = true // keeps touches from reaching the avatar underneath
            visibility = View.GONE
        }

        perimeterView = PerimeterFrameView(this)
        dimScrimView = View(this).apply {
            setBackgroundColor(0x66000000)
            visibility = View.GONE
            isClickable = false
        }

        rootFrame.addView(standbyContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(callContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(setupContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        browserPanel = LinearLayout(this).apply {
            background = roundedBg(0xF21B2447.toInt(), 8f)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 0, 12, 0)
            visibility = View.GONE
            browserSpinner = ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(0xFFA78BFA.toInt()) }
            addView(browserSpinner, LinearLayout.LayoutParams(36, 36).apply { marginEnd = 14 })
            browserText = label("", 18, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            addView(browserText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            browserOpen = label("見る", 18, true).apply {
                background = roundedBg(0xFF2B3A6B.toInt(), 24f)
                contentDescription = "Muse が見ているページを見る"
                setOnClickListener { EchoMuseRuntime.enlargeBrowser() }
            }
            addView(browserOpen, LinearLayout.LayoutParams(76, 52).apply { marginStart = 10 })
        }
        rootFrame.place(browserPanel, 596, 8, 348, BROWSER_HEIGHT)
        rootFrame.place(cardPanel, 486, 16, 458, 448)
        imagePanel = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true // nothing behind it is touched
            imageView = PictureView(context) { enlarged ->
                val name = if (enlarged) "全体" else "拡大"
                if (imageZoom.text.toString() != name) imageZoom.text = name
                imageCaption.alpha = if (enlarged) 0f else 1f // it would cover what is read
            }
            addView(imageView, MATCH_PARENT, MATCH_PARENT)
            documentPanel = buildDocumentPanel()
            addView(documentPanel, MATCH_PARENT, MATCH_PARENT)
            imageCaption = label("", 22).apply {
                background = roundedBg(0xB3000000.toInt(), 20f)
                setPadding(22, 8, 22, 8)
                maxLines = 2
            }
            addView(
                imageCaption,
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 22 },
            )
        }
        imageClose = roundButton(R.drawable.ic_close, "画像を閉じる") {
            EchoMuseRuntime.state.value.image?.let { EchoMuseRuntime.closeImage(it.id) }
        }.apply { background = roundedBg(0xE62B3A6B.toInt(), 32f); setPadding(19, 0, 19, 0) }
        imagePanel.place(imageClose, 880, 16, 64, 64)
        imageZoom = label("拡大", 19, true).apply {
            background = roundedBg(0xE62B3A6B.toInt(), 32f)
            setOnClickListener { imageView.toggleZoom() }
        }
        imagePanel.place(imageZoom, 868, 96, 76, 64)
        rootFrame.addView(imagePanel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(settingsOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(perimeterView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(dimScrimView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        calmView = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            isClickable = false
        }
        rootFrame.addView(calmView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        roomView = RoomView(this, onFailure = {
            roomFailed = true
            updateCalm(EchoMuseRuntime.state.value)
        }, onLeave = {
            lastUse = SystemClock.uptimeMillis()
            previewedScene = null
            roomAsked = false
            updateCalm(EchoMuseRuntime.state.value)
        })
        rootFrame.addView(roomView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // Above everything, so that nothing shines at night.
        nightView = label("", 190).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            letterSpacing = -0.04f
            setTextColor(0xFF9C8F7E.toInt())
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        rootFrame.addView(nightView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        setContentView(PanelFrame(this).apply { addView(rootFrame) })
        updateClockText()
    }

    private val mint = 0xFF9AF4E3.toInt()
    private val ink = 0xFF072E36.toInt()

    private fun label(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun TextView.icon(id: Int, size: Int, color: Int = Color.WHITE) {
        val image = getDrawable(id)!!.mutate()
        image.setTint(color)
        image.setBounds(0, 0, size, size)
        compoundDrawablePadding = 10
        setCompoundDrawables(image, null, null, null)
    }

    // Pixel coordinates match the fixed 960 x 480 Echo Show panel. PanelFrame enlarges it on other screens.
    private fun FrameLayout.place(view: View, x: Int, y: Int, w: Int, h: Int) {
        addView(view, FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y })
    }

    private fun roundButton(id: Int, description: String, action: () -> Unit) = label("", 1).apply {
        background = roundedBg(0x12FFFFFF, 27f, 0x2BFFFFFF, 1)
        icon(id, 26)
        setPadding(14, 0, 14, 0)
        contentDescription = description
        setOnClickListener { action() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (roomView.isLive && !dark) {
            roomUse = SystemClock.uptimeMillis()
            return super.dispatchTouchEvent(event)
        }
        lastUse = SystemClock.uptimeMillis()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // The touch that lights the screen must not press a button that could not be seen.
            wakingTouch = dark || roomView.isOpen
            previewedScene = null
            roomFailed = false
            roomAsked = false
            if (updateNight(EchoMuseRuntime.state.value)) renderState(EchoMuseRuntime.state.value)
            updateCalm(EchoMuseRuntime.state.value)
        }
        if (wakingTouch) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) walk.touch(true)
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            walk.touch(false)
        }
        return handled
    }

    private fun buildStandbyLayout() = Stage(this).apply {
        val lake = ImageView(context).apply {
            setImageResource(R.drawable.lake)
            scaleType = ImageView.ScaleType.FIT_XY
            translationX = 55f
        }
        place(lake, -67, -34, 1094, 548)
        wallpaper = WallpaperFader(lake, uiScope, 1094, 548)
        val shade = View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x000A1536, 0x9E0A1536.toInt(), 0xBB0B1639.toInt()))
            alpha = 0f
        }
        place(shade, 240, 0, 720, 480)
        // On a taller screen the picture grows, and what lies on it stays in the middle.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val tall = maxOf(1f, (bottom - top) / PanelFrame.HEIGHT.toFloat())
            lake.scaleX = tall
            lake.scaleY = tall
            shade.scaleY = tall
        }
        val panel = Stage(context).apply { clipChildren = false }
        addView(panel, MATCH_PARENT, MATCH_PARENT)
        val brand = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            dateTextView = label("", 26, true).apply { icon(R.drawable.ic_wave, 32, mint) }
            addView(dateTextView)
            micState = label("OFF", 17, true).apply {
                setPadding(12, 0, 0, 0)
                setTextColor(0xFFFF949A.toInt())
                icon(R.drawable.ic_muted, 25, 0xFFFF949A.toInt())
                visibility = View.GONE
            }
            almanacView = label("", 15).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(14, 0, 0, 0)
                setTextColor(0xCCDCE4F7.toInt())
                maxLines = 2
            }
            addView(almanacView)
            addView(micState)
        }
        panel.place(brand, 14, 8, 352, 54)
        roomBtn = roundButton(R.drawable.ic_house, "Muse の部屋") { openRoom() }
        panel.place(roomBtn, 370, 8, 54, 54)
        standbyNightBtn = roundButton(R.drawable.ic_moon, "夜間モード") {
            val st = EchoMuseRuntime.state.value
            // At night the button turns the light out now instead of in a minute.
            if (!st.nightDimEnabled && isNight(st)) {
                lastUse = SystemClock.uptimeMillis() - NIGHT_IDLE_MS
                roomUse = 0L // also right after leaving the room
                updateNight(st)
            } else EchoMuseRuntime.toggleNightDim()
        }
        panel.place(standbyNightBtn, 430, 8, 54, 54)
        val gear = roundButton(R.drawable.ic_gear, "設定") {
            walk.stop()
            renderSettings(EchoMuseRuntime.state.value)
            settingsOverlay.visibility = View.VISIBLE
        }
        panel.place(gear, 490, 8, 54, 54)
        val clock = FrameLayout(context).apply {
            clockTextView = label("", 128).apply {
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                letterSpacing = -0.04f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
            place(clockTextView, 0, -14, 400, 156)
            linkStatusView = label("", 16).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 3
            }
            place(linkStatusView, 372, 28, 174, 64)
            weatherView = WeatherView(context).apply {
                visibility = View.GONE
                setOnClickListener { EchoMuseRuntime.showWeather() }
            }
            place(weatherView, 0, 122, 440, 168)
            nowPlayingPanel = buildNowPlayingPanel()
            place(nowPlayingPanel, 0, 298, 440, 92)
            // A note from Muse covers the song until it is cleared; the weather stays visible.
            pinnedNoticeView = label("", 20).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                background = roundedBg(0xFF1B2447.toInt(), 22f)
                setPadding(18, 6, 18, 6)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            place(pinnedNoticeView, 0, 298, 440, 92)
        }
        panel.place(clock, 38, 62, 546, 390)
        clock.pivotY = 105f
        clock.pivotX = 172f
        val portrait = FrameLayout(context)
        panel.place(portrait, 604, 10, 328, 458)
        val halo = View(context).apply { background = roundedBg(0x17FFFFFF, 112f) }
        portrait.place(halo, 52, 0, 224, 224)
        val rim = View(context).apply { background = roundedBg(0x75FFFFFF, 107f) }
        portrait.place(rim, 57, 5, 214, 214)
        standbyPrimaryCard = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                    kotlin.math.hypot(event.x - width / 2f, event.y - height / 2f) > width / 2f) return false
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            background = roundedBg(Color.WHITE, 105f)
            outlineProvider = roundedOutline(105f)
            clipToOutline = true
            contentDescription = "Muse と話す"
        }
        portrait.place(standbyPrimaryCard, 59, 7, 210, 210)
        standbyAvatarImage = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        standbyPrimaryCard.place(standbyAvatarImage, 9, 9, 192, 192)
        standbyAvatarVideo = avatarVideo()
        standbyPrimaryCard.place(standbyAvatarVideo, 9, 9, 192, 192)
        idleActView = IdleActView(context) { angle, lift ->
            standbyAvatarVideo.rotation = angle
            standbyAvatarVideo.translationY = -lift
        }
        standbyPrimaryCard.addView(idleActView, MATCH_PARENT, MATCH_PARENT)
        standbyPrimaryTitle = label("", 21, true).apply {
            setTextColor(ink)
            setPadding(34, 0, 34, 30)
        }
        standbyPrimaryCard.addView(standbyPrimaryTitle, MATCH_PARENT, MATCH_PARENT)
        // The talk label sits on the lower edge of the portrait and moves with it.
        talk = label("", 19, true).apply {
            isSingleLine = true
            setTextColor(ink)
            setOnClickListener {
                if (EchoMuseRuntime.state.value.voiceNote == VoiceNoteState.RECORDING) EchoMuseRuntime.cancelVoiceNote()
                else standbyPrimaryCard.performClick()
            }
        }
        portrait.place(talk, 0, 186, 206, 52)
        noteButton = label("", 19, true).apply { setOnClickListener { EchoMuseRuntime.toggleVoiceNote() } }
        portrait.place(noteButton, 214, 186, 114, 52)
        messageView = label("", 20).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(16, 6, 16, 6)
            setLineSpacing(3f, 1f)
            setOnClickListener {
                if (EchoMuseRuntime.state.value.voiceNote == VoiceNoteState.RECORDING) EchoMuseRuntime.cancelVoiceNote()
                else EchoMuseRuntime.openChatMessages()
            }
        }
        messageScroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(28)
            outlineProvider = roundedOutline(20f)
            clipToOutline = true
            addView(messageView, MATCH_PARENT, WRAP_CONTENT)
        }
        portrait.place(messageScroll, 0, 248, 328, 210)
        messageBadge = label("", 15, true).apply {
            background = roundedBg(0xFFE5484D.toInt(), 12f)
            visibility = View.GONE
        }
        portrait.place(messageBadge, 304, 238, 28, 24)
        walk = StandbyMotion(panel, lake, shade, portrait, clock, listOf(gear, standbyNightBtn, roomBtn, brand))
    }

    private fun buildCallLayout() = Stage(this).apply {
        visibility = View.GONE
        setBackgroundColor(0xFF11172E.toInt())
        callName = label("", 18, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            icon(R.drawable.ic_wave, 24, mint)
        }
        // Left: Muse as large as on the standby screen, and the buttons. Right: the conversation.
        place(callName, 30, 15, 144, 44)
        voiceButton = label("", 18, true).apply {
            background = roundedBg(0xFF2B3A6B.toInt(), 25f)
            setPadding(12, 0, 12, 0)
            isSingleLine = true
            setOnClickListener {
                val voices = CallVoice.values()
                EchoMuseRuntime.setCallVoice(voices[(EchoMuseRuntime.state.value.callVoice.ordinal + 1) % voices.size])
            }
        }
        place(voiceButton, 180, 12, 158, 50)
        val orb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 396f
            setGradientCenter(.65f, .28f)
            colors = intArrayOf(0xFFD3FFF7.toInt(), 0xFF47C9D6.toInt(), 0xFF6158C7.toInt(), 0xFFFFABAF.toInt())
        }
        val callBodyFrame = FrameLayout(context).apply {
            outlineProvider = roundedOutline(154f)
            clipToOutline = true
        }
        place(callBodyFrame, 30, 70, 308, 308)
        callLiveVideoView = TextureView(context).apply {
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    callLiveSurface?.release()
                    val surf = Surface(st)
                    callLiveSurface = surf
                    EchoMuseRuntime.attachVideoSurface(surf)
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    EchoMuseRuntime.attachVideoSurface(null)
                    callLiveSurface?.release()
                    callLiveSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        val videoBackdrop = View(context).apply { setBackgroundColor(Color.WHITE) }
        callBodyFrame.addView(videoBackdrop, MATCH_PARENT, MATCH_PARENT)
        callBodyFrame.place(callLiveVideoView, 26, 26, 256, 256)
        callAvatarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
        }
        callBodyFrame.place(callAvatarImage, 14, 28, 280, 280)
        callAvatarVideo = avatarVideo()
        callBodyFrame.place(callAvatarVideo, 14, 28, 280, 280)
        stageVisualizer = StageVisualizerView(context).apply { background = orb }
        callBodyFrame.addView(stageVisualizer, MATCH_PARENT, MATCH_PARENT)
        callStatus = CallStatusView(context)
        place(callStatus, 372, 17, WRAP_CONTENT, 40)
        captionScrollView = ScrollView(context).apply {
            setPadding(0, 6, 0, 6)
            isVerticalScrollBarEnabled = true
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_MOVE || ev.action == MotionEvent.ACTION_DOWN) {
                    userScrolledUp = true
                    EchoMuseRuntime.keepCallOpen()
                    jumpLatestBtn.visibility = View.VISIBLE
                    scheduleAutoScrollResume()
                }
                false
            }
            val lines = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            pastTalk = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, 16) }
            currentTalk = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            lines.addView(pastTalk, MATCH_PARENT, WRAP_CONTENT)
            lines.addView(currentTalk, MATCH_PARENT, WRAP_CONTENT)
            addView(lines, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        place(captionScrollView, 372, 78, 560, 382)
        callApproval = label("許可待ち　スマホの Muse アプリで確認してください", 19, true).apply {
            background = roundedBg(0x24FFD38A, 8f)
            setTextColor(AMBER)
            visibility = View.GONE
        }
        place(callApproval, 372, 68, 560, 48)
        jumpLatestBtn = TextView(context).apply {
            text = "↓ 最新へ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = roundedBg(0xFF2B3A6B.toInt(), 27f)
            visibility = View.GONE
            setOnClickListener {
                userScrolledUp = false
                visibility = View.GONE
                captionScrollView.post { scrollToLatest() }
            }
        }
        place(jumpLatestBtn, 772, 404, 160, 54)
        bargeInBtn = label("割り込む", 22, true).apply {
            setTextColor(ink)
            background = roundedBg(mint, 32f)
            setOnClickListener {
                if (EchoMuseRuntime.state.value.callPhase == CallPhase.SPEAKING) EchoMuseRuntime.bargeInCall()
            }
        }
        place(bargeInBtn, 30, 394, 148, 62)
        val hangup = label("終了", 23, true).apply {
            background = roundedBg(0xFFFA686D.toInt(), 32f)
            setTextColor(0xFF240D14.toInt())
            icon(R.drawable.ic_phone, 26, 0xFF240D14.toInt())
            setPadding(33, 0, 33, 0)
            setOnClickListener { EchoMuseRuntime.hangupCall() }
        }
        place(hangup, 190, 394, 148, 62)
    }

    private fun buildSetupLayout() = Stage(this).apply {
        visibility = View.GONE
        setupStepHeader = label("", 30, true).apply { gravity = Gravity.CENTER_VERTICAL }
        place(setupStepHeader, 40, 28, 750, 54)
        setupCloseBtn = roundButton(R.drawable.ic_close, "待機へ戻る") { EchoMuseRuntime.openSetupStep(null) }
        place(setupCloseBtn, 866, 28, 54, 54)
        setupTitle = label("", 26, true)
        place(setupTitle, 40, 94, 880, 44)
        setupStatus = label("", 20).apply { setTextColor(mint) }
        place(setupStatus, 40, 140, 880, 74)
        setupHelpTitle = label("", 20, true)
        place(setupHelpTitle, 40, 218, 880, 36)
        setupHelp = label("", 19).apply {
            setTextColor(0xFFD4DAEF.toInt())
            setLineSpacing(6f, 1f)
        }
        place(setupHelp, 40, 256, 880, 108)
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        setupSecondaryBtn = label("", 20, true).apply {
            background = roundedBg(0x12FFFFFF, 30f, 0x2BFFFFFF, 1)
            setPadding(26, 0, 26, 0)
        }
        actions.addView(setupSecondaryBtn, LinearLayout.LayoutParams(WRAP_CONTENT, 60).apply { marginEnd = 16 })
        setupPrimaryBtn = label("", 20, true).apply {
            setTextColor(ink)
            setPadding(30, 0, 30, 0)
        }
        actions.addView(setupPrimaryBtn, WRAP_CONTENT, 60)
        place(actions, 40, 380, 880, 60)
    }

    private fun buildSettingsOverlay() = Stage(this).apply {
        val overlay = this
        setBackgroundColor(0xFF11172E.toInt())
        visibility = View.GONE
        isClickable = true
        place(label("設定", 30, true), 40, 28, 62, 54)
        place(roundButton(R.drawable.ic_close, "閉じる") { overlay.visibility = View.GONE }, 866, 28, 54, 54)
        fun row(title: String, y: Int): LinearLayout {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(label(title, 22).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, 58, 1f))
            place(line, 40, y, 880, 62)
            if (y > 82) place(View(context).apply { setBackgroundColor(0x21FFFFFF) }, 40, y, 880, 1)
            return line
        }
        fun LinearLayout.option(name: String, action: () -> Unit): TextView {
            val button = label(name, 19, true).apply {
                setPadding(24, 0, 24, 0)
                background = roundedBg(0x12FFFFFF, 24f, 0x2BFFFFFF, 1)
                setOnClickListener { action() }
            }
            addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, 48).apply { marginStart = 14 })
            return button
        }
        val modes = row("通話モード", 82)
        modeButtons = listOf("音声", "映像").mapIndexed { index, name ->
            modes.option(name) {
                if (EchoMuseRuntime.state.value.videoCallEnabled != (index == 1)) EchoMuseRuntime.toggleVideoCallMode()
            }
        }
        voiceOptions = CallVoice.values().map { voice ->
            modes.option(voiceName(voice)) { EchoMuseRuntime.setCallVoice(voice) }
        }
        (voiceOptions[0].layoutParams as LinearLayout.LayoutParams).marginStart = 48
        fun switch(description: String, action: (Boolean) -> Unit) = android.widget.Switch(context).apply {
            contentDescription = description
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(mint, Color.LTGRAY))
            switchMinWidth = 70
            setOnClickListener { action(isChecked) }
        }
        val night = row("夜は画面を暗くする", 144)
        fun hours() = EchoMuseRuntime.state.value.nightHours
        fun time(name: String, move: (Int) -> NightHours): TextView {
            fun button(sign: String, steps: Int) = night.option(sign) { EchoMuseRuntime.setNightHours(move(steps)) }.apply {
                contentDescription = "${name}を30分${if (steps < 0) "早く" else "遅く"}"
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(54, 48).apply { marginStart = if (steps < 0) 14 else 0 }
            }
            button("−", -1)
            val value = label("", 22, true)
            night.addView(value, LinearLayout.LayoutParams(84, 48))
            button("＋", 1)
            return value
        }
        val from = time("暗くする時刻") { hours().moveStart(it) }
        night.addView(label("〜", 22), LinearLayout.LayoutParams(WRAP_CONTENT, 48).apply { marginStart = 14 })
        nightTimes = listOf(from, time("明るくする時刻") { hours().moveEnd(it) })
        nightSwitch = switch("夜は画面を暗くする") { EchoMuseRuntime.setNightHours(hours().copy(enabled = it)) }
        night.addView(nightSwitch, LinearLayout.LayoutParams(80, 58).apply { marginStart = 20 })
        wakeSwitch = switch("Hey Muse の音声待受") { EchoMuseRuntime.setWakeWordEnabled(it) }
        val sensitivity = row("「Hey Muse」で呼び出す", 206)
        sensitivity.addView(label("感度", 19).apply { setTextColor(0xFFB4C1DF.toInt()) })
        sensitivityButtons = mapOf(WakeSensitivity.LOW to "低", WakeSensitivity.DEFAULT to "標準",
            WakeSensitivity.HIGH to "高").mapValues { (level, name) ->
            sensitivity.option(name) { EchoMuseRuntime.setWakeSensitivity(level) }
        }
        sensitivity.addView(wakeSwitch, LinearLayout.LayoutParams(80, 58).apply { marginStart = 20 })
        crabSwitch = switch("Muse の部屋にカニロボを出す") { EchoMuseRuntime.setRoomCrab(it) }
        row("Muse の部屋にカニロボを出す", 268).addView(crabSwitch, 80, 58)
        val pairing = row("Bluetooth ペアリング", 330)
        pairStatus = label("", 17).apply { setTextColor(0xFFB4C1DF.toInt()) }
        pairing.addView(pairStatus)
        pairing.option("再ペアリング") {
            overlay.visibility = View.GONE
            EchoMuseRuntime.openSetupStep(2)
        }
        val token = row("SDKトークン", 392)
        tokenStatus = label("", 17).apply { setTextColor(0xFFB4C1DF.toInt()) }
        token.addView(tokenStatus)
        token.option("変更") {
            overlay.visibility = View.GONE
            showTokenInputDialog()
        }
    }

    private fun showTokenInputDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val counterText = TextView(this).apply {
            text = "0 / 48 文字（先頭 mgst_）"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFF94A3B8.toInt())
        }
        val input = EditText(this).apply {
            hint = "mgst_..."
            setText("mgst_")
            setSelection(text.length)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val str = s?.toString()?.trim() ?: ""
                    val ok = GadgetStateStore.isValidSdkToken(str)
                    counterText.text = if (ok) "${str.length} / 48 文字 ✓ 有効な形式" else "${str.length} / 48 文字"
                    counterText.setTextColor(if (ok) 0xFF34D399.toInt() else 0xFF94A3B8.toInt())
                }
            })
        }
        container.addView(counterText)
        container.addView(input)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Muse Gadget SDKトークンを入力")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                val res = EchoMuseRuntime.setSdkToken(input.text.toString())
                if (res.isFailure) {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("トークン形式エラー")
                        .setMessage(res.exceptionOrNull()?.message ?: "無効なトークンです")
                        .setPositiveButton("再入力") { _, _ -> showTokenInputDialog() }
                        .setNegativeButton("キャンセル", null)
                        .show()
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    /** With no song and no note below, the clock and the weather use the free height. */
    private fun spreadColumn() {
        val free = nowPlayingPanel.visibility == View.GONE && pinnedNoticeView.visibility == View.GONE
        if (columnSpread == free) return
        val first = columnSpread == null
        columnSpread = free
        listOf(clockTextView to 22f, linkStatusView to 22f, weatherView to 56f).forEach { (view, down) ->
            view.animate().translationY(if (free) down else 0f).setDuration(if (first) 0 else 400).start()
        }
    }

    private fun updateClockText() {
        if (!::clockTextView.isInitialized) return
        val now = LocalDateTime.now()
        val timeText = TIME_FMT.format(now) + SECONDS_FMT.format(now)
        val dateText = DATE_FMT.format(now)
        if (clockTextView.text.toString() != timeText) {
            clockTextView.text = SpannableString(timeText).apply {
                setSpan(RelativeSizeSpan(.33f), 5, length, 0)
            }
        }
        TIME_FMT.format(now).let { if (nightView.text.toString() != it) nightView.text = it }
        if (dateTextView.text.toString() != dateText) {
            dateTextView.text = dateText
        }
        updateCardTime()
        val age = Almanac.moonAge(Instant.now())
        val today = EchoMuseRuntime.state.value.weather?.forecast?.day(now.toLocalDate())
        val sun = if (today?.sunrise == null || today.sunset == null) "" else "\n🌅${SUN_FMT.format(today.sunrise)}  🌇${SUN_FMT.format(today.sunset)}"
        val almanac = "${Almanac.rokuyo(now.toLocalDate())}  ${Almanac.moonPicture(age)}${String.format(Locale.ROOT, "%.1f", age)}日$sun"
        if (almanacView.text.toString() != almanac) almanacView.text = SpannableString(almanac).apply {
            // Small and pale: the pictures must not outshine the date.
            PICTURES.findAll(almanac).forEach {
                setSpan(RelativeSizeSpan(.8f), it.range.first, it.range.last + 1, 0)
                setSpan(ForegroundColorSpan(0x8CFFFFFF.toInt()), it.range.first, it.range.last + 1, 0)
            }
        }
    }

    private fun scheduleAutoScrollResume() {
        lastAutoScrollResetJob?.cancel()
        lastAutoScrollResetJob = uiScope.launch {
            delay(15_000L)
            userScrolledUp = false
            jumpLatestBtn.visibility = View.GONE
            captionScrollView.post { scrollToLatest() }
        }
    }

    /** The night screen covers everything. */
    private var dark = false
    private var wakingTouch = false
    private var lastUse = SystemClock.uptimeMillis()
    private var lastShown: List<Any?> = emptyList()

    private fun isNight(st: EchoMuseUiState) = LocalDateTime.now().let { st.nightHours.covers(it.hour * 60 + it.minute) }

    /** Goes dark in the night hours after a minute without use. Returns true when the light has just come back. */
    private fun updateNight(st: EchoMuseUiState): Boolean {
        val now = SystemClock.uptimeMillis()
        val shown = listOf(st.card, st.image)
        val inUse = st.effectiveStage != ScreenStage.STANDBY || st.workingHere || st.voiceNote != VoiceNoteState.NONE ||
            shown != lastShown
        lastShown = shown
        if (inUse) lastUse = now
        val want = previewedScene == null && isNight(st) && now - maxOf(lastUse, roomUse) >= NIGHT_IDLE_MS
        if (want == dark) return false
        dark = want
        nightView.animate().cancel()
        if (want) {
            walk.stop()
            endIdleAct()
            releaseClip()
            nightView.alpha = 0f
            nightView.visibility = View.VISIBLE
            nightView.animate().alpha(1f).setDuration(1200).withEndAction { if (dark) setBrightness(0.01f) }.start()
        } else {
            nightView.visibility = View.GONE
        }
        return !want
    }

    private var calm = false
    private var roomFailed = false
    /** When somebody last touched Muse in its room, which does not leave the room. */
    private var roomUse = 0L
    /** Opened with the button: it stays while Muse works or is offline, until somebody leaves or something covers it. */
    private var roomAsked = false
    private var previewedRoom: String? = null
    private var previewedScene: RoomScene? = null

    /**
     * After a minute without use Muse's room covers the screen. When something is wrong, which the room would hide,
     * the ordinary screen stays and only dims: by a veil, so that it is darker than whatever brightness is set.
     */
    private fun updateCalm(st: EchoMuseUiState) {
        val now = SystemClock.uptimeMillis()
        if (st.previewRoom != previewedRoom) {
            previewedRoom = st.previewRoom
            previewedScene = RoomScene.values().firstOrNull { (if (it == RoomScene.ROOM) it.clip else it.spot) == st.previewRoom?.removeSuffix("-night")?.removeSuffix("-clip")?.removeSuffix("-swap") }
            if (previewedScene != null) lastUse = now - CALM_IDLE_MS
        }
        val busy = st.activity != null || st.workingHere || st.voiceNote != VoiceNoteState.NONE
        val want = st.effectiveStage == ScreenStage.STANDBY && !dark && (roomAsked || !st.nightDimEnabled) &&
            st.card == null && st.image == null && settingsOverlay.visibility != View.VISIBLE &&
            (roomAsked || now - lastUse >= CALM_IDLE_MS)
        val well = !busy && st.linkConnected && st.errorSeverity == ErrorSeverity.NONE
        val room = want && resumed && !roomFailed && (roomAsked || well)
        val wasOpen = roomView.isOpen
        if (room) showRoom(st) else roomView.close()
        if (wasOpen && !roomView.isOpen) roomAsked = false
        showRoomButton(waiting = roomView.isOpen && !roomView.isLive)
        if (roomView.isOpen != wasOpen) {
            // The room and Muse's portrait share the hardware decoder.
            if (roomView.isOpen) { walk.stop(); endIdleAct(); releaseClip() }
            else if (resumed) roomView.post { if (resumed) renderState(EchoMuseRuntime.state.value) }
        }
        val veil = want && !roomView.isOpen
        if (veil == calm) return
        calm = veil
        calmView.animate().alpha(if (veil) CALM_ALPHA else 0f).setDuration(if (veil) 1500 else 200).start()
    }

    private fun openRoom() {
        if (EchoMuseRuntime.state.value.nightDimEnabled) EchoMuseRuntime.toggleNightDim()
        roomAsked = true
        updateCalm(EchoMuseRuntime.state.value)
    }

    /** The room takes some seconds; until then the ordinary screen stays. */
    private fun showRoomButton(waiting: Boolean) {
        if (roomBtn.tag == waiting) return
        roomBtn.tag = waiting
        roomBtn.icon(R.drawable.ic_house, 26, if (waiting) mint else Color.WHITE)
        roomBtn.contentDescription = if (waiting) "部屋を準備中" else "Muse の部屋"
    }

    private fun showRoom(st: EchoMuseUiState) {
        val now = LocalDateTime.now()
        val forecast = st.weather?.forecast
        val today = forecast?.day(now.toLocalDate())
        val lamps = RoomLife.lampsLit(now.toLocalTime(), today?.sunrise, today?.sunset)
        val song = playingSong?.takeIf { it.playing }
        val scene = (previewedScene ?: RoomLife.sceneAt(now, song != null, lamps)).let { if (st.roomCrab) it else RoomLife.alone(it) }
        // Before the clip: a failure calls back at once.
        roomView.update(
            time = TIME_FMT.format(now),
            day = DATE_FMT.format(now),
            temperature = forecast?.temperatureAt(now)?.roundToInt(),
            code = forecast?.codeAt(now),
            dark = lamps,
            own = st.pinnedNotice.isEmpty() && song == null,
            words = st.pinnedNotice.ifEmpty { if (song != null) "♪ ${song.title}　${song.artist}" else scene.words },
            notice = when {
                !st.linkConnected -> "Muse につながっていません"
                st.approvalPending -> "Muse が確認を待っています"
                st.unreadMessages > 0 -> "新着 ${st.unreadMessages}件"
                else -> ""
            },
        )
        val preview = st.previewRoom?.takeIf { previewedScene != null }
        roomView.show(scene, preview?.endsWith("-night") ?: lamps, st.roomCrab, clipOnly = preview?.contains("-clip") == true)
        if (preview?.contains("-swap") == true && roomView.isLive) roomView.previewSwap()
    }

    private fun closeBriefCard(st: EchoMuseUiState) {
        val card = st.card ?: return
        if (card.kind.brief && st.effectiveStage == ScreenStage.STANDBY && SystemClock.uptimeMillis() - lastUse >= BRIEF_CARD_MS) {
            EchoMuseRuntime.closeCard(card.id, null)
        }
    }

    private var lastBrightness: Float? = null

    private fun setBrightness(value: Float) {
        if (lastBrightness == value) return
        lastBrightness = value
        window.attributes = window.attributes.apply { screenBrightness = value }
    }

    private var lastRenderedStage: ScreenStage? = null

    private fun renderState(st: EchoMuseUiState) {
        updateNight(st)
        updateCalm(st)
        if (dark) return
        val stage = st.effectiveStage
        if (stage != lastRenderedStage) {
            lastRenderedStage = stage
            applyImmersiveFullscreen()
            if (stage == ScreenStage.CALL) {
                // Always dismiss settings overlay when a call starts so the Hang-up button is never covered.
                settingsOverlay.visibility = View.GONE
                userScrolledUp = false
                jumpLatestBtn.visibility = View.GONE
                lastLiveVideoW = 0
                lastLiveVideoH = 0
            }
        }
        val applyLowBrightness = st.nightDimEnabled && stage != ScreenStage.CALL
        dimScrimView.visibility = if (applyLowBrightness) View.VISIBLE else View.GONE
        setBrightness(if (applyLowBrightness) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)

        // Perimeter frame signal
        val turn = steadyTurn(st)
        val sig = when {
            turn == Turn.CONNECT -> PerimeterFrameView.SignalMode.CONNECTING
            turn == Turn.LISTEN -> PerimeterFrameView.SignalMode.LISTENING
            turn == Turn.WAIT || turn == Turn.WORK -> PerimeterFrameView.SignalMode.THINKING
            turn == Turn.SPEAK -> PerimeterFrameView.SignalMode.SPEAKING
            st.errorSeverity == ErrorSeverity.AUTH_REQUIRED -> PerimeterFrameView.SignalMode.ERROR
            st.errorSeverity == ErrorSeverity.NETWORK_WARNING -> PerimeterFrameView.SignalMode.WARNING
            else -> PerimeterFrameView.SignalMode.OFF
        }
        perimeterView.setSignal(sig, applyLowBrightness)
        perimeterView.setCountdown(if (sig == PerimeterFrameView.SignalMode.LISTENING) st.hangupSeconds else 0)

        standbyContainer.visibility = if (stage == ScreenStage.STANDBY) View.VISIBLE else View.GONE
        callContainer.visibility = if (stage == ScreenStage.CALL) View.VISIBLE else View.GONE
        setupContainer.visibility = if (stage == ScreenStage.SETUP) View.VISIBLE else View.GONE

        if (stage != ScreenStage.STANDBY) walk.stop()
        // The live H.264 decoder and local avatar clips share the hardware decoder.
        if (stage == ScreenStage.SETUP || (stage == ScreenStage.CALL && st.videoCallEnabled)) releaseClip()
        ensureStillBitmapLoaded(st.avatarAssets)

        when (stage) {
            ScreenStage.STANDBY -> renderStandby(st)
            ScreenStage.CALL -> { endIdleAct(); renderCall(st, turn) }
            ScreenStage.SETUP -> renderSetup(st)
        }
        renderCard(st.card, stage)
        imagePanel.visibility = if (st.image != null && stage != ScreenStage.SETUP) View.VISIBLE else View.GONE
        if (st.image !== renderedImage) renderImage(st.image)
        renderDoing(st, stage)
        if (settingsOverlay.visibility == View.VISIBLE) renderSettings(st)
    }

    private fun renderImage(image: ShownImage?) {
        renderedImage = image
        val document = image?.document
        imageView.show(image?.bitmap, image?.id ?: 0L)
        imageClose.visibility = if (document == null) View.VISIBLE else View.GONE
        imageZoom.visibility = imageClose.visibility
        imageCaption.text = image?.caption
        imageCaption.visibility = if (image?.caption.isNullOrEmpty()) View.GONE else View.VISIBLE
        documentPanel.visibility = if (document == null) View.GONE else View.VISIBLE
        documentPdf.visibility = if (document?.html == null) View.GONE else View.VISIBLE
        if (document?.html != null) documentPage.text = ""
        documentView.show(document)
    }

    /** What Muse is doing, for the panel above it: a heading, details, and whether it goes on. */
    private data class Doing(val heading: String, val details: String, val running: Boolean, val page: Boolean)

    private fun doing(st: EchoMuseUiState): Doing? {
        val task = st.browser
        val activity = st.activity
        return when {
            task?.finished == false -> Doing("検索中" + if (task.steps > 0) "  ${task.steps}手目" else "",
                task.title.ifEmpty { task.site }.ifEmpty { "ページを開いています" }, running = true, page = task.screenshot != null)
            // In a call the coloured bar already says that Muse thinks or writes; here only what it works on.
            activity != null && (st.callPhase == CallPhase.IDLE || activity.code == AvatarSync.CLIP_MAKING ||
                activity.code != "responding" && details(activity).isNotEmpty()) -> Doing(
                when (activity.code) {
                    AvatarSync.CLIP_MAKING -> "作っています"
                    "responding" -> "返事を書いています"
                    else -> if (st.activityHere) "作業中" else "作業中（Echo 以外からの用事）"
                },
                details(activity),
                running = true, page = task?.screenshot != null,
            )
            task != null -> Doing("検索が終わりました", task.title.ifEmpty { task.site }, running = false, page = task.screenshot != null)
            else -> null
        }
    }

    /** Without what Muse sends when it has nothing more to say about its work. */
    private fun details(activity: MuseActivity): String =
        activity.text.takeUnless { it.trim().lowercase().removePrefix("is ") in setOf("working", "responding") }.orEmpty()

    private var lastDoing: Doing? = null
    private var doingEndedAt = 0L

    /** Above the avatar, which works meanwhile. The page itself is shown only when asked for. */
    private fun renderDoing(st: EchoMuseUiState, stage: ScreenStage) {
        val now = SystemClock.uptimeMillis()
        var shown = doing(st)
        if (shown != null) {
            lastDoing = shown
            doingEndedAt = 0L
        } else if (lastDoing != null) {
            // Between two steps Muse is idle for a moment; the panel must not blink.
            if (doingEndedAt == 0L) {
                doingEndedAt = now
                browserPanel.postDelayed({ if (resumed) renderState(EchoMuseRuntime.state.value) }, DOING_HOLD_MS + 20)
            }
            if (now - doingEndedAt < DOING_HOLD_MS) shown = lastDoing else lastDoing = null
        }
        val visible = shown != null && stage != ScreenStage.SETUP
        browserPanel.visibility = if (visible) View.VISIBLE else View.GONE
        if (shown == null || !visible) return
        // On the standby screen Muse walks from side to side.
        val (x, y, w) = if (stage == ScreenStage.CALL) Triple(14, 66, 340)
            else Triple(((standbyPrimaryCard.parent as View).x.toInt() - 8).coerceIn(8, 604), 8, 348)
        (browserPanel.layoutParams as FrameLayout.LayoutParams).let {
            if (it.leftMargin != x || it.topMargin != y) browserPanel.layoutParams = FrameLayout.LayoutParams(w, BROWSER_HEIGHT).apply { leftMargin = x; topMargin = y }
        }
        browserSpinner.visibility = if (shown.running) View.VISIBLE else View.GONE
        browserOpen.visibility = if (shown.page) View.VISIBLE else View.GONE
        val text = listOf(shown.heading, shown.details).filter { it.isNotEmpty() }.distinct().joinToString("\n")
        if (browserText.text.toString() != text) browserText.text = text
    }

    private fun renderStandby(st: EchoMuseUiState) {
        val muted = st.hardwareMicMuted
        val blocked = muted && st.errorSeverity == ErrorSeverity.NONE
        standbyPrimaryCard.isEnabled = !blocked
        talk.isEnabled = !blocked
        val action = when (st.errorSeverity) {
            ErrorSeverity.AUTH_REQUIRED -> "再ペアリングを開始"
            ErrorSeverity.NETWORK_WARNING -> "再接続"
            else -> when {
                blocked -> "上のボタンでマイクをON"
                st.voiceNote == VoiceNoteState.RECORDING -> "取り消し"
                st.callVoice == CallVoice.MUTED -> "声なしで話す"
                st.callVoice == CallVoice.SILENT -> "サイレント"
                else -> "タップして話す"
            }
        }
        val recording = st.voiceNote == VoiceNoteState.RECORDING
        val noteText = if (recording) "今すぐ送る" else "声で送る"
        val noteUsable = st.errorSeverity == ErrorSeverity.NONE && !blocked
        noteButton.visibility = if (noteUsable) View.VISIBLE else View.GONE
        (talk.layoutParams as FrameLayout.LayoutParams).let {
            val width = if (noteUsable) 206 else 328
            if (it.width != width) { it.width = width; talk.layoutParams = it }
        }
        if (noteButton.text != noteText) {
            noteButton.text = noteText
            noteButton.background = roundedBg(if (recording) mint else 0xFF2B3A6B.toInt(), 30f)
            noteButton.setTextColor(if (recording) ink else Color.WHITE)
        }
        if (talk.text != action) {
            talk.text = action
            val inset = if (blocked || st.errorSeverity != ErrorSeverity.NONE) 0 else 14
            talk.setPadding(inset, 0, inset, 0)
            talk.background = roundedBg(if (blocked || recording) 0xFF39415F.toInt() else mint, 30f)
            talk.setTextColor(if (blocked || recording) Color.WHITE else ink)
            if (blocked || st.errorSeverity != ErrorSeverity.NONE) talk.setCompoundDrawables(null, null, null, null)
            else if (recording) talk.icon(R.drawable.ic_close, 26, Color.WHITE)
            else talk.icon(R.drawable.ic_mic, 26, ink)
        }
        if (micState.tag != muted) {
            micState.tag = muted
            micState.visibility = if (muted) View.VISIBLE else View.GONE
            almanacView.visibility = if (muted) View.GONE else View.VISIBLE // there is room for one of them
        }
        if (standbyNightBtn.tag != st.nightDimEnabled) {
            standbyNightBtn.tag = st.nightDimEnabled
            standbyNightBtn.icon(if (st.nightDimEnabled) R.drawable.ic_sun else R.drawable.ic_moon, 26)
            standbyNightBtn.contentDescription = if (st.nightDimEnabled) "通常の明るさ" else "夜間モード"
        }
        pinnedNoticeView.text = st.pinnedNotice
        pinnedNoticeView.visibility = if (st.pinnedNotice.isEmpty()) View.GONE else View.VISIBLE
        spreadColumn()
        renderMessage(st)
        linkStatusView.text = if (st.linkConnected) "" else st.linkStatusText
        weatherView.update(st.weather, LocalDateTime.now())
        val hasAvatar = st.errorSeverity == ErrorSeverity.NONE && st.avatarAssets.hasAnyMedia
        standbyPrimaryTitle.visibility = if (hasAvatar) View.GONE else View.VISIBLE
        if (hasAvatar) {
            if (loadedStillBitmap != null) {
                standbyAvatarImage.setImageBitmap(loadedStillBitmap)
                standbyAvatarImage.visibility = View.VISIBLE
            } else {
                standbyAvatarImage.visibility = View.GONE
            }
            if (!roomView.isOpen) showClip(standbyAvatarVideo, standbyClip(st), st.avatarAssets)
            standbyPrimaryCard.setOnClickListener {
                EchoMuseRuntime.startVoiceCall()
            }
            standbyPrimaryCard.setOnLongClickListener(null)
        } else {
            releaseClip()
            endIdleAct()
            standbyAvatarVideo.visibility = View.GONE
            standbyAvatarImage.visibility = View.GONE
            standbyPrimaryTitle.text = st.errorMessage.ifEmpty { st.museName } +
                if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) "\n長押しでWi-Fi設定" else ""
            standbyPrimaryCard.setOnClickListener {
                when (st.errorSeverity) {
                    ErrorSeverity.AUTH_REQUIRED -> EchoMuseRuntime.openSetupStep(2)
                    ErrorSeverity.NETWORK_WARNING -> EchoMuseRuntime.reconnectNow()
                    else -> EchoMuseRuntime.startVoiceCall()
                }
            }
            standbyPrimaryCard.setOnLongClickListener(null)
            if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) {
                standbyPrimaryCard.setOnLongClickListener {
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    true
                }
            }
        }
    }

    private fun voiceName(voice: CallVoice) = when (voice) {
        CallVoice.ON -> "声あり"
        CallVoice.MUTED -> "声なし"
        CallVoice.SILENT -> "サイレント"
    }

    /** Whose turn it is in a call. [WORK]: Muse goes on with a task, but listens. */
    private enum class Turn { NONE, CONNECT, WAIT, WORK, LISTEN, SPEAK }

    private var shownTurn = Turn.NONE
    private var listenSince = 0L

    /**
     * Between the steps of its work Muse is free for a moment. "Speak now" therefore appears only when it lasts, so
     * a search is one stretch of violet and not a flicker between the colours.
     */
    private fun steadyTurn(st: EchoMuseUiState): Turn {
        val now = SystemClock.uptimeMillis()
        val turn = when (st.callPhase) {
            CallPhase.IDLE -> Turn.NONE
            CallPhase.CONNECTING, CallPhase.WAKING_VM -> Turn.CONNECT
            CallPhase.THINKING -> Turn.WAIT
            CallPhase.SPEAKING -> Turn.SPEAK
            CallPhase.LISTENING -> if (st.workingHere) Turn.WORK else Turn.LISTEN
        }
        if (turn != Turn.LISTEN) {
            listenSince = 0L
            shownTurn = turn
        } else if (shownTurn != Turn.LISTEN) {
            if (listenSince == 0L) {
                listenSince = now
                if (shownTurn != Turn.CONNECT) callStatus.postDelayed({ if (resumed) renderState(EchoMuseRuntime.state.value) }, TURN_HOLD_MS + 20)
            }
            if (shownTurn == Turn.CONNECT || shownTurn == Turn.NONE || now - listenSince >= TURN_HOLD_MS) shownTurn = Turn.LISTEN
        }
        return shownTurn
    }

    private fun renderCall(st: EchoMuseUiState, turn: Turn) {
        callName.text = st.museName
        if (voiceButton.tag != st.callVoice) {
            voiceButton.tag = st.callVoice
            val on = st.callVoice == CallVoice.ON
            voiceButton.text = voiceName(st.callVoice)
            voiceButton.contentDescription = "Muse の答え方：${voiceName(st.callVoice)}"
            voiceButton.icon(if (on) R.drawable.ic_sound else R.drawable.ic_sound_off, 24, Color.WHITE)
        }
        val countdown = st.callPhase == CallPhase.LISTENING && st.hangupSeconds > 0
        callStatus.show(when {
            st.callPhase == CallPhase.CONNECTING -> CallStatus(SKY, null, "つないでいます", "少しお待ちください")
            st.callPhase == CallPhase.WAKING_VM -> CallStatus(SKY, null, "Muse を起こしています", "5〜15秒かかります")
            turn == Turn.WAIT -> CallStatus(VIOLET, null, if (st.composing) "返事を書いています" else "考えています", "")
            turn == Turn.SPEAK -> CallStatus(GREEN, R.drawable.ic_sound, if (st.callVoice == CallVoice.ON) "Muse が話しています" else "Muse が答えています", "")
            turn == Turn.WORK && !st.hardwareMicMuted -> CallStatus(VIOLET, R.drawable.ic_mic, if (st.browser?.finished == false) "検索中" else "作業中", "話しかけてもOK", listening = true)
            st.hardwareMicMuted -> CallStatus(RED, R.drawable.ic_muted, "マイクが OFF です", "上のボタンで ON")
            countdown -> CallStatus(AMBER, R.drawable.ic_mic, "あと${st.hangupSeconds}秒で終了", "話すと続きます")
            else -> CallStatus(CYAN, R.drawable.ic_mic, "話してください", "", listening = true)
        }, st.micRms)
        // Keep the surface attached while waiting for the first live frame.
        val live = st.videoCallEnabled && st.liveVideoActive
        callLiveVideoView.visibility = when {
            live -> View.VISIBLE
            st.videoCallEnabled -> View.INVISIBLE
            else -> View.GONE
        }
        if (live && st.liveVideoWidth > 0 && st.liveVideoHeight > 0 &&
            (st.liveVideoWidth != lastLiveVideoW || st.liveVideoHeight != lastLiveVideoH)) {
            lastLiveVideoW = st.liveVideoWidth
            lastLiveVideoH = st.liveVideoHeight
            applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
        }
        val assets = st.avatarAssets
        val clip = if (st.videoCallEnabled) null else when (turn) {
            Turn.CONNECT -> assets.wakingClip
            Turn.WAIT, Turn.WORK -> workClip(st.activity, assets)
            Turn.SPEAK -> assets.extraClips[AvatarSync.CLIP_CALL_IDLE] ?: assets.idleClip
            else -> assets.idleClip
        }
        val now = SystemClock.uptimeMillis()
        if (clip != wantedCallClip) {
            wantedCallClip = clip
            wantedCallClipAt = now
            callAvatarVideo.postDelayed({ if (resumed) renderState(EchoMuseRuntime.state.value) }, CLIP_SETTLE_MS + 20)
        }
        val settled = clipTarget !== callAvatarVideo || now - wantedCallClipAt >= CLIP_SETTLE_MS
        showClip(callAvatarVideo, if (settled) clip else playingClip, assets)
        val still = !live && loadedStillBitmap != null
        if (still) callAvatarImage.setImageBitmap(loadedStillBitmap)
        callAvatarImage.visibility = if (still) View.VISIBLE else View.GONE
        val visualize = !live && !still && clip == null
        stageVisualizer.visibility = if (visualize) View.VISIBLE else View.GONE
        if (visualize) stageVisualizer.updateState(st.callPhase, st.micRms)
        val (newLinks, oldLinks) = st.shared.partition { it.item.atMs >= st.callStartedAtMs }
        val past = TalkLog.rows(TalkLog.before(st.talk, st.callStartedAtMs), oldLinks)
        val current = TalkLog.rows(TalkLog.current(st.talk, st.callLines, st.callStartedAtMs), newLinks).ifEmpty {
            if (st.callPhase == CallPhase.LISTENING && !st.workingHere) listOf(TalkRow.Text(listOf(TalkLine("", false, "どうぞ、お話しください。", 0L)))) else emptyList()
        }
        if (past != renderedPast || current != renderedCurrent) {
            if (past != renderedPast) showTalk(pastTalk, renderedPast, past, isPast = true)
            showTalk(currentTalk, renderedCurrent, current, isPast = false)
            renderedPast = past
            renderedCurrent = current
            if (!userScrolledUp) captionScrollView.post { scrollToLatest() }
        }
        callApproval.visibility = if (st.approvalPending) View.VISIBLE else View.GONE
        val talkTop = if (st.approvalPending) 124 else 78
        (captionScrollView.layoutParams as FrameLayout.LayoutParams).let {
            if (it.topMargin != talkTop) {
                it.topMargin = talkTop
                it.height = 460 - talkTop
                captionScrollView.layoutParams = it
                if (!userScrolledUp) captionScrollView.post { scrollToLatest() }
            }
        }
        bargeInBtn.visibility = if (st.callPhase == CallPhase.SPEAKING) View.VISIBLE else View.GONE
    }

    /** A long answer that came at once is read from its beginning. */
    private fun scrollToLatest() {
        val lastText = currentTalk.getChildAt(currentTalk.childCount - 1) as? TextView
        val lastLine = (renderedCurrent?.lastOrNull() as? TalkRow.Text)?.lines?.last()
        val layout = lastText?.layout
        if (EchoMuseRuntime.state.value.callVoice != CallVoice.SILENT || layout == null || lastLine == null) {
            captionScrollView.fullScroll(View.FOCUS_DOWN)
            return
        }
        val start = (lastText.text.length - lastLine.text.length).coerceAtLeast(0)
        captionScrollView.smoothScrollTo(0, currentTalk.top + lastText.top + layout.getLineTop(layout.getLineForOffset(start)))
    }

    /** While Muse speaks only the last text grows, so the other rows are left as they are. */
    private fun showTalk(column: LinearLayout, before: List<TalkRow>?, rows: List<TalkRow>, isPast: Boolean) {
        val same = before.orEmpty().zip(rows).takeWhile { (a, b) -> a == b }.size
        while (column.childCount > same) column.removeViewAt(column.childCount - 1)
        rows.drop(same).forEach { row ->
            when (row) {
                is TalkRow.Link -> column.addSharedRow(row.entry)
                is TalkRow.Text -> column.addView(TextView(this).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPast) 21f else 26f)
                    setLineSpacing(dp(if (isPast) 4 else 6).toFloat(), if (isPast) 1.1f else 1.15f)
                    setTextColor(if (isPast) 0xFFA9B4D0.toInt() else Color.WHITE)
                    text = talkText(row.lines, times = isPast)
                }, MATCH_PARENT, WRAP_CONTENT)
            }
        }
    }

    /** A picture, sound or video that opens again when tapped. */
    private fun LinearLayout.addSharedRow(entry: SharedEntry) {
        val item = entry.item
        val action = when (item.kind) {
            SharedItem.Kind.IMAGE -> "画像を見る"
            SharedItem.Kind.SOUND -> "音声を聞く"
            SharedItem.Kind.DOCUMENT -> "書類を見る"
            SharedItem.Kind.VIDEO -> "YouTube の動画を見る"
            SharedItem.Kind.MUSIC -> "YouTube の曲を聴く"
        }
        val title = item.title.ifEmpty { "無題" }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(0xFF2B3A6B.toInt(), 16f)
            setPadding(12, 10, 12, 10)
            setOnClickListener { EchoMuseRuntime.openShared(item) }
        }
        val thumb = entry.thumb?.let { BitmapFactory.decodeFile(it.path) }
        if (thumb != null) {
            row.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(thumb)
            }, LinearLayout.LayoutParams(84, 84).apply { marginEnd = 14 })
        }
        row.addView(label("▶ $action  ${ChatMessage(title, item.atMs).timeLabel()}\n$title", 20).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setLineSpacing(4f, 1.05f)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 6, 0, 6) })
    }

    /** The user's words are green. With [times], a pause of 10 minutes or more begins with the time. */
    private fun talkText(lines: List<TalkLine>, times: Boolean) = SpannableStringBuilder().apply {
        var before = 0L
        lines.forEach { line ->
            if (isNotEmpty()) append("\n")
            if (times && line.atMs - before >= 600_000L) {
                append("― ${ChatMessage(line.text, line.atMs).timeLabel()} ―\n")
            }
            before = line.atMs
            if (line.fromUser) append("あなた： ${line.text}", ForegroundColorSpan(mint), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            else append(line.text)
        }
    }

    private fun renderSetup(st: EchoMuseUiState) {
        val step = st.effectiveSetupStep
        setupCloseBtn.visibility = if (st.hasSdkToken && st.isPaired) View.VISIBLE else View.GONE

        setupPrimaryBtn.background = roundedBg(if (step == 2 && st.pairingWindowOpen) 0xFFF59E0B.toInt() else mint, 30f)
        when (step) {
            1 -> {
                setupStepHeader.text = "SDKトークン"
                setupTitle.text = "トークンの登録"
                setupStatus.text = if (st.hasSdkToken) {
                    "登録済み: ${st.sdkTokenMasked}\n(${st.sdkTokenFingerprint})"
                } else {
                    "gadgets.muse.ai の Settings > SDK tokens で発行した 48文字のトークン（mgst_...）を登録してください。"
                }
                if (st.hasSdkToken) {
                    setupPrimaryBtn.text = "次へ：ペアリング ▶"
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(2) }
                    setupSecondaryBtn.visibility = View.VISIBLE
                    setupSecondaryBtn.text = "変更"
                    setupSecondaryBtn.setOnClickListener { showTokenInputDialog() }
                } else {
                    setupPrimaryBtn.text = "画面でトークンを入力"
                    setupPrimaryBtn.setOnClickListener { showTokenInputDialog() }
                    setupSecondaryBtn.visibility = View.GONE
                }

                setupHelpTitle.text = "PCから登録する場合"
                setupHelp.text = "USBで接続し、リポジトリ直下で次のコマンドを実行します。\npwsh scripts/set-sdk-token.ps1 mgst_..."
            }
            2 -> {
                setupStepHeader.text = "Bluetooth ペアリング"
                setupTitle.text = "${st.bleName}"
                if (st.pairingWindowOpen) {
                    val mm = st.pairingRemainingSec / 60
                    val ss = st.pairingRemainingSec % 60
                    setupStatus.text = "📡 受付中（残り %02d:%02d）\n%s".format(mm, ss, st.pairingStatusText)
                    setupPrimaryBtn.text = "受付を停止"

                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.stopBlePairing() }
                } else {
                    setupStatus.text = st.pairingStatusText.ifEmpty { "受付を開始すると、10分間接続できます。" }
                    setupPrimaryBtn.text = "受付を開始（10分間）"
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.startBlePairing() }
                }
                setupSecondaryBtn.visibility = View.VISIBLE
                setupSecondaryBtn.text = "◀ トークン"
                setupSecondaryBtn.setOnClickListener {
                    EchoMuseRuntime.stopBlePairing()
                    EchoMuseRuntime.openSetupStep(1)
                }

                setupHelpTitle.text = "スマホの Muse アプリで接続"
                setupHelp.text = "Settings → Devices → Developer mode で「Allow community devices」を有効にします。\n" +
                    "「Add Device」から上のデバイスを選び、表示されたWi-Fiに接続してください。"
            }
            else -> {
                setupStepHeader.text = "接続完了"
                setupTitle.text = "✓ ${st.museName} とペアリング完了"
                setupStatus.text = "ノードID: ${st.nodeId}\n状態: ${st.linkStatusText}"
                setupPrimaryBtn.text = "スマートディスプレイを開始 ▶"

                setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(null) }
                setupSecondaryBtn.visibility = View.GONE

                setupHelpTitle.text = "使い方"
                setupHelp.text = "・「Hey Muse」と話しかけるか、待機画面の「タップして話す」を押すとリアルタイム音声対話が始まります。\n" +
                    "・「さようなら」と言うか右下の「終了」を押すと待機時計に戻ります。"
            }
        }
    }

    private fun renderSettings(st: EchoMuseUiState) {
        fun TextView.selectOption(selected: Boolean) {
            if (tag == selected) return
            tag = selected
            isSelected = selected
            setTextColor(if (selected) ink else Color.WHITE)
            background = if (selected) roundedBg(mint, 24f) else roundedBg(0x12FFFFFF, 24f, 0x2BFFFFFF, 1)
        }
        wakeSwitch.isChecked = st.wakeWordEnabled
        nightSwitch.isChecked = st.nightHours.enabled
        crabSwitch.isChecked = st.roomCrab
        listOf(st.nightHours.start, st.nightHours.end).forEachIndexed { i, minute ->
            nightTimes[i].text = NightHours.text(minute)
            nightTimes[i].alpha = if (st.nightHours.enabled) 1f else 0.4f
        }
        sensitivityButtons.forEach { (level, button) -> button.selectOption(level == st.wakeSensitivity) }
        modeButtons.forEachIndexed { i, button -> button.selectOption((i == 1) == st.videoCallEnabled) }
        voiceOptions.forEachIndexed { i, button -> button.selectOption(i == st.callVoice.ordinal) }
        tokenStatus.text = if (st.hasSdkToken) "登録済み" else "未登録"
        pairStatus.text = st.bleName + " ・ " + if (st.isPaired) st.linkStatusText else "未接続"
    }

    private fun stillCacheKey(assets: AvatarAssets): String? {
        val file = assets.stillFile?.takeIf { it.isFile } ?: return null
        return "${assets.idleClip?.lastModified()}|${assets.ownerKey}|${file.absolutePath}|${assets.revision}|${assets.stillVersion}|${file.lastModified()}|${file.length()}"
    }

    private fun ensureStillBitmapLoaded(assets: AvatarAssets) {
        val key = stillCacheKey(assets)
        if (key == loadedStillKey) return
        loadedStillKey = key
        val path = assets.stillFile?.takeIf { it.isFile }?.absolutePath
        loadedStillBitmap = if (path != null) {
            try {
                BitmapFactory.decodeFile(path)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        // Seen until a clip runs. The account's still has a grey background and other colours than the clips.
        val clip = assets.idleClip ?: return
        uiScope.launch {
            val picture = withContext(Dispatchers.IO) { firstPicture(clip) } ?: return@launch
            if (loadedStillKey != key) return@launch
            loadedStillBitmap = picture
            if (resumed) renderState(EchoMuseRuntime.state.value)
        }
    }

    private fun firstPicture(clip: File): Bitmap? {
        val reader = android.media.MediaMetadataRetriever()
        return try {
            reader.setDataSource(clip.path)
            reader.getFrameAtTime(0)
        } catch (_: RuntimeException) {
            null
        } finally {
            reader.release()
        }
    }

    private fun avatarVideo() = TextureView(this).apply {
        visibility = View.GONE
        isOpaque = false
        val view = this
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                if (resumed && view.isShown) renderState(EchoMuseRuntime.state.value)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                if (view === clipTarget) clipPlayer?.let { fitClip(view, it.videoWidth, it.videoHeight) }
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (view === clipTarget) releaseClip()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun showClip(view: TextureView, file: File?, assets: AvatarAssets) {
        view.visibility = if (file == null) View.GONE else View.VISIBLE
        if (view === clipTarget && playingClip == file && playingAssets == assets) return
        val lastFrame = if (view === clipTarget && clipVisible && file != null && resumed && view.isShown) view.bitmap else null
        releaseClip()
        if (file == null) lastPictures[view]?.visibility = View.GONE
        if (!resumed || file == null) return
        val texture = view.surfaceTexture ?: return
        val player = MediaPlayer()
        clipPlayer = player
        clipTarget = view
        playingClip = file
        playingAssets = assets
        // The new clip fades in over the last picture of the old one, or over the still behind the view.
        view.animate().cancel()
        view.alpha = 0f
        (view.parent as? View)?.let { lastPicture(view).apply {
            animate().cancel()
            alpha = 1f
            imageMatrix = view.getTransform(null)
            setImageBitmap(lastFrame)
            visibility = if (lastFrame == null) View.GONE else View.VISIBLE
        } }
        fun appear() {
            if (player !== clipPlayer || clipVisible) return
            clipVisible = true
            view.animate().alpha(1f).setDuration(CLIP_FADE_MS).withEndAction { lastPicture(view).apply { visibility = View.GONE; setImageBitmap(null) } }.start()
        }
        try {
            player.setDataSource(file.absolutePath)
            val surface = Surface(texture)
            try {
                player.setSurface(surface)
            } finally {
                surface.release()
            }
            player.setVolume(0f, 0f)
            player.isLooping = true
            player.setOnVideoSizeChangedListener { mp, w, h ->
                if (mp === clipPlayer) fitClip(view, w, h)
            }
            player.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) appear()
                false
            }
            player.setOnPreparedListener {
                if (it === clipPlayer) {
                    it.start()
                    view.postDelayed({ appear() }, 500L) // in case the first picture is not announced
                }
            }
            player.setOnErrorListener { mp, _, _ ->
                if (mp === clipPlayer) releaseClip()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            releaseClip()
        }
    }

    private val lastPictures = HashMap<TextureView, ImageView>()

    /** Lies directly below [view]. */
    private fun lastPicture(view: TextureView): ImageView = lastPictures.getOrPut(view) {
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
            visibility = View.GONE
            val parent = view.parent as FrameLayout
            parent.addView(this, parent.indexOfChild(view), FrameLayout.LayoutParams(view.layoutParams as FrameLayout.LayoutParams))
        }
    }

    private var clipVisible = false

    private fun releaseClip() {
        clipVisible = false
        val player = clipPlayer
        clipPlayer = null
        clipTarget = null
        playingClip = null
        playingAssets = null
        player?.release()
    }

    /** Portrait clips are made for a full phone screen: show the square around Muse, as its display crop says. */
    private fun fitClip(view: TextureView, videoW: Int, videoH: Int) {
        if (videoH <= videoW || videoW <= 0) return applyAspectFitMatrix(view, videoW, videoH)
        val scaleY = videoH.toFloat() / videoW
        view.setTransform(Matrix().apply {
            setScale(1f, scaleY)
            postTranslate(0f, view.height * (.5f - .39f * scaleY))
        })
    }

    private fun applyAspectFitMatrix(view: TextureView, videoW: Int, videoH: Int) {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val videoAspect = videoW.toFloat() / videoH.toFloat()
        val viewAspect = vw / vh
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
        val m = Matrix()
        m.setScale(scaleX, scaleY, vw / 2f, vh / 2f)
        view.setTransform(m)
    }

    private fun roundedOutline(radiusPx: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int = 0,
        strokeWidthPx: Int = 0,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
