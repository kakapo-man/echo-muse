package jp.nuits.echomuse.ui

import java.time.LocalDateTime
import java.time.LocalTime

/** What Muse does in its room. [clip] is the shot in scripts/room/room.py and part of the file name in res/raw. */
enum class RoomScene(val clip: String, val words: String) {
    WORK("work", "仕事をしています"),
    ROOM("room", "仕事をしています"), // the whole room, with Muse at its desk
    READ("read", "本を読んでいます"),
    MUSIC("music", "音楽を聴いています"),
    TEA("tea", "お茶を飲んでいます"),
    SLEEP("sleep", "寝ています"),
}

/** Muse's day: something else every ten minutes, and the same thing at the same time every day. */
object RoomLife {
    fun sceneAt(now: LocalDateTime, musicPlaying: Boolean, lampsLit: Boolean = false): RoomScene {
        if (musicPlaying) return RoomScene.MUSIC
        val plan = when (now.hour) {
            in 7..8 -> listOf(RoomScene.TEA, RoomScene.READ, RoomScene.ROOM)
            in 9..11 -> listOf(RoomScene.ROOM, RoomScene.WORK, RoomScene.READ)
            12 -> listOf(RoomScene.TEA, RoomScene.MUSIC, RoomScene.READ)
            13 -> listOf(RoomScene.SLEEP, RoomScene.SLEEP, RoomScene.TEA)
            in 14..16 -> listOf(RoomScene.WORK, RoomScene.TEA, RoomScene.ROOM)
            in 17..19 -> listOf(RoomScene.MUSIC, RoomScene.READ, RoomScene.TEA)
            in 20..22 -> listOf(RoomScene.READ, RoomScene.TEA, RoomScene.MUSIC)
            else -> listOf(RoomScene.SLEEP)
        }
        val scene = plan[now.minute / 10 % plan.size]
        // There is no work after sunset, and no clip of it by lamplight.
        return if (lampsLit && (scene == RoomScene.WORK || scene == RoomScene.ROOM)) RoomScene.READ else scene
    }

    /** The lamps are lit from sunset to sunrise. */
    fun lampsLit(now: LocalTime, sunrise: LocalTime?, sunset: LocalTime?): Boolean =
        now < (sunrise ?: LocalTime.of(6, 0)) || now >= (sunset ?: LocalTime.of(17, 30))
}
