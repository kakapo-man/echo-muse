package jp.nuits.echomuse.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

// The same colours as the frame around the screen. Blue: speak now. Violet: wait. Green: Muse speaks.
internal const val CYAN = 0xFF00D4FF.toInt()
internal const val VIOLET = 0xFFA78BFA.toInt()
internal const val GREEN = 0xFF34D399.toInt()
internal const val SKY = 0xFF38BDF8.toInt()
internal const val AMBER = 0xFFFFD38A.toInt()
internal const val RED = 0xFFFA686D.toInt()

/** [icon] is null while something is waited for. */
internal data class CallStatus(val color: Int, val icon: Int?, val title: String, val hint: String, val listening: Boolean = false)

/** The one place in a call that says whose turn it is: a small see-through chip. */
internal class CallStatusView(context: Context) : LinearLayout(context) {
    private val back = GradientDrawable().apply { cornerRadius = 20f }
    private val icon = ImageView(context)
    private val title = text(18f, bold = true)
    private val level = LevelView(context)
    private val hint = text(15f, bold = false)
    private var shown: CallStatus? = null

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = back
        setPadding(16, 0, 16, 0)
        addView(icon, LayoutParams(20, 20).apply { marginEnd = 9 })
        addView(title, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(level, LayoutParams(48, 20).apply { marginStart = 12 })
        addView(hint, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = 12 })
    }

    private fun text(size: Float, bold: Boolean) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
    }

    fun show(status: CallStatus, micRms: Int) {
        if (status.listening) level.hear(micRms)
        if (status == shown) return
        shown = status
        val rgb = status.color and 0xFFFFFF
        back.setColor(rgb or (0x1F shl 24))
        back.setStroke(1, rgb or (0x59 shl 24))
        title.setTextColor(status.color)
        hint.setTextColor(0xFFA9B4D0.toInt())
        icon.imageTintList = ColorStateList.valueOf(status.color)
        icon.visibility = if (status.icon == null) GONE else VISIBLE
        status.icon?.let(icon::setImageResource)
        title.text = status.title
        hint.text = status.hint
        hint.visibility = if (status.hint.isEmpty()) GONE else VISIBLE
        level.color(status.color)
        level.visibility = if (status.listening) VISIBLE else GONE
        contentDescription = "${status.title} ${status.hint}"
    }

    /** Moves with the voice, so one sees that the Echo hears it. */
    private inner class LevelView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 4f }
        private val heights = FloatArray(6)

        fun color(value: Int) {
            paint.color = value
        }

        fun hear(rms: Int) {
            System.arraycopy(heights, 1, heights, 0, heights.size - 1)
            // Speech in the room is roughly between 200 and 6000.
            heights[heights.size - 1] = ((kotlin.math.ln(rms.coerceAtLeast(1) / 200f)) / 3.4f).coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            heights.forEachIndexed { i, h ->
                val x = 4f + i * 8f
                val half = .5f + h * (height / 2f - 3f)
                canvas.drawLine(x, height / 2f - half, x, height / 2f + half, paint)
            }
        }
    }
}
