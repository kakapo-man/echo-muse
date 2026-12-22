package jp.nuits.echomuse.wallpaper

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Bing's pictures of the day. This is the address its own start page uses, not a documented API. */
object WallpaperSource {
    const val KEEP = 8
    const val LIST_URL = "https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=$KEEP&mkt=ja-JP"
    private val BASE = Regex("""/th\?id=OHR\.([A-Za-z0-9_-]{1,120})""")
    private val DAY = Regex("""\d{8}""")
    private val FILE = Regex("""\d{8}_[A-Za-z0-9_-]{1,120}\.jpg""")

    data class Entry(val fileName: String, val url: String)

    /** Entries that do not look like a picture of the day are left out. */
    fun parse(json: String): List<Entry> {
        val images = JSONObject(json).optJSONArray("images") ?: return emptyList()
        return (0 until images.length()).mapNotNull { i ->
            val image = images.optJSONObject(i) ?: return@mapNotNull null
            val day = image.optString("startdate").takeIf(DAY::matches) ?: return@mapNotNull null
            val base = image.optString("urlbase")
            val name = BASE.matchEntire(base)?.groupValues?.get(1) ?: return@mapNotNull null
            Entry("${day}_$name.jpg", "https://www.bing.com${base}_1280x720.jpg")
        }
    }

    fun isPicture(fileName: String) = FILE.matches(fileName)

    /** Navy laid over a picture so that white text stays readable: more of it the brighter the picture is. */
    fun veil(brightness: Float): Int {
        val alpha = (0.4f + 0.5f * brightness).coerceIn(0.45f, 0.75f)
        return ((alpha * 255).toInt() shl 24) or 0x0A1536
    }

    /** A different picture every hour, through all of them. */
    fun <T> pick(pictures: List<T>, hour: Long): T? =
        if (pictures.isEmpty()) null else pictures[Math.floorMod(hour, pictures.size.toLong()).toInt()]
}

/** Keeps about a week of pictures on the device. Blocking; call on an IO thread. */
class WallpaperRepository(
    private val dir: File,
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
) {
    private val checked = File(dir, "checked-day")

    /** Newest first. */
    fun saved(): List<File> = dir.listFiles().orEmpty()
        .filter { it.isFile && WallpaperSource.isPicture(it.name) }
        .sortedByDescending { it.name }
        .take(WallpaperSource.KEEP)

    fun isFresh(today: LocalDate): Boolean = checked.isFile && checked.readText() == today.toString()

    /** Downloads the pictures that are not here yet. Those already here stay when this fails. */
    fun refresh(today: LocalDate) {
        val entries = WallpaperSource.parse(String(get(WallpaperSource.LIST_URL, 256 * 1024L)))
        if (entries.isEmpty()) throw IOException("no pictures in the list")
        dir.mkdirs()
        for (entry in entries) {
            val file = File(dir, entry.fileName)
            if (file.isFile) continue
            val bytes = get(entry.url, 3 * 1024 * 1024L)
            if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) throw IOException("not a JPEG")
            val part = File(dir, "download.part")
            part.writeBytes(bytes)
            if (!part.renameTo(file)) throw IOException("cannot save the picture")
        }
        val keep = saved().toSet()
        dir.listFiles().orEmpty()
            .filter { WallpaperSource.isPicture(it.name) && it !in keep }
            .forEach { it.delete() }
        checked.writeText(today.toString())
    }

    private fun get(url: String, limit: Long): ByteArray =
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val source = resp.body?.source() ?: throw IOException("empty response")
            if (source.request(limit + 1)) throw IOException("response too large")
            source.readByteArray()
        }
}
