package jp.nuits.echomuse.protocol

import jp.nuits.echomuse.protocol.SharedItem.Kind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SharedLogTest {
    private val file = File.createTempFile("shared", ".json").apply { delete(); deleteOnExit() }
    private fun item(ref: String, at: Long, kind: Kind = Kind.IMAGE) = SharedItem(kind, ref, "題 $ref", at)

    @Test
    fun keepsNewestFirstAcrossRestartsWithoutDoubles() {
        val log = SharedLog(file)
        assertEquals(emptyList<SharedItem>(), log.items("me"))
        log.add("me", listOf(item("a", 1), item("b", 2)))
        log.add("me", listOf(item("a", 3), item("a", 1, Kind.SOUND)))
        assertEquals(listOf(item("a", 3), item("b", 2), item("a", 1, Kind.SOUND)), SharedLog(file).items("me"))
        log.add("me", (10L..60L).map { item("n$it", it) })
        assertEquals(30, log.items("me").size)
        assertEquals("n60", log.items("me").first().ref)
    }

    @Test
    fun belongsToOneOwner() {
        val log = SharedLog(file)
        log.add("me", listOf(item("a", 1)))
        assertEquals(emptyList<SharedItem>(), log.items("other"))
        log.add("other", listOf(item("b", 2)))
        assertEquals(emptyList<SharedItem>(), log.items("me"))
        assertEquals(listOf(item("b", 2)), log.items("other"))
        log.clear()
        assertEquals(emptyList<SharedItem>(), log.items("other"))
    }

    @Test
    fun brokenFileIsEmpty() {
        file.writeText("{")
        assertEquals(emptyList<SharedItem>(), SharedLog(file).items("me"))
    }
}
