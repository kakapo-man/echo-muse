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
        assertEquals(Update.Message(ChatMessage("荷物が届きます", 1_000_000, "r1")), feed("delta.message_done", """{"message_id":"r1"}"""))
        assertNull(feed("message.assistant", """{"id":"assistant-msg-r1","display_text":"荷物が届きます"}"""))
    }

    @Test
    fun answersToTheOwnerAreNotShown() {
        feed("message.user", """{"message_id":"u1","content":"質問"}""")
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"assistant-msg-r1","reply_to_message_id":"u1","display_text":"答え"}""", 9_000_000))
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"r2","reply_to_message_id":"r1","display_text":"続き"}""", 9_000_000))
        assertEquals(Update.Answer, feed("message.assistant", """{"id":"r3","display_text":"すぐ後"}""", 1_030_000))
        assertEquals(Update.Message(ChatMessage("後で", 1_200_000, "r4")), feed("message.assistant", """{"id":"r4","display_text":"後で"}""", 1_200_000))
    }

    @Test
    fun historyKeepsTheRulesOfLiveEvents() {
        fun row(name: String, at: Long, payload: String) = """{"event_name":"$name","occurred_at_ms":$at,"payload":$payload}"""
        val rows = listOf(
            row("message.assistant", 5_000_000, """{"message_id":"d","display_text":"声","source":"runtime.voice_direct_speech"}"""),
            row("message.assistant", 1_020_000, """{"message_id":"e","display_text":"5分たちました","chat_context":{"voice_call_id":"v"},"metadata":{"message_kind":"scheduled_delivery"}}"""),
            row("message.assistant", 1_010_000, """{"message_id":"b","parent_message_id":null,"display_text":"返事"}"""),
            row("message.user", 1_000_000, """{"message_id":"a","role":"user","content":"質問"}"""),
            row("message.assistant", 900_000, """{"message_id":"c","display_text":"お知らせ"}"""),
            """{"event_name":"message.assistant"}""",
        )
        val events = ChatFeed.parseHistory("""{"ok":true,"result":{"chat_events":[${rows.joinToString(",")}]}}""")
        val updates = events.mapNotNull { inbox.feed(it, 0) }
        assertEquals(listOf(Update.Message(ChatMessage("お知らせ", 900_000, "c")), Update.Answer, Update.Message(ChatMessage("5分たちました", 1_020_000, "e"), scheduled = true), Update.Answer), updates)
        assertEquals(emptyList<Update>(), events.mapNotNull { inbox.feed(it, 0) })
        assertEquals(emptyList<JSONObject>(), ChatFeed.parseHistory("""{"ok":false}"""))
    }

    @Test
    fun filePathsAreEncodedPerPart() {
        assertEquals("/fs/raw/home/me/a%20b%25%E7%8C%AB.png", VmFiles.requestPath("/home/me/a b%猫.png"))
    }

    @Test
    fun picturesNameTheDeviceThatAsked() {
        val here = ChatInbox { "echo" }
        fun event(id: String, more: String) = JSONObject(
            """{"event":"delta.presentation","payload":{"id":"$id","kind":"image","display_text":"猫の絵","image_path":"workspace/a.webp","fallback_text":"![猫]"$more}}""",
        )
        fun shown(fromHere: Boolean?) = Update.Presentation("image", "猫の絵", "workspace/a.webp", "![猫]", fromHere, 0)
        assertNull(here.feed(event("w1", ""","data":{"images":[{"missing":true}]}"""), 0))
        assertEquals(shown(true), here.feed(event("w1", ""","chat_context":{"device_id":"echo"}"""), 0))
        assertNull(here.feed(event("w1", ""","chat_context":{"device_id":"echo"}"""), 0))
        assertEquals(shown(false), here.feed(event("w2", ""","chat_context":{"device_id":"phone"}"""), 0))
        assertEquals(shown(null), here.feed(event("w3", ""), 0))
    }

    @Test
    fun browserTasksBelongToTheDeviceSpokenToLast() {
        val here = ChatInbox { "echo" }
        fun user(device: String) = here.feed(JSONObject("""{"event":"message.user","ts_ms":1,"payload":{"message_id":"u$device","chat_context":{"device_id":"$device"}}}"""), 0)
        fun task(id: String, updated: Int, state: String) = here.feed(
            JSONObject(
                """{"event":"delta.presentation","ts_ms":2,"payload":{"id":"$id","kind":"browser_task","data":{"version":6,"display_state":"$state","step_count":3,"updated_at_ms":$updated,
                "current_site":{"domain":"a.jp","page_title":"題"},"latest_screenshot":{"url":"sandbox://workspace/.b/1.jpg"}}}}""",
            ),
            0,
        )
        fun shown(id: String, updated: Long, finished: Boolean, fromHere: Boolean) =
            Update.Browser(BrowserTask(id, finished, "a.jp", "題", 3, "workspace/.b/1.jpg", updated), fromHere)
        user("echo")
        assertEquals(shown("t1", 1, false, true), task("t1", 1, "running"))
        assertNull(task("t1", 1, "running"))
        user("phone")
        assertEquals(shown("t1", 2, true, true), task("t1", 2, "completed"))
        assertEquals(shown("t2", 1, false, false), task("t2", 1, "running"))
    }

    @Test
    fun filesAreOpenedByType() {
        fun file(id: String, mime: String) = inbox.feed(
            JSONObject("""{"event":"delta.presentation","payload":{"id":"$id","kind":"file","display_text":"題","data":{"file":{"mime":"$mime","path":"sandbox://workspace/a"}}}}"""), 0,
        ) as Update.Presentation
        assertEquals("workspace/a", file("f1", "application/pdf").pdfPath)
        assertEquals("workspace/a", file("f2", "image/png").imagePath)
        assertNull(file("f3", "text/csv").run { pdfPath ?: imagePath })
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
