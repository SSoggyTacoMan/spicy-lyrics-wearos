package com.tx24.spicyplayer.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.settings.AccentStyle
import com.tx24.spicyplayer.wear.settings.Alignment as LyricAlignment
import com.tx24.spicyplayer.wear.settings.BackgroundDim
import com.tx24.spicyplayer.wear.settings.BackgroundStyle
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.LineWidth
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TextSize
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.theme.LocalAccent
import com.tx24.spicyplayer.wear.ui.theme.LyricsFont
import com.tx24.spicyplayer.wear.ui.theme.SpicyWearTheme
import com.tx24.spicyplayer.wear.ui.theme.WearColors
import com.tx24.spicyplayer.wear.ui.theme.appAccent

/**
 * The watch's own settings: how the lyrics read on this screen. They live on the watch, since the
 * screen is the watch's, and keep while the phone is away.
 *
 * Every row writes to [WearSettings] as it is tapped; the values are Compose state, so the lyrics
 * screen behind this one redraws without being reopened.
 */
class WearSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = WearSettings.of(this)
        val repository = WatchRepository.of(this)
        setContent {
            val state by repository.state.collectAsStateWithLifecycle()
            SpicyWearTheme(appAccent(state.track?.colors.orEmpty(), settings.accent)) {
                SettingsScreen(settings, state, repository) { finish() }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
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
                    }
                }
                item {
                    val credit = state.lyrics?.credit
                    if (credit != null) {
                        Text(
                            text = credit.text(),
                            color = WearColors.TextDim,
                            style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                        )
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
                    CycleButton("Accent", settings.accent.label) {
                        settings.accent = next(AccentStyle.entries, settings.accent)
                    }
                }
                item { ListHeader { Text("Lyrics") } }
                item { Preview(settings, state.lyrics) }
                item {
                    CycleButton("Text size", settings.textSize.label) {
                        settings.textSize = next(TextSize.entries, settings.textSize)
                    }
                }
                item {
                    CycleButton("Line width", settings.lineWidth.label) {
                        settings.lineWidth = next(LineWidth.entries, settings.lineWidth)
                    }
                }
                item {
                    CycleButton("Line spacing", settings.lineSpacing.label) {
                        settings.lineSpacing = next(LineSpacing.entries, settings.lineSpacing)
                    }
                }
                item {
                    CycleButton("Lines on screen", settings.linesShown.label) {
                        settings.linesShown = next(LinesShown.entries, settings.linesShown)
                    }
                }
                item {
                    CycleButton("Alignment", settings.alignment.label) {
                        settings.alignment = next(LyricAlignment.entries, settings.alignment)
                    }
                }

                item { ListHeader { Text("Motion") } }
                item {
                    CycleButton("Style", settings.motionStyle.label) {
                        settings.motionStyle = next(MotionStyle.entries, settings.motionStyle)
                    }
                }
                item {
                    CycleButton("Amount", settings.effects.label) {
                        settings.effects = next(EffectLevel.entries, settings.effects)
                    }
                }
                item { Toggle("Glow", settings.glow) { settings.glow = it } }
                item { Toggle("Distance blur", settings.distanceBlur) { settings.distanceBlur = it } }
                item { Toggle("Fade sung lines", settings.fadePrevious) { settings.fadePrevious = it } }
                item { Toggle("Break dots", settings.interludeDots) { settings.interludeDots = it } }

                item { ListHeader { Text("Words") } }
                item {
                    CycleButton("Romanization", settings.romanizationMode.label) {
                        settings.romanizationMode = next(RomanizationMode.entries, settings.romanizationMode)
                    }
                }
                item {
                    CycleButton("Translation", settings.translationMode.label) {
                        settings.translationMode = next(TranslationMode.entries, settings.translationMode)
                    }
                }
                item { Toggle("Background vocals", settings.backgroundVocals) { settings.backgroundVocals = it } }

                item { ListHeader { Text("Background") } }
                item {
                    CycleButton("Style", settings.background.label) {
                        settings.background = next(BackgroundStyle.entries, settings.background)
                    }
                }
                item {
                    CycleButton("Dim", settings.backgroundDim.label) {
                        settings.backgroundDim = next(BackgroundDim.entries, settings.backgroundDim)
                    }
                }
                item { Toggle("Moving background", settings.motion) { settings.motion = it } }

                item { ListHeader { Text("Timing") } }
                item {
                    CycleButton(
                        "Lyrics delay",
                        if (settings.delayMs == 0) "None" else "${if (settings.delayMs > 0) "+" else ""}${settings.delayMs} ms",
                    ) {
                        settings.delayMs = when {
                            settings.delayMs >= 500 -> -500
                            else -> settings.delayMs + 50
                        }
                    }
                }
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

/** A small sample of the lyric screen, drawn with the settings as they are now. */
@Composable
private fun Preview(settings: WearSettings, lyrics: com.tx24.spicyplayer.wear.proto.WearLyrics?) {
    val accent = LocalAccent.current
    val base = 12.sp * settings.textSize.scale
    val gap = (base.value * settings.lineSpacing.scale * 0.55f).dp
    // The song being played, where there is one: a preview of your own lyrics says more than
    // a made-up line. The demo's words stand in before anything has arrived.
    val lines = remember(lyrics) {
        lyrics?.lines.orEmpty()
            .filter { !it.background && it.words.isNotEmpty() }
            .map { line -> line.words.joinToString(" ") { it.text } }
    }
    val middle = lines.size / 2
    val active = lines.getOrNull(middle) ?: "Midnight city, don't you let me go"
    val before = lines.getOrNull(middle - 1) ?: "Waiting in a car"
    val after = lines.getOrNull(middle + 1) ?: "Every light a promise"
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
                    fontFamily = LyricsFont,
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
                fontFamily = LyricsFont,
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
                    fontFamily = LyricsFont,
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
            .background(WearColors.Surface, androidx.compose.foundation.shape.RoundedCornerShape(50))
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

@Composable
private fun CycleButton(label: String, value: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxSize(0.92f),
        colors = ButtonDefaults.buttonColors(containerColor = WearColors.SurfaceHigh, contentColor = WearColors.Text),
        label = { Text(label) },
        secondaryLabel = { Text(value, color = LocalAccent.current) },
    )
}

private fun <T> next(values: List<T>, current: T): T = values[(values.indexOf(current) + 1).mod(values.size)]
