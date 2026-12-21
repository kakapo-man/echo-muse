package jp.nuits.echomuse.protocol

/**
 * Muse's words in the running call. With its voice they grow as it speaks. In a [quiet] call an answer
 * stays hidden until it is complete and then appears at once, like a chat message.
 */
class CallCaptions(private val quiet: () -> Boolean) {
    private val lines = ArrayList<TalkLine>()
    private var responseId: String? = null
    private var writing = false

    /** Returns the text of the answer so far. */
    @Synchronized
    fun delta(id: String?, text: String, nowMs: Long): String {
        if (id != responseId || lines.isEmpty()) {
            responseId = id
            lines.add(TalkLine("", false, "", nowMs))
        }
        writing = true
        val line = lines.last().let { it.copy(text = it.text + text) }
        lines[lines.lastIndex] = line
        return line.text
    }

    @Synchronized
    fun done(text: String, nowMs: Long) {
        if (lines.isEmpty()) lines.add(TalkLine("", false, text, nowMs))
        writing = false
    }

    /** Muse stopped without completing the text. True when that brings hidden words to light. */
    @Synchronized
    fun stopped(): Boolean {
        val hidden = writing && quiet()
        writing = false
        return hidden
    }

    @Synchronized
    fun shown(): List<TalkLine> = if (writing && quiet()) lines.dropLast(1) else lines.toList()
}
