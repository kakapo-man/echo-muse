package jp.nuits.echomuse.protocol

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Muse's chat events: `POST /chat/subscribe` answers with one JSON object per line until it closes. */
object ChatFeed {
    private const val MAX_EVENT_BYTES = 256 * 1024

    /** Returns when Muse closes the subscription. Without a session id it follows the main chat. */
    suspend fun follow(session: LinkSession, onEvent: (JSONObject) -> Unit) {
        val stream = session.openStreamRequest(
            "POST", "/chat/subscribe",
            headers = listOf(
                NoiseHeader("Content-Type", "application/json"),
                NoiseHeader("Accept", "application/x-ndjson"),
            ),
        )
        try {
            stream.sendBody("{}".toByteArray(), endBody = true)
            stream.waitResponse()
            val lines = LineSplitter(onEvent)
            while (true) lines.feed(stream.readChunk() ?: break)
        } finally {
            stream.close()
        }
    }

    internal class LineSplitter(private val onEvent: (JSONObject) -> Unit) {
        private val line = ByteArrayOutputStream()

        fun feed(chunk: ByteArray) {
            for (b in chunk) {
                if (b != '\n'.code.toByte()) {
                    if (line.size() >= MAX_EVENT_BYTES) throw IOException("chat event exceeds 256 KiB")
                    line.write(b.toInt())
                    continue
                }
                val text = line.toString("UTF-8")
                line.reset()
                val event = try { JSONObject(text) } catch (_: JSONException) { continue }
                if (event.optString("type") == "event") onEvent(event)
            }
        }
    }
}
