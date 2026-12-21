package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as `test_voice_events.py` of the gadget SDK. */
class TurnTrackerTest {
    private val turns = TurnTracker()

    private fun reply(id: String, submission: String? = null) {
        turns.responseCreated(id, submission)
        turns.responseDone(id)
    }

    @Test
    fun aSettlementWithNothingPendingEndsOlderTurnsToo() {
        turns.started("s1", "i1")
        assertTrue(turns.working)
        turns.settled(null, 1)
        assertFalse(turns.working)
        turns.settled("s1", 1)
        assertFalse(turns.working)
        turns.started("s2", "i2")
        assertTrue(turns.working)
        turns.settled("s2", 0)
        assertFalse(turns.working)
        assertFalse(turns.open)
    }

    /** A turn that was never settled by name used to keep the call at "thinking" until it ended. */
    @Test
    fun aForgottenTurnDoesNotStay() {
        turns.started("s1", "i1")
        reply("r1")
        turns.started("s2", "i2")
        reply("r2")
        turns.settled("s2", 0)
        assertFalse(turns.working)
    }

    @Test
    fun theLatestTurnIsKeptOnceUntilItsAnswer() {
        turns.started("s1", "i1")
        reply("r1")
        turns.started("s2", "i2")
        turns.settled(null, 0)
        turns.settled("s1", 0)
        assertTrue(turns.working)
        turns.settled(null, 0)
        assertFalse(turns.working)
    }

    @Test
    fun anAnsweredTurnIsNotKept() {
        turns.started("s1", "i1")
        reply("r1", "s1")
        turns.settled(null, 0)
        assertFalse(turns.working)
    }

    @Test
    fun aReplayedOlderTurnDoesNotWait() {
        turns.started("s1", "i1"); reply("r1")
        turns.started("s2", "i2"); reply("r2")
        turns.started("s1", "i1")
        turns.settled(null, 0)
        assertFalse(turns.working)
    }

    @Test
    fun withoutACountOnlyTheNamedTurnEnds() {
        turns.started("s1", "i1"); reply("r1")
        turns.settled(null, null)
        assertTrue(turns.working)
        turns.giveUp()
        assertEquals(false to false, turns.working to turns.open)
        turns.started("s2", "i2")
        assertTrue(turns.working)
    }
}
