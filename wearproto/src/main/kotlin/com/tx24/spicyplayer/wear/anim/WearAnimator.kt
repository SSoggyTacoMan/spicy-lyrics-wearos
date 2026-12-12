package com.tx24.spicyplayer.wear.anim

import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion
import com.tx24.spicyplayer.lyrics.spicy.animation.BezierEase
import com.tx24.spicyplayer.lyrics.spicy.animation.Ease

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToLong

/** Where a word, a dot or a whole line is in its own singing. */
enum class ElementState { NotSung, Active, Sung }

/** How much of the motion the watch draws: all of it, all but the halos, or none. */
enum class Motion { Full, Lite, None }

/** Which of the phone's renderers the watch follows. */
enum class AnimStyle { Bloom, Spring }

/** When one word, or one of a break's dots, is sung. */
class AnimSpan(val startMs: Long, val endMs: Long)

/**
 * Where a word sits on its drawn line, in px, for Bloom's single sweeping edge. [row] is the
 * wrapped text row it starts on, and [rowStart]/[rowEnd] say whether it is the first or last word
 * of that row, which decides where the light may carry across a gap.
 */
class AnimWordGeometry(
    val x: Float,
    val width: Float,
    val row: Int,
    val rowStart: Boolean,
    val rowEnd: Boolean,
    val letters: Int,
    /** Where each sung letter sits inside the word's own layout, for the syllables' own pace. */
    val letterX: FloatArray = FloatArray(0),
    val letterW: FloatArray = FloatArray(0),
)

/**
 * One drawn line as the animator sees it: when it and its words are sung, and the scroll row it
 * belongs to, so a background line fades and blurs with the line it's sung over.
 */
class AnimLine(
    val row: Int,
    val startMs: Long,
    val endMs: Long,
    /** The line's words, in the order they're drawn. Empty for a break. */
    val words: List<AnimSpan> = emptyList(),
    /** Each word's letters and their own times, when it is sung syllable by syllable. */
    val letters: List<List<AnimSpan>> = emptyList(),
    /** A break's three dots; empty for a line. */
    val dots: List<AnimSpan> = emptyList(),
    /** Timed only as a whole line, so it fills top to bottom instead of word by word. */
    val lineTimed: Boolean = false,
    /** Where each word sits, for Bloom. Empty when the line has no measured words. */
    val geometry: List<AnimWordGeometry> = emptyList(),
    /** Background vocals are quieter than the line they sit under. */
    val background: Boolean = false,
)

/** One word's pose for a frame. */
class WordPose(
    /** The fill's leading edge, -20 or -50 (unsung) to 100 (sung), in percent of the word's width. */
    val fill: Float,
    val scale: Float,
    /** How far the word has risen, in em of its own text: negative is up. */
    val lift: Float,
    /** 0..1: the halo the word draws while it's being sung. */
    val glow: Float,
    /**
     * A held word sung in syllables, one pose per letter: its own fill, swell, sideways push
     * and glow. Empty for a word drawn whole.
     */
    val letters: List<LetterPose> = emptyList(),
)

/** One letter of a held word: fill, swell, sideways push (em) and glow. */
class LetterPose(
    val fill: Float,
    val scale: Float,
    /** Sideways push from the word's middle, in em: negative is left. */
    val xEm: Float,
    /** Rise, in em: negative is up. */
    val yEm: Float,
    val glow: Float,
)

/** One of a break's dots: its size, its rise, how lit it is and its halo. */
class DotPose(val scale: Float, val lift: Float, val lit: Float, val glow: Float)

/** A line's pose for a frame. */
class LinePose(
    val state: ElementState,
    val opacity: Float,
    /** 1.05 while a line-synced line is sung, and 0 as a break's dots close. */
    val scale: Float,
    /** Distance blur, in the units of a 56 px lyric line: 0 for the line being sung. */
    val blur: Float,
    /** A line-synced line's whole-line fill, -20/-50 to 100. */
    val fill: Float,
    /** A line-synced line's whole-line glow. */
    val glow: Float,
    val words: List<WordPose>,
    val dots: List<DotPose>,
)

/**
 * The watch's lyric animation, stepped once per frame with the song's position.
 *
 * [AnimStyle.Bloom] is the phone's Bloom renderer worked out from the time alone: one soft edge
 * runs along each row, words lift as they start and held ones swell, and a finished line dims
 * back after a moment. [AnimStyle.Spring] is the older per-word sweep: each word fills through
 * its own width, swells, lifts and throws a halo, all on springs that carry into the next word.
 *
 * Plain Kotlin, so it's tested with `:wearproto:test`.
 */
