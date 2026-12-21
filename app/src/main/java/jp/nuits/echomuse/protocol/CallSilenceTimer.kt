package jp.nuits.echomuse.protocol

/** One timer per call. Only the watchdog publishes countdown changes. */
internal class CallSilenceTimer(private val onCountdown: (Int) -> Unit) {
    /** The last five seconds are counted down, so there are always ten quiet ones before. */
    private var timeoutMs = 15_000L
    private var sinceMs: Long? = null
    private var displayed = 0

    @Synchronized
    fun speech() {
        timeoutMs = 15_000L
        sinceMs = null
    }

    /** [toRead]: the answer was not heard but has to be read, which takes longer the longer it is. */
    @Synchronized
    fun reply(text: String, toRead: Boolean = false) {
        val end = text.trimEnd { it.isWhitespace() || it in "。.!！…」』）”" }
        timeoutMs = if (end.endsWith('?') || end.endsWith('？') || end.endsWith("ですか") ||
            end.endsWith("ますか") || end.endsWith("しょうか")) 30_000L else 15_000L
        if (toRead) timeoutMs += (text.length * 120L).coerceAtMost(60_000L)
        sinceMs = null
    }

    @Synchronized
    fun expired(busy: Boolean, nowMs: Long = System.nanoTime() / 1_000_000): Boolean {
        if (busy) {
            sinceMs = null
        } else if (sinceMs == null) {
            sinceMs = nowMs
        }
        val remaining = timeoutMs - (nowMs - (sinceMs ?: nowMs))
        val seconds = if (remaining in 1..5_000L) ((remaining + 999) / 1000).toInt() else 0
        if (seconds != displayed && remaining > 0) {
            displayed = seconds
            onCountdown(seconds)
        }
        return remaining <= 0
    }
}
