package jp.nuits.echomuse.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Lays its only child out as the Echo Show 5's 960 x 480 panel and enlarges it to fit any other screen, in the middle. */
internal class PanelFrame(context: Context) : ViewGroup(context) {
    init {
        setBackgroundColor(0xFF11172E.toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        getChildAt(0)?.measure(exactly(WIDTH), exactly(HEIGHT))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val panel: View = getChildAt(0) ?: return
        val fit = fit(r - l, b - t)
        panel.layout(0, 0, WIDTH, HEIGHT)
        panel.pivotX = 0f
        panel.pivotY = 0f
        panel.scaleX = fit
        panel.scaleY = fit
        panel.translationX = (r - l - WIDTH * fit) / 2
        panel.translationY = (b - t - HEIGHT * fit) / 2
    }

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    companion object {
        const val WIDTH = 960
        const val HEIGHT = 480

        fun fit(width: Int, height: Int): Float = minOf(width / WIDTH.toFloat(), height / HEIGHT.toFloat())
    }
}
