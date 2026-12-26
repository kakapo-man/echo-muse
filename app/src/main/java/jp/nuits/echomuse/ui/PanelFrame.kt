package jp.nuits.echomuse.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.roundToInt

/**
 * Lays its only child out in the Echo Show 5's pixels, 960 wide, and enlarges it to fit any other screen.
 * On a taller screen the child is taller too: see [Stage].
 */
internal class PanelFrame(context: Context) : ViewGroup(context) {
    init {
        setBackgroundColor(0xFF11172E.toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        getChildAt(0)?.measure(exactly(WIDTH), exactly(panelHeight(w, h)))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val panel: View = getChildAt(0) ?: return
        val height = panelHeight(r - l, b - t)
        val fit = minOf((r - l) / WIDTH.toFloat(), (b - t) / height.toFloat())
        panel.layout(0, 0, WIDTH, height)
        panel.pivotX = 0f
        panel.pivotY = 0f
        panel.scaleX = fit
        panel.scaleY = fit
        panel.translationX = (r - l - WIDTH * fit) / 2
        panel.translationY = (b - t - height * fit) / 2
    }

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    companion object {
        const val WIDTH = 960
        const val HEIGHT = 480

        /** 480 on the Echo, 600 on a 1280 x 800 screen. Beyond 4:3 (a screen held upright) there are bars instead. */
        fun panelHeight(width: Int, height: Int): Int =
            if (width <= 0) HEIGHT else (WIDTH * height / width.toFloat()).roundToInt().coerceIn(HEIGHT, 720)
    }
}

/** Children placed by pixel keep their arrangement for 480 pixels, in the middle of a taller screen; the others fill it. */
internal open class Stage(context: Context) : FrameLayout(context) {
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val down = (bottom - top - PanelFrame.HEIGHT) / 2
        if (down <= 0) return
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val at = child.layoutParams as LayoutParams
            if (at.height != LayoutParams.MATCH_PARENT && at.gravity == LayoutParams.UNSPECIFIED_GRAVITY) child.offsetTopAndBottom(down)
        }
    }
}
