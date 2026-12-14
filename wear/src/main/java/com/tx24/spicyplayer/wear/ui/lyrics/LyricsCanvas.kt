package com.tx24.spicyplayer.wear.ui.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp as lerpFloat
import com.tx24.spicyplayer.wear.anim.AnimStyle
import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion
import com.tx24.spicyplayer.wear.anim.DotPose
import com.tx24.spicyplayer.wear.anim.ElementState
import com.tx24.spicyplayer.wear.anim.LinePose
import com.tx24.spicyplayer.wear.anim.Motion
import com.tx24.spicyplayer.wear.anim.RippleScroll
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.settings.Alignment
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.LineWidth
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.ui.theme.LocalWatchMetrics
import com.tx24.spicyplayer.wear.ui.theme.WatchMetrics
import kotlin.math.abs

/**
 * The lyrics, word by word, on a watch's round screen, drawn from [frame]'s poses.
 *
 * The line being sung sits a little above the middle; the lines around it are smaller, dimmer and
 * narrower the further they are from it — all three driven by the scroll's own continuous
 * position, so a line change grows and fades over the move instead of snapping in a frame. On a
 * round screen a line away from the middle is also narrowed to the circle's chord there.
 *
 * Each word is measured on its own and drawn once with its own fill, so a nine-word line is nine
 * small draws rather than twenty-seven whole-line ones. A halo is drawn only for the word the
 * soft edge is crossing, and only when the motion setting allows it.
 *
 * The layout is measured off the main thread, so a song change doesn't freeze the screen while
 * every line and word is measured at once.
 */
