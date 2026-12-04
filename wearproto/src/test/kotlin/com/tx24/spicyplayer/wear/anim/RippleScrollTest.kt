package com.tx24.spicyplayer.wear.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RippleScrollTest {
    @Test fun jumpIsWhole() {
        val ripple = RippleScroll()
        ripple.jump(120f)
        assertEquals(120f, ripple.offset(0, 0), 0.01f)
        assertEquals(120f, ripple.offset(9, 0), 0.01f)
        assertTrue(ripple.settled(0))
    }

    @Test fun rowsBelowSetOffLater() {
        val ripple = RippleScroll()
        ripple.jump(0f)
        // The line at row 2 is sung; the move is 500 ms.
        ripple.start(0f, 100f, targetRow = 2, nowMs = 1_000, durationMs = 500f)
        // At 200 ms the line itself is well on its way, while two rows below has just started.
        val line = ripple.offset(2, 1_200)
        val below = ripple.offset(4, 1_200)
        assertTrue("line=$line below=$below", line > below)
        assertTrue("line=$line", line in 30f..100f)
        assertTrue("below=$below", below in 20f..100f)
        // At the very start the line has set off while the rows below it haven't moved at all.
        assertTrue(ripple.offset(2, 1_010) > 0f)
        assertEquals(0f, ripple.offset(4, 1_010), 0.01f)
        // Rows above go with the line.
        assertEquals(line, ripple.offset(1, 1_200), 0.01f)
    }

    @Test fun settlesOnTheGoal() {
        val ripple = RippleScroll()
        ripple.jump(0f)
        ripple.start(0f, 100f, targetRow = 1, nowMs = 0, durationMs = 500f)
        assertFalse(ripple.settled(300))
        assertTrue(ripple.settled(1_000))
        assertEquals(100f, ripple.offset(6, 1_000), 0.01f)
    }

    @Test fun durationFollowsTheRoom() {
        assertEquals(RippleScroll.MIN_MS, RippleScroll.durationFor(0), 0.01f)
        assertEquals(RippleScroll.MAX_MS, RippleScroll.durationFor(5_000), 0.01f)
        val mid = RippleScroll.durationFor(475)
        assertTrue("mid=$mid", mid > RippleScroll.MIN_MS && mid < RippleScroll.MAX_MS)
    }
}
