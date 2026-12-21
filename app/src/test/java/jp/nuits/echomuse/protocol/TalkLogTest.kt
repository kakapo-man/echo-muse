package jp.nuits.echomuse.protocol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkLogTest {
    private fun parse(event: String, at: Long, payload: String) =
        TalkLog.parse(JSONObject("""{"event":"$event","ts_ms":$at,"payload":$payload}"""), "echo")

    private val here = """"chat_context":{"device_id":"echo"}"""
    private fun line(id: String, at: Long, user: Boolean = false) = TalkLine(id, user, "text $id", at)

    @Test
    fun readsOnlyFinishedLinesOfThisDevice() {
        assertEquals(TalkLine("u", true, "猫の絵", 5), parse("message.user", 5, """{"message_id":"u","display_text":" 猫の絵 ",$here}"""))
        assertEquals(TalkLine("a", false, "はい", 6), parse("message.assistant", 6, """{"message_id":"assistant-msg-a","content":"はい",$here}"""))
        assertNull(parse("message.user", 5, """{"message_id":"u","content":"秘密","chat_context":{"device_id":"phone"}}"""))
        assertNull(parse("message.user", 5, """{"message_id":"u","content":"秘密"}"""))
        assertEquals("天気は", parse("message.user", 5, """{"message_id":"u","content":"天気は\n[file:audio/wav workspace/user/files/voice_note.wav]",$here}""")?.text)
        assertNull(parse("message.assistant", 5, """{"message_id":"a","content":"は","display_text_ready":false,$here}"""))
        assertNull(parse("message.assistant", 5, """{"message_id":"a","content":"は","is_thread":true,$here}"""))
        assertNull(parse("delta.text_append", 5, """{"message_id":"a","text":"は",$here}"""))
    }

    @Test
    fun mergesInOrderWithoutDoubles() {
        val talk = TalkLog.merge(listOf(line("a", 1), line("c", 3)), listOf(line("b", 2), line("c", 3)))
        assertEquals(listOf("a", "b", "c"), talk.map { it.id })
        assertEquals(60, TalkLog.merge(talk, (10L..90L).map { line("n$it", it) }).size)
    }

    @Test
    fun linksStandWhereTheyHappened() {
        fun link(at: Long) = SharedEntry(SharedItem(SharedItem.Kind.IMAGE, "p$at", "", at), null)
        val (a, b, c) = listOf(line("a", 10), line("b", 20), line("c", 30))
        assertEquals(
            listOf(TalkRow.Link(link(5)), TalkRow.Text(listOf(a, b)), TalkRow.Link(link(25)), TalkRow.Text(listOf(c)), TalkRow.Link(link(40))),
            TalkLog.rows(listOf(a, b, c), listOf(link(40), link(25), link(5))),
        )
        assertEquals(emptyList<TalkRow>(), TalkLog.rows(emptyList(), emptyList()))
    }

    @Test
    fun runningCallMixesUserWordsWithCaptions() {
        val talk = listOf(line("old", 1), line("u1", 10, user = true), line("a1", 12), line("u2", 20, user = true))
        val captions = listOf(TalkLine("", false, "live 1", 11), TalkLine("", false, "live 2", 21))
        assertEquals(listOf("old"), TalkLog.before(talk, 10).map { it.id })
        assertEquals(listOf("text u1", "live 1", "text u2", "live 2"), TalkLog.current(talk, captions, 10).map { it.text })
    }

    @Test
    fun aWrittenAnswerStaysInTheCall() {
        val talk = listOf(line("u", 10, user = true), line("spoken", 11), line("w", 12).copy(written = true))
        assertEquals(listOf("u", "", "w"), TalkLog.current(talk, listOf(line("", 11)), 5).map { it.id })
    }
}