class WearAnimator {
    private var lines: List<AnimLine>? = null
    private var style = AnimStyle.Spring
    private val wordSprings = HashMap<Long, WordSprings>()
    private val dotSprings = HashMap<Long, DotSprings>()
    private val glowSprings = HashMap<Int, Spring>()
    private val opacities = HashMap<Int, Tween>()
    private val scales = HashMap<Int, Tween>()
    private val restPoses = HashMap<Int, List<WordPose>>()
    private val settledPoses = HashMap<Int, List<WordPose>>()

    /**
     * The poses of [lines] at [positionMs], moved on by [deltaSeconds] since the last frame.
     * [out], when given, is filled in place and returned: a long song's pose list is then reused
     * every frame instead of being allocated anew, and only the rows near the song get real
     * poses (the rest share one).
     */
    fun step(
        lines: List<AnimLine>,
        positionMs: Long,
        deltaSeconds: Float,
        motion: Motion,
        style: AnimStyle = AnimStyle.Spring,
        textPx: Float = 56f,
        fadePrevious: Boolean = true,
        out: MutableList<LinePose>? = null,
    ): List<LinePose> {
        if (lines !== this.lines || style != this.style) {
            this.lines = lines
            this.style = style
            clear()
        }
        // The phone's Bloom runs the lyrics a breath behind the song's clock, so the watch's does
        // too; Spring reads the clock straight.
        val position = if (style == AnimStyle.Bloom) {
            (positionMs - BloomMotion.POSITION_SHIFT_MS).roundToLong()
        } else {
            positionMs
        }
        if (motion == Motion.None) return nonePoses(lines, position, out)
        val dt = deltaSeconds.coerceIn(0f, MAX_STEP_S)
        return if (style == AnimStyle.Bloom) {
            bloomPoses(lines, position, motion, textPx, fadePrevious, out)
        } else {
            springPoses(lines, position, dt, motion, out)
        }
    }

    /**
     * No motion at all: every element sits at its state's own pose, with nothing eased, lifted
     * or glowing. Words and whole lines simply light as their time comes.
     */
    private fun nonePoses(
        lines: List<AnimLine>,
        positionMs: Long,
        out: MutableList<LinePose>?,
    ): List<LinePose> {
        val poses = out ?: ArrayList(lines.size)
        poses.clear()
        // Like Bloom's, only the rows near the song get real poses; the rest share one.
        var focusRow = lines.firstOrNull { stateAt(positionMs, it.startMs, it.endMs) == ElementState.Active }?.row
        if (focusRow == null) {
            focusRow = lines.lastOrNull { it.startMs <= positionMs }?.row ?: lines.firstOrNull()?.row
        }
        val far = LinePose(
            state = ElementState.NotSung,
            opacity = REST_OPACITY,
            scale = 1f,
            blur = 0f,
            fill = -50f,
            glow = 0f,
            words = NO_WORDS,
            dots = NO_DOTS,
        )
        for (line in lines) {
            if (focusRow != null && abs(line.row - focusRow) > ANIMATED_ROWS) {
                poses += far
                continue
            }
            val state = stateAt(positionMs, line.startMs, line.endMs)
            val active = state == ElementState.Active
            val rest = if (line.background) REST_BACKGROUND else REST_OPACITY
            val words = if (line.words.isEmpty()) NO_WORDS else line.words.map { span ->
                WordPose(
                    fill = if (positionMs >= span.startMs) 100f else -50f,
                    scale = 1f,
                    lift = 0f,
                    glow = 0f,
                )
            }
            val dots = if (line.dots.isEmpty()) NO_DOTS else line.dots.map { span ->
                DotPose(
                    scale = 1f,
                    lift = 0f,
                    lit = if (positionMs >= span.endMs) 1f else if (positionMs >= span.startMs) 0.7f else 0.35f,
                    glow = 0f,
                )
            }
            poses += LinePose(
                state = state,
                opacity = if (line.dots.isNotEmpty()) (if (active) 1f else 0f) else if (active) 1f else rest,
                scale = if (line.dots.isNotEmpty()) (if (active) 1f else 0f) else 1f,
                blur = 0f,
                fill = when {
                    line.lineTimed && state == ElementState.Active -> -50f + 150f * progressAt(positionMs, line.startMs, line.endMs)
                    state == ElementState.Sung -> 100f
                    else -> -50f
                },
                glow = 0f,
                words = words,
                dots = dots,
            )
        }
        return poses
    }

