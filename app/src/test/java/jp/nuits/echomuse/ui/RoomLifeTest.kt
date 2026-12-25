package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class RoomLifeTest {
    private fun at(hour: Int, minute: Int, music: Boolean = false) =
        RoomLife.sceneAt(LocalDateTime.of(2026, 12, 25, hour, minute), music)

    @Test
    fun changesEveryTenMinutes() {
        assertEquals(RoomScene.WORK, at(14, 9))
        assertEquals(RoomScene.TEA, at(14, 10))
        assertEquals(RoomScene.ROOM, at(14, 29))
        assertEquals(RoomScene.WORK, at(14, 30))
    }

    @Test
    fun sleepsAllNight() {
        for (hour in listOf(23, 0, 3, 6)) for (minute in 0..59) assertEquals(RoomScene.SLEEP, at(hour, minute))
        assertEquals(RoomScene.STRETCH, at(7, 0))
    }

    @Test
    fun hasItsHours() {
        assertEquals(RoomScene.STRETCH, at(10, 40))
        assertEquals(RoomScene.PLAY, at(12, 10))
        assertEquals(RoomScene.DOZE, at(13, 0))
        assertEquals(RoomScene.PLAY, at(14, 40))
        assertEquals(RoomScene.PLAY, at(19, 50))
        assertEquals(RoomScene.MUSIC, at(18, 30))
        assertEquals(RoomScene.DOZE, at(22, 59))
    }

    @Test
    fun listensWhileMusicPlays() = assertEquals(RoomScene.MUSIC, at(14, 0, music = true))

    @Test
    fun readsInsteadOfWorkingAfterSunset() =
        assertEquals(RoomScene.READ, RoomLife.sceneAt(LocalDateTime.of(2026, 12, 25, 16, 50), false, lampsLit = true))

    @Test
    fun lampsFollowTheSun() {
        val rise = LocalTime.of(6, 59)
        val set = LocalTime.of(16, 46)
        assertTrue(RoomLife.lampsLit(LocalTime.of(6, 58), rise, set))
        assertFalse(RoomLife.lampsLit(rise, rise, set))
        assertFalse(RoomLife.lampsLit(LocalTime.of(16, 45), rise, set))
        assertTrue(RoomLife.lampsLit(set, rise, set))
        assertFalse(RoomLife.lampsLit(LocalTime.NOON, null, null))
        assertTrue(RoomLife.lampsLit(LocalTime.of(22, 0), null, null))
    }

    @Test
    fun withoutTheCrabMuseStretchesInsteadOfPlaying() {
        assertEquals(RoomScene.STRETCH, RoomLife.alone(RoomScene.PLAY))
        RoomScene.values().filter { it != RoomScene.PLAY }.forEach { assertEquals(it, RoomLife.alone(it)) }
    }
}
