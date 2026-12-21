package jp.nuits.echomuse.protocol

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Muse's messages to one owner, kept in [file] because the chat history reaches back only a little. */
class MessageLog(private val file: File) {
    /** Empty for any other owner than the one who received them. */
    @Synchronized
    fun load(ownerKey: String): List<ChatMessage> = try {
        val json = JSONObject(file.readText())
        val rows = json.getJSONArray("messages")
        if (ownerKey.isEmpty() || json.getString("owner") != ownerKey) emptyList()
        else (0 until rows.length()).map { rows.getJSONObject(it) }
            .map { ChatMessage(it.getString("text"), it.getLong("at"), it.getString("id")) }
    } catch (_: Exception) {
        emptyList()
    }

    @Synchronized
    fun save(ownerKey: String, messages: List<ChatMessage>) {
        if (ownerKey.isEmpty()) return
        val rows = JSONArray()
        messages.forEach { rows.put(JSONObject().put("id", it.id).put("text", it.text).put("at", it.atMs)) }
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONObject().put("owner", ownerKey).put("messages", rows).toString())
        temp.renameTo(file)
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    companion object {
        /** Newest first, each message once, although a stored one comes again with the history. */
        fun merge(old: List<ChatMessage>, added: List<ChatMessage>, max: Int): List<ChatMessage> =
            (old + added).distinctBy { it.id.ifEmpty { it } }.sortedByDescending { it.atMs }.take(max)
    }
}
