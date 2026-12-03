package com.tx24.spicyplayer.wear.ui.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.wear.anim.AnimStyle
import com.tx24.spicyplayer.wear.anim.BloomMotion
import com.tx24.spicyplayer.wear.anim.DotPose
import com.tx24.spicyplayer.wear.anim.ElementState
import com.tx24.spicyplayer.wear.anim.LinePose
import com.tx24.spicyplayer.wear.anim.Motion
import com.tx24.spicyplayer.wear.anim.ScrollSpring
import com.tx24.spicyplayer.wear.anim.WearAnimator
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.settings.Alignment
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.LineWidth
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The lyrics, word by word, on a watch's round screen.
 *
 * The line being sung sits a little above the middle, and its words fill through themselves as
 * they're sung rather than switching on: under Bloom one soft edge runs along each row, and under
 * Spring each word has its own. The lines around it are dimmer and are squeezed to one row, so the
 * small screen shows the song rather than a page of text. A line crossing into or out of the song
 * fades rather than jumping.
 *
 * Each word is measured on its own and drawn once with its own fill, so a nine-word line is nine
 * small draws rather than twenty-seven whole-line ones. A halo is drawn only for the word the soft
 * edge is crossing, and only when the motion setting allows it.
 *
 * One frame loop drives it. It steps the words and the scroll by the frame's own duration, so the
 * motion is the same at any frame rate, and the scroll springs to the next line rather than being
 * eased toward it, so a run of short lines keeps its speed.
 */
