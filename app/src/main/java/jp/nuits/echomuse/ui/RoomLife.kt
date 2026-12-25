package jp.nuits.echomuse.ui

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What Muse does in its room. [clip] is the shot in scripts/room/room.py and part of the file name in res/raw,
 * [spot] its place in assets/room3d/room.js, which tells its own words.
 */
enum class RoomScene(val clip: String, val words: String, val spot: String = clip) {
    WORK("work", "仕事をしています"),
    ROOM("room", "仕事をしています", "work"), // the whole room, with Muse at its desk
    READ("read", "本を読んでいます"),
    MUSIC("music", "音楽を聴いています"),
    STRETCH("music", "音楽を聴いています", "stretch"), // there is no clip of it
    PLAY("music", "音楽を聴いています", "play"), // with its pet, the crab robot; only in 3D
    TEA("tea", "お茶を飲んでいます"),
    DOZE("sleep", "寝ています", "doze"), // on the sofa; the clips only have the bed
    SLEEP("sleep", "寝ています"),
}

/** Muse's day: something else every ten minutes, and the same thing at the same time every day. */
object RoomLife {
    fun sceneAt(now: LocalDateTime, musicPlaying: Boolean, lampsLit: Boolean = false): RoomScene {
        if (musicPlaying) return RoomScene.MUSIC
        val plan = when (now.hour) {
            7 -> listOf(RoomScene.STRETCH, RoomScene.TEA, RoomScene.READ)
            8 -> listOf(RoomScene.TEA, RoomScene.READ, RoomScene.ROOM)
            in 9..11 -> listOf(RoomScene.WORK, RoomScene.ROOM, RoomScene.TEA, RoomScene.WORK, RoomScene.STRETCH, RoomScene.PLAY)
            12 -> listOf(RoomScene.TEA, RoomScene.PLAY, RoomScene.READ)
            13 -> listOf(RoomScene.DOZE, RoomScene.SLEEP, RoomScene.TEA)
            in 14..16 -> listOf(RoomScene.WORK, RoomScene.TEA, RoomScene.ROOM, RoomScene.WORK, RoomScene.PLAY, RoomScene.WORK)
            in 17..19 -> listOf(RoomScene.MUSIC, RoomScene.PLAY, RoomScene.READ, RoomScene.MUSIC, RoomScene.TEA, RoomScene.PLAY)
            20 -> listOf(RoomScene.READ, RoomScene.TEA, RoomScene.MUSIC)
            21 -> listOf(RoomScene.STRETCH, RoomScene.TEA, RoomScene.READ)
            22 -> listOf(RoomScene.READ, RoomScene.TEA, RoomScene.DOZE)
            else -> listOf(RoomScene.SLEEP)
        }
        val scene = plan[now.minute / 10 % plan.size]
        // There is no work after sunset, and no clip of it by lamplight.
        return if (lampsLit && (scene == RoomScene.WORK || scene == RoomScene.ROOM)) RoomScene.READ else scene
    }

    /** Without the crab there is nobody to play with. */
    fun alone(scene: RoomScene) = if (scene == RoomScene.PLAY) RoomScene.STRETCH else scene

    /** The lamps are lit from sunset to sunrise. */
    fun lampsLit(now: LocalTime, sunrise: LocalTime?, sunset: LocalTime?): Boolean =
        now < (sunrise ?: LocalTime.of(6, 0)) || now >= (sunset ?: LocalTime.of(17, 30))
}
