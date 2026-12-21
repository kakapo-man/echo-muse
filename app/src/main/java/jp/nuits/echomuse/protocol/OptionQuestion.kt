package jp.nuits.echomuse.protocol

import org.json.JSONException
import org.json.JSONObject

/** A question Muse asks in the chat with buttons to choose from (the `option` widget of a message). */
data class OptionQuestion(
    val widgetId: String,
    val messageId: String,
    val question: String,
    val options: List<String>,
    val stateVersion: Double,
) {
    /** The answer as a message of the owner. */
    fun answer(deviceId: String, index: Int, interactionId: String): JSONObject = JSONObject()
        .put("message", options[index]).put("output_modality", "text").put("device_id", deviceId)
        .put("metadata", JSONObject().put("message_origin", JSONObject()
            .put("kind", "options_widget").put("widget_id", widgetId).put("message_id", messageId)
            .put("option_index", index).put("interaction_id", interactionId)))

    /** Marks the choice on the question itself, so the Muse app shows it as answered. */
    fun selection(index: Int, mutationId: String): JSONObject = JSONObject()
        .put("widget_id", widgetId).put("base_version", stateVersion).put("mutation_id", mutationId)
        .put("state", JSONObject().put("selectedText", options[index]))

    companion object {
        private const val MAX_OPTIONS = 8
        private const val MAX_OPTION = 192
        private const val MAX_QUESTION = 200
        private val MARKER = Regex("""\s*\[\[hatch_widget:[^\]]*]]""")

        /** Muse marks the place of a widget in its text. */
        fun withoutMarkers(text: String): String = text.replace(MARKER, "")

        /** The last open question of a finished message, or null. [streamed] is the text of that message. */
        fun parse(event: JSONObject, streamed: String = ""): OptionQuestion? {
            if (event.optString("event") !in setOf("message.assistant", "delta.message_done")) return null
            val payload = event.optJSONObject("payload") ?: return null
            if (payload.optBoolean("is_thread")) return null
            val message = payload.text("message_id") ?: payload.text("id") ?: event.text("message_id") ?: return null
            val widgets = payload.optJSONArray("widgets") ?: return null
            return (0 until widgets.length()).mapNotNull { widgets.optJSONObject(it) }
                .mapNotNull { widget(it, message, payload, streamed) }.lastOrNull()
        }

        /** The id of a question that was answered, here or in the Muse app. */
        fun answered(event: JSONObject): String? {
            if (event.optString("event") != "widget.state_updated") return null
            val payload = event.optJSONObject("payload") ?: return null
            return payload.text("widget_id").takeIf { payload.obj("state")?.obj("data")?.text("selectedText") != null }
        }

        private fun widget(widget: JSONObject, message: String, payload: JSONObject, streamed: String): OptionQuestion? {
            if (widget.text("kind") != "option") return null
            val id = widget.text("widget_id") ?: widget.text("id") ?: return null
            val data = widget.obj("data") ?: return null
            // Such buttons open pages instead of answering.
            if ((data.optJSONArray("option_actions")?.length() ?: 0) > 0) return null
            val rows = data.optJSONArray("options") ?: return null
            val options = (0 until rows.length()).map { (rows.opt(it) as? String)?.trim().orEmpty() }
            if (options.size !in 1..MAX_OPTIONS || options.any { it.isEmpty() || it.length > MAX_OPTION } ||
                options.distinct().size != options.size) return null
            val state = widget.obj("state")
            if ((state?.obj("data") ?: state)?.text("selectedText") != null) return null
            val question = listOf(widget.text("title"), data.text("title"), payload.text("display_text"), payload.text("content"), streamed)
                .firstNotNullOfOrNull { text -> text?.let(::withoutMarkers)?.trim()?.ifEmpty { null } }
            return OptionQuestion(
                id, message, question?.take(MAX_QUESTION) ?: "選んでください", options,
                state?.optDouble("version", 0.0)?.takeIf { it.isFinite() } ?: 0.0,
            )
        }

        private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.ifEmpty { null }

        /** Some objects arrive as JSON text. */
        private fun JSONObject.obj(key: String): JSONObject? = when (val value = opt(key)) {
            is JSONObject -> value
            is String -> try { JSONObject(value) } catch (_: JSONException) { null }
            else -> null
        }
    }
}
