package com.tx24.spicyplayer.wear.proto

/**
 * The text a surface shows for a line: its words joined as they are sung, the romanization in
 * place of the words when [replaceRomanization], or the translation in place of everything when
 * [replaceTranslation] and the line has one. Spacing matches the lyrics layout: one space between
 * words, none inside a glued one, none doubled.
 */
fun WearLine.displayText(replaceTranslation: Boolean, replaceRomanization: Boolean): String {
    if (replaceTranslation && !translation.isNullOrBlank()) return translation!!.trim()
    return buildString {
        var last: Char? = null
        for (word in words) {
            val part = if (replaceRomanization) word.romanized?.takeIf { it.isNotBlank() } ?: word.text else word.text
            if (part.isEmpty()) continue
            if (isNotEmpty() && !word.attached && last?.isWhitespace() != true && !part.first().isWhitespace()) append(' ')
            append(part)
            last = part.last()
        }
    }.trim()
}
