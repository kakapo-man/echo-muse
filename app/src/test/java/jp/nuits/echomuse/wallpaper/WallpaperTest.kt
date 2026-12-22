package jp.nuits.echomuse.wallpaper

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class WallpaperTest {
    @get:Rule val folder = TemporaryFolder()
    private val today = LocalDate.of(2026, 12, 22)

    private fun list(vararg days: Int) = days.joinToString(",", """{"images":[""", "]}") {
        """{"startdate":"$it","urlbase":"/th?id=OHR.Pic$it"}"""
    }

    private fun repository(dir: File, asked: MutableList<String> = mutableListOf(), answer: (String) -> ByteArray?) =
        WallpaperRepository(dir, OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            asked += url
            val body = answer(url)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200).message("").body((body ?: ByteArray(0)).toResponseBody()).build()
        }).build())

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0)

    @Test
    fun onlyPicturesOfTheDayAreTaken() {
        val json = """{"images":[{"startdate":"20261221","urlbase":"/th?id=OHR.Neddick_JA-JP67"},
            {"startdate":"20261220","urlbase":"/th?id=OHR.../../x"},{"startdate":"../1","urlbase":"/th?id=OHR.A"},
            {"startdate":"20261219","urlbase":"https://example.com/a"}]}"""
        assertEquals(
            listOf(WallpaperSource.Entry("20261221_Neddick_JA-JP67.jpg",
                "https://www.bing.com/th?id=OHR.Neddick_JA-JP67_1280x720.jpg")),
            WallpaperSource.parse(json),
        )
        assertEquals(emptyList<WallpaperSource.Entry>(), WallpaperSource.parse("{}"))
    }

    @Test
    fun everyHourShowsTheNextPicture() {
        assertEquals(listOf("c", "a", "b", "c"), (5L..8L).map { WallpaperSource.pick(listOf("a", "b", "c"), it) })
        assertNull(WallpaperSource.pick(emptyList<String>(), 5))
    }

    @Test
    fun brightPicturesAreDarkenedMore() {
        val alphas = listOf(0f, 0.3f, 0.6f, 1f).map { WallpaperSource.veil(it) ushr 24 }
        assertEquals(alphas.sorted().distinct(), alphas)
        assertEquals(0x0A1536, WallpaperSource.veil(1f) and 0xFFFFFF)
    }

    @Test
    fun keepsTheNewestAndDownloadsEachOnce() {
        val dir = folder.newFolder()
        repeat(8) { File(dir, "2026121${it}_Old.jpg").writeBytes(jpeg) }
        val asked = mutableListOf<String>()
        val repo = repository(dir, asked) { if ("HPImageArchive" in it) list(20261221, 20261220).toByteArray() else jpeg }
        assertFalse(repo.isFresh(today))
        repo.refresh(today)
        assertEquals(8, repo.saved().size)
        assertEquals("20261221_Pic20261221.jpg", repo.saved().first().name)
        assertFalse(File(dir, "20261211_Old.jpg").exists())
        assertTrue(repo.isFresh(today))
        assertFalse(repo.isFresh(today.plusDays(1)))
        repo.refresh(today)
        assertEquals(4, asked.size) // the list twice, each picture once
    }

    @Test
    fun aFailureKeepsWhatIsThere() {
        val dir = folder.newFolder()
        File(dir, "20261210_Old.jpg").writeBytes(jpeg)
        for (answer in listOf<(String) -> ByteArray?>(
            { null },
            { "{}".toByteArray() },
            { if ("HPImageArchive" in it) list(20261221).toByteArray() else "<html>".toByteArray() },
        )) {
            val repo = repository(dir, answer = answer)
            assertThrows(IOException::class.java) { repo.refresh(today) }
            assertEquals(listOf("20261210_Old.jpg"), repo.saved().map { it.name })
            assertFalse(repo.isFresh(today))
        }
    }
}
