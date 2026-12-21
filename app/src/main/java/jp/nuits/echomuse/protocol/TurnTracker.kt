package jp.nuits.echomuse.protocol

/**
 * Whether Muse still owes an answer in a call. Follows `VoiceCall._track_turn` and `_follow_work` of the gadget SDK:
 * Muse does not settle every turn by name, so a settlement that leaves nothing pending also ends the older ones.
 */
internal class TurnTracker {
    private val active = LinkedHashMap<String, String>() // submission -> spoken item
    private val settled = HashMap<String, String>()
    private val retired = HashSet<String>()
    private var awaitingCaller = false
    private var awaitingReply = false
    private var replyKept = false
    private var replyItem: String? = null
    private var replyResponse: String? = null
    private var openResponse: String? = null
    private var openUnmarked = false

    var working = false
        private set

    fun started(submission: String, item: String) {
        if (submission !in active && submission !in settled) {
            val older = active.values.toSet()
            active[submission] = item
            awaitingCaller = false
            // The turn of a delayed answer names an earlier item.
            if (item != replyItem && item !in older && item !in settled.values) {
                awaitingReply = true
                replyKept = false
                replyItem = item
                replyResponse = openResponse.takeIf { openUnmarked }
            }
        }
        update()
    }

    /** [pending]: work still going on elsewhere, or a question to the caller; null when the event does not say. */
    fun settled(message: String?, pending: Int?) {
        val repeat = message != null && (message in retired || message in settled && message !in active)
        active[message]?.let { item ->
            for (key in active.keys.toList()) {
                if (active[key] == item) settled[key] = active.remove(key)!!
                if (key == message) break // newer turns of the same item still go on
            }
        }
        if (!repeat && pending != null && pending >= 0) {
            awaitingCaller = pending > 0
            val open = active.keys.filter { it !in retired }
            if (pending == 0 && open.isNotEmpty()) {
                // Once, the latest turn may still wait for its answer.
                val keep = awaitingReply && !replyKept
                retired += open.filter { !keep || active[it] != replyItem }
                if (keep) replyKept = true else awaitingReply = false
            }
        }
        update()
    }

    fun responseCreated(id: String?, submission: String?) {
        openResponse = id
        openUnmarked = submission == null
        if (awaitingReply && id != null && (submission == null || submission !in retired && active[submission] == replyItem)) replyResponse = id
    }

    fun responseDone(id: String?) {
        if (id == null) return
        if (id == openResponse) openResponse = null
        if (awaitingReply && id == replyResponse) awaitingReply = false
    }

    /** Nothing has been heard of the open turns for too long. */
    fun giveUp() {
        retired += active.keys
        awaitingReply = false
        update()
    }

    val open: Boolean get() = active.keys.any { it !in retired }

    private fun update() {
        retired.retainAll(active.keys)
        working = !awaitingCaller && open
    }

    override fun toString() = "turns=${active.size} retired=${retired.size} working=$working"
}
