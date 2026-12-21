package jp.nuits.echomuse.protocol

import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

/** Sends the owner's words to the main chat. The answer arrives as an event of [ChatFeed]. */
object ChatSend {
    private const val PART_BYTES = 16 * 1024

    /** A recording, which Muse turns into text itself. Throws unless Muse accepted it. */
    suspend fun voice(session: LinkSession, deviceId: String, wav: ByteArray) {
        val body = voiceBody(deviceId, wav)
        val stream = session.openStreamRequest(
            "POST", "/chat/stream",
            headers = listOf(
                NoiseHeader("Content-Type", "application/json"),
                NoiseHeader("x-request-id", UUID.randomUUID().toString()),
                NoiseHeader("x-app-id", "musegadget"),
            ),
        )
        try {
            withTimeout(60_000L) {
                for (from in body.indices step PART_BYTES) {
                    val to = minOf(from + PART_BYTES, body.size)
                    stream.sendBody(body.copyOfRange(from, to), endBody = to == body.size)
                }
                stream.waitResponse()
            }
            // Accepted. Closing the stream early could stop Muse's work on it.
            withTimeoutOrNull(60_000L) { while (stream.readChunk() != null) Unit }
        } finally {
            stream.close()
        }
    }

    internal fun voiceBody(deviceId: String, wav: ByteArray): ByteArray {
        val note = JSONObject().put("type", "file").put("mime_type", "audio/wav").put("filename", "voice_note.wav")
            .put("data_base64", Base64.getEncoder().encodeToString(wav))
        return JSONObject().put("message", "").put("output_modality", "text").put("device_id", deviceId)
            .put("items", JSONArray().put(note)).toString().toByteArray()
    }
}
