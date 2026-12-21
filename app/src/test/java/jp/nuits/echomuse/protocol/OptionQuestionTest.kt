package jp.nuits.echomuse.protocol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OptionQuestionTest {
    private fun parse(widget: String, extra: String = "") = OptionQuestion.parse(
        JSONObject("""{"event":"message.assistant","payload":{"message_id":"m","display_text":"どれにしますか？\n[[hatch_widget:w]]","widgets":[$widget]$extra}}"""))

    @Test
    fun readsAnOpenQuestion() {
        val expected = OptionQuestion("w", "m", "どれにしますか？", listOf("お茶", "紅茶"), 3.0)
        assertEquals(expected, parse("""{"kind":"option","widget_id":"w","data":{"options":["お茶","紅茶"]},"state":{"version":3,"data":{}}}"""))
        assertEquals(expected.copy(question = "飲み物", stateVersion = 0.0),
            parse("""{"kind":"option","id":"w","title":"飲み物","data":"{\"options\":[\"お茶\",\"紅茶\"]}"}"""))
    }

    @Test
    fun takesTheQuestionFromTheStreamedText() {
        val event = JSONObject("""{"event":"delta.message_done","payload":{"message_id":"m","widgets":[{"kind":"option","widget_id":"w","data":{"options":["a"]}}]}}""")
        assertEquals("どれ？", OptionQuestion.parse(event, "どれ？")?.question)
        assertEquals("選んでください", OptionQuestion.parse(event)?.question)
    }

    @Test
    fun leavesOutWhatCannotBeAnswered() {
        assertNull(parse("""{"kind":"option","widget_id":"w","data":{"options":["a"]},"state":{"version":4,"data":{"selectedText":"a"}}}"""))
        assertNull(parse("""{"kind":"option","widget_id":"w","data":{"options":["a"],"option_actions":[{"url":"x"}]}}"""))
        assertNull(parse("""{"kind":"option","widget_id":"w","data":{"options":["a","a"]}}"""))
        assertNull(parse("""{"kind":"chart","widget_id":"w","data":{"options":["a"]}}"""))
        assertNull(parse("""{"kind":"option","widget_id":"w","data":{"options":["a"]}}""", ""","is_thread":true"""))
    }

    @Test
    fun buildsTheAnswer() {
        val q = OptionQuestion("w", "m", "?", listOf("お茶", "紅茶"), 3.0)
        val answer = q.answer("echo", 1, "i")
        assertEquals("紅茶", answer.getString("message"))
        val origin = answer.getJSONObject("metadata").getJSONObject("message_origin")
        assertEquals(listOf("options_widget", "w", "m", 1, "i"),
            listOf("kind", "widget_id", "message_id", "option_index", "interaction_id").map { origin.get(it) })
        val selection = q.selection(1, "x")
        assertEquals("紅茶", selection.getJSONObject("state").getString("selectedText"))
        assertEquals(3.0, selection.getDouble("base_version"), 0.0)
    }

    @Test
    fun noticesAnAnswerFromThePhone() {
        fun answered(state: String) = OptionQuestion.answered(JSONObject("""{"event":"widget.state_updated","payload":{"widget_id":"w","state":$state}}"""))
        assertEquals("w", answered("""{"version":4,"data":{"selectedText":"お茶"}}"""))
        assertNull(answered("""{"version":4,"data":{}}"""))
    }
}
