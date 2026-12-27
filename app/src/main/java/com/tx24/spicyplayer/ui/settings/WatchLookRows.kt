package com.tx24.spicyplayer.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsLayoutCalculator
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.playback.PlayerUiState
import com.tx24.spicyplayer.ui.background.SpicySessionBackground
import com.tx24.spicyplayer.ui.components.LocalSettingsQuery
import com.tx24.spicyplayer.ui.components.LocalUiAnimations
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.components.outlinedCard
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyMotion
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType
import com.tx24.spicyplayer.wear.WatchLooks
import com.tx24.spicyplayer.wear.WatchState
import com.tx24.spicyplayer.wear.WearBridge
import com.tx24.spicyplayer.wear.anim.PowerMode
import com.tx24.spicyplayer.wear.settings.AccentStyle
import com.tx24.spicyplayer.wear.settings.Alignment as LyricAlignment
import com.tx24.spicyplayer.wear.settings.BackgroundDim
import com.tx24.spicyplayer.wear.settings.BackgroundStyle
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.FontChoice
import com.tx24.spicyplayer.wear.settings.LineSpacing
import com.tx24.spicyplayer.wear.settings.LineWidth
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.LookMetrics
import com.tx24.spicyplayer.wear.settings.LookSetting
import com.tx24.spicyplayer.wear.settings.LookSettings
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TextSize
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.WatchLook
import kotlinx.coroutines.delay

/** The watch's settings by what they're about; one group shows at a time, so the preview stays in view. */
private enum class WatchTab(val label: String, val icon: ImageVector) {
    Text("Text", Icons.Rounded.FormatSize),
    Motion("Motion", Icons.Rounded.AutoAwesome),
    Words("Words", Icons.Rounded.Translate),
    Backdrop("Backdrop", Icons.Rounded.Palette),
    Controls("Controls", Icons.Rounded.TouchApp),
}

/** The watch as it looks now, and everything that can be set on it: Settings → Watch. */
@Composable
internal fun WatchLookSection(player: PlayerUiState, watch: WatchState, enabled: Boolean) {
    val looks = WearBridge.looks
    val state by looks.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(WatchTab.entries[runCatching { Runtime.getRuntime().exec(arrayOf("getprop", "debug.spicy.tab")).inputStream.bufferedReader().readText().trim().toInt() }.getOrDefault(0)]) }
    // Searching finds the settings of every group.
    if (LocalSettingsQuery.current.isNotBlank()) {
        WatchTab.entries.forEach { WatchTabRows(it, looks, state, player, enabled) }
        return
    }
    WatchPreview(state, player)
    Row(
        Modifier.fillMaxWidth().padding(top = SpicySpacing.S2, bottom = SpicySpacing.S5),
        horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (watch.watchOpen) SpicyColors.StatusSuccess else SpicyColors.TextTertiary, CircleShape))
        Text(
            listOf(watch.watch?.name?.substringBefore(" (")?.takeIf(String::isNotBlank) ?: "Your watch", WatchStatusText.title(watch)).joinToString("  ·  "),
            style = SpicyType.Body, color = SpicyColors.TextSecondary,
        )
    }
    WatchStatusText.lookNote(watch, state)?.let {
        Text(it, style = SpicyType.Caption, color = SpicyColors.StatusWarning, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = SpicySpacing.S5))
    }
    Tabs(tab) { tab = it }
    Column(Modifier.fillMaxWidth().padding(top = SpicySpacing.S4)) { WatchTabRows(tab, looks, state, player, enabled) }
}

