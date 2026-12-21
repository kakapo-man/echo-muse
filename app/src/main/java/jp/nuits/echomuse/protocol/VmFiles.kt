package jp.nuits.echomuse.protocol

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder

/** Reads files Muse saved on its own machine: `GET /fs/raw/<path>`, in ranges. */
object VmFiles {
    /** Below the 1 MiB a buffered reply may have. */
    private const val CHUNK_BYTES = 768 * 1024

    class HttpException(val status: Int) : IOException("HTTP $status")

    /** Every part percent-encoded, the slashes kept and leading ones dropped. */
    fun requestPath(path: String): String =
        "/fs/raw/" + path.trimStart('/').split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    suspend fun read(session: LinkSession, path: String, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val range = NoiseHeader("Range", "bytes=${out.size()}-${out.size() + CHUNK_BYTES - 1}")
            val (status, body) = session.request("GET", requestPath(path), headers = listOf(range), timeoutMs = 20_000L)
            when {
                status == 200 -> return body.also { if (it.size > maxBytes) throw IOException("file too large") }
                status == 416 && out.size() > 0 -> return out.toByteArray()
                status != 206 -> throw HttpException(status)
            }
            out.write(body)
            if (out.size() > maxBytes) throw IOException("file too large")
            if (body.size < CHUNK_BYTES) return out.toByteArray()
        }
    }
}
