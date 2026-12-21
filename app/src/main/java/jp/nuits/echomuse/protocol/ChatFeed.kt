package jp.nuits.echomuse.protocol

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Muse's chat events: `POST /chat/subscribe` answers with one JSON object per line until it closes. */
object ChatFeed {
    private const val MAX_EVENT_BYTES = 256 * 1024

    private const val HISTORY = 100

    /** The latest events of the main chat, oldest first, in the form [follow] gives them. */
    suspend fun history(session: LinkSession, limit: Int = HISTORY): List<JSONObject> {
        val (status, body) = session.request("GET", "/chat/history?limit=$limit")
        if (status !in 200..299) throw IOException("chat history: HTTP $status")
        return parseHistory(String(body, Charsets.UTF_8))
    }

    internal fun parseHistory(body: String): List<JSONObject> {
        val rows = JSONObject(body).optJSONObject("result")?.optJSONArray("chat_events") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .filter { it.optJSONObject("payload") != null && it.optLong("occurred_at_ms") > 0 }
            .sortedBy { it.getLong("occurred_at_ms") }
            .map {
                JSONObject().put("event", it.optString("event_name")).put("ts_ms", it.getLong("occurred_at_ms"))
                    .put("payload", it.getJSONObject("payload"))
            }
    }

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