@Composable
private fun WatchTabRows(tab: WatchTab, looks: WatchLooks, state: WatchLooks.State, player: PlayerUiState, enabled: Boolean) {
    val row = LookRows(looks, state, enabled)
    when (tab) {
        WatchTab.Text -> {
            Card {
                row.Pick(LookSettings.textSize, "Size", TextSize.entries, { it.label }) { size, color ->
                    Text("A", style = SpicyType.Body.copy(fontSize = (11 + size.ordinal * 3.5f).sp, fontWeight = FontWeight.Bold), color = color)
                }
                row.Pick(LookSettings.linesShown, "Lines on screen", LinesShown.entries, { (1 + it.beside * 2).toString() })
                row.Pick(LookSettings.lineSpacing, "Spacing", LineSpacing.entries, { it.label })
            }
            Card {
                val fonts = FontChoice.entries.filter { it != FontChoice.Phone || state.fontName != null && !state.fontTooBig }
                row.Pick(LookSettings.font, "Font", fonts, { if (it == FontChoice.Phone) state.fontName ?: it.label else it.label })
                row.Pick(LookSettings.alignment, "Alignment", LyricAlignment.entries, { it.label }) { alignment, color ->
                    Icon(
                        when (alignment) {
                            LyricAlignment.Start -> Icons.AutoMirrored.Rounded.FormatAlignLeft
                            LyricAlignment.Center -> Icons.Rounded.FormatAlignCenter
                            LyricAlignment.End -> Icons.AutoMirrored.Rounded.FormatAlignRight
                        },
                        contentDescription = null, tint = color, modifier = Modifier.size(20.dp),
                    )
                }
                row.Pick(LookSettings.lineWidth, "Width", LineWidth.entries, { it.label })
                row.Flip(LookSettings.followFontScale, "Follow the watch's font size")
            }
        }
        WatchTab.Motion -> {
            Card {
                row.Pick(LookSettings.effects, "Animations", EffectLevel.entries, { it.label })
                row.Pick(LookSettings.motionStyle, "Style", MotionStyle.entries, { it.label })
            }
            Card {
                row.Flip(LookSettings.glow, "Glow")
                row.Flip(LookSettings.fadePrevious, "Fade sung lines")
                row.Flip(LookSettings.interludeDots, "Dots in breaks")
                row.Flip(LookSettings.distanceBlur, "Distance blur")
            }
        }
        WatchTab.Words -> Card {
            row.Pick(LookSettings.romanizationMode, "Romanization", RomanizationMode.entries, { it.name })
            row.Pick(LookSettings.translationMode, "Translation", TranslationMode.entries, { it.name })
            row.Flip(LookSettings.backgroundVocals, "Background vocals")
        }
        WatchTab.Backdrop -> {
            Card {
                SettingRow(label = "Background", stacked = true, enabled = enabled, searchDescription = "Watch") {
                    BackgroundTiles(state.look[LookSettings.background], player, enabled) { looks.pick(LookSettings.background, it) }
                }
                row.Flip(LookSettings.motion, "Moving")
            }
            Card {
                row.Pick(LookSettings.backgroundDim, "Dim", BackgroundDim.entries, { it.label })
                row.Pick(LookSettings.accent, "Accent", AccentStyle.entries, { it.name })
            }
        }
        WatchTab.Controls -> {
            Card {
                SettingRow(label = "Lyrics delay", stacked = true, enabled = enabled) {
                    SpicyBipolarSlider(state.look[LookSettings.delayMs], LookSettings.DELAY_RANGE, 50, { looks.pick(LookSettings.delayMs, it) }, unit = "ms", enabled = enabled)
                }
                row.Flip(LookSettings.tapToSeek, "Tap a line to play from it")
                row.Flip(LookSettings.haptics, "Haptics")
                row.Flip(LookSettings.keepScreenOn, "Keep the screen on")
                row.Pick(LookSettings.powerMode, "Power", PowerMode.entries, { it.name })
            }
            Card {
                ToggleRow("Follow my phone's lyrics settings", state.follow, looks::setFollow, enabled = enabled, searchDescription = "Sync settings to the watch.")
                MatchRow(looks, enabled)
            }
        }
    }
}

/** A few rows that belong together. Steps aside while searching, which shows single rows. */
@Composable
internal fun Card(content: @Composable () -> Unit) {
    if (LocalSettingsQuery.current.isNotBlank()) return content()
    Column(
        Modifier.fillMaxWidth().padding(bottom = SpicySpacing.S4).outlinedCard(tinted = true).padding(SpicySpacing.S2),
        verticalArrangement = Arrangement.spacedBy(SpicySpacing.S1),
    ) { content() }
}