@Composable
internal fun LyricsCanvas(
    layout: LyricsLayout,
    timeline: WearTimeline,
    fontSize: TextUnit,
    accent: Color,
    effectLevel: EffectLevel,
    motionStyle: MotionStyle,
    alignment: Alignment,
    lineSpacing: LineSpacing,
    lineWidth: LineWidth,
    linesShown: LinesShown,
    interludeDots: Boolean,
    romanization: RomanizationMode,
    translation: TranslationMode,
    backgroundVocals: Boolean,
    glow: Boolean,
    distanceBlur: Boolean,
    fadePrevious: Boolean,
    frame: LyricsFrame,
    positionProvider: () -> Long,
    /** False while the transport covers the lyrics: nothing is drawn, so no word is posed either. */
    visible: Boolean = true,
    /** Tapping a line jumps to it; the song's own line still opens the transport. */
    tapToSeek: Boolean,
    onSeek: (Long) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    /** False when another page has the crown (the song page turns it into phone volume). */
    rotaryActive: () -> Boolean = { true },
    modifier: Modifier = Modifier,
) {
    val metrics = LocalWatchMetrics.current
    val density = LocalDensity.current
    val motion = when (effectLevel) {
        EffectLevel.Full -> Motion.Full
        EffectLevel.Lite -> Motion.Lite
        EffectLevel.None -> Motion.None
    }
    val style = when (motionStyle) {
        MotionStyle.Bloom -> AnimStyle.Bloom
        MotionStyle.Spring -> AnimStyle.Spring
    }
    // The duet partner's line: the song's colour, softened so a whole line of it still reads.
    val tint = remember(accent) { lerp(Color.White, accent, 0.5f) }
    val position = rememberUpdatedState(positionProvider)
    val textWidth = with(density) { layout.columnPx.toFloat() }
    val haptic = LocalHapticFeedback.current

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Redraws whenever the frame ticks; the poses are read in the draw block, not composed.
    val version = remember { derivedStateOf { frame.posesVersion } }

    // Where each row lands on the screen, filled per frame in the draw block below: reused every
    // frame rather than allocated per frame, and rebuilt when the layout (the song) changes.
    val centres = remember(layout) { FloatArray(layout.rows.size) }
    Canvas(
        modifier = modifier
            .focusRequester(focus)
            .onSizeChanged {
                frame.viewport = it.height.toFloat()
            }
            .onRotaryScrollEvent { event ->
                if (!rotaryActive()) return@onRotaryScrollEvent false
                // The crown scrolls with momentum, snaps to lines, and ticks as it crosses them.
                frame.manual.onScroll(event.verticalScrollPixels, frame.nowMs)
                val row = frame.manual.crossedRow(layout.rows.size, { focusFor(layout, it) })
                if (row >= 0 && frame.manual.active) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                true
            }
            .pointerInput(layout) {
                // Vertical only: a sideways swipe belongs to the pager, which is how the song page
                // is reached. A drag here would otherwise swallow it.
                detectVerticalDragGestures(
                    onDragStart = { frame.manual.onScroll(0f, frame.nowMs) },
                    onDragEnd = { frame.manual.release() },
                    onDragCancel = { frame.manual.release() },
                ) { change, drag ->
                    change.consume()
                    frame.manual.onScroll(-drag, frame.nowMs)
                }
            }
            .pointerInput(layout, timeline) {
                detectTapGestures(
                    onLongPress = { onLongPress() },
                ) { tap ->
                    // Tapping a line jumps to it: any line while browsing the lyrics (crown or a
                    // drag), or straight onto a line that isn't the one being sung — a tap on the
                    // song's own line still opens the transport. Any other tap does too.
                    val row = if (timeline.synced && tapToSeek) {
                        rowAt(layout, frame.scroll, tap.y, frame.viewport, focusYOf(linesShown), frame.nowMs)
                    } else -1
                    val line = (layout.rows.getOrNull(row) as? LyricsLayout.Vocal)?.lead
                    val sungRow = activeRow(layout, frame.poses, position.value())
                    if (line != null && (frame.browsing || row != sungRow)) {
                        onSeek(line.startMs)
                        frame.manual.jumpTo(focusFor(layout, row))
                    } else {
                        onTap()
                    }
                }
            },
    ) {
        // Read in the draw block, so the canvas redraws every frame the page's clock ticks.
        version.value
        // Hidden under the transport: draw nothing at all.
        if (!visible) return@Canvas
        drawRows(
            layout = layout,
            centres = centres,
            poses = frame.poses,
            scroll = frame.scroll,
            nowMs = frame.nowMs,
            focusY = size.height * focusYOf(linesShown),
            left = (size.width - textWidth) / 2f,
            textWidth = textWidth,
            effects = motion == Motion.Full && glow && !frame.simple,
            style = style,
            tint = tint,
            beside = linesShown.beside,
            safeTop = with(density) { metrics.safeTopDp.dp.toPx() },
            fadePx = with(density) { metrics.edgeFadeDp.dp.toPx() },
            distanceBlur = distanceBlur,
            fadePrevious = fadePrevious,
            // The duet partner's line leans away from the other voice, as the phone's duet
            // columns do: the two read apart instead of over each other.
            duetInset = when (alignment) {
                Alignment.End -> -textWidth * DUET_INSET
                else -> textWidth * DUET_INSET
            },
            browsing = frame.browsing,
            metrics = metrics,
        )
    }
}

/** The line being sung sits here, as a fraction of the screen's height. */
private fun focusYOf(linesShown: LinesShown) = if (linesShown.beside == 0) 0.5f else FOCUS_Y

