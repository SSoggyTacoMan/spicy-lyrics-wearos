package com.tx24.spicyplayer.lyrics.spicy.animation

import androidx.compose.animation.core.Easing

/** The shared Bloom curve as a Compose [Easing], for the phone's animations. */
internal fun BezierEase.toEasing(): Easing = Easing { fraction -> at(fraction) }