/** The groups, each a glyph over its name. */
@Composable
private fun Tabs(chosen: WatchTab, onPick: (WatchTab) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S1)) {
        WatchTab.entries.forEach { tab ->
            val on = tab == chosen
            val fill by animateColorAsState(if (on) SpicyColors.TintBgPressed else Color.Transparent, tween(SpicyMotion.FAST_MS), label = "tab")
            val ink = if (on) SpicyColors.TextPrimary else SpicyColors.TextSecondary
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(SpicyRadii.Lg))
                    .background(fill)
                    .selectable(on, role = Role.Tab) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(tab)
                    }
                    .padding(vertical = SpicySpacing.S3),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(tab.icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
                Text(tab.label, style = SpicyType.Footnote.copy(fontWeight = FontWeight.Medium), color = ink, maxLines = 1)
            }
        }
    }
}

/** The rows of one group: each shows what the watch has and sets it there. */
private class LookRows(private val looks: WatchLooks, private val state: WatchLooks.State, private val enabled: Boolean) {
    @Composable
    fun <T : Any> Pick(setting: LookSetting<T>, label: String, options: List<T>, name: (T) -> String, face: (@Composable (T, Color) -> Unit)? = null) =
        SettingRow(label = label, stacked = true, enabled = enabled, searchDescription = "Watch") {
            Segments(options, state.look[setting], name, enabled, face) { looks.pick(setting, it) }
        }

    @Composable
    fun Flip(setting: LookSetting<Boolean>, label: String) =
        ToggleRow(label, state.look[setting], { looks.pick(setting, it) }, enabled = enabled, searchDescription = "Watch")
}

/** A few choices side by side, the chosen one lit: one tap, and the preview above shows what it did. [face] draws a choice in place of its [name]. */
@Composable
private fun <T : Any> Segments(
    options: List<T>,
    chosen: T,
    name: (T) -> String,
    enabled: Boolean,
    face: (@Composable (T, Color) -> Unit)?,
    onPick: (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(SpicyRadii.Lg)).background(SpicyColors.TintBg).padding(4.dp).selectableGroup()) {
        options.forEach { option ->
            val on = option == chosen
            val fill by animateColorAsState(if (on) SpicyColors.Accent else Color.Transparent, tween(SpicyMotion.FAST_MS), label = "segment")
            val ink = if (on) SpicyColors.TextOnFill else SpicyColors.TextSecondary
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(SpicyRadii.Md))
                    .background(fill)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (!on) onPick(option)
                    }
                    .then(if (face != null) Modifier.semantics { contentDescription = name(option) } else Modifier)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (face != null) face(option, ink)
                else Text(name(option), style = SpicyType.Caption.copy(fontWeight = FontWeight.Medium), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The backgrounds as they look, rather than by name alone. */
@Composable
private fun BackgroundTiles(chosen: BackgroundStyle, player: PlayerUiState, enabled: Boolean, onPick: (BackgroundStyle) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val cover = remember(player.artwork) { player.artwork?.asImageBitmap() }
    val shape = RoundedCornerShape(SpicyRadii.Lg)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S3)) {
        BackgroundStyle.entries.forEach { style ->
            val on = style == chosen
            Column(
                Modifier.weight(1f).selectable(on, remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.RadioButton) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (!on) onPick(style)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SpicySpacing.S2),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .border(2.dp, if (on) SpicyColors.Accent else Color.Transparent, shape)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(SpicyRadii.Md))
                        .background(Color.Black)
                        .border(1.dp, SpicyColors.Hairline, RoundedCornerShape(SpicyRadii.Md)),
                ) {
                    when (style) {
                        BackgroundStyle.Kawarp -> Canvas(Modifier.fillMaxSize()) { drawFlowing() }
                        BackgroundStyle.Cover -> cover?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            ?: Icon(Icons.Rounded.Album, contentDescription = null, tint = SpicyColors.TextSecondary, modifier = Modifier.align(Alignment.Center).size(26.dp))
                        BackgroundStyle.Song -> Box(Modifier.fillMaxSize().background(COLOURS))
                        BackgroundStyle.Black -> Unit
                    }
                }
                Text(
                    listOf("Flowing", "Cover", "Colours", "Black")[style.ordinal],
                    style = SpicyType.Footnote.copy(fontWeight = FontWeight.Medium),
                    color = if (on) SpicyColors.TextPrimary else SpicyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Soft pools of colour running into each other, as the moving background looks standing still. */
private fun DrawScope.drawFlowing() {
    drawRect(Color(0xFF2A1458))
    fun pool(color: Color, x: Float, y: Float, reach: Float) = drawRect(
        Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.minDimension * reach),
    )
    pool(Color(0xFFD9508F), 0.15f, 0.2f, 0.75f)
    pool(Color(0xFF3F6FE0), 0.95f, 0.35f, 0.7f)
    pool(Color(0xFFE8924A), 0.5f, 1.05f, 0.65f)
}