@Composable
internal fun LyricsCanvas(
    timeline: WearTimeline,
    lyricsKey: String,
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
    positionProvider: () -> Long,
    onSeek: (Long) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 256)
    // One line on its own may use a little more of the screen's width.
    val wide = if (linesShown.beside == 0) 1.06f else 1f
    // A small watch still needs a margin inside its rim, so the column never outgrows the screen.
    val screenDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val columnDp = minOf(BASE_CONTENT_WIDTH.value * lineWidth.scale * wide, (screenDp - 34).coerceAtLeast(118).toFloat())
    val widthPx = with(density) { columnDp.dp.toPx() }.roundToInt()
    val layout = remember(
        timeline, lyricsKey, fontSize, alignment, lineSpacing, interludeDots,
        romanization, translation, backgroundVocals, widthPx,
    ) {
        LyricsLayout(
            timeline = timeline,
            measurer = measurer,
            widthPx = widthPx,
            fontSize = fontSize,
            romanization = romanization,
            translation = translation,
            backgroundVocals = backgroundVocals,
            alignment = alignment,
            density = density,
            lineSpacing = lineSpacing,
            interludeDots = interludeDots,
        )
    }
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
    val textWidth = widthPx.toFloat()

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val frame = remember(layout, style) { LyricsFrame(style) }

    LaunchedEffect(layout, motion, style, fadePrevious) {
        // Opens on the line being sung rather than the top of the song, already drawn.
        val first = layout.active(position.value())
        if (first >= 0) frame.scroll.snapTo(focusFor(layout, layout.rows[first].index))
        frame.poses = frame.animator.step(
            layout.animRows, position.value(), 0f, motion, style, layout.fontPx, fadePrevious,
        )
        var lastFrame = 0L
        while (true) {
            // Paused, settled and untouched, there is nothing to draw: sleep instead of spending
            // a frame's battery redrawing the same picture.
            if (frame.quiet) {
                kotlinx.coroutines.delay(80)
                lastFrame = 0L
            } else {
                withFrameNanos { nanos ->
                    val nowMs = nanos / 1_000_000
                    val dtMs = if (lastFrame == 0L) FRAME_MS else (nowMs - lastFrame).coerceIn(1L, MAX_FRAME_MS)
                    lastFrame = nowMs
                    frame.nowMs = nowMs
                    val positionMs = position.value()
                    frame.poses = frame.animator.step(
                        layout.animRows, positionMs, dtMs / 1_000f, motion, style, layout.fontPx, fadePrevious,
                    )
                    frame.track(dtMs, positionMs)

                    if (frame.manual != null && nowMs - frame.lastManualMs > RESUME_AFTER_MS) frame.manual = null
                    val manual = frame.manual
                    if (manual != null) {
                        // The crown or a finger moves the lyrics themselves, with no spring between.
                        frame.scroll.snapTo(manual)
                    } else {
                        val active = activeRow(layout, frame.poses, positionMs)
                        if (active >= 0) {
                            val target = focusFor(layout, active)
                            // A seek or a new song: taken at once, so the whole song doesn't slide past.
                            if (abs(target - frame.scroll.value) > frame.viewport * JUMP_VIEWPORTS) frame.scroll.snapTo(target)
                            else frame.scroll.target = target
                        }
                        frame.scroll.step(dtMs / 1_000f)
                    }
                }
            }
        }
    }

    val focusY = if (linesShown.beside == 0) 0.5f else FOCUS_Y
    Canvas(
        modifier = modifier
            .focusRequester(focus)
            .onSizeChanged { frame.viewport = it.height.toFloat() }
            .onRotaryScrollEvent { event ->
                frame.manual = (frame.manual ?: frame.scroll.value) + event.verticalScrollPixels
                frame.lastManualMs = frame.nowMs
                true
            }
            .pointerInput(layout) {
                // Vertical only: a sideways swipe belongs to the pager, which is how the song page
                // is reached. A drag here would otherwise swallow it.
                detectVerticalDragGestures(
                    onDragStart = { frame.manual = frame.manual ?: frame.scroll.value },
                    onDragEnd = { frame.lastManualMs = frame.nowMs },
                    onDragCancel = { frame.lastManualMs = frame.nowMs },
                ) { change, drag ->
                    change.consume()
                    frame.manual = (frame.manual ?: frame.scroll.value) - drag
                    frame.lastManualMs = frame.nowMs
                }
            }
            .pointerInput(layout, timeline) {
                detectTapGestures(
                    onLongPress = { onLongPress() },
                ) { tap ->
                    // Browsing the lyrics (crown or a drag) and then tapping a line jumps to it;
                    // any other tap brings up the transport.
                    val row = if (timeline.synced && frame.manual != null) {
                        rowAt(layout, frame.scroll.value, tap.y, frame.viewport, focusY)
                    } else -1
                    val line = (layout.rows.getOrNull(row) as? LyricsLayout.Vocal)?.lead
                    if (line != null) {
                        onSeek(line.startMs)
                        frame.manual = null
                    } else {
                        onTap()
                    }
                }
            },
    ) {
        drawRows(
            layout = layout,
            poses = frame.poses,
            scroll = frame.scroll.value,
            focusY = size.height * focusY,
            left = (size.width - textWidth) / 2f,
            textWidth = textWidth,
            effects = motion == Motion.Full && glow && !frame.simple,
            style = style,
            tint = tint,
            beside = linesShown.beside,
            safeTop = SAFE_TOP.toPx(),
            fadePx = EDGE_FADE.toPx(),
            distanceBlur = distanceBlur,
            fadePrevious = fadePrevious,
            browsing = frame.manual != null,
        )
    }
}

/** What the screen keeps between frames. */
private class LyricsFrame(style: AnimStyle) {
    val animator = WearAnimator()
    val scroll = ScrollSpring(if (style == AnimStyle.Bloom) 10.5f else 13f)
    /** Set when frames keep running long: the halos go first, since they cost the most. */
    var simple by mutableStateOf(false)
        private set
    private var slowFrames = 0
    private var fastFrames = 0
    private var lastPositionMs = Long.MIN_VALUE
    private var stillFrames = 0

    /** Rewritten every frame, so the canvas redraws as the words do. */
    var poses: List<LinePose> by mutableStateOf<List<LinePose>>(emptyList())
    var manual: Float? = null
    var lastManualMs = 0L
    var nowMs = 0L
    var viewport = 1f
    private var standing = false

    /** Nothing is moving: the song is paused or between words, the scroll has settled, no finger. */
    val quiet: Boolean get() = standing && stillFrames > QUIET_FRAMES

