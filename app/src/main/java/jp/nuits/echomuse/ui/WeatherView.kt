package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import jp.nuits.echomuse.weather.HourForecast
import jp.nuits.echomuse.weather.WeatherReport
import jp.nuits.echomuse.weather.WeatherSources
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The next 24 hours like the Yahoo! weather widget on iOS: temperature with its highest and lowest hour, the
 * temperature 24 hours earlier as a dashed line, and the weather and chance of rain every three hours.
 */
class WeatherView(context: Context) : View(context) {
    private var report: WeatherReport? = null
    private var start: LocalDateTime? = null

    /** Now, in steps of ten minutes. */
    private var moment: LocalDateTime? = null

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dashes = DashPathEffect(floatArrayOf(7f, 6f), 0f)
    private val path = Path()

    /** Redraws only when something shown changed; called every second by the clock. */
    fun update(next: WeatherReport?, now: LocalDateTime) {
        val from = now.withHour(now.hour / 3 * 3).withMinute(0).withSecond(0).withNano(0)
        val at = now.withMinute(now.minute / 10 * 10).withSecond(0).withNano(0)
        if (next === report && at == moment) return
        report = next
        start = from
        moment = at
        val today = next?.forecast?.day(now.toLocalDate())
        contentDescription = if (next == null || today == null) null else
            "${next.place.name}の天気 ${WeatherSources.describe(next.forecast.codeAt(now) ?: today.code)} " +
                "今${next.forecast.temperatureAt(now)?.roundToInt() ?: "?"}度 最高${today.max.roundToInt()}度 最低${today.min.roundToInt()}度 タップで詳しく見る"
        visibility = if (today == null) GONE else VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = report ?: return
        val from = start ?: return
        val hours = r.forecast.upcoming(from, HOURS)
        val ink = 0xFFE3E9F7.toInt()
        val soft = 0xFFB4C1DF.toInt()

        fill.color = 0x4D0A1536 // the background shows through
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 26f, 26f, fill)
        text.color = ink
        text.textSize = 17f
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(r.place.name.take(12), 20f, 25f, text)
        text.textAlign = Paint.Align.CENTER
        if (hours.size < 2) return

        val earlier = r.forecast.upcoming(from.minusDays(1), HOURS).associateBy { it.time.plusDays(1) }
        val all = hours.map { it.temperature } + earlier.values.map { it.temperature }
        val lo = all.min()
        val span = (all.max() - lo).coerceAtLeast(4.0)
        val step = (width - 2 * SIDE) / (HOURS - 1)
        fun px(h: HourForecast) = SIDE + step * java.time.Duration.between(from, h.time).toHours()
        fun py(t: Double) = (BOTTOM - (t - lo) / span * (BOTTOM - TOP)).toFloat()

        fun curve(points: List<HourForecast>, y: (HourForecast) -> Float) {
            path.reset()
            points.forEachIndexed { i, h -> if (i == 0) path.moveTo(px(h), y(h)) else path.lineTo(px(h), y(h)) }
            canvas.drawPath(path, line)
        }
        line.color = soft
        line.strokeWidth = 2f
        line.pathEffect = dashes
        curve(hours.filter { it.time in earlier }) { py(earlier.getValue(it.time).temperature) }
        line.color = 0xFFC9D3EA.toInt()
        line.strokeWidth = 2.6f
        line.pathEffect = null
        curve(hours) { py(it.temperature) }

        val hot = hours.maxBy { it.temperature }
        val cold = hours.minBy { it.temperature }
        val hotLabel = labelAt(px(hot), py(hot.temperature), below = true)
        val coldLabel = labelAt(px(cold), py(cold.temperature), below = false)
        val at = moment
        val current = at?.let(r.forecast::temperatureAt)
        if (at != null && current != null) {
            val x = SIDE + step * java.time.Duration.between(from, at).toMinutes() / 60f
            val y = py(current)
            // Below or above the line; without a label where the highest or lowest one already is.
            val label = listOf(labelAt(x, y, below = true), labelAt(x, y, below = false)).firstOrNull {
                it.top > 30f && it.bottom < 98f && !RectF.intersects(it, hotLabel) && !RectF.intersects(it, coldLabel)
            }
            mark(canvas, x, y, current, NOW, label)
        }
        mark(canvas, px(hot), py(hot.temperature), hot.temperature, HOT, hotLabel)
        mark(canvas, px(cold), py(cold.temperature), cold.temperature, COLD, coldLabel)

