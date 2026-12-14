package com.tx24.spicyplayer.wear.ui.lyrics

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import com.tx24.spicyplayer.wear.anim.AnimLine
import com.tx24.spicyplayer.wear.anim.AnimSpan
import com.tx24.spicyplayer.wear.anim.AnimWordGeometry
import com.tx24.spicyplayer.wear.proto.WearLine
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.proto.WearWord
import com.tx24.spicyplayer.wear.settings.Alignment
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode

/**
 * The lyrics as the watch draws them: every line measured once for the size and width it's drawn
 * at, with each word's own layout so it can fill, swell and lift without redrawing the whole line
 * three times.
 *
 * [rows] is what the screen scrolls through; [animRows] is the same lyrics flattened into one line
 * per drawn line, so a background line moves on its own while it's sung over its lead.
 */
internal class LyricsLayout(
    val timeline: WearTimeline,
    private val measurer: TextMeasurer,
    /** The column's width in px, which the canvas centres on the screen. */
    val columnPx: Int,
    fontSize: TextUnit,
    romanization: RomanizationMode,
    translation: TranslationMode,
    backgroundVocals: Boolean,
    private val alignment: Alignment,
    private val density: Density,
    lineSpacing: LineSpacing,
    /** The room under a line, in em of the text size: Bloom's gap, or Spring's tighter one. */
    private val gapEm: Float,
    /** The typeface the lyrics are drawn in. */
    private val fontFamily: FontFamily,
    private val interludeDots: Boolean,
) {
    sealed interface Row {
        val index: Int
        val heightPx: Float
        val startMs: Long
        /** The room after this row, before the next: not part of the text being centred. */
        val gapPx: Float
    }

    /** A word's slice of its line: where its letters sit, and its place in the line it came from. */
    class Word(
        /** Its place among the line's words, which is how the animator knows its pose. */
        val sourceIndex: Int,
        /** The box the word's letters cover in the line's layout. */
        val box: Rect,
        /** The word measured on its own, so it can be drawn once with its own fill. */
        val layout: TextLayoutResult,
        /** Where the word starts in the line's text, for the wrapped row it sits on. */
        val startOffset: Int,
        /**
         * The word's letters measured on their own, for a held word sung in syllables to swell
         * letter by letter. [Letter.x] is the letter's place in the word's own layout, so the
         * letters keep the positions the whole-word layout gave them.
         */
        val letters: List<Letter> = emptyList(),
    )

    /** One letter of a held word: measured on its own, at its place in the word's layout. */
    class Letter(
        val layout: TextLayoutResult,
        /** The letter's box in the word's own layout: a long word can wrap, so the top matters too. */
        val x: Float,
        val y: Float,
        val w: Float,
    )

    /** A line of sung text: its drawn text, its words and what hangs under it. */
    class Line(
        val lit: TextLayoutResult,
        /** The line as one string of text, for the screen reader. */
        val text: String,
        val words: List<Word>,
        override val startMs: Long,
        val endMs: Long,
        val opposite: Boolean,
        val lineTimed: Boolean,
        val background: Boolean,
        val under: List<TextLayoutResult>,
        val fontSizePx: Float,
        /** Where this line's pose sits in [animRows]. */
        val stateIndex: Int,
    ) : Row {
        override val index: Int = 0
        override val gapPx: Float = 0f
        override val heightPx: Float
            get() = lit.size.height.toFloat() + under.sumOf { it.size.height.toDouble() }.toFloat() + UNDER_GAP_PX
    }

    class Vocal(override val startMs: Long, val lead: Line, val background: List<Line>, rowIndex: Int, override val gapPx: Float) : Row {
        override val index: Int = rowIndex
        override val heightPx: Float = lead.heightPx + background.sumOf { it.heightPx.toDouble() }.toFloat() + gapPx
    }

    /** A break in the singing, drawn as three dots that fill in turn and close again. */
    class Break(override val startMs: Long, override val index: Int, dotHeightPx: Float, val stateIndex: Int, override val gapPx: Float) : Row {
        override val heightPx: Float = dotHeightPx * 2.2f + gapPx
    }

    val rows: List<Row>
    /** The same lyrics as the animator sees them. */
    val animRows: List<AnimLine>
    /** Every row's top, in order. */
    val tops: FloatArray
    /** The size a line's text is drawn at, before a long line steps itself down. */
    val fontPx: Float

    init {
        val textAlign = when (alignment) {
            Alignment.Start -> TextAlign.Start
            Alignment.Center -> TextAlign.Center
            Alignment.End -> TextAlign.End
        }
        val lead = TextStyle(
            fontSize = fontSize,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            lineHeight = fontSize * LINE_HEIGHT,
        )
        fontPx = with(density) { fontSize.toPx() }
        val backing = lead.copy(fontSize = fontSize * BACKGROUND_SCALE, fontWeight = FontWeight.SemiBold)
        val under = TextStyle(
            fontSize = fontSize * UNDER_SCALE,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            textAlign = textAlign,
            lineHeight = fontSize * UNDER_SCALE * LINE_HEIGHT,
        )
        val constraints = Constraints(maxWidth = columnPx)
        val dotStyle = TextStyle(fontSize = fontSize * DOT_SCALE)
        val dotHeight = measurer.measure(AnnotatedString("•"), dotStyle).size.height.toFloat()
        // Room under every line, so the words don't sit on top of each other on a small screen.
        val rowGap = fontPx * gapEm * lineSpacing.scale

        val built = ArrayList<Row>()
        val anim = ArrayList<AnimLine>()
        for (row in timeline.rows) {
            when (row) {
                is WearTimeline.Break -> {
                    if (!interludeDots) continue
                    val index = built.size
                    anim += AnimLine(
                        row = index,
                        startMs = row.startMs,
                        endMs = row.endMs,
                        dots = row.dots.map { AnimSpan(it.first, it.second) },
                    )
                    built += Break(row.startMs, index, dotHeight, anim.size - 1, rowGap)
                }
                is WearTimeline.Vocal -> {
                    val index = built.size
                    val first = line(row.lead, lead, under, constraints, romanization, translation, anim.size) ?: continue
                    // The lead stays the active line while its background vocals are still being
                    // sung, even if its own words have finished.
                    val groupEnd = maxOf(row.lead.endMs, row.background.maxOfOrNull { it.endMs } ?: 0L)
                    anim += animLineOf(index, row.lead, first, groupEnd)
                    val vocals = if (backgroundVocals) {
                        row.background.mapNotNull { background ->
                            val painted = line(background, backing, under, constraints, romanization, translation, anim.size)
                                ?: return@mapNotNull null
                            anim += animLineOf(index, background, painted)
                            painted
                        }
                    } else emptyList()
                    built += Vocal(row.startMs, first, vocals, index, rowGap)
                }
            }
        }
        rows = built
        animRows = anim
        tops = FloatArray(rows.size)
        var y = 0f
        for (row in rows) {
            tops[row.index] = y
            y += row.heightPx
        }
    }

    /**
     * The drawn row for [positionMs]: the song's own row, or the nearest one that is drawn. A break
     * with its dots turned off is skipped rather than leaving the screen on the line before it,
     * and a long instrumental still puts the next line in view.
     */
    fun active(positionMs: Long): Int {
        if (rows.isEmpty()) return -1
        val source = timeline.activeIndex(positionMs)
        if (source < 0) return if (positionMs < rows.first().startMs) -1 else 0
        val start = timeline.rows.getOrNull(source)?.startMs ?: return -1
        val exact = rows.indexOfFirst { it.startMs == start }
        if (exact >= 0) return exact
        return rows.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
    }

    private fun animLineOf(row: Int, line: WearLine, painted: Line, endMs: Long = line.endMs): AnimLine = AnimLine(
        row = row,
        startMs = line.startMs,
        endMs = endMs,
        words = line.words.map { AnimSpan(it.startMs, it.endMs) },
        letters = line.words.map { word -> word.letters.map { AnimSpan(it.startMs, it.endMs) } },
        // A line drawn as its translation is timed as a whole, whatever the wire said.
        lineTimed = painted.lineTimed,
        background = line.background,
        geometry = painted.words.mapIndexed { index, word ->
            val wordRow = painted.lit.getLineForOffset(word.startOffset)
            val previousRow = painted.words.getOrNull(index - 1)?.let { painted.lit.getLineForOffset(it.startOffset) }
            val nextRow = painted.words.getOrNull(index + 1)?.let { painted.lit.getLineForOffset(it.startOffset) }
            // The letters' own boxes, for the fill to keep their pace and the swell to draw
            // per letter — only when the word is drawn as its own text, not swapped for its
            // romanization.
            AnimWordGeometry(
                x = word.box.left,
                width = word.box.width,
                row = wordRow,
                rowStart = previousRow == null || previousRow != wordRow,
                rowEnd = nextRow == null || nextRow != wordRow,
                letters = word.layout.layoutInput.text.text.count { it.isLetterOrDigit() },
                letterX = FloatArray(word.letters.size) { word.letters[it].x },
                letterW = FloatArray(word.letters.size) { word.letters[it].w },
            )
        },
    )

    /**
     * Each sung letter measured on its own, with its box in the word's own layout, when the source
     * word carries letter times and is drawn as its own text. Empty when there are none, which
     * makes the fill and the swell fall back to the whole word.
     */
    private fun letterLayouts(
        source: WearWord?,
        part: String,
        wordLayout: TextLayoutResult,
        measurer: TextMeasurer,
        style: TextStyle,
    ): List<Letter> {
        val letters = source?.letters.orEmpty()
        if (letters.size < 2 || source == null || part != source.text) return emptyList()
        if (letters.sumOf { it.char.length } != part.length) return emptyList()
        val out = ArrayList<Letter>(letters.size)
        var offset = 0
        for (letter in letters) {
            val from = offset.coerceAtMost(part.length - 1)
            val to = (offset + letter.char.length).coerceAtMost(part.length)
            val box = runCatching { wordLayout.getBoundingBox(from) }.getOrNull() ?: return emptyList()
            val endBox = runCatching { wordLayout.getBoundingBox((to - 1).coerceAtLeast(from)) }.getOrNull()
            out += Letter(
                layout = measurer.measure(AnnotatedString(letter.char), style.copy(color = Color.White)),
                x = box.left,
                y = box.top,
                w = ((endBox?.right ?: box.right) - box.left).coerceAtLeast(1f),
            )
            offset += letter.char.length
        }
        return out
    }

    private fun line(
        line: WearLine,
        baseStyle: TextStyle,
        underStyle: TextStyle,
        constraints: Constraints,
        romanization: RomanizationMode,
        translation: TranslationMode,
        stateIndex: Int,
    ): Line? {
        val spans = ArrayList<Pair<Int, Pair<Int, Int>>>()
        var last: Char? = null
        val replaceWithRomanized = romanization == RomanizationMode.Replace
        // Replace mode draws the translation instead of the words: it has no word timing of its
        // own, so the line is timed as a whole, like the phone's Replace.
        val replaceWithTranslation = translation == TranslationMode.Replace && !line.translation.isNullOrBlank()
        val text = buildAnnotatedString {
            if (replaceWithTranslation) {
                append(line.translation)
            } else {
                line.words.forEachIndexed { index, word ->
                    val part = when {
                        replaceWithRomanized -> word.romanized?.takeIf { it.isNotBlank() } ?: word.text
                        else -> word.text.ifEmpty { word.romanized.orEmpty() }
                    }
                    if (part.isEmpty()) return@forEachIndexed
                    if (length > 0 && !word.attached && last?.isWhitespace() != true && !part.first().isWhitespace()) append(' ')
                    val first = length
                    append(part)
                    last = part.last()
                    spans += index to (first to length)
                }
            }
        }
        if (text.isEmpty()) return null
        // A long line reads better a size down than wrapped over three rows on a watch: it's
        // measured at full size and stepped down until it needs no more than [MAX_ROWS] rows.
        var factor = 1f
        var style = baseStyle
        var lit = measurer.measure(text, style.copy(color = Color.White), constraints = constraints)
        var steps = 0
        while (lit.lineCount > MAX_ROWS && steps < SHRINK_STEPS) {
            steps++
            factor *= SHRINK
            style = baseStyle.copy(fontSize = baseStyle.fontSize * factor, lineHeight = baseStyle.lineHeight * factor)
            lit = measurer.measure(text, style.copy(color = Color.White), constraints = constraints)
        }
        val shrunk = underStyle.copy(
            fontSize = underStyle.fontSize * factor,
            lineHeight = underStyle.lineHeight * factor,
        )
        val words = spans.mapNotNull { (index, range) ->
            val box = boxOf(lit, range.first, range.second) ?: return@mapNotNull null
            val part = text.text.substring(range.first, range.second)
            val wordLayout = measurer.measure(AnnotatedString(part), style.copy(color = Color.White))
            Word(
                sourceIndex = index,
                box = box,
                layout = wordLayout,
                startOffset = range.first,
                letters = letterLayouts(line.words.getOrNull(index), part, wordLayout, measurer, style),
            )
        }
        val below = ArrayList<TextLayoutResult>()
        if (!replaceWithTranslation && romanization == RomanizationMode.Under && line.words.any { !it.romanized.isNullOrBlank() }) {
            below += measurer.measure(
                AnnotatedString(romanized(line.words)),
                shrunk.copy(color = Color.White.copy(alpha = UNDER_ROMANIZATION_ALPHA)),
                constraints = constraints,
            )
        }
        val translated = line.translation
        if (translation == TranslationMode.Under && !translated.isNullOrBlank()) {
            below += measurer.measure(
                AnnotatedString(translated),
                shrunk.copy(color = Color.White.copy(alpha = UNDER_TRANSLATION_ALPHA)),
                constraints = constraints,
            )
        }
        return Line(
            lit = lit,
            text = text.toString(),
            words = words,
            startMs = line.startMs,
            endMs = line.endMs,
            opposite = line.opposite,
            lineTimed = line.lineTimed || replaceWithTranslation,
            background = line.background,
            under = below,
            fontSizePx = with(density) { style.fontSize.toPx() },
            stateIndex = stateIndex,
        )
    }

    /** The words as they read, romanized where the source had it. */
    private fun romanized(words: List<WearWord>): String = buildString {
        for (word in words) {
            val part = word.romanized?.takeIf { it.isNotBlank() } ?: word.text
            if (part.isEmpty()) continue
            if (isNotEmpty() && !word.attached && !last().isWhitespace() && !part.first().isWhitespace()) append(' ')
            append(part)
        }
    }

    companion object {
        const val BACKGROUND_SCALE = 0.74f
        const val UNDER_SCALE = 0.58f
        const val DOT_SCALE = 0.62f
        const val UNDER_GAP_PX = 6f
        /** How tall a wrapped text row is, as a share of the text size: tighter than the font's own. */
        const val LINE_HEIGHT = 1.12f
        /** Rows a line may wrap to before it's drawn a size down. */
        const val MAX_ROWS = 2
        /** Each step down for a line too long for [MAX_ROWS], and how many steps there are. */
        const val SHRINK = 0.9f
        const val SHRINK_STEPS = 4
        private const val UNDER_ROMANIZATION_ALPHA = 0.5f
        private const val UNDER_TRANSLATION_ALPHA = 0.45f

        /** The box [first, end) covers, across the rows it wraps over. */
        private fun boxOf(layout: TextLayoutResult, first: Int, end: Int): Rect? {
            if (end <= first) return null
            val length = layout.layoutInput.text.length
            if (length == 0) return null
            var top = Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            var left = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            val startLine = layout.getLineForOffset(first.coerceIn(0, length - 1))
            val endLine = layout.getLineForOffset((end - 1).coerceIn(0, length - 1))
            for (row in startLine..endLine) {
                val from = maxOf(first, layout.getLineStart(row))
                val to = minOf(end, layout.getLineEnd(row))
                if (to <= from) continue
                top = minOf(top, layout.getLineTop(row))
                bottom = maxOf(bottom, layout.getLineBottom(row))
                left = minOf(left, if (row == startLine) layout.getBoundingBox(from).left else layout.getLineLeft(row))
                right = maxOf(right, if (row == endLine) layout.getBoundingBox(to - 1).right else layout.getLineRight(row))
            }
            if (right <= left || bottom <= top) return null
            return Rect(left, top, right, bottom)
        }
    }
}
