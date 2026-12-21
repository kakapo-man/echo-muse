package jp.nuits.echomuse.protocol

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Something that was shown or played here and can be opened again. [ref]: a path on Muse's machine, or a YouTube video ID. */
data class SharedItem(val kind: Kind, val ref: String, val title: String, val atMs: Long) {
    enum class Kind { IMAGE, SOUND, /** From YouTube, with its picture. */ VIDEO, /** From YouTube, sound only. */ MUSIC, DOCUMENT }
}

/** An item with the small copy of its picture, once there is one. */
data class SharedEntry(val item: SharedItem, val thumb: File?)

/** The latest [SharedItem]s of one owner, kept in [file] across restarts. Only names and paths are stored. */
class SharedLog(private val file: File) {
    /** Newest first; empty for any other owner than the one who made them. */
    @Synchronized
    fun items(ownerKey: String): List<SharedItem> = try {
        val json = JSONObject(file.readText())
        val rows = json.getJSONArray("items")
        if (ownerKey.isEmpty() || json.getString("owner") != ownerKey) emptyList()
        else (0 until rows.length()).map { rows.getJSONObject(it) }.map {
            SharedItem(SharedItem.Kind.valueOf(it.getString("kind")), it.getString("ref"), it.getString("title"), it.getLong("at"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** The same thing again only moves to its latest time. */
    @Synchronized
    fun add(ownerKey: String, added: List<SharedItem>) {
        if (ownerKey.isEmpty() || added.isEmpty()) return
        val all = (added + items(ownerKey)).sortedByDescending { it.atMs }.distinctBy { it.kind to it.ref }.take(MAX)
        val rows = JSONArray()
        all.forEach { rows.put(JSONObject().put("kind", it.kind.name).put("ref", it.ref).put("title", it.title).put("at", it.atMs)) }
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONObject().put("owner", ownerKey).put("items", rows).toString())
        temp.renameTo(file)
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private companion object {
        const val MAX = 30
    }
}
