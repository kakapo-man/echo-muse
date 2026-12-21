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

/** The pages of a PDF, one below the other, or a page of HTML. Only those on screen are kept in memory. A slide fills the height. */
internal class DocumentView(context: Context, private val onPage: (Int) -> Unit) : FrameLayout(context) {
    private val list = ListView(context).apply {
        divider = null
        dividerHeight = 8
        isVerticalScrollBarEnabled = false
        setSelector(android.R.color.transparent)
    }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "echomuse-pdf").apply { isDaemon = true } }
    private var document: ShownDocument? = null
    private var web: WebView? = null // only while needed: it is heavy

    init {
        setBackgroundColor(0xFF20263C.toInt())
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, state: Int) = Unit
            override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
                if (total > 0) onPage(current())
            }
        })
    }

    fun show(next: ShownDocument?) {
        if (next === document) return
        document = next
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
            }
            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }.also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    /** The page that takes up most of the middle. */
    private fun current(): Int =
        list.pointToPosition(width / 2, height / 2).takeIf { it >= 0 } ?: list.firstVisiblePosition

    fun turn(forward: Boolean) {
        val doc = document ?: return
        web?.let { if (forward) it.pageDown(false) else it.pageUp(false); return }
        val step = if (forward) 1 else -1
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
                    val scale = minOf(width.toFloat() / page.width, 4000f / page.height)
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