private val COLOURS = Brush.verticalGradient(listOf(Color(0xFF6D4BC4), Color(0xFF1D1238)))

@Composable
private fun MatchRow(looks: WatchLooks, enabled: Boolean) {
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(done) {
        if (done) {
            delay(2_000)
            done = false
        }
    }
    SettingRow(label = "Match my phone again", enabled = enabled, searchDescription = "Reset the watch") {
        SpicyButton(if (done) "Done" else "Reset", onClick = { looks.matchPhone(); done = true }, enabled = enabled && !done)
    }
}

/** A watch with the lyrics running on it, set as they are on the real one: the song that's on, or a sample. */
@Composable
private fun WatchPreview(state: WatchLooks.State, player: PlayerUiState) {
    val look = state.look
    val lines = remember(player.lyrics) { previewLines((player.lyrics as? LyricsState.Ready)?.lines) }
    val context = LocalContext.current
    val font = when (look[LookSettings.font]) {
        FontChoice.Bundled -> LyricsLayoutCalculator.bundledFontFamily
        FontChoice.System -> FontFamily.Default
        FontChoice.Phone -> remember(state.fontFile) { LyricsFontFile.family(context, state.fontFile) } ?: LyricsLayoutCalculator.bundledFontFamily
    }
    val background = look[LookSettings.background]
    val metal = SpicyColors.TextSecondary
    Box(Modifier.fillMaxWidth().height((PREVIEW_DP + CASE_DP * 2 + STRAP_DP * 2).dp).padding(bottom = SpicySpacing.S2), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) { drawWatch(metal) }
        Box(
            Modifier
                .size(PREVIEW_DP.dp)
                .clip(CircleShape)
                .background(Color.Black)
                .clearAndSetSemantics { contentDescription = "Preview of the lyrics on the watch" },
            contentAlignment = Alignment.Center,
        ) {
            if (background != BackgroundStyle.Black) SpicySessionBackground(
                artwork = player.artwork,
                artworkUri = player.artworkUri,
                isPlaying = player.isPlaying,
                hasSession = player.sourcePackage != null,
                modifier = Modifier.fillMaxSize(),
                type = when (background) {
                    BackgroundStyle.Kawarp -> BackgroundType.Default
                    BackgroundStyle.Cover -> BackgroundType.CoverArt
                    else -> BackgroundType.Color
                },
                animate = look[LookSettings.motion],
                blurDp = if (background == BackgroundStyle.Kawarp) DEFAULT_DYNAMIC_BLUR else 8,
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = look[LookSettings.backgroundDim].alpha)))
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
            // The watch leaves its font scale out of the lyrics unless it's told to follow it.
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
                PreviewLines(look, lines, font)
            }
        }
    }
}