private fun DrawScope.drawRows(
    layout: LyricsLayout,
    /** Filled per frame with where every row lands on the screen. */
    centres: FloatArray,
    poses: List<LinePose>,
    scroll: RippleScroll,
    nowMs: Long,
    focusY: Float,
    left: Float,
    textWidth: Float,
    effects: Boolean,
    style: AnimStyle,
    tint: Color,
    /** How many lines either side of the song are drawn with it. */
    beside: Int,
    safeTop: Float,
    fadePx: Float,
    distanceBlur: Boolean,
    fadePrevious: Boolean,
    /** How far the duet partner's line leans to one side, signed for the alignment. */
    duetInset: Float,
    /** The lyrics are being scrolled by hand, so the song's row may not be the one on screen. */
    browsing: Boolean,
    metrics: WatchMetrics,
) {
    // Where every row lands on the screen, and which one the eye is on. The song's own row wins
    // over the nearest pixel, so a long instrumental doesn't drift to a neighbour.
    var focusRow = -1
    val activeIndex = poses.indexOfFirst { it.state == ElementState.Active }
    if (!browsing && activeIndex >= 0) focusRow = layout.animRows.getOrNull(activeIndex)?.row ?: -1
    for (row in layout.rows) {
        // Each row has its own offset while the column ripples into place.
        centres[row.index] = focusY - scroll.offset(row.index, nowMs) + layout.tops[row.index] +
            (row.heightPx - row.gapPx) / 2f
    }
    if (browsing || focusRow !in layout.rows.indices) {
        var nearest = Float.MAX_VALUE
        for (row in layout.rows) {
            val distance = abs(centres[row.index] - focusY)
            if (distance < nearest) {
                nearest = distance
                focusRow = row.index
            }
        }
    }
    if (focusRow !in layout.rows.indices) return
    val radius = size.minDimension / 2f
    // How far apart rows sit, for the continuous grow/fade: the focus row's own pitch.
    val focusEntry = layout.rows.getOrNull(focusRow)
    val pitch = maxOf((focusEntry?.heightPx ?: 60f), 24f)
    for (row in layout.rows) {
        if (abs(row.index - focusRow) > beside) continue
        val centre = centres[row.index]
        val half = (row.heightPx - row.gapPx) / 2f
        if (centre + half < safeTop - OVERDRAW || centre - half > size.height + OVERDRAW) continue
        // A neighbour reaching under the clock fades there rather than disappearing: a line
        // that vanishes as it scrolls is half of a rough change.
        val edgeFade = fadeAt(centre, half, safeTop, size.height, fadePx)
        if (edgeFade <= 0.02f) continue
        // Continuous, driven by the scroll's own position: a line approaching the eye grows,
        // brightens and widens gradually, and shrinks back on the way out — never snapping.
        val t = (abs(centre - focusY) / pitch).coerceIn(0f, 1f)
        val ease = t * t * (3f - 2f * t)
        val grow = lerpFloat(1f, BESIDE_SCALE, ease)
        val besideFade = lerpFloat(1f, BESIDE_FADE, ease)
        val fade = edgeFade * besideFade
        if (fade <= 0.02f) continue
        // On a round screen the chord narrows away from the middle.
        val chord = metrics.chord(abs(centre - size.height / 2f) / radius.coerceAtLeast(1f))
        val blur = if (distanceBlur) (BLUR_STEP * abs(row.index - focusRow)).coerceAtMost(MAX_BLUR) else 0f
        scale(scaleX = grow * (0.55f + 0.45f * chord), scaleY = grow, pivot = Offset(size.width / 2f, centre)) rowLayer@{
            when (row) {
                is LyricsLayout.Break -> {
                    val pose = poses.getOrNull(row.stateIndex) ?: return@rowLayer
                    if (pose.scale <= 0.01f) return@rowLayer
                    scale(scaleX = pose.scale, scaleY = pose.scale, pivot = Offset(size.width / 2f, centre)) {
                        drawDots(row, pose, centre, effects, fade)
                    }
                }
                is LyricsLayout.Vocal -> {
                    val leadPose = poses.getOrNull(row.lead.stateIndex) ?: return@rowLayer
                    translate(top = centre - half) {
                        drawLyricLine(
                            row.lead, leadPose, left, textWidth, effects, tint, fade,
                            style = style,
                            blur = blur * (row.lead.fontSizePx / REFERENCE_TEXT_PX),
                            fadePrevious = fadePrevious,
                            duetInset = duetInset,
                        )
                        var under = row.lead.heightPx
                        for (background in row.background) {
                            translate(top = under) {
                                drawLyricLine(
                                    background, poses.getOrNull(background.stateIndex), left, textWidth,
                                    effects, tint, fade, style = style, blur = 0f,
                                    fadePrevious = fadePrevious,
                                    duetInset = duetInset,
                                )
                            }
                            under += background.heightPx
                        }
                    }
                }
                is LyricsLayout.Line -> Unit
            }
        }
    }
}

