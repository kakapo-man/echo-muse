package jp.nuits.echomuse.skills

import org.junit.Assert.assertEquals
import org.junit.Test

class InfoCardsTest {
    private fun keyword(text: String) = InfoCards.keyword(text, "羽島市")

    @Test
    fun weatherOfTheOwnPlace() {
        for (text in listOf(
            "天気", "今日の天気は？", "明日の天気を教えて", "ねえ、一週間の天気見せて", "週間天気", "お天気どう？", "土曜日の天気は",
            "25日の天気", "羽島の天気は？", "羽島市の明日の天気", "今週の天気予報",
        )) assertEquals(text, CardKind.WEATHER, keyword(text))
    }

    @Test
    fun otherPlacesAndSmallTalkAreLeftToMuse() {
        for (text in listOf("東京の天気は？", "東京の明日の天気", "明日の大阪の天気", "ハワイの天気", "今日は天気がいいね", "おはよう", "3分のタイマーをかけて"))
            assertEquals(text, null, keyword(text))
    }

    @Test
    fun runningTimer() {
        assertEquals(CardKind.TIMER, keyword("タイマーあと何分？"))
        assertEquals(CardKind.TIMER, keyword("タイマーを見せて"))
    }

    @Test
    fun cellsAndRemainingTime() {
        assertEquals(listOf("10:00", "歯医者", "駅前 | 2階"), InfoCards.cells("10:00 | 歯医者｜駅前 | 2階"))
        assertEquals(listOf("牛乳"), InfoCards.cells("牛乳"))
        assertEquals(listOf("3:00", "0:01", "0:00", "1:00:05"), listOf(180_000L, 1L, -5L, 3_605_000L).map(InfoCards::remaining))
    }
}
