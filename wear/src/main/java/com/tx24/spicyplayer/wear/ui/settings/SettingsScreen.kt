package com.tx24.spicyplayer.wear.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.proto.WearCommandType
import com.tx24.spicyplayer.wear.proto.WearLine
import com.tx24.spicyplayer.wear.proto.WearLyrics
import com.tx24.spicyplayer.wear.settings.AccentStyle
import com.tx24.spicyplayer.wear.settings.Alignment as LyricAlignment
import com.tx24.spicyplayer.wear.settings.BackgroundDim
import com.tx24.spicyplayer.wear.settings.BackgroundStyle
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.FontChoice
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.LineWidth
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TextSize
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.theme.Glyphs
import com.tx24.spicyplayer.wear.ui.theme.LocalAccent
import com.tx24.spicyplayer.wear.ui.theme.LyricsFont
import com.tx24.spicyplayer.wear.ui.theme.WearColors

/**
 * The watch's own settings, as a screen of this app (not a separate activity, so the phone isn't
 * told the watch has gone when it opens). Every row writes to [WearSettings] as it's tapped; the
 * values are Compose state, so the lyrics screen behind redraws without being reopened.
 */
@Composable
internal fun SettingsScreen(
    settings: WearSettings,
    state: WatchRepository.State,
    repository: WatchRepository,
    onDone: () -> Unit,
) {
    AppScaffold {
        val listState = rememberScalingLazyListState()
        ScreenScaffold(scrollState = listState, timeText = { TimeText() }) { padding ->
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item { ListHeader { Text("Now") } }
                item {
                    // One item, so the three rows stack rather than sharing a slot.
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StatusRow(
                            "Phone",
                            when {
                                repository.demo -> "Demo song"
                                state.connected -> "Connected"
                                state.phoneKnown -> "Not answering"
                                else -> "Not found"
                            },
                        )
                        StatusRow("Player", state.track?.playerName.orEmpty().ifEmpty { "—" })
                        StatusRow("Lyrics", state.lyrics?.credit?.provider ?: "—")
                        // How the watch knows the song's position: measured by ping, or wall clocks.
                        StatusRow(
                            "Clock",
                            when {
                                repository.demo -> "Demo"
                                repository.sync.measured -> "Measured · RTT ${repository.sync.bestRttMs} ms"
                                else -> "Wall clock"
                            },
                        )
                    }
                }
                item {
                    val credit = state.lyrics?.credit
                    if (credit != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = credit.text(),
                                color = WearColors.TextDim,
                                style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                            )
                            if (credit.songwriters.isNotEmpty()) {
                                Text(
                                    text = "Written by: ${credit.songwriters.joinToString(", ")}",
                                    color = WearColors.TextFaint,
                                    style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                item {
                    // The one thing about this app that surprises people: it follows the phone.
                    Text(
                        text = "Lyrics come from whatever plays on the phone. Music played on the " +
                            "watch itself is a separate player, so it isn't followed.",
                        color = WearColors.TextFaint,
                        style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 2.dp),
                    )
                }
                item { ListHeader { Text("Look") } }
                item {
                    Picker("Accent", settings.accent.label, AccentStyle.entries.map { it.label to it }) {
                        settings.accent = it
                    }
                }
                item { ListHeader { Text("Lyrics") } }
                item { Preview(settings, state.lyrics) }
                item {
                    Picker("Text size", settings.textSize.label, TextSize.entries.map { it.label to it }) {
                        settings.textSize = it
                    }
                }
                item {
                    Picker("Line width", settings.lineWidth.label, LineWidth.entries.map { it.label to it }) {
                        settings.lineWidth = it
                    }
                }
                item {
                    Picker("Line spacing", settings.lineSpacing.label, LineSpacing.entries.map { it.label to it }) {
                        settings.lineSpacing = it
                    }
                }
                item {
                    Picker("Lines on screen", settings.linesShown.label, LinesShown.entries.map { it.label to it }) {
                        settings.linesShown = it
                    }
                }
                item {
                    Picker("Alignment", settings.alignment.label, LyricAlignment.entries.map { it.label to it }) {
                        settings.alignment = it
                    }
                }
                item {
                    Picker("Font", settings.font.label, FontChoice.entries.map { it.label to it }) {
                        settings.font = it
                    }
                }

                item { ListHeader { Text("Motion") } }
                item {
                    Picker("Style", settings.motionStyle.label, MotionStyle.entries.map { it.label to it }) {
                        settings.motionStyle = it
                    }
                }
                item {
                    Picker("Amount", settings.effects.label, EffectLevel.entries.map { it.label to it }) {
                        settings.effects = it
                    }
                }
                item { Toggle("Glow", settings.glow) { settings.glow = it } }
                item { Toggle("Distance blur", settings.distanceBlur) { settings.distanceBlur = it } }
                item { Toggle("Fade sung lines", settings.fadePrevious) { settings.fadePrevious = it } }
                item { Toggle("Break dots", settings.interludeDots) { settings.interludeDots = it } }

                item { ListHeader { Text("Words") } }
                item {
                    Picker("Romanization", settings.romanizationMode.label, RomanizationMode.entries.map { it.label to it }) {
                        settings.romanizationMode = it
                    }
                }
                item {
                    Picker("Translation", settings.translationMode.label, TranslationMode.entries.map { it.label to it }) {
                        settings.translationMode = it
                    }
                }
                item { Toggle("Background vocals", settings.backgroundVocals) { settings.backgroundVocals = it } }

                item { ListHeader { Text("Background") } }
                item {
                    Picker("Style", settings.background.label, BackgroundStyle.entries.map { it.label to it }) {
                        settings.background = it
                    }
                }
                item {
                    Picker("Dim", settings.backgroundDim.label, BackgroundDim.entries.map { it.label to it }) {
                        settings.backgroundDim = it
                    }
                }
                item { Toggle("Moving background", settings.motion) { settings.motion = it } }

                item { ListHeader { Text("Timing") } }
                item { DelayStepper(settings) }
                item { Toggle("Tap a line to seek", settings.tapToSeek) { settings.tapToSeek = it } }
                item { Toggle("Keep the screen on", settings.keepScreenOn) { settings.keepScreenOn = it } }
                item { Toggle("Haptics", settings.haptics) { settings.haptics = it } }

                item { ListHeader { Text("Phone") } }
                item { ConnectionCard(state) }
                item {
                    Button(
                        onClick = { repository.askForState() },
                        modifier = Modifier.fillMaxSize(0.92f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WearColors.SurfaceHigh,
                            contentColor = WearColors.Text,
                        ),
                    ) { Text("Ask the phone again", textAlign = TextAlign.Center) }
                }
                item {
                    Button(
                        onClick = { repository.command(WearCommandType.OPEN_ON_PHONE) },
                        modifier = Modifier.fillMaxSize(0.92f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WearColors.SurfaceHigh,
                            contentColor = WearColors.Text,
                        ),
                    ) { Text("Open on the phone", textAlign = TextAlign.Center) }
                }

                item {
                    Button(
                        onClick = { settings.reset() },
                        modifier = Modifier.fillMaxSize(0.92f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WearColors.SurfaceHigh,
                            contentColor = WearColors.TextDim,
                        ),
                    ) { Text("Reset settings", textAlign = TextAlign.Center) }
                }
                item {
                    Button(
                        onClick = onDone,
                        modifier = Modifier.fillMaxSize(0.92f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LocalAccent.current,
                            contentColor = Color.Black,
                        ),
                    ) { Text("Done", textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

/** A setting with a fixed list of choices: a row that opens a real picker, not tap-to-cycle. */
@Composable
private fun <T> Picker(
    label: String,
    value: String,
    choices: List<Pair<String, T>>,
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Button(
        onClick = { open = true },
        modifier = Modifier.fillMaxSize(0.92f),
        colors = ButtonDefaults.buttonColors(containerColor = WearColors.SurfaceHigh, contentColor = WearColors.Text),
        label = { Text(label) },
        secondaryLabel = { Text(value, color = LocalAccent.current) },
    )
    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            Column(
                Modifier
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(WearColors.SurfaceHigh)
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    label,
                    color = WearColors.TextDim,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                choices.forEach { (text, choice) ->
                    val selected = text == value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPick(choice)
                                open = false
                            }
                            .background(if (selected) LocalAccent.current.copy(alpha = 0.18f) else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text,
                            color = if (selected) LocalAccent.current else WearColors.Text,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(Glyphs.Check, contentDescription = null, tint = LocalAccent.current, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The lyric delay as a −/+ stepper: down as well as up, in 50 ms taps. */
@Composable
private fun DelayStepper(settings: WearSettings) {
    Row(
        Modifier
            .fillMaxSize(0.92f)
            .background(WearColors.SurfaceHigh, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Lyrics delay",
            color = WearColors.Text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = { settings.delayMs = (settings.delayMs - 50).coerceAtLeast(-1_000) },
            modifier = Modifier.size(36.dp),
        ) { Text("−", color = LocalAccent.current, style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.width(4.dp))
        Text(
            if (settings.delayMs == 0) "None" else "${if (settings.delayMs > 0) "+" else ""}${settings.delayMs} ms",
            color = LocalAccent.current,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(64.dp),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.width(4.dp))
        IconButton(
            onClick = { settings.delayMs = (settings.delayMs + 50).coerceAtMost(1_000) },
            modifier = Modifier.size(36.dp),
        ) { Text("+", color = LocalAccent.current, style = MaterialTheme.typography.labelLarge) }
    }
}

/** A small sample of the lyric screen, drawn with the settings as they are now. */
@Composable
private fun Preview(settings: WearSettings, lyrics: WearLyrics?) {
    val accent = LocalAccent.current
    val base = 12.sp * settings.textSize.scale
    val gap = (base.value * settings.lineSpacing.scale * 0.55f).dp
    // The song being played, where there is one: a preview of your own lyrics says more than
    // a made-up line. The demo's words stand in before anything has arrived.
    val source = remember(lyrics) {
        lyrics?.lines.orEmpty().filter { !it.background && it.words.isNotEmpty() }
    }
    // What the lyrics page would draw for each line under the current word modes.
    fun shown(line: WearLine): String = when {
        settings.translationMode == TranslationMode.Replace && !line.translation.isNullOrBlank() -> line.translation!!
        else -> line.words.joinToString(" ") { word ->
            if (settings.romanizationMode == RomanizationMode.Replace) {
                word.romanized?.takeIf { it.isNotBlank() } ?: word.text
            } else word.text
        }
    }
    val lines = source.map(::shown)
    val middle = lines.size / 2
    val active = lines.getOrNull(middle) ?: "Midnight city, don't you let me go"
    val before = lines.getOrNull(middle - 1) ?: "Waiting in a car"
    val after = lines.getOrNull(middle + 1) ?: "Every light a promise"
    val font = when (settings.font) {
        FontChoice.Bundled -> LyricsFont
        FontChoice.System -> FontFamily.Default
    }
    Box(
        Modifier
            .fillMaxWidth(0.92f)
            .height(104.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.34f), Color.Black.copy(alpha = 0.86f)),
                ),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = when (settings.alignment) {
                LyricAlignment.Start -> Alignment.Start
                LyricAlignment.Center -> Alignment.CenterHorizontally
                LyricAlignment.End -> Alignment.End
            },
            verticalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (settings.linesShown != LinesShown.One) {
                Text(
                    text = before,
                    color = Color.White.copy(alpha = 0.42f),
                    fontFamily = font,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = base * 0.78f,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = previewAlign(settings.alignment),
                )
            }
            Text(
                text = active,
                color = Color.White,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = base,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = base * 1.12f,
                textAlign = previewAlign(settings.alignment),
            )
            if (settings.linesShown != LinesShown.One) {
                Text(
                    text = after,
                    color = Color.White.copy(alpha = 0.34f),
                    fontFamily = font,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = base * 0.78f,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = previewAlign(settings.alignment),
                )
            }
        }
    }
}

private fun previewAlign(alignment: LyricAlignment): TextAlign = when (alignment) {
    LyricAlignment.Start -> TextAlign.Start
    LyricAlignment.Center -> TextAlign.Center
    LyricAlignment.End -> TextAlign.End
}

@Composable
private fun ConnectionCard(state: WatchRepository.State) {
    val (title, body) = when {
        state.connected -> "Phone connected" to "Sending the song as it plays."
        state.phoneKnown -> "Phone found" to "It isn't answering right now; open Spicy Lyrics on the phone."
        else -> "No phone yet" to "Install the phone app from the same build as this watch app, open it, and let it see what's playing."
    }
    Column(
        Modifier.fillMaxWidth(0.92f).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = WearColors.Text, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(2.dp))
        Text(
            body,
            color = WearColors.TextDim,
            style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
        )
    }
}

/** A fact about what's playing, not a setting: a quiet pill with a name and a value. */
@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxSize(0.92f)
            .padding(vertical = 2.dp)
            .background(WearColors.Surface, RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = WearColors.TextDim,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            color = WearColors.Text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    SwitchButton(
        checked = checked,
        onCheckedChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxSize(0.92f),
        colors = SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = LocalAccent.current,
            checkedContentColor = Color.Black,
            uncheckedContainerColor = WearColors.SurfaceHigh,
            uncheckedContentColor = WearColors.Text,
        ),
    )
}