/** How much of a row is on the screen's lit part: its middle is whole, its edges fade into the rim. */
private fun fadeAt(centre: Float, half: Float, top: Float, bottom: Float, fade: Float): Float {
    val above = ((centre + half - top) / fade).coerceIn(0f, 1f)
    val below = ((bottom - (centre - half)) / fade).coerceIn(0f, 1f)
    return above * below
}

/**
 * One line: the words that are sung at the line's bright tone, the ones still to come at its dim
 * one, and the word the soft edge is crossing fading between them.
 */
private fun DrawScope.drawLyricLine(
    line: LyricsLayout.Line,
    pose: LinePose?,
    left: Float,
    textWidth: Float,
    effects: Boolean,
    tint: Color,
    fade: Float,
    style: AnimStyle,
    blur: Float,
    fadePrevious: Boolean,
    duetInset: Float = 0f,
) {
    if (pose == null) return
    val layout = line.lit
    // The text's box sits centred in the column, as it always has, whatever the alignment —
    // except the duet partner's line, which leans to its side.
    val centred = left + (textWidth - layout.size.width) / 2f
    val x = if (line.opposite) {
        (centred + duetInset).coerceIn(left, left + textWidth - layout.size.width)
    } else centred
    val top = line.fontSizePx * TOP_GAP
    val active = pose.state == ElementState.Active
    val colour = if (line.opposite) tint else Color.White
    // Effect sizes follow the text's own size, as they do on the phone, not the screen's density.
    val css = line.fontSizePx / REFERENCE_TEXT_PX
    val opacity = (pose.opacity * fade).coerceIn(0f, 1f)
    val tones = tonesFor(style, line.background, active)
    val bright = tones.first * opacity
    val dim = tones.second * opacity

    when {
        !active -> {
            // Sung lines and lines still to come are their own tone: one plain draw each. The
            // animator's opacity already eases the change, so multiplying it again would make a
            // line that has just finished almost invisible.
            val level = when {
                !fadePrevious && pose.state == ElementState.Sung -> tones.first
                line.background -> INACTIVE_BACKGROUND
                else -> INACTIVE
            }
            val alpha = (level * fade).coerceIn(0f, 1f)
            if (blur > 0.01f) {
                drawText(
                    textLayoutResult = layout,
                    color = Color.Transparent,
                    shadow = Shadow(colour.copy(alpha = alpha * 0.9f), blurRadius = blur * css),
                    topLeft = Offset(x, top),
                )
            }
            drawText(
                textLayoutResult = layout,
                color = colour.copy(alpha = alpha),
                shadow = Shadow.None,
                topLeft = Offset(x, top),
            )
        }
        // A line timed only as a whole fills from its top to its bottom.
        line.lineTimed -> {
            val fadePx = if (style == AnimStyle.Bloom) BloomMotion.FADE_EM * line.fontSizePx else 0f
            if (effects && pose.glow > 0.02f) {
                val alpha = (pose.glow * 0.5f * opacity).coerceIn(0f, 1f)
                drawText(
                    textLayoutResult = layout,
                    color = Color.Transparent,
                    shadow = Shadow(colour.copy(alpha = alpha), blurRadius = (4f + 8f * pose.glow) * css),
                    topLeft = Offset(x, top),
                )
            }
            drawText(
                textLayoutResult = layout,
                brush = lineBrush(layout, pose.fill, bright, dim, colour, style, fadePx),
                shadow = Shadow.None,
                topLeft = Offset(x, top),
            )
        }
        else -> drawWords(line, pose, x, top, bright, dim, colour, css, effects, style)
    }

    // What hangs under the line: its romanization, then a translation, quiet under the words.
    var y = top + layout.size.height
    for (under in line.under) {
        drawText(textLayoutResult = under, alpha = opacity, shadow = Shadow.None, topLeft = Offset(x, y))
        y += under.size.height
    }
}