    // ── Bloom ──────────────────────────────────────────────────────────────────────────

    /**
     * The phone's Bloom motion, computed from the song's position. Nothing is carried between
     * frames but the frame time, so a seek, a stall or a dropped frame lands on the right pose.
     */
    private fun bloomPoses(
        lines: List<AnimLine>,
        positionMs: Long,
        motion: Motion,
        textPx: Float,
        fadePrevious: Boolean,
        out: MutableList<LinePose>?,
    ): List<LinePose> {
        val poses = out ?: ArrayList(lines.size)
        poses.clear()
        val fade = BloomMotion.FADE_EM * textPx
        // Only the rows the screen can show need their words stepped. A long song has hundreds,
        // and doing all of them every frame is most of a watch's frame budget.
        var focusRow = lines.firstOrNull { stateAt(positionMs, it.startMs, it.endMs) == ElementState.Active }?.row
        if (focusRow == null) {
            focusRow = lines.lastOrNull { it.startMs <= positionMs }?.row ?: lines.firstOrNull()?.row
        }
        val far = LinePose(
            state = ElementState.NotSung,
            opacity = REST_OPACITY,
            scale = 1f,
            blur = 0f,
            fill = -50f,
            glow = 0f,
            words = NO_WORDS,
            dots = NO_DOTS,
        )
        for (line in lines) {
            // A long song has hundreds of rows and the screen shows five: one pose, reused,
            // stands in for everything too far away to draw.
            if (focusRow != null && abs(line.row - focusRow) > ANIMATED_ROWS) {
                poses += far
                continue
            }
            val state = stateAt(positionMs, line.startMs, line.endMs)
            val active = state == ElementState.Active
            val rest = if (line.background) REST_BACKGROUND else REST_OPACITY
            val opacity = when {
                line.dots.isNotEmpty() -> if (active) 1f else 0f
                // A line-synced line lights and dims as a whole, quicker up than down, as the
                // phone's Bloom tones it.
                line.lineTimed -> when {
                    positionMs < line.startMs -> rest
                    positionMs < line.endMs -> {
                        val t = ((positionMs - line.startMs).toFloat() / BloomMotion.LINE_LIGHT_MS).coerceIn(0f, 1f)
                        rest + (1f - rest) * BloomMotion.lineToneEase(t)
                    }
                    else -> {
                        val t = ((positionMs - line.endMs).toFloat() / BloomMotion.LINE_DIM_MS).coerceIn(0f, 1f)
                        1f + (rest - 1f) * BloomMotion.lineToneEase(t)
                    }
                }
                positionMs < line.startMs -> rest
                // A line comes up over a moment rather than switching on, so the change of line
                // reads as the song moving rather than the screen repainting.
                positionMs < line.endMs -> {
                    val into = ((positionMs - line.startMs).toFloat() / FADE_IN_MS).coerceIn(0f, 1f)
                    rest + (1f - rest) * into
                }
                !fadePrevious -> 1f
                else -> {
                    val since = (positionMs - line.endMs - BloomMotion.DIM_DELAY_MS).toFloat()
                    val t = (since / BloomMotion.DIM_MS).coerceIn(0f, 1f)
                    val eased = BloomMotion.dimEase(t)
                    1f + (rest - 1f) * eased
                }
            }
            val scale = if (line.dots.isNotEmpty()) {
                if (active) bloomDotGroup(positionMs, line).scale else 0f
            } else {
                bloomLineScale(positionMs, line, state)
            }
            var fill = -50f
            var glow = 0f
            var words: List<WordPose> = NO_WORDS
            var dots: List<DotPose> = NO_DOTS
            when {
                line.dots.isNotEmpty() -> dots = bloomDots(line, positionMs)
                line.lineTimed -> {
                    // Bloom lights a line-synced line whole while it's sung — there are no words
                    // to wipe by — and gives it no whole-line glow, as the phone's Bloom does.
                    fill = when (state) {
                        ElementState.Active, ElementState.Sung -> 100f
                        ElementState.NotSung -> -50f
                    }
                    glow = 0f
                }
                else -> words = bloomWords(line, positionMs, motion, fade, textPx)
            }
            poses += LinePose(
                state = state,
                opacity = opacity,
                scale = scale,
                blur = 0f,
                fill = fill,
                glow = glow,
                words = words,
                dots = dots,
            )
        }
        return poses
    }

