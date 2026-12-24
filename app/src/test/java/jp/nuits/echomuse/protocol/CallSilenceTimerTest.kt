package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSilenceTimerTest {
    private val shown = mutableListOf<Int>()
    private val timer = CallSilenceTimer { shown.add(it) }

    @Test fun noSpeechWaitsFifteenSecondsBeforeTheCountdown() {
        for (second in 0..14) assertFalse(timer.expired(false, second * 1000L))
        assertEquals(emptyList<Int>(), shown)
        for (second in 15..19) assertFalse(timer.expired(false, second * 1000L))
        assertEquals(listOf(5, 4, 3, 2, 1), shown)
        assertTrue(timer.expired(false, 20_000))
    }

    @Test fun busyTimeDoesNotConsumeReplyWindow() {
        timer.reply("おはようございます。")
        assertFalse(timer.expired(true, 0))
        assertFalse(timer.expired(true, 60_000))
        assertFalse(timer.expired(false, 61_000))
        assertFalse(timer.expired(false, 80_999))
        assertTrue(timer.expired(false, 81_000))
    }

    @Test fun aTextToReadWaitsLonger() {
        timer.reply("あ".repeat(100), toRead = true)
        assertFalse(timer.expired(false, 0))
        assertFalse(timer.expired(false, 31_999))
        assertTrue(timer.expired(false, 32_000))
    }

    @Test fun speechAndNewReplyCancelCountdown() {
        timer.expired(false, 0)
        timer.expired(false, 19_000)
        timer.speech()
        assertFalse(timer.expired(false, 20_000))
        timer.expired(false, 35_000)
        assertFalse(timer.expired(true, 36_000))
        assertEquals(listOf(1, 0, 5, 0), shown)
    }
}
