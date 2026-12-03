package com.tx24.spicyplayer.wear.anim

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A damped spring: it moves toward its goal and settles without a set duration, and a new goal
 * keeps its speed, so a run of quick changes carries its motion into the next. Stepped in seconds,
 * solved in closed form, so the motion is the same at any frame rate.
 */
internal class Spring(start: Float, private val frequency: Float, private val damping: Float) {
    private var goal = start
    private var position = start
    private var velocity = 0f

    /** True once it has reached its goal closely enough to look still. */
    val settled: Boolean
        get() = abs(position - goal) < SETTLED && abs(velocity) < STILL

    fun setGoal(target: Float) {
        goal = target
    }

    fun step(dt: Float): Float {
        if (dt <= 0f || settled) return position
        val omega = frequency * TWO_PI
        val zeta = damping.coerceIn(0f, 1f)
        val offset = position - goal
        if (zeta >= 1f) {
            // Critically damped: no overshoot, the quickest way in.
            val decay = exp(-omega * dt)
            val rate = velocity + offset * omega
            position = goal + (offset + rate * dt) * decay
            velocity = (rate - omega * (offset + rate * dt)) * decay
        } else {
            // Underdamped: it overshoots once and rings down on its own.
            val ringing = omega * sqrt(1f - zeta * zeta)
            val swing = (velocity + zeta * omega * offset) / ringing
            val decay = exp(-zeta * omega * dt)
            val c = cos(ringing * dt)
            val s = sin(ringing * dt)
            position = goal + (offset * c + swing * s) * decay
            velocity = ((swing * ringing - zeta * omega * offset) * c -
                (offset * ringing + zeta * omega * swing) * s) * decay
        }
        return position
    }

    private companion object {
        const val TWO_PI = 6.2831855f
        /** How close to its goal a spring has to be to count as still. */
        const val SETTLED = 0.002f
        const val STILL = 0.02f
    }
}

/**
 * A smooth curve through its points: how a value moves between 0 and 1 of a word's own singing.
 * Clamped past its first and last point.
 */
internal class Spline(vararg points: Pair<Float, Float>) {
    private val xs: FloatArray
    private val ys: FloatArray
    private val ks: FloatArray

    init {
        val sorted = points.sortedBy { it.first }
        xs = FloatArray(sorted.size) { sorted[it].first }
        ys = FloatArray(sorted.size) { sorted[it].second }
        ks = if (sorted.size == 2) {
            val slope = (ys[1] - ys[0]) / (xs[1] - xs[0])
            floatArrayOf(slope, slope)
        } else {
            coefficients(xs, ys)
        }
    }

    fun at(t: Float): Float {
        val x = t.coerceIn(xs.first(), xs.last())
        var i = 1
        while (i < xs.size - 1 && xs[i] < x) i++
        val segment = i - 1
        val dx = xs[segment + 1] - xs[segment]
        if (dx == 0f) return ys[segment]
        val local = (x - xs[segment]) / dx
        val a = ks[segment] * dx - (ys[segment + 1] - ys[segment])
        val b = -ks[segment + 1] * dx + (ys[segment + 1] - ys[segment])
        return (1f - local) * ys[segment] + local * ys[segment + 1] +
            local * (1f - local) * (a * (1f - local) + b * local)
    }

    private companion object {
        /** The natural cubic spline's second derivatives, by the tridiagonal algorithm. */
        fun coefficients(xs: FloatArray, ys: FloatArray): FloatArray {
            val n = xs.size
            val a = FloatArray(n)
            val b = FloatArray(n)
            val c = FloatArray(n)
            val d = FloatArray(n)
            a[0] = 0f
            b[0] = 2f / (xs[1] - xs[0])
            c[0] = 1f / (xs[1] - xs[0])
            d[0] = 3f * (ys[1] - ys[0]) / ((xs[1] - xs[0]) * (xs[1] - xs[0]))
            for (i in 1 until n - 1) {
                val before = xs[i] - xs[i - 1]
                val after = xs[i + 1] - xs[i]
                a[i] = 1f / before
                b[i] = 2f * (1f / before + 1f / after)
                c[i] = 1f / after
                d[i] = 3f * ((ys[i] - ys[i - 1]) / (before * before) + (ys[i + 1] - ys[i]) / (after * after))
            }
            val last = n - 1
            val tail = xs[last] - xs[last - 1]
            a[last] = 1f / tail
            b[last] = 2f / tail
            c[last] = 0f
            d[last] = 3f * (ys[last] - ys[last - 1]) / (tail * tail)

            for (i in 1 until n) {
                val m = a[i] / b[i - 1]
                b[i] -= m * c[i - 1]
                d[i] -= m * d[i - 1]
            }
            val ks = FloatArray(n)
            ks[last] = d[last] / b[last]
            for (i in n - 2 downTo 0) ks[i] = (d[i] - c[i] * ks[i + 1]) / b[i]
            return ks
        }
    }
}

/** A curve from 0 to 1 over a fraction 0 to 1. */
internal interface Ease {
    fun at(fraction: Float): Float
}

/** A cubic Bézier through (0,0), ([x1],[y1]), ([x2],[y2]) and (1,1), as CSS timing functions are written. */
internal class BezierEase(
    private val x1: Float,
    private val y1: Float,
    private val x2: Float,
    private val y2: Float,
) : Ease {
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

    private fun curve(t: Float, first: Float, second: Float): Float {
        val u = 1f - t
        return 3f * u * u * t * first + 3f * u * t * t * second + t * t * t
    }
}

/** A curve given as (time, value) stops, read as straight lines between them. */
internal class StopsEase(private val stops: FloatArray) : Ease {
    override fun at(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        var i = 0
        while (i < stops.size - 4 && f > stops[i + 2]) i += 2
        val x0 = stops[i]
        val y0 = stops[i + 1]
        val x1 = stops[i + 2]
        val y1 = stops[i + 3]
        return y0 + (y1 - y0) * ((f - x0) / (x1 - x0).coerceAtLeast(0.0001f))
    }
}
