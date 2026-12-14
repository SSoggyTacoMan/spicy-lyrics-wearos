package com.tx24.spicyplayer.wear.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualScrollTest {
    private val focus = { row: Int -> row * 100f }

    @Test fun clampsToTheLimits() {
        val scroll = ManualScroll(50f).also { it.min = 0f; it.max = 200f }
        scroll.onScroll(-500f, 0)
        assertEquals(0f, scroll.value, 0.01f)
        scroll.onScroll(500f, 16)
        assertEquals(200f, scroll.value, 0.01f)
    }

    @Test fun coastsThenSnapsToTheNearestRow() {
        val scroll = ManualScroll(10f).also { it.min = 0f; it.max = 400f }
        scroll.onScroll(30f, 1_000) // now 40, moving gently
        scroll.release()
        // It coasts for a while before it starts snapping.
        var snapped = -1
        for (frame in 0 until 200) {
            val at = scroll.tick(1_000 + frame * 16L, 5, focus)
            if (at >= 0) snapped = at
        }
        assertEquals(1, snapped) // 70 is nearest row 1 (100) once it settles
        assertEquals(100f, scroll.value, 0.01f)
    }

    @Test fun ticksEveryRowCrossed() {
        val scroll = ManualScroll(0f).also { it.min = 0f; it.max = 400f }
        scroll.onScroll(150f, 0) // lands between rows 1 and 2
        assertEquals(1, scroll.crossedRow(5, focus))
        assertEquals(-1, scroll.crossedRow(5, focus)) // same row again: no tick
        scroll.onScroll(100f, 16) // now 250, nearest row 2
        assertEquals(2, scroll.crossedRow(5, focus))
    }

    @Test fun idleWithoutMotionSnapsAtOnce() {
        val scroll = ManualScroll(30f).also { it.min = 0f; it.max = 400f }
        scroll.release()
        var snapped = -1
        for (frame in 0 until 100) {
            val at = scroll.tick(1_000 + frame * 16L, 5, focus)
            if (at >= 0) snapped = at
        }
        assertEquals(0, snapped)
        assertEquals(0f, scroll.value, 0.01f)
    }

    @Test fun nearestRowPicksTheClosest() {
        val scroll = ManualScroll(0f)
        assertEquals(0, scroll.nearestRow(5, focus))
        scroll.jumpTo(240f)
        assertEquals(2, scroll.nearestRow(5, focus))
        scroll.jumpTo(260f)
        assertEquals(3, scroll.nearestRow(5, focus))
        assertTrue(scroll.nearestRow(0, focus) == -1)
    }
}
