package jp.nuits.echomuse.skills

/** What a card is about. All but [PLAIN] are large and have a layout of their own. */
enum class CardKind(val wire: String, val heading: String) {
    PLAIN("plain", ""),
    WEATHER("weather", "天気"),
    TIMER("timer", "タイマー"),
    TRAIN("train", "電車"),
    SHOPPING("shopping", "買い物"),
    SCHEDULE("schedule", "予定");

    /** Soon out of date: closes by itself when nobody uses the screen. */
    val brief: Boolean get() = this == WEATHER || this == TRAIN

    companion object {
        /** The kinds Muse may fill in; the others are drawn from what the Echo knows itself. */
        val forMuse = listOf(PLAIN, TRAIN, SHOPPING, SCHEDULE)
        fun fromWire(value: String): CardKind? = forMuse.firstOrNull { it.wire == value }
    }
}

/** Rules of the information cards that need no Android. */
object InfoCards {
    private val TIME_WORDS = Regex(
        "(今日|明日|明後日|昨日|本日|今週|来週|再来週|今月|週末|今度|今夜|今晩|今朝|明朝|今|午前|午後|朝|昼|夕方|夜|一?週間|[月火水木金土日]曜日?|日|月|年|時|外|現在|予定|自宅|家|最新|此処|地元)+",
    )
    private val NAME_AT_END = Regex("[\\p{IsHan}\\p{IsKatakana}ー々]+$")

    /** Small talk about the weather, not a question about it. */
    private val WEATHER_TALK = Regex("天気[がも](いい|良|よ[くか]|悪|わる)")
    private val TIMER_LOOK = Regex("見せ|見たい|表示|出して|残り|あと何|あとどれ|あとどの")

    /**
     * The card that answers what the user has just said, from what the Echo knows itself; null when Muse must decide.
     * [homePlace] is where the forecast is for: the weather of another place is left to Muse.
     */
    fun keyword(text: String, homePlace: String): CardKind? {
        if ("タイマー" in text && TIMER_LOOK.containsMatchIn(text)) return CardKind.TIMER
        val at = text.indexOf("天気")
        if (at < 0 || WEATHER_TALK.containsMatchIn(text)) return null
        val home = homePlace.trimEnd('市', '区', '町', '村')
        val elsewhere = text.substring(0, at).split('の', '、', '。', ' ', '　', 'は').any { part ->
            val name = NAME_AT_END.find(part.trimEnd('お'))?.value
            name != null && !TIME_WORDS.matches(name) && (home.isEmpty() || !name.contains(home))
        }
        return if (elsewhere) null else CardKind.WEATHER
    }

    /** "10:00 | 歯医者 | 駅前" to its cells; at most three. */
    fun cells(item: String): List<String> =
        item.split('|', '｜', limit = 3).map { it.trim() }.filter { it.isNotEmpty() }

    /** Rounded up, so that a timer shows 0:00 only when it ends. */
    fun remaining(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        val tail = "${(s % 60).toString().padStart(2, '0')}"
        return if (s < 3600) "${s / 60}:$tail" else "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}:$tail"
    }
}
