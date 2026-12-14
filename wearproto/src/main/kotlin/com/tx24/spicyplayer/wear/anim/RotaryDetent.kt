package com.tx24.spicyplayer.wear.anim

/**
 * Accumulates crown scroll pixels into whole detents: one volume step per [pixelsPerDetent] of
 * travel, with the remainder carried over so slow turning still adds up. Plain Kotlin so it can
 * be tested without a device.
 */
class RotaryDetent(private val pixelsPerDetent: Float = PIXELS_PER_DETENT) {
    private var acc = 0f

    /** Adds [pixels] (signed) and returns the whole detents crossed, signed. */
    fun add(pixels: Float): Int {
        acc += pixels
        val steps = (acc / pixelsPerDetent).toInt()
        acc -= steps * pixelsPerDetent
        return steps
    }

    companion object {
        /** Roughly one crown detent's worth of scroll pixels on a watch. */
        const val PIXELS_PER_DETENT = 48f
    }
}