/** The watch round the screen: strap, case and the two buttons on its side. */
private fun DrawScope.drawWatch(metal: Color) {
    val centre = Offset(size.width / 2f, size.height / 2f)
    val case = (PREVIEW_DP / 2f + CASE_DP).dp.toPx()
    val strap = Size(PREVIEW_DP.dp.toPx() * 0.62f, size.height)
    drawRoundRect(
        Brush.verticalGradient(0f to Color.Transparent, 0.16f to metal.copy(alpha = 0.16f), 0.84f to metal.copy(alpha = 0.16f), 1f to Color.Transparent),
        topLeft = Offset(centre.x - strap.width / 2f, 0f), size = strap, cornerRadius = CornerRadius(14.dp.toPx()),
    )
    for (degrees in floatArrayOf(-30f, 30f)) rotate(degrees, centre) {
        val button = Size(6.dp.toPx(), 26.dp.toPx())
        drawRoundRect(metal.copy(alpha = 0.55f), Offset(centre.x + case - 2.dp.toPx(), centre.y - button.height / 2f), button, CornerRadius(3.dp.toPx()))
    }
    drawCircle(Color(0xFF17131F), case, centre)
    drawCircle(
        Brush.linearGradient(listOf(metal.copy(alpha = 0.75f), metal.copy(alpha = 0.2f), metal.copy(alpha = 0.5f)), centre - Offset(case, case), centre + Offset(case, case)),
        case - 1.dp.toPx(), centre, style = Stroke(2.dp.toPx()),
    )
}