    /** How long a newly sung line takes to come up to full. */
    private val FADE_IN_MS = 240f

    private fun bloomLineScale(positionMs: Long, line: AnimLine, state: ElementState): Float {
        val into = ((positionMs - line.startMs - BloomMotion.SCALE_IN_DELAY_MS).toFloat() /
            BloomMotion.SCALE_IN_MS).coerceIn(0f, 1f)
        val out = ((positionMs - line.endMs - BloomMotion.SCALE_OUT_DELAY_MS).toFloat() /
            BloomMotion.SCALE_OUT_MS).coerceIn(0f, 1f)
        return when (state) {
            ElementState.NotSung -> BloomMotion.INACTIVE_SCALE
            ElementState.Active -> BloomMotion.INACTIVE_SCALE +
                (1f - BloomMotion.INACTIVE_SCALE) * BloomMotion.scaleEase(into)
            ElementState.Sung -> 1f + (BloomMotion.INACTIVE_SCALE - 1f) * BloomMotion.scaleEase(out)
        }
    }

    private fun bloomWords(line: AnimLine, positionMs: Long, motion: Motion, fade: Float, textPx: Float): List<WordPose> {
        if (line.words.isEmpty()) return NO_WORDS
        val spans = arrayOfNulls<BloomMotion.Span>(line.words.size)
        val starts = LongArray(line.words.size)
        val ends = LongArray(line.words.size)
        for (i in line.words.indices) {
            val span = line.words[i]
            starts[i] = span.startMs
            ends[i] = span.endMs
            val g = line.geometry.getOrNull(i) ?: continue
            spans[i] = BloomMotion.Span(
                x = g.x,
                w = g.width,
                reach = BloomMotion.reach(g.letters, split = false, rowEnd = g.rowEnd),
                rowStart = g.rowStart,
                rowEnd = g.rowEnd,
            )
        }
        // A word sung syllable by syllable keeps its letters' own pace across the fill's edge.
        val edges = BloomMotion.sweepEdges(spans, starts, ends, fade, positionMs.toDouble()) { i ->
            val letterSpans = line.letters.getOrNull(i).orEmpty()
            val g = line.geometry.getOrNull(i)
            if (letterSpans.size >= 2 && g != null && g.letterX.size == letterSpans.size) {
                BloomMotion.pacedShare(
                    LongArray(letterSpans.size) { letterSpans[it].startMs },
                    LongArray(letterSpans.size) { letterSpans[it].endMs },
                    g.letterX,
                    g.letterW,
                    positionMs.toDouble(),
                )
            } else null
        }
        return line.words.mapIndexed { i, span ->
            val g = line.geometry.getOrNull(i)
            val fill = if (g != null) {
                BloomMotion.gradientPosition(edges[i], g.x, g.width, fade)
            } else {
                // No measured words: fall back to the word's own time across the Bloom range.
                -50f + 150f * progressAt(positionMs, span.startMs, span.endMs)
            }
            if (motion == Motion.None) {
                return@mapIndexed WordPose(fill, 1f, 0f, 0f)
            }
            val elapsed = (positionMs - span.startMs).toDouble()
            val duration = (span.endMs - span.startMs).coerceAtLeast(1L)
            // A word with its letters' own times swells letter by letter; without them it
            // swells whole.
            val letterSpans = line.letters.getOrNull(i).orEmpty()
            val split = g != null && letterSpans.size >= 2 && g.letterX.size == letterSpans.size
            val flame = BloomMotion.flame(
                elapsed = elapsed.coerceAtLeast(0.0),
                duration = duration,
                count = if (split) letterSpans.size else 1,
                widthsEm = if (split) FloatArray(letterSpans.size) { g.letterW[it] / textPx }
                else g?.let { floatArrayOf(it.width / 17f) },
            )
            val lit = elapsed > 0 && positionMs < span.endMs
            val letters = if (split && lit) {
                List(letterSpans.size) { j ->
                    LetterPose(
                        fill = BloomMotion.gradientPosition(edges[i], g.x + g.letterX[j], g.letterW[j], fade),
                        scale = flame.scale(j),
                        xEm = flame.x(j),
                        yEm = flame.y(j),
                        glow = flame.glow(j),
                    )
                }
            } else emptyList()
            WordPose(
                fill = fill,
                // A split word carries its swell in its letters; the word itself stays put.
                scale = if (lit && !split) flame.scale(0) else 1f,
                lift = when {
                    lit && split -> 0f
                    lit -> flame.y(0)
                    else -> -BloomMotion.LIFT_EM * BloomMotion.lift(elapsed).toFloat()
                },
                glow = if (lit && !split && motion == Motion.Full) flame.glow(0) else 0f,
                letters = letters,
            )
        }
    }

