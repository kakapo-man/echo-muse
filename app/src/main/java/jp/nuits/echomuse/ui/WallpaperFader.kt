package jp.nuits.echomuse.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.TransitionDrawable
import android.util.Log
import android.widget.ImageView
import jp.nuits.echomuse.wallpaper.WallpaperSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.sqrt

/** Fades the standby background to the picture of the hour. Until there is one, the lake stays. Main thread only. */
internal class WallpaperFader(
    private val view: ImageView,
    private val scope: CoroutineScope,
    private val width: Int,
    private val height: Int,
) {
    private var wanted: File? = null
    private var busy = false

    fun update(pictures: List<File>, hour: Long) {
        val file = WallpaperSource.pick(pictures, hour) ?: return
        if (busy || file == wanted) return
        wanted = file
        busy = true
        scope.launch {
            try {
                val picture = withContext(Dispatchers.IO) { decode(file) }
                val next = BitmapDrawable(view.resources, picture)
                view.setImageDrawable(TransitionDrawable(arrayOf(view.drawable, next)).apply { startTransition(FADE_MS) })
                delay(FADE_MS + 100L)
                // Lets go of the old picture.
                view.setImageDrawable(next)
                Log.i("EchoMuse", "wallpaper ${file.name}")
            } catch (e: java.io.IOException) {
                Log.w("EchoMuse", "wallpaper failed: ${e.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }
    }

    /** Only as large as the screen needs, and dark enough for white text. */
    private fun decode(file: File): Bitmap {
        val veil = WallpaperSource.veil(brightness(file))
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val scale = maxOf(width / info.size.width.toFloat(), height / info.size.height.toFloat())
            val w = ceil(info.size.width * scale).toInt()
            val h = ceil(info.size.height * scale).toInt()
            decoder.setTargetSize(w, h)
            val left = (w - width) / 2
            val top = (h - height) / 2
            decoder.crop = Rect(left, top, left + width, top + height)
            decoder.setPostProcessor { canvas ->
                canvas.drawColor(veil)
                PixelFormat.OPAQUE
            }
        }
    }

    /** Average from 0 (black) to 1 (white), measured on a tiny copy. */
    private fun brightness(file: File): Float {
        val tiny = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
            decoder.setTargetSize(32, 18)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val pixels = IntArray(32 * 18).also { tiny.getPixels(it, 0, 32, 0, 0, 32, 18) }
        return pixels.map { Color.luminance(it).let(::sqrt) }.average().toFloat()
    }

    private companion object {
        const val FADE_MS = 1500
    }
}
