package com.tx24.spicyplayer.wear

import com.tx24.spicyplayer.lyrics.TimedLetter
import com.tx24.spicyplayer.lyrics.TimedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldWordLettersTest {
    private fun word(text: String, start: Long, end: Long, attached: Boolean = false, letters: List<TimedLetter> = emptyList()) =
        TimedWord(text, start, end, attached, letters = letters)

    @Test
    fun `a word held a second or more is split into letters over its window`() {
        val out = HeldWordLetters.forWords(listOf(word("tonight", 1000, 2500)), background = false)
        val letters = out.single()
        assertEquals("tonight".length, letters.size)
        assertEquals("tonight".map { it.toString() }, letters.map { it.char })
        // Bloom's window: 21 ms after the start, 40 ms after the end.
        assertEquals(1021L, letters.first().startMs)
        assertEquals(2540L, letters.last().endMs)
        // Letters tile the window evenly and in order.
        for (i in 1 until letters.size) assertTrue(letters[i].startMs >= letters[i - 1].startMs)
        assertTrue(letters.last().endMs > letters.first().startMs)
    }

    @Test
    fun `a short word is left alone`() {
        val out = HeldWordLetters.forWords(listOf(word("to", 0, 600)), background = false)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `a too-long word is left alone`() {
        val out = HeldWordLetters.forWords(listOf(word("extraordinary", 0, 5000)), background = false)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `a single-letter word is left alone`() {
        val out = HeldWordLetters.forWords(listOf(word("I", 0, 5000)), background = false)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `background vocals are never split`() {
        val out = HeldWordLetters.forWords(listOf(word("tonight", 1000, 2500)), background = true)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `rtl text is never split`() {
        val out = HeldWordLetters.forWords(listOf(word("שלום", 0, 5000)), background = false)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `glued syllables are judged as one word but keep their own windows`() {
        // "for" + "ev" + "er" = 1500 ms as a run, but each part is too short on its own.
        val words = listOf(
            word("for", 1000, 1500),
            word("ev", 1500, 1800, attached = true),
            word("er", 1800, 2500, attached = true),
        )
        val out = HeldWordLetters.forWords(words, background = false)
        assertEquals(listOf("f", "o", "r"), out[0].map { it.char })
        assertEquals(listOf("e", "v"), out[1].map { it.char })
        assertEquals(listOf("e", "r"), out[2].map { it.char })
        assertEquals(1021L, out[0].first().startMs)
        assertEquals(1521L, out[1].first().startMs)
        assertEquals(1821L, out[2].first().startMs)
    }

    @Test
    fun `source-given letters win over synthesis`() {
        val given = listOf(TimedLetter("m", 1000, 1200), TimedLetter(" rest", 1200, 2500))
        val out = HeldWordLetters.forWords(listOf(word("tonight", 1000, 2500, letters = given)), background = false)
        assertTrue(out.single().isEmpty())
    }

    @Test
    fun `glued parts across a hyphen stay two words, each judged on its own`() {
        // "go-ing" sung for 1.6 s would qualify as one word; across the hyphen it is two words,
        // and each part alone is too short, so neither is split — like the phone.
        val words = listOf(
            word("go-", 1000, 1700),
            word("ing", 1700, 2600, attached = true),
        )
        val out = HeldWordLetters.forWords(words, background = false)
        assertTrue(out[0].isEmpty())
        assertTrue(out[1].isEmpty())
    }

    @Test
    fun `a long part after a hyphen is still split on its own`() {
        val words = listOf(
            word("well-", 1000, 1200),
            word("known", 1200, 2600, attached = true),
        )
        val out = HeldWordLetters.forWords(words, background = false)
        assertTrue(out[0].isEmpty())
        assertEquals(listOf("k", "n", "o", "w", "n"), out[1].map { it.char })
    }

    @Test
    fun `one source-given part keeps a run from being synthesized`() {
        val words = listOf(
            word("for", 1000, 1500, letters = listOf(TimedLetter("f", 1000, 1250), TimedLetter("or", 1250, 1500))),
            word("ever", 1500, 2500, attached = true),
        )
        val out = HeldWordLetters.forWords(words, background = false)
        assertTrue(out[0].isEmpty())
        assertTrue(out[1].isEmpty())
    }
}
