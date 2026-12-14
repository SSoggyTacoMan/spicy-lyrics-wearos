package com.tx24.spicyplayer.lyrics.spicy.animation

/** A curve from 0 to 1 over a fraction 0 to 1. */
interface Ease {
    fun at(fraction: Float): Float
}

/**
 * A cubic Bézier through (0,0), ([x1],[y1]), ([x2],[y2]) and (1,1), written as CSS timing functions
 * are. Pure JVM, so the phone's Bloom and the watch's share one curve.
 */
class BezierEase(
    private val x1: Float,
    private val y1: Float,
    private val x2: Float,
    private val y2: Float,
): Ease {
    /** The curve's value at [fraction] (clamped to 0..1). */
    override fun at(fraction: Float): Float {
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        var low = 0f
        var high = 1f
        var t = fraction
        repeat(12) {
            if (curve(t, x1, x2) < fraction) low = t else high = t
            t = (low + high) / 2f
        }
        return curve(t, y1, y2)
    }

    fun at(fraction: Double): Double = at(fraction.coerceIn(0.0, 1.0).toFloat()).toDouble()

    private fun curve(t: Float, first: Float, second: Float): Float {
        val u = 1f - t
        return 3f * u * u * t * first + 3f * u * t * t * second + t * t * t
    }
}