    private fun bloomDotGroup(positionMs: Long, line: AnimLine): BloomMotion.DotGroup {
        val duration = (line.endMs - line.startMs).coerceAtLeast(1L)
        return BloomMotion.dotGroup((positionMs - line.startMs).toDouble(), duration)
    }

    private fun bloomDots(line: AnimLine, positionMs: Long): List<DotPose> {
        val duration = (line.endMs - line.startMs).coerceAtLeast(1L)
        val elapsed = (positionMs - line.startMs).toDouble()
        val count = line.dots.size
        // The group's own leaving fade multiplies every dot, so the dots close away before the
        // line after them starts, as the phone's do.
        val group = BloomMotion.dotGroup(elapsed, duration)
        return line.dots.mapIndexed { index, _ ->
            val lit = BloomMotion.dotOpacity(elapsed, duration, index, count) * group.opacity
            DotPose(scale = 1f, lift = 0f, lit = lit, glow = lit * 0.4f)
        }
    }

    // ── Spring ──────────────────────────────────────────────────────────────────────────

    private fun springPoses(
        lines: List<AnimLine>,
        positionMs: Long,
        dt: Float,
        motion: Motion,
        out: MutableList<LinePose>?,
    ): List<LinePose> {
        val states = ArrayList<ElementState>(lines.size)
        var activeRow = -1
        for (line in lines) {
            val state = stateAt(positionMs, line.startMs, line.endMs)
            states += state
            if (state == ElementState.Active) activeRow = line.row
        }

        val poses = out ?: ArrayList(lines.size)
        poses.clear()
        val far = LinePose(
            state = ElementState.NotSung,
            opacity = REST_OPACITY,
            scale = 1f,
            blur = 0f,
            fill = UNSUNG_FILL,
            glow = 0f,
            words = NO_WORDS,
            dots = NO_DOTS,
        )
        for (index in lines.indices) {
            val line = lines[index]
            if (activeRow >= 0 && abs(line.row - activeRow) > ANIMATED_ROWS) {
                poses += far
                continue
            }
            val state = states[index]
            val active = state == ElementState.Active
            var fill = UNSUNG_FILL
            var glow = 0f
            var words: List<WordPose> = NO_WORDS
            var dots: List<DotPose> = NO_DOTS
            when {
                line.dots.isNotEmpty() -> dots = dotPoses(index, line, positionMs, dt, motion)
                line.lineTimed -> {
                    fill = when (state) {
                        ElementState.Active -> UNSUNG_FILL + FILL_RANGE * progressAt(positionMs, line.startMs, line.endMs)
                        ElementState.NotSung -> UNSUNG_FILL
                        ElementState.Sung -> SUNG_FILL
                    }
                    glow = if (active && motion != Motion.None) lineGlow(index, line, positionMs, dt) else 0f
                }
                else -> words = wordPoses(index, line, positionMs, state, dt, motion)
            }
            poses += LinePose(
                state = state,
                opacity = opacityAt(index, line, state, dt),
                scale = when {
                    line.dots.isNotEmpty() -> dotsScale(index, line, active, positionMs, dt)
                    line.lineTimed -> lineScale(index, active, dt)
                    else -> 1f
                },
                blur = if (active || motion != Motion.Full || activeRow < 0) 0f
                else min(BLUR_PER_LINE * abs(line.row - activeRow), MAX_BLUR),
                fill = fill,
                glow = glow,
                words = words,
                dots = dots,
            )
        }
        return poses
    }

    /**
     * A line's own opacity: full while it's sung, and a little over half either side of that. The
     * change is eased over a fifth of a second, so a line crossing into or out of the song fades.
     */
    private fun opacityAt(index: Int, line: AnimLine, state: ElementState, dt: Float): Float {
        val target = when {
            line.dots.isNotEmpty() -> if (state == ElementState.Active) 1f else 0f
            state == ElementState.Active -> 1f
            state == ElementState.NotSung -> NOT_SUNG_OPACITY
            else -> SUNG_OPACITY
        }
        val tween = opacities.getOrPut(index) { Tween(target) }
        if (tween.target != target) {
            tween.to(target, if (line.dots.isNotEmpty()) BREAK_FADE_S else LINE_FADE_S, OPACITY_EASE)
        }
        return tween.step(dt)
    }