    /** A frame went by: measures how long they take and how much is moving. */
    fun track(dtMs: Long, positionMs: Long) {
        if (positionMs == lastPositionMs) stillFrames++ else {
            lastPositionMs = positionMs
            stillFrames = 0
        }
        standing = stillFrames > 0 && abs(scroll.value - scroll.target) < 0.5f && manual == null
        // A watch that can't keep up loses the halos, then gets them back when it can.
        if (dtMs > SLOW_FRAME_MS) {
            slowFrames++
            fastFrames = 0
        } else if (dtMs < FAST_FRAME_MS) {
            fastFrames++
            slowFrames = (slowFrames - 1).coerceAtLeast(0)
        }
        if (!simple && slowFrames > SLOW_FRAMES) {
            simple = true
            fastFrames = 0
        } else if (simple && fastFrames > FAST_FRAMES) {
            simple = false
            slowFrames = 0
        }
    }
}

/** The scroll at which [row]'s middle sits where the eye is. */
private fun focusFor(layout: LyricsLayout, row: Int): Float {
    val entry = layout.rows.getOrNull(row) ?: return 0f
    return layout.tops.getOrElse(row) { 0f } + (entry.heightPx - entry.gapPx) / 2f
}

/** The row being sung, or the nearest row when the song is between lines. */
private fun activeRow(layout: LyricsLayout, poses: List<LinePose>, positionMs: Long): Int {
    val index = poses.indexOfFirst { it.state == ElementState.Active }
    if (index >= 0) return layout.animRows.getOrNull(index)?.row ?: -1
    val nearest = layout.active(positionMs)
    return if (nearest >= 0) layout.rows[nearest].index else -1
}

/** The row at [y] on the screen, for a tap. */
private fun rowAt(layout: LyricsLayout, scroll: Float, y: Float, viewport: Float, focus: Float): Int {
    val focusY = viewport * focus
    for (row in layout.rows) {
        val content = row.heightPx - row.gapPx
        val centre = focusY - scroll + layout.tops[row.index] + content / 2f
        if (y >= centre - content / 2f && y <= centre + content / 2f) return row.index
    }
    return -1
}

