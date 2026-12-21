package jp.nuits.echomuse.protocol

import jp.nuits.echomuse.protocol.ChatInbox.Update
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatInboxTest {
    private val inbox = ChatInbox()

    private fun feed(name: String, payload: String, ts: Long = 1_000_000) =
        inbox.feed(JSONObject("""{"type":"event","event":"$name","ts_ms":$ts,"payload":$payload}"""), ts)

    @Test
    fun unpromptedMessageIsShownOnce() {
        assertNull(feed("delta.text_append", """{"message_id":"r1","text":"荷物が"}"""))
        assertNull(feed("delta.text_append", """{"message_id":"r1","text":"届きます"}"""))
        assertEquals(Update.Message(ChatMessage("荷物が届きます", 1_000_000)), feed("delta.message_done", """{"message_id":"r1"}"""))
        assertNull(feed("message.assistant", """{"id":"assistant-msg-r1","display_text":"荷物が届きます"}"""))
    }

    @Test
    fun answersToTheOwnerAreNotShown() {
        feed("message.user", """{"message_id":"u1","content":"質問"}""")
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"assistant-msg-r1","reply_to_message_id":"u1","display_text":"答え"}""", 9_000_000))
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"r2","reply_to_message_id":"r1","display_text":"続き"}""", 9_000_000))
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"r3","display_text":"すぐ後"}""", 1_030_000))
        assertEquals(Update.Message(ChatMessage("後で", 1_200_000)), feed("message.assistant", """{"id":"r4","display_text":"後で"}""", 1_200_000))
    }

    @Test
    fun ignoresDraftsUserRowsAndSideChats() {
        assertNull(feed("message.assistant", """{"id":"a","display_text":"下書き","display_text_ready":false}"""))
        assertNull(feed("message.assistant", """{"id":"b","role":"user","content":"自分"}"""))
        assertNull(feed("message.assistant", """{"id":"c","is_thread":true,"content":"別"}"""))
        assertNull(feed("message.assistant", """{"id":"d","display_text":""}"""))
    }

    @Test
    fun timeShowsTheDateOnlyForOtherDays() {
        val at = java.time.LocalDateTime.of(2026, 12, 21, 9, 5)
        val message = ChatMessage("a", at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        assertEquals("9:05", message.timeLabel(at.plusHours(3)))
        assertEquals("12/21 9:05", message.timeLabel(at.plusDays(1)))
    }

    @Test
    fun approvals() {
        assertEquals(Update.Approval(true), feed("approvals.snapshot", """{"pending_approvals":[{}],"recent_approvals":[]}"""))
        assertEquals(Update.Status(false, null), feed("agent.status", """{"activity_code":"online","activity_text":"online"}"""))
        assertEquals(Update.Status(true, null), feed("agent.status", """{"activity_code":"needs_approval"}"""))
    }

    @Test
    fun activityWhileWorking() {
        assertEquals(Update.Status(false, MuseActivity("working", "Searching weather")), feed("agent.status", """{"activity_code":"working","activity_text":"Searching weather"}"""))
        assertEquals(Update.Status(false, MuseActivity("brand_new_code", "")), feed("agent.status", """{"activity_code":"brand_new_code"}"""))
        assertNull(feed("agent.status", """{"activity_code":"working","is_thread":true}"""))
    }

    @Test
    fun linesSplitAcrossChunks() {
        val seen = mutableListOf<String>()
        val lines = ChatFeed.LineSplitter { seen += it.optString("event") }
        val bytes = "{\"type\":\"event\",\"event\":\"あ\"}\nnot json\n{\"type\":\"ack\"}\n{\"type\":\"event\",\"event\":\"b\"}\n".toByteArray()
        bytes.toList().chunked(7).forEach { lines.feed(it.toByteArray()) }
        assertEquals(listOf("あ", "b"), seen)
    }
}
