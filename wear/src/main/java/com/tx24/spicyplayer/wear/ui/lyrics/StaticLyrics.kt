package com.tx24.spicyplayer.wear.ui.lyrics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import com.tx24.spicyplayer.wear.proto.WearLine
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.Alignment as LyricAlignment

/**
 * Lyrics with no timing, as a plain page of text the crown or a finger scrolls through — the song
 * doesn't move them, so there is nothing to sync. The first and last lines can scroll to the
 * middle of the circle, the duet partner keeps the song's colour, and the romanization or
 * translation sits under its line when the settings ask for it.
 */
@Composable
internal fun StaticLyrics(
    timeline: WearTimeline,
    fontSize: TextUnit,
    alignment: LyricAlignment,
    lineSpacing: LineSpacing,
    romanization: RomanizationMode,
    translation: TranslationMode,
    backgroundVocals: Boolean,
    accent: Color,
    diameterDp: Int,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // The duet partner's line: the song's colour, softened, as on the synced screen.
    val tint = remember(accent) { lerp(Color.White, accent, 0.5f) }
    val horizontal = when (alignment) {
        LyricAlignment.Start -> Alignment.Start
        LyricAlignment.Center -> Alignment.CenterHorizontally
        LyricAlignment.End -> Alignment.End
    }
    val textAlign = when (alignment) {
        LyricAlignment.Start -> TextAlign.Start
        LyricAlignment.Center -> TextAlign.Center
        LyricAlignment.End -> TextAlign.End
    }
    val density = LocalDensity.current
    // Room under every line, and above and below the text so the ends of the song can reach the
    // middle of the circle.
    val gap = with(density) { (fontSize * lineSpacing.scale * GAP_EM).toDp() }
    val cap = diameterDp.dp * 0.34f
    // The duet partner's line leans to one side, as on the synced screen and the phone.
    val lean = if (alignment == LyricAlignment.End) -diameterDp.dp * 0.06f else diameterDp.dp * 0.06f
    Column(
        modifier
            .verticalScroll(scroll)
            .onRotaryScrollEvent { event ->
                // The crown scrolls the page; a sideways swipe still belongs to the pager.
                scroll.dispatchRawDelta(event.verticalScrollPixels)
                true
            }
            .focusRequester(focus)
            .padding(horizontal = diameterDp.dp * 0.115f),
        horizontalAlignment = horizontal,
    ) {
        Spacer(Modifier.height(cap))
        for (row in timeline.rows) {
            val vocal = row as? WearTimeline.Vocal ?: continue
            StaticLine(vocal.lead, fontSize, gap, romanization, translation, tint, textAlign, lean, fontFamily, background = false)
            if (backgroundVocals) {
                for (background in vocal.background) {
                    StaticLine(background, fontSize * BACKGROUND_SCALE, gap, romanization, translation, tint, textAlign, lean, fontFamily, background = true)
                }
            }
        }
        Spacer(Modifier.height(cap))
    }
}

@Composable
private fun StaticLine(
    line: WearLine,
    fontSize: TextUnit,
    gap: androidx.compose.ui.unit.Dp,
    romanization: RomanizationMode,
    translation: TranslationMode,
    tint: Color,
    textAlign: TextAlign,
    lean: androidx.compose.ui.unit.Dp,
    fontFamily: FontFamily,
    background: Boolean,
) {
    val colour = if (line.opposite) tint else Color.White
    val leanModifier = Modifier.offset(x = if (line.opposite) lean else 0.dp)
    // Replace mode reads the translation instead of the words.
    val replaceWithTranslation = translation == TranslationMode.Replace && !line.translation.isNullOrBlank()
    Text(
        text = if (replaceWithTranslation) line.translation!! else lineText(line, romanization),
        color = colour.copy(alpha = if (background) 0.55f else 0.92f),
        fontSize = fontSize,
        fontFamily = fontFamily,
        fontWeight = if (background) FontWeight.SemiBold else FontWeight.Bold,
        textAlign = textAlign,
        lineHeight = fontSize * LINE_HEIGHT,
        modifier = leanModifier,
    )
    // What hangs under the line: its romanization, then a translation, quiet under the words.
    val under = when {
        replaceWithTranslation -> null
        romanization == RomanizationMode.Under -> romanizedLine(line)
        else -> null
    }
    val translated = if (!replaceWithTranslation && translation == TranslationMode.Under) line.translation?.takeIf { it.isNotBlank() } else null
    for (text in listOfNotNull(under, translated)) {
        Text(
            text = text,
            color = colour.copy(alpha = 0.45f),
            fontSize = fontSize * UNDER_SCALE,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            textAlign = textAlign,
            lineHeight = fontSize * UNDER_SCALE * LINE_HEIGHT,
            modifier = leanModifier,
        )
    }
    Spacer(Modifier.height(gap))
}

/** The line's words joined as they are sung, with the pronunciation in place of the words if asked. */
private fun lineText(line: WearLine, romanization: RomanizationMode): String = buildString {
    for (word in line.words) {
        val part = when (romanization) {
            RomanizationMode.Replace -> word.romanized?.takeIf { it.isNotBlank() } ?: word.text
            else -> word.text
        }
        if (part.isEmpty()) continue
        if (isNotEmpty() && !word.attached && !last().isWhitespace() && !part.first().isWhitespace()) append(' ')
        append(part)
    }
}

/** The line's pronunciation on its own, for under the words. */
private fun romanizedLine(line: WearLine): String? {
    val parts = line.words.mapNotNull { it.romanized?.takeIf { r -> r.isNotBlank() } }
    return if (parts.isEmpty()) null else parts.joinToString(" ")
}

private const val BACKGROUND_SCALE = 0.74f
private const val UNDER_SCALE = 0.58f
private const val LINE_HEIGHT = 1.24f
private const val GAP_EM = 0.8f
