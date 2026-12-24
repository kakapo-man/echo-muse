package jp.nuits.echomuse.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import jp.nuits.echomuse.weather.WeatherSources
import kotlin.math.cos
import kotlin.math.sin

/** The small weather pictures of the chart, the week and the card. */
internal class WeatherIcons {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    /** About 24 pixels wide at [scale] 1, around ([x], [y]). [dark]: with the moon instead of the sun. */
    fun draw(canvas: Canvas, x: Float, y: Float, code: Int, dark: Boolean = false, scale: Float = 1f) {
        canvas.save()
        canvas.scale(scale, scale, x, y)
        when (WeatherSources.sky(code)) {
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
        canvas.restore()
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
}