/**
 * The words of the line being sung, each filling through its own box as its time comes.
 *
 * A word is its own measured text, drawn once with a gradient that holds the lit part, the soft
 * edge and the rest. Only the word the edge is crossing needs a shader; a word wholly before or
 * after the edge is one solid draw. The halo is one more draw, and only while the word is sung.
 */
private fun DrawScope.drawWords(
    line: LyricsLayout.Line,
    pose: LinePose,
    x: Float,
    top: Float,
    bright: Float,
    dim: Float,
    colour: Color,
    css: Float,
    effects: Boolean,
    style: AnimStyle,
) {
    val fadePx = if (style == AnimStyle.Bloom) BloomMotion.FADE_EM * line.fontSizePx else 0f
    val litColour = colour.copy(alpha = bright.coerceIn(0f, 1f))
    val dimColour = colour.copy(alpha = dim.coerceIn(0f, 1f))
    // Whole lines at one tone are one draw rather than one per word: the neighbours spend most
    // of their life that way, and a watch's frame has little to spare.
    val low = if (style == AnimStyle.Bloom) -49.9f else -19.9f
    val untouched = pose.words.all { it.fill <= low }
    val finished = pose.words.all { it.fill >= 99.9f }
    if (untouched || finished) {
        drawText(
            textLayoutResult = line.lit,
            color = if (finished) litColour else dimColour,
            shadow = Shadow.None,
            topLeft = Offset(x, top),
        )
        return
    }
    for (word in line.words) {
        val motion = pose.words.getOrNull(word.sourceIndex) ?: continue
        val box = word.box
        val layout = word.layout
        val width = layout.size.width.toFloat().coerceAtLeast(1f)
        val height = layout.size.height.toFloat()
        val wordX = x + box.left
        val wordTop = top + box.top
        // A held word sung in syllables swells letter by letter, each letter drawn at its own
        // place in the word with its own fill, push and glow.
        if (motion.letters.isNotEmpty() && word.letters.size == motion.letters.size) {
            for ((letterIndex, letter) in word.letters.withIndex()) {
                val letterPose = motion.letters[letterIndex]
                val letterLayout = letter.layout
                val letterWidth = letter.w.coerceAtLeast(1f)
                val letterHeight = letterLayout.size.height.toFloat()
                val letterX = wordX + letter.x
                val letterTop = wordTop + letter.y
                val letterPivot = Offset(letterX + letterWidth / 2f, letterTop + letterHeight / 2f)
                val letterScale = if (letterPose.scale > 0f) letterPose.scale else 1f
                withTransform({
                    scale(scaleX = letterScale, scaleY = letterScale, pivot = letterPivot)
                    translate(left = letterPose.xEm * line.fontSizePx, top = letterPose.yEm * line.fontSizePx)
                }) {
                    if (effects && letterPose.glow > 0.02f) {
                        val alpha = (letterPose.glow * 0.30f * pose.opacity).coerceIn(0f, 1f)
                        val centre = Offset(letterX + letterWidth / 2f, letterTop + letterHeight / 2f)
                        val radius = maxOf(letterWidth * 0.75f, letterHeight * 1.2f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(colour.copy(alpha = alpha), Color.Transparent),
                                center = centre,
                                radius = radius,
                            ),
                            radius = radius,
                            center = centre,
                        )
                    }
                    when {
                        letterPose.fill <= if (style == AnimStyle.Bloom) -49.9f else -19.9f ->
                            drawText(textLayoutResult = letterLayout, color = dimColour, shadow = Shadow.None, topLeft = Offset(letterX, letterTop))
                        letterPose.fill >= 99.9f ->
                            drawText(textLayoutResult = letterLayout, color = litColour, shadow = Shadow.None, topLeft = Offset(letterX, letterTop))
                        else -> {
                            val (lo, hi) = if (style == AnimStyle.Bloom) {
                                BloomMotion.wipeStops(letterPose.fill, letterWidth, fadePx)
                            } else {
                                letterPose.fill / 100f to (letterPose.fill + BAND_PERCENT) / 100f
                            }
                            drawText(
                                textLayoutResult = letterLayout,
                                brush = bandBrush(lo, hi, letterWidth, litColour, dimColour),
                                shadow = Shadow.None,
                                topLeft = Offset(letterX, letterTop),
                            )
                        }
                    }
                }
            }
            continue
        }
        val pivot = Offset(wordX + width / 2f, wordTop + height / 2f)
        val lift = motion.lift * line.fontSizePx
        val scale = if (motion.scale > 0f) motion.scale else 1f
        withTransform({
            scale(scaleX = scale, scaleY = scale, pivot = pivot)
            translate(left = 0f, top = lift)
        }) {
            if (effects && motion.glow > 0.02f) {
                // A soft disc behind the word costs a gradient, where a blurred copy of the
                // glyphs costs a blur pass per word per frame.
                val alpha = (motion.glow * 0.30f * pose.opacity).coerceIn(0f, 1f)
                val centre = Offset(wordX + width / 2f, wordTop + height / 2f)
                val radius = maxOf(width * 0.75f, height * 1.2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colour.copy(alpha = alpha), Color.Transparent),
                        center = centre,
                        radius = radius,
                    ),
                    radius = radius,
                    center = centre,
                )
            }
            when {
                // Wholly unsung: the whole word is its dim tone, with no shader.
                motion.fill <= if (style == AnimStyle.Bloom) -49.9f else -19.9f ->
                    drawText(textLayoutResult = layout, color = dimColour, shadow = Shadow.None, topLeft = Offset(wordX, wordTop))
                // Wholly sung: the whole word is its bright tone, with no shader.
                motion.fill >= 99.9f ->
                    drawText(textLayoutResult = layout, color = litColour, shadow = Shadow.None, topLeft = Offset(wordX, wordTop))
                else -> {
                    val (lo, hi) = if (style == AnimStyle.Bloom) {
                        BloomMotion.wipeStops(motion.fill, width, fadePx)
                    } else {
                        motion.fill / 100f to (motion.fill + BAND_PERCENT) / 100f
                    }
                    drawText(
                        textLayoutResult = layout,
                        brush = bandBrush(lo, hi, width, litColour, dimColour),
                        shadow = Shadow.None,
                        topLeft = Offset(wordX, wordTop),
                    )
                }
            }
        }
    }
}