    /** A break's dots open as the singing stops and close again before the line after them. */
    private fun dotsScale(index: Int, line: AnimLine, active: Boolean, positionMs: Long, dt: Float): Float {
        val open = active && positionMs < line.endMs - PRE_HIDDEN_MS
        val target = if (open) 1f else 0f
        val tween = scales.getOrPut(index) { Tween(target) }
        if (tween.target != target) {
            if (target == 0f) tween.to(0f, COLLAPSE_S, COLLAPSE_EASE) else tween.to(1f, EXPAND_S, SCALE_EASE)
        }
        return tween.step(dt)
    }

    /** A line-synced line grows a little as it starts to be sung, and shrinks back after. */
    private fun lineScale(index: Int, active: Boolean, dt: Float): Float {
        val target = if (active) ACTIVE_LINE_SCALE else 1f
        val tween = scales.getOrPut(index) { Tween(target) }
        if (tween.target != target) tween.to(target, LINE_FADE_S, SCALE_EASE)
        return tween.step(dt)
    }

    /** A line-synced line's whole-line halo, brightest halfway through it. */
    private fun lineGlow(index: Int, line: AnimLine, positionMs: Long, dt: Float): Float {
        val spring = glowSprings.getOrPut(index) { Spring(0f, LINE_GLOW_FREQUENCY, LINE_GLOW_DAMPING) }
        spring.setGoal(LINE_GLOW_SPLINE.at(progressAt(positionMs, line.startMs, line.endMs)))
        return spring.step(dt)
    }

    // ── Words ───────────────────────────────────────────────────────────────────────────

    private fun wordPoses(
        index: Int,
        line: AnimLine,
        positionMs: Long,
        state: ElementState,
        dt: Float,
        motion: Motion,
    ): List<WordPose> {
        if (line.words.isEmpty()) return NO_WORDS
        if (motion == Motion.None) {
            // No motion at all: each word simply lights as its own time comes.
            return line.words.map { span ->
                WordPose(UNSUNG_FILL + FILL_RANGE * progressAt(positionMs, span.startMs, span.endMs), 1f, 0f, 0f)
            }
        }
        return when (state) {
            ElementState.Active -> {
                settledPoses.remove(index)
                restPoses.remove(index)
                line.words.mapIndexed { word, span -> liveWord(index, word, span, positionMs, dt) }
            }
            ElementState.Sung -> {
                restPoses.remove(index)
                // Settle toward the sung pose once, then keep reusing it: a finished line is still.
                settledPoses[index] ?: run {
                    var settled = true
                    val poses = line.words.indices.map { word ->
                        val springs = wordSprings.getOrPut(key(index, word)) { WordSprings() }
                        springs.scale.setGoal(SCALE_SUNG)
                        springs.lift.setGoal(LIFT_SUNG)
                        springs.glow.setGoal(0f)
                        if (!springs.settled) settled = false
                        WordPose(SUNG_FILL, springs.scale.step(dt), springs.lift.step(dt), springs.glow.step(dt))
                    }
                    if (settled) settledPoses[index] = poses
                    poses
                }
            }
            ElementState.NotSung -> {
                settledPoses.remove(index)
                // A line still to come rests at one pose. The first frame it's back in that state
                // after being sung, its springs are dropped so it starts over rather than staying lit.
                restPoses[index] ?: run {
                    forgetWords(index)
                    line.words.map { RESTING_WORD }.also { restPoses[index] = it }
                }
            }
        }
    }

    private fun liveWord(index: Int, word: Int, span: AnimSpan, positionMs: Long, dt: Float): WordPose {
        val springs = wordSprings.getOrPut(key(index, word)) { WordSprings() }
        val progress = progressAt(positionMs, span.startMs, span.endMs)
        var goalScale = SCALE_REST
        var goalLift = LIFT_REST
        var goalGlow = 0f
        var fill = UNSUNG_FILL
        when (stateAt(positionMs, span.startMs, span.endMs)) {
            ElementState.Active -> {
                goalScale = SCALE_SPLINE.at(progress)
                goalLift = LIFT_SPLINE.at(progress)
                goalGlow = GLOW_SPLINE.at(progress)
                fill = UNSUNG_FILL + FILL_RANGE * progress
            }
            ElementState.NotSung -> Unit
            ElementState.Sung -> {
                goalScale = SCALE_SUNG
                goalLift = LIFT_SUNG
                fill = SUNG_FILL
            }
        }
        springs.scale.setGoal(goalScale)
        springs.lift.setGoal(goalLift)
        springs.glow.setGoal(goalGlow)
        return WordPose(fill, springs.scale.step(dt), springs.lift.step(dt), springs.glow.step(dt))
    }