@Composable
private fun PreviewLines(look: WatchLook, lines: List<TimedLine>, font: FontFamily) {
    // The lines are sung in turn. Held still where the phone removes animations.
    val moving = LocalUiAnimations.current
    var sungLine by remember(lines) { mutableIntStateOf(lines.size / 2) }
    val sweep = remember(lines) { Animatable(0.5f) }
    LaunchedEffect(lines, moving) {
        if (!moving) return@LaunchedEffect
        while (true) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(LINE_MS, easing = LinearEasing))
            sungLine = (sungLine + 1) % lines.size
        }
    }
    val beside = look[LookSettings.linesShown].beside
    val size = PREVIEW_DP * LookMetrics.textShare(look)
    val gapEm = if (look[LookSettings.motionStyle] == MotionStyle.Spring) BloomMotion.SPRING_GAP_EM else BloomMotion.GAP_EM
    val (across, textAlign) = when (look[LookSettings.alignment]) {
        LyricAlignment.Start -> Alignment.Start to TextAlign.Start
        LyricAlignment.Center -> Alignment.CenterHorizontally to TextAlign.Center
        LyricAlignment.End -> Alignment.End to TextAlign.End
    }
    val fade = if (!moving) 0 else if (look[LookSettings.effects] == EffectLevel.None) 200 else 420
    AnimatedContent(
        sungLine,
        transitionSpec = {
            if (look[LookSettings.effects] == EffectLevel.None) fadeIn(tween(fade)) togetherWith fadeOut(tween(fade))
            else (fadeIn(tween(fade)) + slideInVertically(tween(fade)) { it / 5 }) togetherWith (fadeOut(tween(fade / 2)) + slideOutVertically(tween(fade)) { -it / 5 })
        },
        contentAlignment = Alignment.Center,
        label = "sung line",
    ) { sung ->
        Column(
            Modifier.requiredWidth((PREVIEW_DP * minOf(LookMetrics.columnShare(look[LookSettings.linesShown], look[LookSettings.lineWidth]), MAX_COLUMN_SHARE)).dp),
            horizontalAlignment = across,
            verticalArrangement = Arrangement.spacedBy((size * gapEm * look[LookSettings.lineSpacing].scale).dp, Alignment.CenterVertically),
        ) {
            for (i in (sung - beside)..(sung + beside)) {
                val line = lines[Math.floorMod(i, lines.size)]
                val active = i == sung
                val scale = if (active) 1f else LookMetrics.NEIGHBOUR_SCALE
                val style = TextStyle(
                    fontFamily = font, fontWeight = FontWeight.Bold, textAlign = textAlign,
                    fontSize = with(LocalDensity.current) { (size * scale).dp.toSp() },
                    lineHeight = with(LocalDensity.current) { (size * scale * 1.14f).dp.toSp() },
                )
                val text = remember(line, look) { shownText(line, look) }
                // Only a change in how many letters are lit redraws the text.
                val lit by remember(text, active) { derivedStateOf { if (active && sung == sungLine) (text.length * sweep.value * 1.15f).toInt().coerceAtMost(text.length) else 0 } }
                Column(horizontalAlignment = across) {
                    Text(litText(text, lit, active), style = style, maxLines = if (active) 2 else 1, overflow = TextOverflow.Ellipsis)
                    val under = style.copy(fontSize = style.fontSize * LookMetrics.UNDER_SCALE, lineHeight = style.lineHeight * LookMetrics.UNDER_SCALE, fontWeight = FontWeight.Medium)
                    underLines(line, look).forEach {
                        Text(it, style = under, color = Color.White.copy(alpha = if (active) 0.8f else UNSUNG * LookMetrics.NEIGHBOUR_FADE), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun romanized(line: TimedLine): String? = line.words.takeIf { words -> words.any { !it.romanized.isNullOrBlank() } }?.let { joined(it) { word -> word.romanized ?: word.text } }

private fun joined(words: List<TimedWord>, text: (TimedWord) -> String): String = buildString {
    words.forEach { word ->
        if (isNotEmpty() && !word.attached) append(' ')
        append(text(word))
    }
}

/** The line's words as the watch sets them. */
private fun shownText(line: TimedLine, look: WatchLook): String =
    line.translation?.takeIf { it.isNotBlank() && look[LookSettings.translationMode] == TranslationMode.Replace }
        ?: romanized(line)?.takeIf { look[LookSettings.romanizationMode] == RomanizationMode.Replace }
        ?: joined(line.words) { it.text }

private fun litText(text: String, lit: Int, active: Boolean) = buildAnnotatedString {
    withStyle(SpanStyle(Color.White)) { append(text.take(lit)) }
    withStyle(SpanStyle(Color.White.copy(alpha = if (active) UNSUNG else UNSUNG * LookMetrics.NEIGHBOUR_FADE))) { append(text.drop(lit)) }
}

private fun underLines(line: TimedLine, look: WatchLook): List<String> = listOfNotNull(
    romanized(line)?.takeIf { look[LookSettings.romanizationMode] == RomanizationMode.Under },
    line.translation?.takeIf { it.isNotBlank() && look[LookSettings.translationMode] == TranslationMode.Under },
)

/** Five lines from the middle of the song, or a sample with a pronunciation and a translation to place. */
private fun previewLines(lines: List<TimedLine>?): List<TimedLine> {
    val sung = lines.orEmpty().filter { it.role == LineRole.LEAD && it.words.isNotEmpty() }
    if (sung.size < 5) return SAMPLE_LINES
    return sung.drop(sung.size / 2 - 2).take(5)
}

private fun sample(text: String, romanized: String, translation: String) =
    TimedLine(0L, 0L, listOf(TimedWord(text, 0L, 0L, attached = false, romanized = romanized)), translation = translation)

private val SAMPLE_LINES = listOf(
    sample("空を見上げて", "sora wo miagete", "Looking up at the sky"),
    sample("星が見えるよ", "hoshi ga mieru yo", "I can see the stars"),
    sample("ここにいるよ", "koko ni iru yo", "I'm right here"),
    sample("また明日ね", "mata ashita ne", "See you tomorrow"),
    sample("おやすみ", "oyasumi", "Good night"),
)

/** About a 44 mm watch's size on the phone's screen. */
private const val PREVIEW_DP = 236f
/** The column stays this far inside the circle, as on the watch. */
private const val MAX_COLUMN_SHARE = 0.85f
private const val UNSUNG = 0.42f
/** The case round the screen, and how far the strap reaches past it. */
private const val CASE_DP = 9f
private const val STRAP_DP = 14f
/** How long the preview sings a line. */
private const val LINE_MS = 2_600
