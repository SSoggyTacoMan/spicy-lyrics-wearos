package com.tx24.spicyplayer.wear

import com.tx24.spicyplayer.lyrics.TimedLetter
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.parser.GraphemeSegmenter
import com.tx24.spicyplayer.lyrics.spicy.parser.RtlDetector

/**
 * Letter times for held words the source timed as whole words, so the watch's letter-by-letter
 * swell fires on real songs and not only on sources that time every syllable. Mirrors the
 * phone's `LetterSynthesizer` for Bloom: a word (a run of glued syllables, judged as a whole)
 * must last a second or more and have two to seven letters; its emphasis window starts 21 ms
 * after the word starts and ends 40 ms after it ends. Words already carrying letter times keep
 * them; background vocals are never split.
 */
internal object HeldWordLetters {
    private const val HELD_WORD_MIN_MS = 1000L
    private const val HELD_WORD_MIN_LETTERS = 2
    private const val HELD_WORD_MAX_LETTERS = 7
    private const val HELD_WINDOW_START_MS = 21L
    private const val HELD_WINDOW_END_MS = 40L

    /**
     * One entry per word of [words]: the letters to send for it, empty when the word isn't held.
     * A run of glued syllables ([TimedWord.attached]) is judged as one word, but each part keeps
     * its own letters spread over its own window, like the phone.
     */
    fun forWords(words: List<TimedWord>, background: Boolean): List<List<TimedLetter>> {
        val out = MutableList(words.size) { emptyList<TimedLetter>() }
        var i = 0
        while (i < words.size) {
            var j = i + 1
            while (j < words.size && words[j].attached) j++
            val run = words.subList(i, j)
            if (!background && run.none { it.letters.isNotEmpty() } && isHeldRun(run)) {
                for ((k, part) in run.withIndex()) out[i + k] = splitEvenly(part)
            }
            i = j
        }
        return out
    }

    private fun isHeldRun(run: List<TimedWord>): Boolean {
        val text = run.joinToString("") { it.text }
        val duration = run.maxOf { it.endMs } - run.first().startMs
        return duration >= HELD_WORD_MIN_MS &&
            GraphemeSegmenter.segment(text).size in HELD_WORD_MIN_LETTERS..HELD_WORD_MAX_LETTERS &&
            run.none { RtlDetector.isRtl(it.text) }
    }

    /** [word]'s graphemes as letters spread evenly over its emphasis window. */
    private fun splitEvenly(word: TimedWord): List<TimedLetter> {
        val graphemes = GraphemeSegmenter.segment(word.text)
        if (graphemes.isEmpty()) return emptyList()
        val from = word.startMs + HELD_WINDOW_START_MS
        val to = (word.endMs + HELD_WINDOW_END_MS).coerceAtLeast(from + 1L)
        val span = (to - from).toFloat() / graphemes.size
        return graphemes.mapIndexed { i, grapheme ->
            TimedLetter(grapheme, from + (i * span).toLong(), from + ((i + 1) * span).toLong())
        }
    }
}