    private fun forgetWords(index: Int) {
        wordSprings.keys.removeAll { it shr 20 == index.toLong() }
        restPoses.remove(index)
    }

    // ── Breaks ──────────────────────────────────────────────────────────────────────────

    private fun dotPoses(index: Int, line: AnimLine, positionMs: Long, dt: Float, motion: Motion): List<DotPose> {
        return line.dots.mapIndexed { dot, span ->
            val progress = progressAt(positionMs, span.startMs, span.endMs)
            if (motion == Motion.None) {
                DotPose(1f, 0f, DOT_LIT_REST + (1f - DOT_LIT_REST) * progress, 0f)
            } else {
                val springs = dotSprings.getOrPut(key(index, dot)) { DotSprings() }
                val at = when (stateAt(positionMs, span.startMs, span.endMs)) {
                    ElementState.Active -> progress
                    ElementState.NotSung -> 0f
                    ElementState.Sung -> 1f
                }
                springs.scale.setGoal(DOT_SCALE_SPLINE.at(at))
                springs.lift.setGoal(DOT_LIFT_SPLINE.at(at))
                springs.lit.setGoal(DOT_LIT_SPLINE.at(at))
                springs.glow.setGoal(DOT_GLOW_SPLINE.at(at))
                DotPose(springs.scale.step(dt), springs.lift.step(dt), springs.lit.step(dt), springs.glow.step(dt))
            }
        }
    }

    // ── Lookup ──────────────────────────────────────────────────────────────────────────

    private fun clear() {
        wordSprings.clear()
        dotSprings.clear()
        glowSprings.clear()
        opacities.clear()
        scales.clear()
        restPoses.clear()
        settledPoses.clear()
    }

    private fun key(line: Int, element: Int): Long = (line.toLong() shl 20) or element.toLong()

    private inner class WordSprings {
        val scale = Spring(SCALE_REST, SCALE_FREQUENCY, SCALE_DAMPING)
        val lift = Spring(LIFT_REST, LIFT_FREQUENCY, LIFT_DAMPING)
        val glow = Spring(0f, GLOW_FREQUENCY, GLOW_DAMPING)

        val settled: Boolean get() = scale.settled && lift.settled && glow.settled
    }

    private inner class DotSprings {
        val scale = Spring(DOT_SCALE_SPLINE.at(0f), DOT_SCALE_FREQUENCY, DOT_SCALE_DAMPING)
        val lift = Spring(0f, DOT_LIFT_FREQUENCY, DOT_LIFT_DAMPING)
        val lit = Spring(DOT_LIT_REST, DOT_LIT_FREQUENCY, DOT_LIT_DAMPING)
        val glow = Spring(0f, DOT_GLOW_FREQUENCY, DOT_GLOW_DAMPING)
    }
}

/** A value eased to a new one over a set time: the line changes, which have a length. */
private class Tween(initial: Float) {
    var value = initial
        private set
    var target = initial
        private set
    private var from = initial
    private var elapsed = 0f
    private var duration = 0f
    private var easing: Ease? = null

    fun to(target: Float, duration: Float, easing: Ease) {
        from = value
        this.target = target
        this.duration = duration
        this.easing = easing
        elapsed = 0f
    }

    fun step(dt: Float): Float {
        if (value == target) return value
        elapsed += dt
        val fraction = if (duration <= 0f) 1f else (elapsed / duration).coerceAtMost(1f)
        value = from + (target - from) * (easing?.at(fraction) ?: fraction)
        return value
    }
}

// ── How a word moves through its own singing ────────────────────────────────────────

private val NO_WORDS: List<WordPose> = emptyList()
private val NO_DOTS: List<DotPose> = emptyList()

/** A word at rest: a shade smaller than full size, and a hair low, as it waits to be sung. */
private val RESTING_WORD = WordPose(-20f, 0.95f, 0.01f, 0f)

private const val SCALE_REST = 0.95f
private const val SCALE_SUNG = 1f
private const val LIFT_REST = 0.01f
private const val LIFT_SUNG = 0f
private const val UNSUNG_FILL = -20f
private const val SUNG_FILL = 100f
private const val FILL_RANGE = 120f
private const val DOT_LIT_REST = 0.35f
private const val REST_OPACITY = 0.34f
private const val REST_BACKGROUND = 0.24f

