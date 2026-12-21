package jp.nuits.echomuse.protocol

import org.json.JSONObject

/** One thing said in a voice conversation. [id] is empty for words of the running call that have no stored row yet. */
data class TalkLine(val id: String, val fromUser: Boolean, val text: String, val atMs: Long)

/** The conversation held on this device. Chats on the phone are left out: anyone in the room can see the screen. */
object TalkLog {
    private const val MAX_LINES = 60
    private const val MAX_TEXT = 2_400

    /** Null when [event] is not a finished line said to or by [deviceId]. */
    fun parse(event: JSONObject, deviceId: String?): TalkLine? {
        val payload = event.optJSONObject("payload") ?: return null
        val fromUser = when (event.optString("event")) {
            "message.user" -> true
            "message.assistant", "delta.message_done" -> false
            else -> return null
        }
        if (payload.optBoolean("is_thread") || payload.opt("display_text_ready") == false) return null
        val device = payload.optJSONObject("chat_context")?.opt("device_id") as? String
        if (device == null || device != deviceId) return null
        val id = (payload.opt("message_id") as? String)?.removePrefix("assistant-msg-") ?: return null
        val text = (payload.opt("display_text") as? String ?: payload.opt("content") as? String).orEmpty().trim()
        val at = event.optLong("ts_ms", 0L)
        return if (text.isEmpty() || at <= 0) null else TalkLine(id, fromUser, text.take(MAX_TEXT), at)
    }

    /** Oldest first, each line once. */
    fun merge(old: List<TalkLine>, added: List<TalkLine>): List<TalkLine> =
        (old + added).associateBy { it.id }.values.sortedBy { it.atMs }.takeLast(MAX_LINES)

    /** What was said before the call that began at [callStartMs]. */
    fun before(talk: List<TalkLine>, callStartMs: Long): List<TalkLine> = talk.filter { it.atMs < callStartMs }

    /** The running call: the user's words from the chat, Muse's from its live captions, which come first. */
    fun current(talk: List<TalkLine>, captions: List<TalkLine>, callStartMs: Long): List<TalkLine> =
        (talk.filter { it.fromUser && it.atMs >= callStartMs } + captions).sortedBy { it.atMs }
}
