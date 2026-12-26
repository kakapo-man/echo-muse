package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.random.Random

/**
 * Muse's room over the whole screen, while nobody uses the Echo. The clips are rendered beforehand (scripts/room):
 * they stand in when the room that Muse walks about in ([RoomLive]) does not work.
 * [onFailure]: the clip does not play either, show the ordinary screen. [onLeave]: somebody wants the ordinary screen.
 */
internal class RoomView(context: Context, private val onFailure: () -> Unit, onLeave: () -> Unit) : FrameLayout(context) {
    private val video = TextureView(context)
    private val lastPicture = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val clock = words(100).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        letterSpacing = -0.04f
    }
    private val date = words(25)
    private val doing = words(22)
    private val news = words(21).apply {
        gravity = Gravity.CENTER
        setPadding(18, 0, 18, 0)
        background = GradientDrawable().apply { cornerRadius = 8f; setColor(0xFFC93B4A.toInt()) }
    }
    private val icons = WeatherIcons()
    private var weather: Pair<Int, Boolean>? = null
    private val sky = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            weather?.let { (code, dark) -> icons.draw(canvas, width / 2f, height / 2f, code, dark, 1.25f) }
        }
    }

    /** The words and buttons over the room. They never stay in one place for long, or they would burn into the screen. */
    private val hud = FrameLayout(context)
    private var swapped = false
    private var touchedAt = 0L
    private var nextSwap = 0L
    private var nextShift = 0L
    private var shift = 0

    private var player: MediaPlayer? = null
    private var clip = 0
    private var moving = false

    private var live: RoomLive? = null
    private var liveReady = false
    private var liveWords: String? = null
    private var liveAgainAt = 0L
    private val leave: TextView = button("戻る") { onLeave() }
    private val view: TextView = button("部屋全体") {
        live?.changeView()
        showViewName()
    }

    val isOpen get() = clip != 0 || live != null

    /** Muse can be touched. Otherwise the first touch brings the ordinary screen back. */
    val isLive get() = live != null && liveReady

    init {
        visibility = GONE
        setBackgroundColor(0xFF1C2340.toInt())
        addView(lastPicture, MATCH_PARENT, MATCH_PARENT)
        addView(video, MATCH_PARENT, MATCH_PARENT)
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xD90A1536.toInt(), 0x0A1536))
        }, LayoutParams(MATCH_PARENT, 210, Gravity.BOTTOM))
        addView(hud, MATCH_PARENT, MATCH_PARENT)
        listOf(clock, sky, date, doing, news, leave, view).forEach { hud.addView(it) }
        arrange()
        isClickable = true // nothing behind the room is touched
        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = play()
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                release()
                return true
            }
        }
    }

    /** Everything on its side of the screen: the clock left and the buttons right, or [swapped]. */
    private fun arrange() {
        fun put(view: View, atStart: Boolean, margin: Int, y: Int, w: Int, h: Int) {
            val left = atStart != swapped
            // The news hangs from the top; the rest stands on the bottom, however tall the screen is.
            val up = view === news
            view.layoutParams = LayoutParams(w, h, (if (up) Gravity.TOP else Gravity.BOTTOM) or if (left) Gravity.LEFT else Gravity.RIGHT).apply {
                if (up) topMargin = y else bottomMargin = PanelFrame.HEIGHT - y - h
                if (left) leftMargin = margin else rightMargin = margin
            }
        }
        put(clock, true, 30, 366, 290, 104)
        put(sky, true, 326, 382, 40, 40)
        put(date, true, 374, 384, 560, 36)
        put(doing, true, 330, 424, 440, 36)
        put(news, false, 18, 18, LayoutParams.WRAP_CONTENT, 44)
        put(leave, false, 18, 394, 148, 68)
        put(view, false, 18, 314, 148, 68)
        listOf(clock, date, doing).forEach { it.gravity = Gravity.CENTER_VERTICAL or if (swapped) Gravity.RIGHT else Gravity.LEFT }
    }

    /** Every second. A few pixels every 30 seconds and the other side every 5 to 10 minutes, as on the ordinary screen. */
    private fun keepMoving() {
        val now = SystemClock.uptimeMillis()
        if (nextSwap == 0L) nextSwap = now + Random.nextLong(300_000, 600_001)
        if (now - touchedAt < 15_000) return // no button moves away from a finger
        if (now >= nextSwap) swap()
        else if (now >= nextShift) {
            val (x, y) = SHIFTS[shift]
            shift = (shift + 1) % SHIFTS.size
            nextShift = now + 30_000
            hud.animate().translationX(x).translationY(y).setDuration(2000).start()
        }
    }

    private fun swap() {
        val now = SystemClock.uptimeMillis()
        nextSwap = now + Random.nextLong(300_000, 600_001)
        nextShift = now + 30_000
        hud.animate().alpha(0f).setDuration(600).withEndAction {
            swapped = !swapped
            arrange()
            hud.animate().alpha(1f).setDuration(600).start()
        }.start()
    }

    /** For trying it out: the clock on the right now. */
    fun previewSwap() {
        if (!swapped && hud.alpha == 1f) swap()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        touchedAt = SystemClock.uptimeMillis()
        return super.dispatchTouchEvent(event)
    }

    fun show(scene: RoomScene, lampsLit: Boolean, crab: Boolean, clipOnly: Boolean = false) {
        if (!clipOnly && SystemClock.elapsedRealtime() >= liveAgainAt) showLive(scene, lampsLit, crab)
        else {
            closeLive()
            showClip(scene, lampsLit)
        }
    }

    /** Width by height. The room itself has no size before it is first shown, so its parent is asked. */
    private fun shape(): Float {
        val whole = parent as? View
        return if (whole != null && whole.height > 0) whole.width / whole.height.toFloat() else 2f
    }

    private fun showLive(scene: RoomScene, lampsLit: Boolean, crab: Boolean) {
        val room = live ?: RoomLive(context, shape()).also {
            if (clip != 0) close()
            live = it
            addView(it, 2, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            animate().cancel()
            alpha = 0f // the ordinary screen stays until the room is there
            visibility = VISIBLE
            it.onReady = {
                if (it === live && !liveReady) {
                    Log.i("EchoMuse", "room live")
                    liveReady = true
                    leave.visibility = VISIBLE
                    view.visibility = VISIBLE
                    animate().alpha(1f).setDuration(900L).start()
                }
            }
            it.onWords = { words -> if (it === live) liveWords = words }
            it.onBroken = { why ->
                if (it === live) {
                    Log.w("EchoMuse", "room live failed: $why")
                    liveAgainAt = SystemClock.elapsedRealtime() + 3_600_000L
                    closeLive()
                    if (clip == 0) visibility = GONE // the next second shows the clip
                }
            }
        }
        room.show(scene, lampsLit, crab)
        showViewName()
    }

    private fun showViewName() = view.show(if (live?.whole == true) "近くで見る" else "部屋全体")

    private fun closeLive() {
        val room = live ?: return
        live = null
        liveReady = false
        liveWords = null
        leave.visibility = GONE
        view.visibility = GONE
        removeView(room)
        room.destroy()
    }

    private fun showClip(scene: RoomScene, lampsLit: Boolean) {
        val name = "room_${scene.clip}${if (lampsLit) "_night" else ""}"
        val next = resources.getIdentifier(name, "raw", context.packageName)
        if (next == clip) return
        if (next == 0) return onFailure()
        Log.i("EchoMuse", "room $name")
        if (clip == 0) {
            animate().cancel()
            alpha = 0f // until the first picture is there
            visibility = VISIBLE
        } else if (moving) {
            lastPicture.setImageBitmap(video.bitmap)
        }
        clip = next
        play()
    }

    fun close() {
        if (!isOpen) return
        closeLive()
        clip = 0
        release()
        lastPicture.setImageBitmap(null)
        animate().cancel()
        visibility = GONE
    }

    fun update(time: String, day: String, temperature: Int?, code: Int?, dark: Boolean, words: String, own: Boolean, notice: String) {
        keepMoving()
        clock.show(time)
        date.show(if (temperature == null) day else "$temperature°C　$day")
        doing.show(liveWords.takeIf { own } ?: words)
        news.show(notice)
        news.visibility = if (notice.isEmpty()) GONE else VISIBLE
        val next = code?.let { it to dark }
        if (next != weather) {
            weather = next
            sky.invalidate()
        }
    }

    private fun play() {
        val texture = video.surfaceTexture ?: return
        if (clip == 0) return
        release()
        video.animate().cancel()
        video.alpha = 0f
        val next = MediaPlayer()
        player = next
        fun appear() {
            if (next !== player || moving) return
            moving = true
            video.animate().alpha(1f).setDuration(if (alpha < 1f) 0L else 900L)
                .withEndAction { if (next === player) lastPicture.setImageBitmap(null) }.start()
            animate().alpha(1f).setDuration(900L).start()
        }
        try {
            resources.openRawResourceFd(clip).use { next.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            val surface = Surface(texture)
            next.setSurface(surface)
            surface.release()
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) appear()
                false
            }
            next.setOnPreparedListener {
                if (it === player) {
                    it.start()
                    postDelayed({ appear() }, 700L) // in case the first picture is not announced
                }
            }
            next.setOnErrorListener { _, what, extra ->
                Log.w("EchoMuse", "room clip failed: $what/$extra")
                if (next === player) onFailure()
                true
            }
            next.prepareAsync()
        } catch (e: Exception) {
            Log.w("EchoMuse", "room clip failed", e)
            onFailure()
        }
    }

    private fun release() {
        moving = false
        player?.release()
        player = null
    }

    private fun button(name: String, onClick: () -> Unit) = words(25).apply {
        text = name
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = 34f; setColor(0xFF2B3A6B.toInt()) }
        visibility = GONE
        setOnClickListener { onClick() }
    }

    private fun words(size: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
        setTextColor(Color.WHITE)
        setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        includeFontPadding = false
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun TextView.show(value: String) {
        if (text.toString() != value) text = value
    }

    private companion object {
        val SHIFTS = listOf(4f to -3f, -3f to 4f, 3f to 3f, -4f to -4f)
    }
}
