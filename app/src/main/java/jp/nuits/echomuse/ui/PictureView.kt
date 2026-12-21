package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller

/** A picture moved with one finger and enlarged with two, or by a double tap. A long one starts at its top, as wide as the screen. */
internal class PictureView(context: Context, private val onZoom: (enlarged: Boolean) -> Unit) : View(context) {
    private var bitmap: Bitmap? = null
    private var id = 0L
    private var scale = 1f
    private var left = 0f
    private var top = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()
    private val scroller = OverScroller(context)

    /** The next picture of the same [newId], such as a newer look at a web page, keeps the place. */
    fun show(next: Bitmap?, newId: Long) {
        val old = bitmap
        if (next === old) return
        bitmap = next
        scroller.forceFinished(true)
        val samePlace = next != null && old != null && newId == id && next.width == old.width && next.height == old.height
        id = newId
        if (samePlace) invalidate() else reset()
    }

    /** The width on screen below which it does not shrink; 0: until all of it is visible. */
    var leastWidth = 0f

    /** Puts the picture at a place, [shownWidth] pixels wide on screen. */
    fun lookAt(shownWidth: Float, x: Float, y: Float) {
        val b = bitmap ?: return
        scroller.forceFinished(true)
        scale = (shownWidth / b.width).coerceIn(whole(b), most(b))
        left = x
        top = y
        settle()
    }

    /** Moves up or down by most of the screen. False at the end of the picture. */
    fun page(forward: Boolean): Boolean {
        val b = bitmap ?: return false
        val lowest = minOf(0f, height - b.height * scale)
        val to = (top + if (forward) -height * .8f else height * .8f).coerceIn(lowest, 0f)
        if (kotlin.math.abs(to - top) < 8f || lowest == 0f) return false
        scroller.forceFinished(true)
        scroller.startScroll(left.toInt(), top.toInt(), 0, (to - top).toInt(), 300)
        postInvalidateOnAnimation()
        return true
    }

    val isEnlarged get() = bitmap?.let(::enlarged) ?: false
    val shownWidth get() = (bitmap?.width ?: 0) * scale
    val shownLeft get() = left
    val shownTop get() = top

    private fun whole(b: Bitmap) =
        if (leastWidth > 0) leastWidth / b.width else minOf(width.toFloat() / b.width, height.toFloat() / b.height)
    private fun most(b: Bitmap) = maxOf(wide(b), whole(b)) * 4f
    private fun wide(b: Bitmap) = width.toFloat() / b.width

    private fun reset() {
        val b = bitmap ?: return invalidate()
        if (width == 0) return
        scale = if (b.height > b.width * LONG) wide(b) else whole(b)
        left = 0f
        top = 0f
        settle()
    }

    /** Centred while smaller than the screen, otherwise without a gap at the edges. */
    private fun settle() {
        val b = bitmap ?: return
        val w = b.width * scale
        val h = b.height * scale
        left = if (w <= width) (width - w) / 2 else left.coerceIn(width - w, 0f)
        top = if (h <= height) (height - h) / 2 else top.coerceIn(height - h, 0f)
        onZoom(enlarged(b))
        invalidate()
    }

    private fun zoom(to: Float, x: Float, y: Float) {
        val b = bitmap ?: return
        val next = to.coerceIn(whole(b), most(b))
        left = x - (x - left) * next / scale
        top = y - (y - top) * next / scale
        scale = next
        settle()
    }

    /** From the whole picture to a closer look, and back. */
    fun toggleZoom(x: Float = width / 2f, y: Float = 0f) {
        val b = bitmap ?: return
        scroller.forceFinished(true)
        zoom(if (enlarged(b)) whole(b) else maxOf(wide(b), whole(b) * 1.8f), x, y)
    }

    private fun enlarged(b: Bitmap) = scale > whole(b) * 1.05f

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = reset()

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        target.set(left, top, left + b.width * scale, top + b.height * scale)
        canvas.drawBitmap(b, null, target, paint)
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        left = scroller.currX.toFloat()
        top = scroller.currY.toFloat()
        settle()
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom(scale * d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val finger = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(from: MotionEvent?, to: MotionEvent, dx: Float, dy: Float): Boolean {
            left -= dx
            top -= dy
            settle()
            return true
        }

        override fun onFling(from: MotionEvent?, to: MotionEvent, vx: Float, vy: Float): Boolean {
            val b = bitmap ?: return false
            scroller.fling(left.toInt(), top.toInt(), vx.toInt(), vy.toInt(),
                minOf(width - b.width * scale, left).toInt(), maxOf(0f, left).toInt(), minOf(height - b.height * scale, top).toInt(), maxOf(0f, top).toInt())
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            toggleZoom(e.x, e.y)
            return true
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        if (!pinch.isInProgress) finger.onTouchEvent(event)
        return true
    }

    private companion object {
        /** Height to width from which a picture is a page to read. */
        const val LONG = 1.6f
    }
}
