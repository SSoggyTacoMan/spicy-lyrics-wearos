package com.tx24.spicyplayer.wear.proto

import org.junit.Assert.assertEquals
import org.junit.Test

class WearDisplayTest {
    private fun line(vararg words: WearWord, translation: String? = null) = WearLine(
        startMs = 0, endMs = 1_000, words = words.toList(), translation = translation,
    )

    private fun w(text: String, attached: Boolean = false, romanized: String? = null) =
        WearWord(text, 0, 500, attached, romanized)

    @Test fun `words join with one space, glued parts without`() {
        val line = line(w("Midnight"), w("city ", attached = false), w("tonight"))
        assertEquals("Midnight city tonight", line.displayText(replaceTranslation = false, replaceRomanization = false))
    }

    @Test fun `glued syllables join without a space`() {
        val line = line(w("for"), w("ev", attached = true), w("er", attached = true))
        assertEquals("forever", line.displayText(false, false))
    }

    @Test fun `replace romanization swaps each word for its pronunciation`() {
        val line = line(w("これ", romanized = "kore"), w("は", romanized = "wa"))
        assertEquals("kore wa", line.displayText(replaceTranslation = false, replaceRomanization = true))
    }

    @Test fun `a word without pronunciation keeps its text under replace romanization`() {
        val line = line(w("これ", romanized = "kore"), w("song"))
        assertEquals("kore song", line.displayText(false, true))
    }

    @Test fun `replace translation shows the translation instead of the words`() {
        val line = line(w("Midnight"), w("city"), translation = "La ville de minuit")
        assertEquals("La ville de minuit", line.displayText(replaceTranslation = true, replaceRomanization = false))
    }

    @Test fun `without a translation, replace falls back to the words`() {
        val line = line(w("Midnight"), w("city"), translation = null)
        assertEquals("Midnight city", line.displayText(replaceTranslation = true, replaceRomanization = false))
        val blank = line(w("Midnight"), translation = "  ")
        assertEquals("Midnight", blank.displayText(true, false))
    }

    @Test fun `translation wins over romanization`() {
        val line = line(w("これ", romanized = "kore"), translation = "this")
        assertEquals("this", line.displayText(replaceTranslation = true, replaceRomanization = true))
    }
}
