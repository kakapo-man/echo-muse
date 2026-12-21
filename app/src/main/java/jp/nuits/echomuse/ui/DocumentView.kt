package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ListView
import jp.nuits.echomuse.service.ShownDocument
import java.io.File
import java.util.concurrent.Executors

/**
 * The pages of a PDF, one below the other, or a page of HTML. Only those on screen are kept in memory. A slide fills the height.
 * Enlarging a PDF shows one page, drawn again in finer detail, over the others.
 */
internal class DocumentView(
    context: Context, private val onPage: (Int) -> Unit, private val onZoom: (enlarged: Boolean) -> Unit,
) : FrameLayout(context) {
    private val list = ListView(context).apply {
        divider = null
        dividerHeight = 8
        isVerticalScrollBarEnabled = false
        setSelector(android.R.color.transparent)
    }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "echomuse-pdf").apply { isDaemon = true } }
    private var document: ShownDocument? = null
    private var web: WebView? = null // only while needed: it is heavy

    private val closeUp = PictureView(context) {}.apply {
        setBackgroundColor(0xFF20263C.toInt())
        visibility = INVISIBLE // it has to know its size before it is shown
    }
    private var closeUpPage = -1
    private var closeUpRequest = 0

    /** Fingers that began on the pages: two of them enlarge instead of scrolling. */
    private var pinching = false
    private var webScale = 0f
    private var webCorner: Triple<Float, Int, Int>? = null

    init {
        setBackgroundColor(0xFF20263C.toInt())
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(closeUp, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, state: Int) = Unit
            override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
                if (total > 0 && closeUpPage < 0) onPage(current())
            }
        })
    }

    fun show(next: ShownDocument?) {
        if (next === document) return
        document = next
        endCloseUp()
        onZoom(false)
        webScale = 0f
        webCorner = null
        web?.let { removeView(it); it.destroy() }
        web = null
        list.adapter = next?.takeIf { it.html == null }?.let { Pages(it) }
        val html = next?.html ?: return
        web = WebView(context).apply {
            settings.javaScriptEnabled = false
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // A tap on a link must not leave the document.
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onScaleChanged(view: WebView, old: Float, new: Float) {
                    if (webScale == 0f) webScale = old
                    onZoom(new > webScale * 1.05f)
                    // By the button: the upper left corner stays, where a table has its names.
                    webCorner?.let { (scale, x, y) -> view.post { view.scrollTo((x * new / scale).toInt(), (y * new / scale).toInt()) } }
                }
            }
            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }.also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    /** From the whole to a closer look, and back. */
    fun toggleZoom() {
        val page = web
        when {
            page != null -> {
                @Suppress("DEPRECATION") val now = page.scale
                if (webScale == 0f) webScale = now
                val corner = Triple(now, page.scrollX, page.scrollY)
                webCorner = corner
                page.postDelayed({ if (webCorner === corner) webCorner = null }, 700)
                page.zoomBy(if (now > webScale * 1.05f) (webScale / now).coerceIn(.02f, 1f) else 1.6f)
            }
            closeUpPage >= 0 -> leaveCloseUp()
            else -> beginCloseUp(current(), 1.8f, width / 2f, height / 2f)
        }
    }

    /** Where the page of [view] is drawn: left, top and width. */
    private fun drawnAt(view: ImageView): Triple<Float, Float, Float> {
        val picture = view.drawable ?: return Triple(0f, view.top.toFloat(), view.width.toFloat())
        val s = minOf(view.width.toFloat() / picture.intrinsicWidth, view.height.toFloat() / picture.intrinsicHeight)
        val w = picture.intrinsicWidth * s
        return Triple((view.width - w) / 2, view.top + (view.height - picture.intrinsicHeight * s) / 2, w)
    }

    private fun beginCloseUp(index: Int, factor: Float, x: Float, y: Float) {
        val view = list.getChildAt(index - list.firstVisiblePosition) as? ImageView ?: return resetPinch()
        val (left, top, w) = drawnAt(view)
        openCloseUp(index, w, w * factor, x - (x - left) * factor, y - (y - top) * factor)
    }

    private fun openCloseUp(index: Int, least: Float, shownWidth: Float, left: Float, top: Float) {
        val doc = document ?: return
        val request = ++closeUpRequest
        closeUpPage = index
        onPage(index)
        onZoom(true)
        worker.execute {
            val picture = try { render(doc.file, index, width * 2) } catch (_: Exception) { null }
            post {
                if (request != closeUpRequest || document !== doc) return@post
                if (picture == null) return@post endCloseUp().also { onZoom(false) }
                closeUp.leastWidth = least
                closeUp.show(picture, index.toLong())
                closeUp.lookAt(shownWidth, left, top)
                closeUp.visibility = VISIBLE
                resetPinch()
            }
        }
    }

    private fun resetPinch() {
        list.scaleX = 1f
        list.scaleY = 1f
    }

    private fun endCloseUp() {
        closeUpRequest++
        closeUpPage = -1
        closeUp.visibility = INVISIBLE
        closeUp.show(null, -1)
        resetPinch()
    }

    private fun leaveCloseUp() {
        val page = closeUpPage
        if (page < 0) return
        val top = if (document?.isSlides == true || closeUp.shownWidth <= 0f) 0 else (closeUp.shownTop * closeUp.leastWidth / closeUp.shownWidth).toInt()
        endCloseUp()
        list.setSelectionFromTop(page, top)
        onZoom(false)
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            list.pivotX = d.focusX
            list.pivotY = d.focusY
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            // The pages follow the fingers; the finer drawing comes when they are lifted.
            list.scaleX = (list.scaleX * d.scaleFactor).coerceIn(1f, 4f)
            list.scaleY = list.scaleX
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val index = list.pointToPosition(e.x.toInt(), e.y.toInt())
            if (index >= 0) beginCloseUp(index, 1.8f, e.x, e.y)
            return true
        }
    })

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (web != null) return super.dispatchTouchEvent(event)
        val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (closeUp.visibility == VISIBLE) {
            val handled = super.dispatchTouchEvent(event)
            // Made as small as in the list: back to the list.
            if (lifted && !closeUp.isEnlarged) leaveCloseUp()
            return handled
        }
        if (closeUpPage >= 0) return true // being drawn
        pinch.onTouchEvent(event)
        if (event.pointerCount > 1 && !pinching) {
            pinching = true
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            taps.onTouchEvent(cancel)
            cancel.recycle()
        }
        if (!pinching) {
            taps.onTouchEvent(event)
            return super.dispatchTouchEvent(event) || true
        }
        if (lifted) {
            pinching = false
            val index = list.pointToPosition(list.pivotX.toInt(), list.pivotY.toInt())
            if (list.scaleX > 1.05f && index >= 0) beginCloseUp(index, list.scaleX, list.pivotX, list.pivotY) else resetPinch()
        }
        return true
    }

    /** The page that takes up most of the middle. */
    private fun current(): Int =
        list.pointToPosition(width / 2, height / 2).takeIf { it >= 0 } ?: list.firstVisiblePosition

    fun turn(forward: Boolean) {
        val doc = document ?: return
        web?.let { if (forward) it.pageDown(false) else it.pageUp(false); return }
        val step = if (forward) 1 else -1
        if (closeUpPage >= 0) {
            // First the rest of this page, then the next one in the same size.
            if (closeUp.visibility != VISIBLE || closeUp.page(forward)) return
            val next = closeUpPage + step
            if (next in 0 until doc.pages) openCloseUp(next, closeUp.leastWidth, closeUp.shownWidth, closeUp.shownLeft, if (forward) 0f else -1e6f)
            return
        }
        if (doc.isSlides) list.smoothScrollToPositionFromTop((current() + step).coerceIn(0, doc.pages - 1), 0, 250)
        else list.smoothScrollBy(step * height * 4 / 5, 300)
    }

    private inner class Pages(private val doc: ShownDocument) : BaseAdapter() {
        override fun getCount() = doc.pages
        override fun getItem(position: Int) = position
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val view = old as? ImageView ?: ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            val width = this@DocumentView.width.coerceAtLeast(1)
            val height = if (doc.isSlides) this@DocumentView.height else (width / doc.ratio).toInt()
            view.layoutParams = AbsListView.LayoutParams(width, height.coerceAtLeast(1))
            view.setImageBitmap(null)
            view.setBackgroundColor(if (doc.isSlides) Color.TRANSPARENT else Color.WHITE)
            view.tag = position
            worker.execute {
                if (view.tag != position || document !== doc) return@execute
                val page = try { render(doc.file, position, width) } catch (_: Exception) { null }
                view.post { if (view.tag == position && document === doc) view.setImageBitmap(page) }
            }
            return view
        }
    }

    private fun render(file: File, index: Int, width: Int): Bitmap =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                pdf.openPage(index).use { page ->
                    // Web pages printed on one sheet can be very long.
                    val scale = minOf(width.toFloat() / page.width, 4000f / page.height, kotlin.math.sqrt(6_000_000f / page.width / page.height))
                    val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                        (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }

    /** Opens Android's print screen, where the user picks the printer and starts. */
    fun print() {
        val doc = document ?: return
        val name = doc.title.ifEmpty { "Muse の資料" }
        val a4 = PrintAttributes.MediaSize.ISO_A4
        context.getSystemService(PrintManager::class.java).print(
            name, web?.createPrintDocumentAdapter(name) ?: FileAdapter(doc),
            PrintAttributes.Builder().setMediaSize(if (doc.isSlides) a4.asLandscape() else a4.asPortrait()).build(),
        )
    }

    private class FileAdapter(private val doc: ShownDocument) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
            callback.onLayoutFinished(
                PrintDocumentInfo.Builder(doc.title.ifEmpty { "document" }.replace('/', '-') + ".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(doc.pages).build(),
                false,
            )
        }

        override fun onWrite(pages: Array<out PageRange>, target: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
            try {
                doc.file.inputStream().use { input -> ParcelFileDescriptor.AutoCloseOutputStream(target).use { input.copyTo(it) } }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: java.io.IOException) {
                callback.onWriteFailed("資料を読めませんでした")
            }
        }
    }
}
