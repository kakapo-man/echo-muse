package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSilenceTimerTest {
    private val shown = mutableListOf<Int>()
    private val timer = CallSilenceTimer { shown.add(it) }

    @Test fun noSpeechWaitsTenSecondsBeforeTheCountdown() {
        for (second in 0..9) assertFalse(timer.expired(false, second * 1000L))
        assertEquals(emptyList<Int>(), shown)
        for (second in 10..14) assertFalse(timer.expired(false, second * 1000L))
        assertEquals(listOf(5, 4, 3, 2, 1), shown)
        assertTrue(timer.expired(false, 15_000))
    }

    @Test fun busyTimeDoesNotConsumeReplyWindow() {
        timer.reply("おはようございます。")
        assertFalse(timer.expired(true, 0))
        assertFalse(timer.expired(true, 60_000))
        assertFalse(timer.expired(false, 61_000))
        assertFalse(timer.expired(false, 75_999))
        assertTrue(timer.expired(false, 76_000))
    }

    @Test fun aTextToReadWaitsLonger() {
        timer.reply("あ".repeat(100), toRead = true)
        assertFalse(timer.expired(false, 0))
        assertFalse(timer.expired(false, 26_999))
        assertTrue(timer.expired(false, 27_000))
    }

    @Test fun questionWaitsThirtySeconds() {
        for (text in listOf("どうですか？", "Ready? ", "始めましょうか。")) {
            timer.reply(text)
            assertFalse(timer.expired(false, 0))
            assertFalse(timer.expired(false, 29_999))
            assertTrue(timer.expired(false, 30_000))
        }
    }

    @Test fun speechAndNewReplyCancelCountdown() {
        timer.expired(false, 0)
        timer.expired(false, 14_000)
        timer.speech()
        assertFalse(timer.expired(false, 15_000))
        timer.expired(false, 25_000)
        assertFalse(timer.expired(true, 26_000))
        assertEquals(listOf(1, 0, 5, 0), shown)
    }
}
