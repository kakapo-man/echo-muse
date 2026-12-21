package jp.nuits.echomuse.protocol

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ChatMessage(val text: String, val atMs: Long) {
    /** The time, with the date unless the message is from today. */
    fun timeLabel(now: LocalDateTime = LocalDateTime.now()): String {
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), ZoneId.systemDefault())
        return at.format(DateTimeFormatter.ofPattern(if (at.toLocalDate() == now.toLocalDate()) "H:mm" else "M/d H:mm"))
    }
}

/** What Muse is doing now: its code, and the same in Muse's own words, possibly empty. */
data class MuseActivity(val code: String, val text: String)

/**
 * Picks what the standby screen shows from the main chat: messages Muse sends on its own, and whether
 * an approval waits in the Muse app. Answers to something the owner typed on the phone are left out,
 * because the Echo's screen is visible to anyone in the room. Not thread safe.
 */
class ChatInbox(private val deviceId: () -> String? = { null }) {
    sealed interface Update {
        /** [scheduled]: a reminder or another delivery planned earlier. */
        data class Message(val message: ChatMessage, val scheduled: Boolean = false) : Update
        data class Approval(val pending: Boolean) : Update

        /** [activity] is null while Muse is not working. */
        data class Status(val needsApproval: Boolean, val activity: MuseActivity?) : Update

        /**
         * Something Muse shows beside its words, such as a picture it made: [imagePath] on Muse's machine, or [text]
         * for a kind this app cannot draw. [fromHere] is null when the event does not say which device asked.
         */
        data class Presentation(val kind: String, val title: String, val imagePath: String?, val text: String, val fromHere: Boolean?, val atMs: Long) : Update

        /** An answer, reported without its text so the choice can be checked in the log. */
        data object Answer : Update
    }

    private val drafts = LinkedHashMap<String, StringBuilder>()
    private val finished = LinkedHashSet<String>()
    private val answered = LinkedHashSet<String>()
    private var lastUserAtMs = Long.MIN_VALUE / 2

    fun feed(event: JSONObject, nowMs: Long): Update? {
        val payload = event.optJSONObject("payload") ?: return null
        if (payload.optBoolean("is_thread")) return null // side chats belong to other gadgets
        val at = event.optLong("ts_ms", nowMs)
        return when (event.optString("event")) {
            "approvals.snapshot" -> payload.optJSONArray("pending_approvals")?.let { Update.Approval(it.length() > 0) }
            "agent.status" -> payload.optString("activity_code").takeIf { it.isNotEmpty() }
                ?.let { code ->
                    val working = code !in RESTING_CODES
                    Update.Status(code == "needs_approval", if (working) MuseActivity(code, payload.text("activity_text").orEmpty()) else null)
                }
            "delta.presentation" -> {
                val image = payload.optJSONObject("data")?.optJSONArray("images")?.optJSONObject(0)
                if (image?.optBoolean("missing") == true) return null // comes again when it is ready
                val id = payload.text("id") ?: return null
                if (id in finished) return null
                finished.addBounded(id)
                val asker = payload.optJSONObject("chat_context")?.text("device_id")
                Update.Presentation(
                    kind = payload.text("kind").orEmpty(),
                    title = payload.text("display_text").orEmpty().trim(),
                    imagePath = payload.text("image_path")?.ifEmpty { null },
                    text = payload.text("fallback_text").orEmpty().trim().take(MAX_TEXT),
                    fromHere = asker?.let { it == deviceId() },
                    atMs = event.optLong("ts_ms", 0L).takeIf { it > 0 } ?: nowMs,
                )
            }
            "message.user" -> {
                id(event, payload)?.let { answered.addBounded(it) }
                lastUserAtMs = at
                null
            }
            "delta.text_append" -> {
                val id = assistantId(event, payload) ?: return null
                val draft = drafts.getOrPut(id) { StringBuilder() }
                if (draft.length < MAX_TEXT) draft.append(payload.text("text").orEmpty())
                while (drafts.size > MAX_IDS) drafts.remove(drafts.keys.first())
                null
            }
            "delta.message_done", "message.assistant" -> {
                if (payload.opt("display_text_ready") == false) return null
                val id = assistantId(event, payload) ?: return null
                val text = (payload.text("display_text") ?: payload.text("content") ?: drafts[id]?.toString()).orEmpty().trim()
                if (text.isEmpty() || id in finished) return null
                finished.addBounded(id)
                drafts.remove(id)
                // A reminder asked for in a call still names that call, so it is recognised first.
                if (payload.optJSONObject("metadata")?.text("message_kind") == "scheduled_delivery") {
                    return Update.Message(ChatMessage(text.take(MAX_TEXT), at), scheduled = true)
                }
                // Muse's words in a voice call were already heard.
                if (payload.text("source").orEmpty().startsWith("runtime.voice")) return Update.Answer
                val parent = (payload.text("reply_to_message_id") ?: payload.text("parent_message_id"))?.let(::bare)
                // Without a parent, a message soon after the owner's own is taken as its answer.
                val answer = if (parent != null) parent in answered else at - lastUserAtMs in 0 until ANSWER_MS
                if (answer) {
                    answered.addBounded(id) // a follow-up names the first part as its parent
                    Update.Answer
                } else {
                    Update.Message(ChatMessage(text.take(MAX_TEXT), at))
                }
            }
            else -> null
        }
    }

    private fun assistantId(event: JSONObject, payload: JSONObject): String? =
        if (payload.text("role") ?: "assistant" != "assistant") null else id(event, payload)

    private fun id(event: JSONObject, payload: JSONObject): String? =
        (payload.text("message_id") ?: event.text("message_id") ?: payload.text("id"))?.let(::bare)

    /** A message has the same id with and without the prefix of its stored row. */
    private fun bare(id: String) = id.removePrefix("assistant-msg-")

    private fun JSONObject.text(key: String): String? = opt(key) as? String

    private fun LinkedHashSet<String>.addBounded(id: String) {
        add(id)
        while (size > MAX_IDS) remove(first())
    }

    private companion object {
        /** Any other code, also one this app does not know, means Muse is working. */
        val RESTING_CODES = setOf("online", "idle", "needs_approval", "out_of_credits")
        const val MAX_IDS = 256
        const val MAX_TEXT = 4_000
        const val ANSWER_MS = 90_000L
    }
}
