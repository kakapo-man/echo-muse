package jp.nuits.echomuse.protocol

/**
 * Muse's words in the running call. With its voice they grow as it speaks. In a [quiet] call an answer
 * stays hidden until it is complete and then appears at once, like a chat message.
 */
class CallCaptions(private val quiet: () -> Boolean) {
    private val lines = ArrayList<TalkLine>()
    private var responseId: String? = null
    private var writing = false
    private var lastWordMs = 0L

    /** Returns the text of the answer so far. */
    @Synchronized
    fun delta(id: String?, text: String, nowMs: Long): String {
        if (id != responseId || lines.isEmpty()) {
            responseId = id
            lines.add(TalkLine("", false, "", nowMs))
        }
        writing = true
        lastWordMs = nowMs
        val line = lines.last().let { it.copy(text = it.text + text) }
        lines[lines.lastIndex] = line
        return line.text
    }

    @Synchronized
    fun done(text: String, nowMs: Long) {
        if (lines.isEmpty()) lines.add(TalkLine("", false, text, nowMs))
        writing = false
    }

    /**
     * True when Muse stopped without completing the text, which brings hidden words to light. Only a long pause
     * tells: the answer to finished work comes without the events that open and close a response.
     */
    @Synchronized
    fun stopped(nowMs: Long): Boolean {
        if (nowMs - lastWordMs < STOPPED_MS) return false
        val hidden = writing && quiet()
        writing = false
        return hidden
    }

    /** Muse writes an answer that is not shown yet. */
    @Synchronized
    fun hiding(): Boolean = writing && quiet()

    @Synchronized
    fun shown(): List<TalkLine> = if (writing && quiet()) lines.dropLast(1) else lines.toList()

    private companion object {
        const val STOPPED_MS = 4_000L
    }
}
