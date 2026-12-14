package com.tx24.spicyplayer.wear.anim

import org.junit.Assert.assertEquals
import org.junit.Test

class RotaryDetentTest {
    @Test
    fun `sub-detent travel accumulates`() {
        val d = RotaryDetent()
        assertEquals(0, d.add(30f))
        assertEquals(1, d.add(20f)) // 50 total, one detent of 48
        assertEquals(0, d.add(10f)) // 12 carried
    }

    @Test
    fun `negative travel steps down`() {
        val d = RotaryDetent()
        assertEquals(-2, d.add(-100f))
        assertEquals(0, d.add(20f)) // -4 carried
    }

    @Test
    fun `remainder keeps its sign`() {
        val d = RotaryDetent(pixelsPerDetent = 10f)
        assertEquals(1, d.add(12f)) // 2 carried
        assertEquals(-1, d.add(-15f)) // -3 carried
        assertEquals(0, d.add(2f))
    }
}
