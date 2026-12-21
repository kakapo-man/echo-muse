package jp.nuits.echomuse.audio

import jp.nuits.echomuse.audio.VoiceNote.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoiceNoteTest {
    private val quiet = ShortArray(960) { 30 }
    private val loud = ShortArray(960) { 500 }

    /** Feeds 40 ms frames until the note ends, and returns how it ended and after how many frames. */
    private fun VoiceNote.run(frame: (Int) -> ShortArray): Pair<Progress, Int> {
        for (i in 1..2_000) feed(frame(i), 960).let { if (it != Progress.LISTENING) return it to i }
        error("never ends")
    }

    @Test
    fun endsAfterThePauseThatFollowsSpeech() {
        // A one second pause within the request does not end it.
        val end = VoiceNote(24_000).run { if (it in 26..50 || it in 76..100) loud else quiet }
        assertEquals(Progress.DONE to 145, end)
    }

    @Test
    fun theTapAloneIsNotSpeech() {
        val note = VoiceNote(24_000)
        assertEquals(Progress.NOTHING_HEARD to 175, note.run { if (it <= 5) loud else quiet })
        assertFalse(note.heardSpeech)
    }

    @Test
    fun steadyNoiseEndsAtTheLimit() {
        val note = VoiceNote(24_000)
        assertEquals(Progress.DONE to 750, note.run { loud })
        assertTrue(note.wav().size < 2 * 1024 * 1024)
    }

    @Test
    fun writesAWavFile() {
        val note = VoiceNote(24_000)
        note.feed(shortArrayOf(1, -2, 9), 2)
        val wav = ByteBuffer.wrap(note.wav()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(48, wav.capacity())
        assertEquals(40, wav.getInt(4))
        assertEquals(24_000, wav.getInt(24))
        assertEquals(4, wav.getInt(40))
        assertEquals(1, wav.getShort(44).toInt())
        assertEquals(-2, wav.getShort(46).toInt())
    }
}