/** A word swells to this and settles back to full size; it rises a sixtieth of its size and back. */
private val SCALE_SPLINE = Spline(0f to 0.95f, 0.7f to 1.0505f, 1f to 1f)
private val LIFT_SPLINE = Spline(0f to 0.01f, 0.9f to -1f / 60f, 1f to 0f)
private val GLOW_SPLINE = Spline(0f to 0f, 0.15f to 1f, 0.6f to 1f, 1f to 0f)
private val DOT_SCALE_SPLINE = Spline(0f to 0.75f, 0.7f to 1.05f, 1f to 1f)
private val DOT_LIFT_SPLINE = Spline(0f to 0f, 0.9f to -0.12f, 1f to 0f)
private val DOT_LIT_SPLINE = Spline(0f to 0.35f, 0.6f to 1f, 1f to 1f)
private val DOT_GLOW_SPLINE = Spline(0f to 0f, 0.6f to 1f, 1f to 1f)
private val LINE_GLOW_SPLINE = Spline(0f to 0f, 0.5f to 1f, 1f to 0f)

// Spring tuning, in hertz and as a share of critical damping.
private const val SCALE_FREQUENCY = 0.88f
private const val SCALE_DAMPING = 0.64f
private const val LIFT_FREQUENCY = 1.45f
private const val LIFT_DAMPING = 0.4f
private const val GLOW_FREQUENCY = 1.18f
private const val GLOW_DAMPING = 0.56f
private const val DOT_SCALE_FREQUENCY = 0.7f
private const val DOT_SCALE_DAMPING = 0.6f
private const val DOT_LIFT_FREQUENCY = 1.25f
private const val DOT_LIFT_DAMPING = 0.4f
private const val DOT_LIT_FREQUENCY = 1f
private const val DOT_LIT_DAMPING = 0.5f
private const val DOT_GLOW_FREQUENCY = 1f
private const val DOT_GLOW_DAMPING = 0.5f
private const val LINE_GLOW_FREQUENCY = 1f
private const val LINE_GLOW_DAMPING = 0.5f

// Line changes.
private const val LINE_FADE_S = 0.2f
private const val BREAK_FADE_S = 0.14f
private const val EXPAND_S = 0.3f
private const val COLLAPSE_S = 0.4f
private const val ACTIVE_LINE_SCALE = 1.05f
private const val NOT_SUNG_OPACITY = 0.51f
private const val SUNG_OPACITY = 0.497f
private val OPACITY_EASE = BezierEase(0.61f, 1f, 0.88f, 1f)
private val SCALE_EASE = BezierEase(0.37f, 0f, 0.63f, 1f)

/** A break's dots close with a short dip outward before they go. */
private val COLLAPSE_EASE = StopsEase(
    floatArrayOf(
        0f, 0f, 0.094f, -0.006f, 0.18f, -0.029f, 0.433f, -0.157f,
        0.514f, -0.185f, 0.559f, -0.189f, 0.6f, -0.182f, 0.639f, -0.163f,
        0.676f, -0.133f, 0.723f, -0.074f, 0.767f, 0.006f, 0.85f, 0.238f,
        0.927f, 0.566f, 1f, 1f,
    ),
)

/** Dots start closing this long before the break ends, while the line after them is still to come. */
private const val PRE_HIDDEN_MS = 500L
/** Distance blur: this much per line away from the line being sung, up to [MAX_BLUR]. */
private const val BLUR_PER_LINE = 1.25f
private const val MAX_BLUR = 6.83125f
/** A frame that took longer than this (a stall, a dropped frame) moves no further than one tenth. */
private const val MAX_STEP_S = 0.1f
/** Rows within this of the song get their words stepped; the rest are off screen. */
private const val ANIMATED_ROWS = 3

private fun stateAt(positionMs: Long, startMs: Long, endMs: Long): ElementState = when {
    positionMs < startMs -> ElementState.NotSung
    positionMs >= endMs -> ElementState.Sung
    else -> ElementState.Active
}

private fun progressAt(positionMs: Long, startMs: Long, endMs: Long): Float = when {
    positionMs <= startMs -> 0f
    positionMs >= endMs -> 1f
    else -> (positionMs - startMs).toFloat() / (endMs - startMs).toFloat()
}
