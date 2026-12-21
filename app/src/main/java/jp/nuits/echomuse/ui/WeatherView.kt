package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import jp.nuits.echomuse.weather.WeatherReport
import jp.nuits.echomuse.weather.WeatherSources
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Today's weather for the standby screen: a summary line and an hourly temperature and rain chart. */
class WeatherView(context: Context) : View(context) {
    private var report: WeatherReport? = null
    private var hour: LocalDateTime? = null

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WARM
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    /** Redraws only when the report or the hour changed; called every second by the clock. */
    fun update(next: WeatherReport?, now: LocalDateTime) {
        val nextHour = now.withMinute(0).withSecond(0).withNano(0)
        if (next === report && nextHour == hour) return
        report = next
        hour = nextHour
        val today = next?.forecast?.day(now.toLocalDate())
        contentDescription = if (next == null || today == null) null else
            "${next.place.name}の天気 ${WeatherSources.describe(next.forecast.codeAt(now) ?: today.code)} " +
                "最高${today.max.roundToInt()}度 最低${today.min.roundToInt()}度 タップで詳しく見る"
        visibility = if (today == null) GONE else VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = report ?: return
        val now = hour ?: return
        val today = r.forecast.day(now.toLocalDate()) ?: return
        val hours = r.forecast.upcoming(now, HOURS)

        fill.color = 0x4D0A1536
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 22f, 22f, fill)

        // Summary: city, weather, max / min, chance of rain
        text.textAlign = Paint.Align.LEFT
        var x = PAD
        fun word(value: String, size: Float, color: Int, gap: Float, bold: Boolean = false) {
            text.textSize = size
            text.color = color
            text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(value, x, 31f, text)
            x += text.measureText(value) + gap
        }
        word(r.place.name.take(9), 18f, SOFT, 12f)
        word(WeatherSources.describe(r.forecast.codeAt(now) ?: today.code), 20f, Color.WHITE, 14f, true)
        word("${today.max.roundToInt()}°", 21f, WARM, 6f, true)
        word("${today.min.roundToInt()}°", 21f, COOL, 14f, true)
        word("降水${r.forecast.rainPercentFrom(now)}%", 18f, SOFT, 0f)

        if (hours.size < 2) return
        val top = 66f
        val bottom = height - 27f
        val step = (width - 2 * PAD - 16f) / (hours.size - 1)
        val lo = hours.minOf { it.temperature }
        val span = (hours.maxOf { it.temperature } - lo).coerceAtLeast(4.0)
        fun px(i: Int) = PAD + 8f + step * i
        fun py(t: Double) = (bottom - 8f - (t - lo) / span * (bottom - top - 8f)).toFloat()

        // Chance of rain as bars, full height = 100%
        fill.color = 0x8C4FA8FF.toInt()
        hours.forEachIndexed { i, h ->
            val barTop = bottom - (bottom - top) * h.rainPercent.coerceIn(0, 100) / 100f
            canvas.drawRoundRect(px(i) - step * .32f, barTop, px(i) + step * .32f, bottom, 3f, 3f, fill)
        }
        path.reset()
        hours.forEachIndexed { i, h -> if (i == 0) path.moveTo(px(i), py(h.temperature)) else path.lineTo(px(i), py(h.temperature)) }
        canvas.drawPath(path, line)

        text.textAlign = Paint.Align.CENTER
        text.typeface = Typeface.DEFAULT
        text.textSize = 16f
        for (i in hours.indices step LABEL_EVERY) {
            text.color = Color.WHITE
            canvas.drawText("${hours[i].temperature.roundToInt()}°", px(i), py(hours[i].temperature) - 9f, text)
            text.color = SOFT
            canvas.drawText("${hours[i].time.hour}時", px(i), height - 8f, text)
        }
    }

    private companion object {
        const val HOURS = 13
        const val LABEL_EVERY = 3
        const val PAD = 16f
        const val SOFT = 0xFFD5DEF2.toInt()
        const val WARM = 0xFFFFC27A.toInt()
        const val COOL = 0xFF9CCBFF.toInt()
    }
}