/** The dots of a break, filling one after another and closing away before the next line. */
private fun DrawScope.drawDots(row: LyricsLayout.Break, pose: LinePose, centre: Float, effects: Boolean, fade: Float) {
    val opacity = pose.opacity * fade
    if (opacity <= 0.01f) return
    val dot = row.heightPx / 2.2f
    val gap = dot * 1.2f
    val total = dot * 3 + gap * 2
    val first = (size.width - total) / 2f + dot / 2f
    translate(top = centre) {
        pose.dots.forEachIndexed { index, dotPose ->
            drawDot(dotPose, Offset(first + index * (dot + gap), dotPose.lift * dot), dot, opacity, effects)
        }
    }
}

private fun DrawScope.drawDot(dot: DotPose, centre: Offset, diameter: Float, opacity: Float, effects: Boolean) {
    val alpha = (dot.lit * opacity).coerceIn(0f, 1f)
    val radius = diameter / 2f * dot.scale
    if (alpha <= 0.01f || radius <= 0.2f) return
    if (effects && dot.glow > 0.02f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.3f * dot.glow * alpha), Color.Transparent),
                center = centre,
                radius = diameter * 1.6f,
            ),
            radius = diameter * 1.6f,
            center = centre,
        )
    }
    drawCircle(color = Color.White.copy(alpha = alpha), radius = radius, center = centre)
}