private fun DrawScope.drawRows(
    layout: LyricsLayout,
    poses: List<LinePose>,
    scroll: Float,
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
    /** The lyrics are being scrolled by hand, so the song's row may not be the one on screen. */
    browsing: Boolean,
) {
    // Where every row lands on the screen, and which one the eye is on. The song's own row wins
    // over the nearest pixel, so a long instrumental doesn't drift to a neighbour.
    val centres = FloatArray(layout.rows.size)
    var focusRow = -1
    val activeIndex = poses.indexOfFirst { it.state == ElementState.Active }
    if (!browsing && activeIndex >= 0) focusRow = layout.animRows.getOrNull(activeIndex)?.row ?: -1
    for (row in layout.rows) {
        centres[row.index] = focusY - scroll + layout.tops[row.index] + (row.heightPx - row.gapPx) / 2f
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
    clipRect(top = safeTop, bottom = size.height) {
        for (row in layout.rows) {
            if (abs(row.index - focusRow) > beside) continue
            val centre = centres[row.index]
            val isBeside = row.index != focusRow
            // A line beside the song is one row and is centred on where it is; using the full
            // wrapped row's height would put it up under the clock.
            val half = when {
                isBeside && row is LyricsLayout.Vocal -> row.lead.compact.size.height / 2f
                else -> (row.heightPx - row.gapPx) / 2f
            }
            if (centre + half < safeTop - OVERDRAW || centre - half > size.height + OVERDRAW) continue
            // A neighbour that would be cut off at the top is a half line of text, not context:
            // leave it out rather than showing its bottom half under the clock.
            if (isBeside && centre - half < safeTop + 2f) continue
            val fade = fadeAt(centre, half, safeTop, size.height, fadePx) * if (isBeside) BESIDE_FADE else 1f
            if (fade <= 0.02f) continue
            // A line beside the song is a size down: the whole point is one place for the eye.
            val grow = if (isBeside) BESIDE_SCALE else 1f
            scale(scaleX = grow, scaleY = grow, pivot = Offset(size.width / 2f, centre)) rowLayer@{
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
                            if (isBeside) {
                                drawCompactLine(
                                    row.lead, leadPose, left, textWidth, tint, fade,
                                    style = style,
                                    blur = if (distanceBlur) abs(row.index - focusRow) * BLUR_STEP else 0f,
                                )
                            } else {
                                drawLyricLine(
                                    row.lead, leadPose, left, textWidth, effects, tint, fade,
                                    style = style,
                                    blur = if (distanceBlur) 0f else 0f,
                                    fadePrevious = fadePrevious,
                                )
                                var under = row.lead.heightPx
                                for (background in row.background) {
                                    translate(top = under) {
                                        drawLyricLine(
                                            background, poses.getOrNull(background.stateIndex), left, textWidth,
                                            effects, tint, fade, style = style, blur = 0f,
                                            fadePrevious = fadePrevious,
                                        )
                                    }
                                    under += background.heightPx
                                }
                            }
                        }
                    }
                    is LyricsLayout.Line -> Unit
                }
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
) {
    if (pose == null) return
    val layout = line.lit
    // The text's box sits centred in the column, as it always has, whatever the alignment.
    val x = left + (textWidth - layout.size.width) / 2f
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

/** The one-row version of a neighbouring line: no fill, no under-rows, just a quiet line of text. */
private fun DrawScope.drawCompactLine(
    line: LyricsLayout.Line,
    pose: LinePose?,
    left: Float,
    textWidth: Float,
    tint: Color,
    fade: Float,
    style: AnimStyle,
    blur: Float,
) {
    if (pose == null) return
    val layout = line.compact
    val x = left + (textWidth - layout.size.width) / 2f
    val top = line.fontSizePx * TOP_GAP
    val colour = if (line.opposite) tint else Color.White
    val css = line.fontSizePx / REFERENCE_TEXT_PX
    val level = if (line.background) INACTIVE_BACKGROUND else if (style == AnimStyle.Bloom) INACTIVE else 0.40f
    val alpha = (level * fade).coerceIn(0f, 1f)
    if (alpha <= 0.01f) return
    if (blur > 0.01f) {
        drawText(
            textLayoutResult = layout,
            color = Color.Transparent,
            shadow = Shadow(colour.copy(alpha = alpha * 0.8f), blurRadius = blur * css),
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
    for (word in line.words) {
        val motion = pose.words.getOrNull(word.sourceIndex) ?: continue
        val box = word.box
        val layout = word.layout
        val width = layout.size.width.toFloat().coerceAtLeast(1f)
        val height = layout.size.height.toFloat()
        val wordX = x + box.left
        val wordTop = top + box.top
        val pivot = Offset(wordX + width / 2f, wordTop + height / 2f)
        val lift = motion.lift * line.fontSizePx
        val scale = if (motion.scale > 0f) motion.scale else 1f
        withTransform({
            scale(scaleX = scale, scaleY = scale, pivot = pivot)
            translate(left = 0f, top = lift)
        }) {
            if (effects && motion.glow > 0.02f) {
                // The halo is soft, so it needs no clip: the word's own glyphs are the shape.
                val alpha = (motion.glow * 0.35f * pose.opacity).coerceIn(0f, 1f)
                val blur = (4f + 2f * motion.glow) * css
                drawText(
                    textLayoutResult = layout,
                    color = Color.Transparent,
                    shadow = Shadow(colour.copy(alpha = alpha), blurRadius = blur),
                    topLeft = Offset(wordX, wordTop),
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
private val BASE_CONTENT_WIDTH = 186.dp
/** Room at the top for the clock, and under which the lyrics fade away rather than being cut off. */
private val SAFE_TOP = 38.dp
/** How far a row takes to fade into the screen's rim. */
private val EDGE_FADE = 26.dp
/** How long the lyrics stay where a finger or the crown left them. */
private const val RESUME_AFTER_MS = 4_000L
private const val FRAME_MS = 16L
private const val MAX_FRAME_MS = 100L
/** Beyond this much screen the scroll jumps rather than gliding. */
private const val JUMP_VIEWPORTS = 1.2f
/** The lines beside the song sit back from it, so the eye has one place to be. */
private const val BESIDE_SCALE = 0.84f
private const val BESIDE_FADE = 0.72f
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


/** How many still frames before the loop sleeps instead of drawing the same picture again. */
private const val QUIET_FRAMES = 8
/** A frame over this long is one the watch couldn't keep up with. */
private const val SLOW_FRAME_MS = 21L
private const val FAST_FRAME_MS = 15L
private const val SLOW_FRAMES = 45
private const val FAST_FRAMES = 120
