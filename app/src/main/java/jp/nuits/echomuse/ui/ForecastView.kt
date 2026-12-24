package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import jp.nuits.echomuse.weather.DayForecast
import jp.nuits.echomuse.weather.WeatherReport
import jp.nuits.echomuse.weather.WeatherSources
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The weather card, laid out like the Yahoo! weather app: today and tomorrow large, the days after them in a row below. */
class ForecastView(context: Context, private val report: WeatherReport, private val now: LocalDateTime) : View(context) {
    private val forecast = report.forecast
    private val days = forecast.week(now)
    private val icons = WeatherIcons()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = "${report.place.name}の天気。" + days.joinToString("。") {
            "${it.date.dayOfMonth}日 ${WeatherSources.describe(it.code)} 最高${it.max.roundToInt()}度 最低${it.min.roundToInt()}度"
        }
    }

    override fun onDraw(canvas: Canvas) {
        val near = days.take(2)
        val half = (width - GAP) / 2
        near.forEachIndexed { i, day -> drawNear(canvas, i * (half + GAP), half, day, if (i == 0) "今日" else "明日") }
        val later = days.drop(2)
        if (later.isEmpty()) return
        val top = NEAR_HEIGHT + GAP
        val cell = width / later.size.toFloat()
        later.forEachIndexed { i, day ->
            if (i > 0) {
                fill.color = 0x40FFFFFF
                canvas.drawRect(cell * i, top + 4f, cell * i + 1f, height.toFloat(), fill)
            }
            drawLater(canvas, cell * (i + .5f), top, cell - 6f, day)
        }
    }

    private fun drawNear(canvas: Canvas, left: Float, w: Float, day: DayForecast, name: String) {
        fill.color = 0x1AFFFFFF
        canvas.drawRoundRect(left, 0f, left + w, NEAR_HEIGHT, 18f, 18f, fill)
        write(canvas, "$name  ${day.date.monthValue}/${day.date.dayOfMonth}(${weekday(day)})", left + w / 2, 27f, 21f, w - 20f, dayColor(day), bold = true)

        val picture = left + w * .23f
        icons.draw(canvas, picture, 66f, day.code, scale = 2.2f)
        write(canvas, WeatherSources.describeShort(day.code), picture, 123f, 22f, w * .44f, WHITE, bold = true)

        // Beside the temperatures: the difference from the day before.
        val before = forecast.day(day.date.minusDays(1))
        temperature(canvas, left + w * .5f, 78f, day.max, before?.max, HIGH)
        temperature(canvas, left + w * .5f, 122f, day.min, before?.min, LOW)

        val cell = (w - 16f) / 4
        forecast.rainBlocks(day.date, now).forEachIndexed { i, percent ->
            val x = left + 8f + cell * (i + .5f)
            write(canvas, "${i * 6}-${i * 6 + 6}時", x, 151f, 15f, cell, SOFT)
            write(canvas, percent?.let { "$it%" } ?: "--", x, 175f, 20f, cell, if (percent == null) SOFT else WHITE, bold = percent != null)
        }
    }

    private fun temperature(canvas: Canvas, x: Float, y: Float, value: Double, before: Double?, color: Int) {
        val degrees = "${value.roundToInt()}°"
        text.textAlign = Paint.Align.LEFT
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 40f
        text.color = color
        canvas.drawText(degrees, x, y, text)
        val difference = before?.let { value.roundToInt() - it.roundToInt() } ?: return
        val end = x + text.measureText(degrees)
        text.typeface = Typeface.DEFAULT
        text.textSize = 18f
        text.color = SOFT
        canvas.drawText("[${if (difference > 0) "+" else ""}$difference]", end + 6f, y, text)
    }

    private fun drawLater(canvas: Canvas, x: Float, top: Float, w: Float, day: DayForecast) {
        write(canvas, "${day.date.dayOfMonth}(${weekday(day)})", x, top + 21f, 19f, w, dayColor(day), bold = true)
        icons.draw(canvas, x, top + 46f, day.code, scale = 1.4f)
        write(canvas, WeatherSources.describeShort(day.code), x, top + 84f, 17f, w, WHITE)

        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 22f
        val high = "${day.max.roundToInt()}°"
        val low = "${day.min.roundToInt()}°"
        val highWidth = text.measureText(high)
        val left = x - (highWidth + 6f + text.measureText(low)) / 2
        text.textAlign = Paint.Align.LEFT
        text.color = HIGH
        canvas.drawText(high, left, top + 110f, text)
        text.color = LOW
        canvas.drawText(low, left + highWidth + 6f, top + 110f, text)

        day.rainPercent?.let { write(canvas, "$it%", x, top + 133f, 17f, w, SOFT) }
    }

    /** Centred on [x]; smaller when it does not fit into [room]. */
    private fun write(canvas: Canvas, value: String, x: Float, y: Float, size: Float, room: Float, color: Int, bold: Boolean = false) {
        text.textAlign = Paint.Align.CENTER
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.color = color
        text.textSize = size
        val needed = text.measureText(value)
        if (needed > room) text.textSize = size * room / needed
        canvas.drawText(value, x, y, text)
    }

    private fun weekday(day: DayForecast) = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.JAPANESE)

    private fun dayColor(day: DayForecast) = when (day.date.dayOfWeek) {
        DayOfWeek.SATURDAY -> LOW
        DayOfWeek.SUNDAY -> HIGH
        else -> WHITE
    }

    private companion object {
        const val GAP = 10f
        const val NEAR_HEIGHT = 186f
        const val WHITE = 0xFFFFFFFF.toInt()
        const val SOFT = 0xFFB4C1DF.toInt()
        const val HIGH = 0xFFFFA294.toInt()
        const val LOW = 0xFF94BEFF.toInt()
    }
}
