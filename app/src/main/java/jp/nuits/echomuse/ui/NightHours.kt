package jp.nuits.echomuse.ui

/** When the unused screen goes dark by itself. Times are minutes of the day; the end may be on the next morning. */
data class NightHours(val enabled: Boolean = true, val start: Int = 23 * 60, val end: Int = 7 * 60) {
    fun covers(minute: Int): Boolean = enabled && when {
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    /** Moves by half an hour. The two times never meet, as that would mean no night or no day. */
    fun moveStart(steps: Int): NightHours = copy(start = step(start, steps, end))
    fun moveEnd(steps: Int): NightHours = copy(end = step(end, steps, start))

    private fun step(from: Int, steps: Int, other: Int): Int {
        val next = Math.floorMod(from + steps * STEP, DAY)
        return if (next == other) Math.floorMod(next + steps * STEP, DAY) else next
    }

    companion object {
        const val STEP = 30
        const val DAY = 24 * 60
        fun text(minute: Int) = "${minute / 60}:${(minute % 60).toString().padStart(2, '0')}"
    }
}
