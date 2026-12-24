package jp.nuits.echomuse.protocol

/** One timer per call. Only the watchdog publishes countdown changes. */
internal class CallSilenceTimer(private val onCountdown: (Int) -> Unit) {
    /** The last five seconds are counted down, after fifteen quiet ones. */
    private var timeoutMs = WAIT_MS
    private var sinceMs: Long? = null
    private var displayed = 0

    @Synchronized
    fun speech() {
        timeoutMs = WAIT_MS
        sinceMs = null
    }

    /** [toRead]: the answer was not heard but has to be read, which takes longer the longer it is. */
    @Synchronized
    fun reply(text: String, toRead: Boolean = false) {
        timeoutMs = WAIT_MS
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

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
