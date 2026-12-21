package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class MessageLogTest {
    private val file = File.createTempFile("messages", ".json").apply { delete(); deleteOnExit() }

    @Test
    fun keepsMessagesOfOneOwner() {
        val messages = listOf(ChatMessage("二\n行", 2, "b"), ChatMessage("一", 1, "a", fromUser = true))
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
    fun theChatHasBothSides() {
        val chat = MessageLog.chat(
            listOf(ChatMessage("お知らせ", 2, "m"), ChatMessage("はい", 4, "a")),
            listOf(TalkLine("u", true, "天気は", 3), TalkLine("a", false, "はい", 4)),
        )
        assertEquals(listOf("a", "u", "m"), chat.map { it.id })
        assertEquals(TalkLine("u", true, "天気は", 3), MessageLog.line(chat[1]))
    }

    @Test
    fun aStoredMessageComesOnlyOnce() {
        val old = listOf(ChatMessage("a", 10, "1"), ChatMessage("x", 5))
        val merged = MessageLog.merge(old, listOf(ChatMessage("a", 11, "1"), ChatMessage("b", 20, "2"), ChatMessage("x", 5)), 3)
        assertEquals(listOf(ChatMessage("b", 20, "2"), ChatMessage("a", 10, "1"), ChatMessage("x", 5)), merged)
        assertEquals(1, MessageLog.merge(old, emptyList(), 1).size)
    }
}
