package com.tx24.spicyplayer.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * The watch this screen is on: its diameter in dp, whether it's round, and a [scale] relative to
 * the 227dp reference, so every size in the app comes from the screen rather than a fixed dp.
 *
 * Lines away from the middle get a narrower [chord] factor, matching the circle they sit in.
 */
internal class WatchMetrics(
    val diameterDp: Int,
    val round: Boolean,
) {
    /** 1 on the 227dp reference watch, smaller on a small screen, larger on a big one. */
    val scale: Float = diameterDp / REFERENCE_DP

    /** The lyric column's width at full size: most of the circle's middle chord. */
    val contentWidthDp: Float = diameterDp * 0.80f
    /** Room at the top for the clock. */
    val safeTopDp: Float = diameterDp * 0.155f
    /** How far a row takes to fade into the rim. */
    val edgeFadeDp: Float = diameterDp * 0.115f
    /** The transport ring's inset from the screen's edge. */
    val ringInsetDp: Float = diameterDp * 0.075f
    /** The play button's diameter. */
    val playButtonDp: Float = diameterDp * 0.26f
    /** The transport's cover. */
    val coverDp: Float = diameterDp * 0.24f
    /** The smallest touch target, whatever the screen. */
    val touchDp: Float = maxOf(48f, diameterDp * 0.21f)
    /** The ambient line's text. */
    val ambientSp: Float = diameterDp * 0.093f

    /** [fraction] of the way from the centre to the rim (0 centre, 1 rim): the chord there, as a share of the diameter. */
    fun chord(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        val c = kotlin.math.sqrt((1f - f * f).coerceAtLeast(0f))
        return if (round) c else 1f
    }

    companion object {
        /** The size everything is measured against. */
        const val REFERENCE_DP = 227f
    }
}

/** The screen this app is drawn on. */
internal val LocalWatchMetrics = staticCompositionLocalOf {
    WatchMetrics(diameterDp = 227, round = true)
}

/** Reads the metrics off the configuration, with the font scale left out of text sizes. */
@Composable
internal fun watchMetrics(): WatchMetrics {
    val configuration = LocalConfiguration.current
    val diameter = minOf(configuration.screenWidthDp, configuration.screenHeightDp)
    val round = runCatching { configuration.isScreenRound == true }.getOrDefault(true)
    return WatchMetrics(diameterDp = diameter, round = round)
}
