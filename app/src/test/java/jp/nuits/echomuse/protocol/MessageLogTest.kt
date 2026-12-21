package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class MessageLogTest {
    private val file = File.createTempFile("messages", ".json").apply { delete(); deleteOnExit() }

    @Test
    fun keepsMessagesOfOneOwner() {
        val messages = listOf(ChatMessage("二\n行", 2, "b"), ChatMessage("一", 1, "a"))
        val log = MessageLog(file)
        assertEquals(emptyList<ChatMessage>(), log.load("me"))
        log.save("me", messages)
        assertEquals(messages, MessageLog(file).load("me"))
        assertEquals(emptyList<ChatMessage>(), log.load("other"))
        assertEquals(emptyList<ChatMessage>(), log.load(""))
        log.clear()
        assertEquals(emptyList<ChatMessage>(), log.load("me"))
    }

    @Test
    fun aStoredMessageComesOnlyOnce() {
        val old = listOf(ChatMessage("a", 10, "1"), ChatMessage("x", 5))
        val merged = MessageLog.merge(old, listOf(ChatMessage("a", 11, "1"), ChatMessage("b", 20, "2"), ChatMessage("x", 5)), 3)
        assertEquals(listOf(ChatMessage("b", 20, "2"), ChatMessage("a", 10, "1"), ChatMessage("x", 5)), merged)
        assertEquals(1, MessageLog.merge(old, emptyList(), 1).size)
    }
}
