package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** What Muse does now and then while nobody needs it. */
enum class IdleAct(val durationMs: Long) { SLEEP(90_000L), EAT(18_000L), EXERCISE(14_850L) }

/**
 * Drawn over Muse's portrait: Muse's account has no clips for these. Eating and exercising add to the clip that plays
 * below; sleeping is a still of Muse with closed eyes, laid down under a blanket. [sway] moves the clip along.
 */
internal class IdleActView(context: Context, private val sway: (angle: Float, lift: Float) -> Unit) : View(context) {
    private var act: IdleAct? = null
    private var asleep: Bitmap? = null
    private var startedAt = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val multiply = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    private val erase = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val box = RectF()

    init {
        visibility = GONE
    }

    fun start(next: IdleAct, still: Bitmap?) {
        act = next
        asleep = still
        startedAt = SystemClock.uptimeMillis()
        visibility = VISIBLE
        invalidate()
    }

    fun stop() {
        if (act == null) return
        act = null
        asleep = null
        visibility = GONE
        sway(0f, 0f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis() - startedAt
        when (act ?: return) {
            IdleAct.SLEEP -> drawSleep(canvas, now)
            IdleAct.EAT -> drawEating(canvas, now)
            IdleAct.EXERCISE -> drawExercise(canvas, now)
        }
        postInvalidateDelayed(if (act == IdleAct.SLEEP) 100L else 60L)
    }

    private fun drawSleep(canvas: Canvas, now: Long) {
        val still = asleep ?: return
        val size = width.toFloat()
        canvas.drawColor(0xFFDDE3F7.toInt())
        paint.color = 0xFFF6F2E8.toInt()
        canvas.drawRect(0f, size * .78f, size, size, paint) // the mattress, below Muse: it would show through
        val breath = sin(now / 4_000.0 * 2 * PI).toFloat()
        // White in the still lets the bed show through.
        canvas.save()
        canvas.rotate(-90f, size / 2, size / 2)
        canvas.scale(1f + .012f * breath, 1f, size * .47f, size / 2)
        paint.xfermode = multiply
        box.set(-size * .03f, size * .02f, size * .97f, size * 1.02f)
        canvas.drawBitmap(still, null, box, paint)
        paint.xfermode = null
        canvas.restore()
        val top = size * (.335f - .012f * breath)
        paint.color = 0xFF7C6BD6.toInt()
        box.set(size * .47f, top, size * 1.1f, size * .80f)
        canvas.drawRoundRect(box, size * .09f, size * .09f, paint)
        paint.color = 0xFFB9ADF3.toInt()
        box.set(size * .47f, top, size * .55f, size * .80f)
        canvas.drawRoundRect(box, size * .04f, size * .04f, paint)
        for (i in 0..2) {
            val t = ((now / 3_600f + i / 3f) % 1f)
            text.color = 0xFF5B64A8.toInt()
            text.alpha = (255 * sin(t * PI)).toInt().coerceIn(0, 255)
            text.textSize = size * (.07f + .07f * t)
            canvas.drawText("Z", size * (.44f + .20f * t + .02f * sin(t * 9)), size * (.33f - .20f * t), text)
        }
        text.alpha = 255
    }

    private fun drawEating(canvas: Canvas, now: Long) {
        val size = width.toFloat()
        val each = IdleAct.EAT.durationMs / FOODS.size
        val index = (now / each).toInt().coerceAtMost(FOODS.size - 1)
        val t = (now % each) / each.toFloat()
        val bites = (t * 6).toInt() // the last sixth is for enjoying it
        val chew = abs(sin(now / 170.0)).toFloat()
        sway(0f, 3f * chew)
        val x = size * .5f
        val y = size * .66f - size * .035f * chew
        if (bites < 5) {
            val s = size * .30f
            val layer = canvas.saveLayer(x - s, y - s, x + s, y + s, null)
            text.color = Color.BLACK
            text.textSize = s
            canvas.drawText(FOODS[index], x, y + s * .36f, text)
            for (b in 0 until bites) {
                val spot = BITES[b]
                canvas.drawCircle(x + s * spot.first, y + s * spot.second, s * .29f, erase)
            }
            canvas.restoreToCount(layer)
            paint.color = 0xFFB98552.toInt()
            for (i in 0..4) {
                val fall = ((now / 700f + i * .21f) % 1f)
                paint.alpha = (200 * (1 - fall)).toInt()
                canvas.drawCircle(x + size * (.05f * (i - 2)) * (1 + fall), y - s * .2f + size * .22f * fall, size * .008f, paint)
            }
            paint.alpha = 255
        }
        bubble(canvas, if (bites < 5) "もぐもぐ" else "おいしい♪", size * .5f, size * .13f)
    }

    private fun drawExercise(canvas: Canvas, now: Long) {
        val size = width.toFloat()
        val beat = now / 620f
        val swing = sin(beat * PI).toFloat()
        sway(6f * swing, 10f * abs(swing))
        val count = beat.toInt() % 8 + 1
        val pop = 1f - .35f * (beat % 1f)
        text.color = 0xFF2FA88F.toInt()
        text.textSize = size * .17f * pop
        canvas.drawText("$count", size * if (count % 2 == 1) .15f else .85f, size * .52f, text)
        for (i in 0..1) {
            val t = ((now / 1_100f + i * .5f) % 1f)
            text.color = Color.BLACK
            text.alpha = (255 * (1 - t)).toInt()
            text.textSize = size * .085f
            canvas.drawText("💦", size * (if (i == 0) .27f - .08f * t else .73f + .08f * t), size * (.26f - .08f * t), text)
        }
        text.alpha = 255
    }

    private fun bubble(canvas: Canvas, words: String, x: Float, y: Float) {
        text.textSize = width * .075f
        val half = text.measureText(words) / 2 + width * .04f
        paint.color = 0xFFFFF1C9.toInt()
        box.set(x - half, y - width * .06f, x + half, y + width * .06f)
        canvas.drawRoundRect(box, width * .06f, width * .06f, paint)
        text.color = 0xFF6B4A1F.toInt()
        canvas.drawText(words, x, y + width * .027f, text)
    }

    private companion object {
        val FOODS = listOf("🍩", "🍙", "🍡")
        val BITES = listOf(.33f to -.33f, -.36f to -.34f, .02f to -.22f, .34f to .1f, -.3f to .16f)
    }
}
