package jp.nuits.echomuse.skills

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSkillsTest {
    private fun parse(name: String, json: String = "{}") = AppSkills.parse(name, JSONObject(json))

    private fun invalid(name: String, json: String) =
        assertTrue("$name $json should be invalid", parse(name, json) is ParseResult.Invalid)

    @Test
    fun alarmAcceptsNumbersAndNumericStrings() {
        assertEquals(ParseResult.Ok(SkillAction.SetAlarm(7, 30, null)), parse("alarm.set", """{"hour":7,"minute":30}"""))
        assertEquals(ParseResult.Ok(SkillAction.SetAlarm(0, 0, "起床")), parse("alarm.set", """{"hour":"0","minute":0.0,"label":" 起床 "}"""))
    }

    @Test
    fun alarmRejectsOutOfRangeAndFractions() {
        invalid("alarm.set", """{"hour":24,"minute":0}""")
        invalid("alarm.set", """{"hour":7,"minute":60}""")
        invalid("alarm.set", """{"hour":7.5,"minute":0}""")
        invalid("alarm.set", """{"minute":0}""")
        invalid("alarm.set", """{"hour":null,"minute":0}""")
    }

    @Test
    fun timerRange() {
        assertEquals(ParseResult.Ok(SkillAction.StartTimer(180, null)), parse("timer.start", """{"seconds":180}"""))
        assertEquals(ParseResult.Ok(SkillAction.StartTimer(86400, null)), parse("timer.start", """{"seconds":86400}"""))
        invalid("timer.start", """{"seconds":0}""")
        invalid("timer.start", """{"seconds":86401}""")
        invalid("timer.start", """{"seconds":"abc"}""")
    }

    @Test
    fun youtubeQueryIsCleanedAndRequired() {
        assertEquals(ParseResult.Ok(SkillAction.PlayYouTube("米津玄師 Lemon")), parse("youtube.play", """{"query":"\n米津玄師 Lemon\t"}"""))
        assertEquals(ParseResult.Ok(SkillAction.PlayYouTube("a", video = true)), parse("youtube.play", """{"query":"a","video":true}"""))
        assertEquals("//org.schabi.newpipe/item/stream/0?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Dabc", YouTubeSearch.newPipeMediaId("abc"))
        invalid("youtube.play", """{"query":"   "}""")
        invalid("youtube.play", "{}")
        val long = "a".repeat(500)
        val ok = parse("youtube.play", """{"query":"$long"}""") as ParseResult.Ok
        assertEquals(120, (ok.action as SkillAction.PlayYouTube).query.length)
    }

    @Test
    fun mediaControlActions() {
        assertEquals(ParseResult.Ok(SkillAction.Media(MediaCommand.PAUSE)), parse("media.control", """{"action":" Pause "}"""))
        invalid("media.control", """{"action":"rewind"}""")
    }

    @Test
    fun noArgumentCommands() {
        assertEquals(ParseResult.Ok(SkillAction.ShowStopwatch), parse("stopwatch.show"))
        assertEquals(ParseResult.Ok(SkillAction.ShowHome), parse("display.home"))
        assertTrue(parse("nope.cmd") is ParseResult.Invalid)
    }

    @Test
    fun cardsNeedContentAndDistinctChoices() {
        assertEquals(
            ParseResult.Ok(SkillAction.ShowCard(DisplayCard("買い物", "a\nb", listOf("牛乳", "卵")))),
            parse("display.show", """{"title":"買い物","body":"a\nb\t","items":["牛乳",""," 卵 "]}"""),
        )
        invalid("display.show", """{"title":"買い物"}""")
        assertEquals(
            ParseResult.Ok(SkillAction.ShowCard(DisplayCard("今日", items = listOf("10:00 | 歯医者"), kind = CardKind.SCHEDULE))),
            parse("display.show", """{"title":"今日","items":["10:00 | 歯医者"],"kind":"Schedule"}"""),
        )
        invalid("display.show", """{"title":"a","body":"b","kind":"timer"}""")
        invalid("display.show", """{"body":"x"}""")
        assertEquals(
            ParseResult.Ok(SkillAction.AskCard(DisplayCard("送る?", choices = listOf("はい", "いいえ")))),
            parse("display.ask", """{"question":"送る?","choices":"[\"はい\",\"いいえ\"]"}"""),
        )
        invalid("display.ask", """{"question":"送る?","choices":["はい"]}""")
        invalid("display.ask", """{"question":"送る?","choices":["はい","はい"]}""")
        invalid("display.ask", """{"question":"送る?","choices":["1","2","3","4","5"]}""")
        invalid("display.ask", """{"choices":["はい","いいえ"]}""")
    }

    @Test
    fun imageNeedsPathAndSaneDuration() {
        assertEquals(ParseResult.Ok(SkillAction.ShowImage("/a b.png", "猫", 5)), parse("display.show_image", """{"path":"/a b.png","caption":"猫","duration_ms":5000}"""))
        assertEquals(ParseResult.Ok(SkillAction.ShowImage("a.png", "", null)), parse("display.show_image", """{"path":"a.png"}"""))
        invalid("display.show_image", """{"path":"/"}""")
        assertEquals(ParseResult.Ok(SkillAction.ShowDocument("a/b.pdf", "報告")), parse("document.show", """{"path":"a/b.pdf","title":"報告"}"""))
        assertEquals(ParseResult.Ok(SkillAction.ShowDocument("a/b.xlsx", "")), parse("document.show", """{"path":"a/b.xlsx"}"""))
        invalid("document.show", """{"path":"a/b.pptx"}""")
        invalid("display.show_image", """{"path":"a.png","duration_ms":10}""")
    }

    @Test
    fun volumeIsSetChangedOrReported() {
        assertEquals(ParseResult.Ok(SkillAction.Volume(null, null)), parse("voice.configure", "{}"))
        assertEquals(ParseResult.Ok(SkillAction.Volume(50, null)), parse("voice.configure", """{"volume":50}"""))
        assertEquals(ParseResult.Ok(SkillAction.Volume(null, -20)), parse("voice.configure", """{"change":-20,"volume":null}"""))
        invalid("voice.configure", """{"volume":101}""")
        invalid("voice.configure", """{"volume":"loud"}""")
        invalid("voice.configure", """{"volume":50,"change":10}""")
    }

    @Test
    fun volumeFitsTheStepsOfTheDevice() {
        fun index(current: Int, percent: Int?, change: Int?) = VolumeScale.index(current, 15, SkillAction.Volume(percent, change))
        assertEquals(4, index(4, null, null))
        assertEquals(listOf(0, 1, 8, 15), listOf(0, 1, 50, 100).map { index(4, it, null) })
        assertEquals(7, index(4, null, 20))
        assertEquals(5, index(4, null, 1))
        assertEquals(3, index(4, null, -1))
        assertEquals(15, index(15, null, 10))
        assertEquals(0, index(1, null, -50))
    }

    @Test
    fun soundNeedsPath() {
        assertEquals(ParseResult.Ok(SkillAction.PlaySound("workspace/a.mp3", "a.mp3")), parse("sound.play", """{"path":"workspace/a.mp3"}"""))
        assertEquals(ParseResult.Ok(SkillAction.PlaySound("a.mp3", "ご飯")), parse("sound.play", """{"path":"a.mp3","title":"ご飯"}"""))
        invalid("sound.play", "{}")
    }

    @Test
    fun musicNeedsServiceAndQuery() {
        assertEquals(ParseResult.Ok(SkillAction.PlayMusic(MusicApp.AMAZON, "Lemon")), parse("music.play", """{"query":"Lemon","service":"amazon"}"""))
        assertEquals(ParseResult.Ok(SkillAction.PlayMusic(MusicApp.APPLE, "Lemon")), parse("music.play", """{"query":"Lemon","service":"Apple"}"""))
        invalid("music.play", """{"query":"Lemon"}""")
        invalid("music.play", """{"query":" ","service":"apple"}""")
        invalid("music.play", """{"query":"Lemon","service":"spotify"}""")
    }

    @Test
    fun appleMusicTakesOnlyAppleLinks() {
        fun body(url: String) = """{"results":[{"trackViewUrl":"$url","trackName":"Lemon","artistName":"米津玄師"}]}"""
        val url = "https://music.apple.com/jp/album/lemon/1?i=2"
        assertEquals(AppleMusicSearch.Hit(url, "Lemon", "米津玄師"), AppleMusicSearch.firstHit(body(url)))
        assertNull(AppleMusicSearch.firstHit(body("https://example.com/")))
        assertNull(AppleMusicSearch.firstHit("""{"resultCount":0,"results":[]}"""))
    }

    @Test
    fun weatherPlaceIsOptional() {
        assertEquals(ParseResult.Ok(SkillAction.SetWeatherPlace(null)), parse("weather.set_place"))
        assertEquals(ParseResult.Ok(SkillAction.SetWeatherPlace(null)), parse("weather.set_place", """{"place":null}"""))
        assertEquals(ParseResult.Ok(SkillAction.SetWeatherPlace("名古屋市")), parse("weather.set_place", """{"place":" 名古屋市 "}"""))
    }

    @Test
    fun weatherCardPlaceIsOptional() {
        assertEquals(ParseResult.Ok(SkillAction.ShowWeather(null)), parse("weather.show"))
        assertEquals(ParseResult.Ok(SkillAction.ShowWeather("東京")), parse("weather.show", """{"place":"東京"}"""))
    }

    @Test
    fun specsFollowSdkLimits() {
        val specs = AppSkills.specs()
        assertEquals(AppSkills.names, specs.keys)
        for ((name, spec) in specs) {
            assertTrue(name, Regex("^[a-z]+\\.[a-z_]+$").matches(name) && name.toByteArray().size <= 48)
            assertTrue(name, spec.getString("description").toByteArray().size <= 300)
            spec.getJSONObject("required")
            spec.getJSONObject("optional")
        }
    }

    @Test
    fun youtubeFirstHitSkipsNonVideoEntries() {
        val html = """
            ..."adSlotRenderer":{"videoId":"AAAAAAAAAAA"}...
            "videoRenderer":{"videoId":"SX_ViT4Ra7k","thumbnail":{"thumbnails":[]},"title":{"runs":[{"text":"米津玄師 \"Lemon\" \u0026 more"}]}}
            "videoRenderer":{"videoId":"BBBBBBBBBBB","title":{"runs":[{"text":"second"}]}}
        """.trimIndent()
        assertEquals(YouTubeSearch.Hit("SX_ViT4Ra7k", "米津玄師 \"Lemon\" & more"), YouTubeSearch.firstHit(html))
        assertNull(YouTubeSearch.firstHit("<html>no results</html>"))
        assertEquals(
            "https://www.youtube.com/results?search_query=%E7%B1%B3+a%26b&hl=ja&gl=JP",
            YouTubeSearch.searchUrl("米 a&b"),
        )
    }
}