/** The fill down a line timed as a whole, from its top to its bottom. */
private fun lineBrush(
    layout: TextLayoutResult,
    fill: Float,
    bright: Float,
    dim: Float,
    colour: Color,
    style: AnimStyle,
    fadePx: Float,
): Brush {
    val height = layout.size.height.toFloat().coerceAtLeast(1f)
    val (lo, hi) = if (style == AnimStyle.Bloom) {
        BloomMotion.wipeStops(fill, height, fadePx)
    } else {
        fill / 100f to (fill + BAND_PERCENT) / 100f
    }
    return bandBrush(lo, hi, height, colour.copy(alpha = bright.coerceIn(0f, 1f)), colour.copy(alpha = dim.coerceIn(0f, 1f)), vertical = true)
}

/**
 * The fill across a word: bright up to its leading edge, then fading into the unsung colour. Both
 * are placed as shares of the word's own width, which is what makes a word fill through itself
 * rather than light up on the beat.
 */
private fun bandBrush(
    lo: Float,
    hi: Float,
    width: Float,
    bright: Color,
    dim: Color,
    vertical: Boolean = false,
): Brush {
    val span = (hi - lo).coerceAtLeast(1e-4f)
    fun at(step: Float): Color = lerp(bright, dim, ((step - lo) / span).coerceIn(0f, 1f))
    // Clamped just inside the text: a gradient wants its stops in order, and the band runs off
    // both ends of the word it belongs to as it crosses it.
    val start = lo.coerceIn(0.0001f, 0.9997f)
    val end = hi.coerceIn(start + 0.0001f, 0.9998f)
    return if (vertical) {
        Brush.verticalGradient(0f to at(0f), start to at(start), end to at(end), 1f to at(1f), startY = 0f, endY = width)
    } else {
        Brush.horizontalGradient(0f to at(0f), start to at(start), end to at(end), 1f to at(1f), startX = 0f, endX = width)
    }
}

/** The bright and dim tones of a line: Bloom lights less of the rest than Spring. */
private fun tonesFor(style: AnimStyle, background: Boolean, active: Boolean): Pair<Float, Float> = when (style) {
    AnimStyle.Bloom -> if (background) 0.45f to 0.14f else 0.95f to 0.30f
    AnimStyle.Spring -> if (background) 0.60f to 0.30f else 0.85f to 0.50f
}

/** The line being sung sits here, as a fraction of the screen's height. */
private const val FOCUS_Y = 0.47f
/** The lines beside the song sit back from it, so the eye has one place to be. */
private const val BESIDE_SCALE = 0.88f
private const val BESIDE_FADE = 0.55f
private const val OVERDRAW = 120f
/** A hair of room above a line's text, so its accents aren't clipped. */
private const val TOP_GAP = 0.10f
/** The text size the fills and halos are measured against, as on the phone's desktop layout. */
private const val REFERENCE_TEXT_PX = 56f
/** The fill's soft edge, in percent of the word or line it crosses, under Spring. */
private const val BAND_PERCENT = 20f
/** Inactive tones: the song's own line is the only bright thing on the screen. */
private const val INACTIVE = 0.38f
private const val INACTIVE_BACKGROUND = 0.26f
/** Distance blur per row away from the song, in the units of a 56 px line. */
private const val BLUR_STEP = 1.1f
private const val MAX_BLUR = 6.83125f
/** How far the duet partner's line leans to its side, as a share of the column's width. */
private const val DUET_INSET = 0.12f
