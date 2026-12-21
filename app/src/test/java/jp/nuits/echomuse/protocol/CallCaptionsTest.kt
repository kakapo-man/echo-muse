package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallCaptionsTest {
    private var quiet = true
    private val captions = CallCaptions { quiet }
    private fun shown() = captions.shown().map { it.text }

    @Test
    fun aQuietAnswerAppearsAtOnce() {
        captions.delta("a", "晴れ", 1)
        assertEquals("晴れです", captions.delta("a", "です", 2))
        assertEquals(emptyList<String>(), shown())
        captions.done("晴れです", 3)
        assertEquals(listOf("晴れです"), shown())
        captions.delta("b", "明日", 4)
        assertEquals(listOf("晴れです"), shown())
    }

    @Test
    fun anAnswerCutShortIsNotLost() {
        captions.delta("a", "途中", 1)
        assertTrue(captions.stopped())
        assertEquals(listOf("途中"), shown())
        assertFalse(captions.stopped())
    }

    @Test
    fun withTheVoiceTheWordsGrow() {
        quiet = false
        captions.delta("a", "晴れ", 1)
        assertEquals(listOf("晴れ"), shown())
        assertFalse(captions.stopped())
    }
}