        for (h in hours) {
            val x = px(h)
            if (h.time.hour % 3 != 0) {
                fill.color = soft
                canvas.drawCircle(x, 106f, 1.6f, fill)
                continue
            }
            text.color = ink
            text.textSize = 15f
            canvas.drawText("${h.time.hour}", x, 111f, text)
            icon(canvas, x, 129f, h)
            text.textSize = 14f
            canvas.drawText("${h.rainPercent}%", x, 159f, text)
        }
    }

    private fun labelAt(x: Float, y: Float, below: Boolean): RectF {
        val center = x.coerceIn(SIDE + 8f, width - SIDE - 8f)
        val middle = if (below) y + 19f else y - 19f
        return RectF(center - 25f, middle - 10f, center + 25f, middle + 10f)
    }

    private fun mark(canvas: Canvas, x: Float, y: Float, temperature: Double, color: Int, label: RectF?) {
        fill.color = color
        canvas.drawCircle(x, y, 5f, fill)
        if (label == null) return
        fill.alpha = 225
        canvas.drawRoundRect(label, 10f, 10f, fill)
        text.color = 0xFFFFFFFF.toInt()
        text.textSize = 15f
        canvas.drawText("${temperature.roundToInt()}°C", label.centerX(), label.centerY() + 5.5f, text)
    }

    /** About 24 pixels wide, around ([x], [y]). */
    private fun icon(canvas: Canvas, x: Float, y: Float, h: HourForecast) {
        val dark = h.time.hour !in 6..17
        when (WeatherSources.sky(h.code)) {
            WeatherSources.Sky.CLEAR -> if (dark) moon(canvas, x, y, 10f) else sun(canvas, x, y, 11f)
            WeatherSources.Sky.PARTLY -> {
                if (dark) moon(canvas, x - 5f, y - 4f, 7f) else sun(canvas, x - 5f, y - 4f, 8f)
                cloud(canvas, x + 3f, y + 4f, .8f)
            }
            WeatherSources.Sky.CLOUDY -> cloud(canvas, x, y, 1f)
            WeatherSources.Sky.RAIN -> { cloud(canvas, x, y - 4f, .9f); drops(canvas, x, y + 6f) }
            WeatherSources.Sky.SNOW -> {
                cloud(canvas, x, y - 4f, .9f)
                fill.color = 0xFF6FB7F2.toInt()
                for (dx in intArrayOf(-6, 0, 6)) canvas.drawCircle(x + dx, y + 9f, 2.2f, fill)
            }
            WeatherSources.Sky.THUNDER -> {
                cloud(canvas, x, y - 4f, .9f)
                fill.color = 0xFFF5B62E.toInt()
                path.reset()
                path.moveTo(x + 2f, y + 1f); path.lineTo(x - 5f, y + 8f); path.lineTo(x, y + 8f)
                path.lineTo(x - 2f, y + 14f); path.lineTo(x + 6f, y + 6f); path.lineTo(x + 1f, y + 6f)
                path.close()
                canvas.drawPath(path, fill)
            }
            null -> Unit
        }
    }

    private fun sun(canvas: Canvas, x: Float, y: Float, r: Float) {
        fill.color = 0xFFF08A3C.toInt()
        path.reset()
        for (i in 0 until 16) {
            val a = Math.PI * i / 8
            val d = if (i % 2 == 0) r else r * .74f
            val sx = x + (d * cos(a)).toFloat()
            val sy = y + (d * sin(a)).toFloat()
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun moon(canvas: Canvas, x: Float, y: Float, r: Float) {
        fill.color = 0xFFF5BE41.toInt()
        val bite = Path().apply { addCircle(x - r * .5f, y - r * .4f, r * .85f, Path.Direction.CW) }
        path.reset()
        path.addCircle(x, y, r, Path.Direction.CW)
        path.op(bite, Path.Op.DIFFERENCE)
        canvas.drawPath(path, fill)
    }

    private fun cloud(canvas: Canvas, x: Float, y: Float, s: Float) {
        fill.color = 0xFFA9B4C6.toInt()
        canvas.drawCircle(x - 5f * s, y + 1f * s, 5.5f * s, fill)
        canvas.drawCircle(x + 1f * s, y - 2f * s, 7f * s, fill)
        canvas.drawCircle(x + 7f * s, y + 2f * s, 4.5f * s, fill)
        canvas.drawRoundRect(x - 10.5f * s, y, x + 11.5f * s, y + 6.5f * s, 3f * s, 3f * s, fill)
    }

    private fun drops(canvas: Canvas, x: Float, y: Float) {
        line.color = 0xFF3F8FE8.toInt()
        line.strokeWidth = 2.4f
        for (dx in intArrayOf(-6, 0, 6)) canvas.drawLine(x + dx + 1.5f, y, x + dx - 1f, y + 6f, line)
    }

    private companion object {
        const val HOURS = 25
        const val SIDE = 30f
        const val TOP = 34f
        const val BOTTOM = 90f
        const val NOW = 0xFF7E8694.toInt()
        const val HOT = 0xFFCB3A32.toInt()
        const val COLD = 0xFF2457CE.toInt()
    }
}
