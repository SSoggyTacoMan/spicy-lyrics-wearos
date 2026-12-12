package com.tx24.spicyplayer.wear.ui

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.tx24.spicyplayer.wear.BuildConfig
import com.tx24.spicyplayer.wear.anim.AnimStyle
import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion
import com.tx24.spicyplayer.wear.anim.Motion
import com.tx24.spicyplayer.wear.anim.RotaryDetent
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.proto.WearCommandType
import com.tx24.spicyplayer.wear.proto.WearStatus
import com.tx24.spicyplayer.wear.proto.WearSyncType
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.proto.displayText
import com.tx24.spicyplayer.wear.settings.EffectLevel
import com.tx24.spicyplayer.wear.settings.FontChoice
import com.tx24.spicyplayer.wear.settings.LinesShown
import com.tx24.spicyplayer.wear.settings.MotionStyle
import com.tx24.spicyplayer.wear.settings.RomanizationMode
import com.tx24.spicyplayer.wear.settings.TranslationMode
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.background.SongBackdrop
import com.tx24.spicyplayer.wear.ui.lyrics.LyricsCanvas
import com.tx24.spicyplayer.wear.ui.lyrics.StaticLyrics
import com.tx24.spicyplayer.wear.ui.lyrics.LyricsFrame
import com.tx24.spicyplayer.wear.ui.lyrics.LyricsLayout
import com.tx24.spicyplayer.wear.ui.lyrics.activeRow
import com.tx24.spicyplayer.wear.ui.lyrics.focusFor
import com.tx24.spicyplayer.wear.ui.lyrics.lineTextAt
import com.tx24.spicyplayer.wear.ui.settings.SettingsScreen
import com.tx24.spicyplayer.wear.ui.theme.Glyphs
import com.tx24.spicyplayer.wear.ui.theme.LocalAccent
import com.tx24.spicyplayer.wear.ui.theme.LocalWatchMetrics
import com.tx24.spicyplayer.wear.ui.theme.WatchMetrics
import com.tx24.spicyplayer.wear.ui.theme.LyricsFont
import com.tx24.spicyplayer.wear.ui.theme.WearColors
import com.tx24.spicyplayer.wear.ui.theme.appAccent
import com.tx24.spicyplayer.wear.ui.theme.watchMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The watch's app: the lyrics with the transport a tap away, and the settings behind a long
 * press — both in this one activity, so opening the settings doesn't tell the phone the watch
 * has gone.
 */
@Composable
internal fun WearApp(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    onDismiss: () -> Unit = {},
) {
    val metrics = watchMetrics()
    // The song's colour melts into the next song's rather than switching in a frame.
    val accent by animateColorAsState(
        appAccent(state.track?.colors.orEmpty(), settings.accent),
        tween(600), label = "accent",
    )
    CompositionLocalProvider(
        LocalAccent provides accent,
        LocalWatchMetrics provides metrics,
    ) {
        val nav = rememberSwipeDismissableNavController()
        SwipeDismissableNavHost(navController = nav, startDestination = "lyrics") {
            composable("lyrics") {
                LyricsScreen(state, repository, settings, ambient, onOpenSettings = {
                    nav.navigate("settings")
                }, onDismiss = onDismiss)
            }
            composable("settings") {
                SettingsScreen(settings, state, repository) {
                    nav.popBackStack()
                }
            }
        }
    }
}

/** The lyrics page and the song page, with the app's one frame clock. */
@Composable
private fun LyricsScreen(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val metrics = LocalWatchMetrics.current
    val density = LocalDensity.current
    var controls by remember { mutableStateOf(false) }
    val timeline = remember(state.lyrics, settings.backgroundVocals) {
        state.lyrics?.let { WearTimeline(it) }
    }
    val showsLyrics = timeline != null && state.lyricsMatch && timeline.rows.isNotEmpty() && timeline.synced
    // Lyrics with no timing get a plain scrolling page instead of the synced screen.
    val staticPage = timeline != null && state.lyricsMatch && timeline.rows.isNotEmpty() && !timeline.synced
    val fontSize = remember(settings.textSize, metrics.diameterDp, settings.linesShown) {
        lyricFontSize(settings, metrics, density)
    }
    val motion = settings.effects.toMotion()
    val animStyle = settings.motionStyle.toAnimStyle()
    val frame = remember(settings.motionStyle) { LyricsFrame(animStyle) }
    val widthPx = lyricColumnPx(metrics, settings, density)
    val measurer = rememberTextMeasurer(cacheSize = 256)
    // Measured off the main thread: every line and word at once used to freeze a song change.
    var layout by remember { mutableStateOf<LyricsLayout?>(null) }
    LaunchedEffect(timeline, state.lyrics?.key, fontSize, settings.alignment, settings.lineSpacing, settings.interludeDots, settings.romanizationMode, settings.translationMode, settings.backgroundVocals, widthPx, animStyle, settings.font) {
        // No lyrics yet (no phone, demo not started): nothing to measure, and no layout to draw.
        // The static page reads the timeline's own text, so its words are never measured either.
        val tl = timeline
        if (tl == null || !tl.synced) {
            layout = null
            return@LaunchedEffect
        }
        val built = withContext(Dispatchers.Default) {
            lyricsLayout(tl, measurer, widthPx, fontSize, settings, density, animStyle)
        }
        // The hand's scroll can't leave the song: bounded by the first and last rows' focus.
        frame.manual.min = focusFor(built, 0)
        frame.manual.max = focusFor(built, built.rows.lastIndex.coerceAtLeast(0))
        frame.openOn(built, currentPosition(repository, settings))
        layout = built
    }
    // The one frame clock: while the screen is up and not quiet it ticks every frame, stepping the
    // lyrics, the background (throttled to 24 fps) and the transport's ring with it. Paused and
    // settled, it sleeps and only checks whether anything moved.
    val clock = remember { LyricsClock() }
    // The static page has no sung line: announce the whole song as text instead.
    LaunchedEffect(timeline, settings.translationMode, settings.romanizationMode) {
        clock.resetFor(timeline, settings.translationMode, settings.romanizationMode)
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(repository, settings, ambient, frame, layout, controls) {
        runLyricsFrames(clock, repository, settings, ambient, staticPage, frame, layout, controls, motion, haptic, state.clock?.playing == true)
    }
    // The transport closes itself after nine seconds idle; a touch on it restarts the clock.
    var lastInteractMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controls) {
        if (!controls) return@LaunchedEffect
        lastInteractMs = SystemClock.elapsedRealtime()
        while (true) {
            delay(1_000)
            if (SystemClock.elapsedRealtime() - lastInteractMs > 9_000) {
                controls = false
                break
            }
        }
    }
    // The transport melts in over the lyrics rather than appearing in a frame.
    val open by animateFloatAsState(
        if (controls) 1f else 0f,
        spring(dampingRatio = 0.8f, stiffness = 300f), label = "transport",
    )
    val lyricAlpha by animateFloatAsState(if (controls) 0f else 1f, tween(180), label = "lyrics")
    // Read as a provider, not a value: a position that changes every frame must not recompose the page.
    val positionProvider = remember(repository, settings) { { currentPosition(repository, settings) } }

    AppScaffold(timeText = {}) {
        val pager = rememberPagerState(pageCount = { 2 })
        val scope = rememberCoroutineScope()
        // On the song page the crown turns the phone's volume, one step per detent.
        val volumeDetent = remember { RotaryDetent() }
        // No page dots: they'd sit on the last line of the lyrics.
        HorizontalPagerScaffold(pagerState = pager, pageIndicator = null) {
            HorizontalPager(
                state = pager,
                flingBehavior = PagerDefaults.snapFlingBehavior(state = pager),
                rotaryScrollableBehavior = null,
                modifier = Modifier
                    .fillMaxSize()
                    .onRotaryScrollEvent { event ->
                        if (pager.currentPage != 1) return@onRotaryScrollEvent false
                        val steps = volumeDetent.add(event.verticalScrollPixels)
                        if (steps != 0) turnVolume(steps, repository, settings.haptics, haptic)
                        steps != 0
                    },
            ) { page ->
                when (page) {
                    0 -> LyricsPage(
                        state, repository, settings, ambient, frame, layout, timeline, showsLyrics, staticPage,
                        fontSize, positionProvider, { clock.backdropNs.longValue }, clock.secVersion.longValue,
                        clock.sungLine.value,
                        controls, open, lyricAlpha,
                        rotaryActive = { pager.currentPage == 0 },
                        onControls = { controls = it },
                        onInteract = { lastInteractMs = SystemClock.elapsedRealtime() },
                        onOpenSettings = onOpenSettings,
                        onDismiss = onDismiss,
                    )
                    else -> SongPage(
                        state, repository, settings, ambient, frame, { clock.backdropNs.longValue }, clock.secVersion.longValue,
                        onDone = { scope.launch { pager.animateScrollToPage(0) } },
                        onSettings = onOpenSettings,
                    )
                }
            }
        }
    }
}

/** The frame loop's state: what it writes and the page reads, kept out of the composable's body. */
private class LyricsClock {
    val backdropNs = mutableLongStateOf(0L)
    val secVersion = mutableLongStateOf(0L)
    val sungLine = mutableStateOf("")
    var lastSec = -1L
    var lastBackdropNs = 0L
    var sungRow = -2

    /** The static page announces the whole song as text; synced lyrics announce the line being sung. */
    fun resetFor(timeline: WearTimeline?, translationMode: TranslationMode, romanizationMode: RomanizationMode) {
        sungRow = -2
        sungLine.value = if (timeline != null && !timeline.synced) {
            timeline.rows.filterIsInstance<WearTimeline.Vocal>().joinToString(separator = "\n") { v ->
                // The same text the static page draws, translation and romanization included when they replace.
                v.lead.displayText(
                    replaceTranslation = translationMode == TranslationMode.Replace,
                    replaceRomanization = romanizationMode == RomanizationMode.Replace,
                )
            }
        } else ""
    }

    /** Updates the sung line only when [row] changes, so the loop doesn't rebuild the text every frame. Returns whether it changed. */
    fun sing(layout: LyricsLayout, row: Int): Boolean {
        if (row == sungRow) return false
        sungRow = row
        sungLine.value = lineTextAt(layout, row)
        return true
    }

    /** Bumps the seconds version when the clock's second changes, so the transport redraws once a second. */
    fun second(positionMs: Long) {
        val sec = positionMs / 1_000L
        if (sec != lastSec) {
            lastSec = sec
            secVersion.longValue = sec
        }
    }
}

/** One loop of the lyrics frames: ambient steps slowly, static lyrics move only the backdrop, synced lyrics tick every frame. */
private suspend fun runLyricsFrames(
    clock: LyricsClock,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    staticPage: Boolean,
    frame: LyricsFrame,
    layout: LyricsLayout?,
    controls: Boolean,
    motion: Motion,
    haptic: HapticFeedback,
    playing: Boolean,
) {
    while (true) {
        val l = layout
        when {
            ambient -> ambientStep(clock, repository, settings, frame, l)
            // No words to step (static lyrics, or no lyrics at all): the backdrop alone moves.
            staticPage || l == null -> backdropStep(clock, repository, settings)
            frame.quiet && !controls -> {
                delay(80)
                frame.wakeIfMoved(currentPosition(repository, settings))
            }
            else -> withFrameNanos { nanos ->
                frameStep(clock, repository, settings, frame, l, controls, motion, haptic, playing, nanos)
            }
        }
    }
}

private suspend fun ambientStep(
    clock: LyricsClock,
    repository: WatchRepository,
    settings: WearSettings,
    frame: LyricsFrame,
    layout: LyricsLayout?,
) {
    delay(AMBIENT_STEP_MS)
    if (layout != null) clock.sing(layout, activeRow(layout, frame.poses, currentPosition(repository, settings)))
}

/** The backdrop moves at its own rate with the motion setting on; the clock's seconds still tick over. */
private suspend fun backdropStep(clock: LyricsClock, repository: WatchRepository, settings: WearSettings) {
    if (settings.motion) {
        delay(BACKGROUND_FRAME_MS)
        clock.backdropNs.longValue = System.nanoTime()
    } else {
        delay(200)
    }
    clock.second(currentPosition(repository, settings))
}

private fun frameStep(
    clock: LyricsClock,
    repository: WatchRepository,
    settings: WearSettings,
    frame: LyricsFrame,
    layout: LyricsLayout,
    controls: Boolean,
    motion: Motion,
    haptic: HapticFeedback,
    playing: Boolean,
    nanos: Long,
) {
    val position = currentPosition(repository, settings)
    if (controls) {
        // The transport covers the lyrics: tick the chrome clock only.
        frame.tickChrome(nanos / 1_000_000)
    } else {
        val snapped = frame.tick(layout, position, nanos / 1_000_000, motion, settings.fadePrevious)
        val row = activeRow(layout, frame.poses, position)
        // A soft tick as each line is reached while playing, so the lyrics' pace is felt as well as seen.
        if (clock.sing(layout, row) && settings.haptics && row >= 0 && playing) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        if (snapped >= 0 && settings.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    // The backdrop moves at its own 24 fps, and not at all when the motion setting is off, where
    // every redraw would draw the same still picture.
    if (settings.motion && nanos - clock.lastBackdropNs >= BACKGROUND_FRAME_NS) {
        clock.lastBackdropNs = nanos
        clock.backdropNs.longValue = nanos
    }
    clock.second(position)
}

/** The crown turns the phone's volume, one step per detent. */
private fun turnVolume(steps: Int, repository: WatchRepository, haptics: Boolean, haptic: HapticFeedback) {
    repeat(kotlin.math.abs(steps)) {
        if (haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        repository.command(if (steps > 0) WearCommandType.VOLUME_UP else WearCommandType.VOLUME_DOWN)
    }
}

private fun lyricFontSize(settings: WearSettings, metrics: WatchMetrics, density: Density): TextUnit {
    // One line on its own can take the screen; three lines share it. The size comes from the
    // screen's dp, converted with the font scale left out so a large system font can't blow the
    // lyrics up.
    val focus = settings.linesShown == LinesShown.One
    val share = if (focus) 0.118f else 0.086f
    val px = metrics.diameterDp * share * settings.textSize.scale * density.density
    return with(Density(density.density, fontScale = 1f)) { px.toSp() }
}

/** The lyric column's width comes from the screen, not a fixed dp, and never outgrows the circle. */
private fun lyricColumnPx(metrics: WatchMetrics, settings: WearSettings, density: Density): Int {
    val wide = if (settings.linesShown.beside == 0) 1.06f else 1f
    val columnDp = min(
        metrics.contentWidthDp * settings.lineWidth.scale * wide,
        (metrics.diameterDp - 34).coerceAtLeast(118).toFloat(),
    )
    return with(density) { columnDp.dp.toPx() }.toInt()
}

private fun lyricsLayout(
    tl: WearTimeline,
    measurer: TextMeasurer,
    widthPx: Int,
    fontSize: TextUnit,
    settings: WearSettings,
    density: Density,
    animStyle: AnimStyle,
): LyricsLayout = LyricsLayout(
    timeline = tl,
    measurer = measurer,
    columnPx = widthPx,
    fontSize = fontSize,
    romanization = settings.romanizationMode,
    translation = settings.translationMode,
    backgroundVocals = settings.backgroundVocals,
    alignment = settings.alignment,
    density = density,
    lineSpacing = settings.lineSpacing,
    // Spring packs its lines a quarter tighter than Bloom, as the phone's layout does.
    gapEm = if (animStyle == AnimStyle.Spring) BloomMotion.SPRING_GAP_EM else BloomMotion.GAP_EM,
    fontFamily = when (settings.font) {
        FontChoice.Bundled -> LyricsFont
        FontChoice.System -> FontFamily.Default
    },
    interludeDots = settings.interludeDots,
)

private fun EffectLevel.toMotion(): Motion = when (this) {
    EffectLevel.Full -> Motion.Full
    EffectLevel.Lite -> Motion.Lite
    EffectLevel.None -> Motion.None
}

private fun MotionStyle.toAnimStyle(): AnimStyle = when (this) {
    MotionStyle.Bloom -> AnimStyle.Bloom
    MotionStyle.Spring -> AnimStyle.Spring
}

@Composable
private fun LyricsPage(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    frame: LyricsFrame,
    layout: LyricsLayout?,
    timeline: WearTimeline?,
    showsLyrics: Boolean,
    staticPage: Boolean,
    fontSize: TextUnit,
    positionProvider: () -> Long,
    backdropNs: () -> Long,
    secVersion: Long,
    /** The line being sung, read out by TalkBack (the whole song for static lyrics). */
    description: String,
    controls: Boolean,
    open: Float,
    lyricAlpha: Float,
    rotaryActive: () -> Boolean,
    onControls: (Boolean) -> Unit,
    /** A touch on the transport restarts its nine-second auto-close. */
    onInteract: () -> Unit,
    onOpenSettings: () -> Unit,
    /** A sideways swipe on the first page leaves the app. */
    onDismiss: () -> Unit,
) {
    val metrics = LocalWatchMetrics.current
    val dismissPx = with(LocalDensity.current) { DISMISS_SWIPE_DP.dp.toPx() }
    // "Ask the phone again" says it's asking for a few seconds, instead of silence.
    var askNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(askNote) {
        if (askNote != null) {
            delay(5_000)
            askNote = null
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(WearColors.Background)
            // The canvas draws the words, so the screen reader gets the sung line as text.
            .semantics { contentDescription = description }
            .pointerInput(showsLyrics, staticPage, onOpenSettings) {
                detectTapGestures(
                    onTap = { if (showsLyrics || staticPage) onControls(!controls) },
                    onLongPress = { onOpenSettings() },
                )
            }
            // A rightward swipe on the first page goes nowhere in the pager (leftward is the
            // song page), so it can leave the app instead. Vertical drags stay with the lyrics
            // (browsing) and the static page (scrolling), and an open transport owns its swipes.
            .pointerInput(showsLyrics, staticPage, controls, ambient, onDismiss, dismissPx) {
                if (showsLyrics && !staticPage && !controls && !ambient) {
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, drag ->
                            dragX += drag
                            change.consume()
                        },
                        onDragEnd = {
                            if (dragX > dismissPx) onDismiss()
                        },
                        onDragCancel = { dragX = 0f },
                    )
                }
            },
    ) {
        if (!ambient) ScreenBackdrop(state, settings, backdropNs)
        when {
            showsLyrics && timeline != null && layout != null && ambient ->
                AmbientLine(timeline, positionProvider(), metrics, settings)
            ambient && staticPage && timeline != null ->
                AmbientLine(timeline, positionProvider(), metrics, settings)
            showsLyrics && timeline != null && layout != null -> LyricsCanvas(
                layout = layout,
                timeline = timeline,
                fontSize = fontSize,
                accent = LocalAccent.current,
                effectLevel = settings.effects,
                motionStyle = settings.motionStyle,
                alignment = settings.alignment,
                lineSpacing = settings.lineSpacing,
                lineWidth = settings.lineWidth,
                linesShown = settings.linesShown,
                interludeDots = settings.interludeDots,
                romanization = settings.romanizationMode,
                translation = settings.translationMode,
                backgroundVocals = settings.backgroundVocals,
                glow = settings.glow,
                distanceBlur = settings.distanceBlur,
                fadePrevious = settings.fadePrevious,
                frame = frame,
                positionProvider = positionProvider,
                visible = lyricAlpha > 0.01f,
                tapToSeek = settings.tapToSeek,
                onSeek = { target -> if (settings.tapToSeek) repository.seekTo(target) },
                onTap = { onControls(true) },
                onLongPress = onOpenSettings,
                rotaryActive = rotaryActive,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = lyricAlpha },
            )
            !ambient && staticPage && timeline != null -> StaticLyrics(
                timeline = timeline,
                fontSize = fontSize,
                alignment = settings.alignment,
                lineSpacing = settings.lineSpacing,
                romanization = settings.romanizationMode,
                translation = settings.translationMode,
                backgroundVocals = settings.backgroundVocals,
                accent = LocalAccent.current,
                diameterDp = metrics.diameterDp,
                fontFamily = when (settings.font) {
                    FontChoice.Bundled -> LyricsFont
                    FontChoice.System -> FontFamily.Default
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = lyricAlpha },
            )
            else -> Notice(
                state, ambient, metrics, askNote,
                onAsk = {
                    askNote = if (state.connected) "Asking the phone…" else "Looking for the phone…"
                    repository.askForState()
                },
                onDemo = if (BuildConfig.DEMO) ({ repository.startDemo() }) else null,
                onDemoStatic = if (BuildConfig.DEMO) ({ repository.startDemo(static = true) }) else null,
            )
        }
        if (!ambient) {
            if (controls || open > 0.01f) {
                Player(
                    state = state,
                    repository = repository,
                    settings = settings,
                    metrics = metrics,
                    frame = frame,
                    overlay = true,
                    open = open,
                    haptics = settings.haptics,
                    secVersion = secVersion,
                    onDone = { onControls(false) },
                    onInteract = onInteract,
                    onSettings = onOpenSettings,
                )
            } else {
                TimeText(modifier = Modifier.align(Alignment.TopCenter))
                if (state.track != null && state.clock?.playing == false) {
                    Icon(
                        Glyphs.Pause,
                        contentDescription = "Paused",
                        tint = WearColors.TextFaint,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = metrics.safeTopDp.dp * 1.15f, end = metrics.diameterDp.dp * 0.13f)
                            .size(11.dp),
                    )
                }
                // A failed command says so, briefly, instead of failing silently.
                val error = state.commandError
                LaunchedEffect(error) {
                    if (error != null) {
                        delay(4_000)
                        repository.clearCommandError()
                    }
                }
                if (error != null) {
                    Text(
                        text = error,
                        color = WearColors.TextDim,
                        style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/** The line being sung, plain white on black, for ambient mode. */
@Composable
private fun AmbientLine(
    timeline: WearTimeline,
    positionMs: Long,
    metrics: com.tx24.spicyplayer.wear.ui.theme.WatchMetrics,
    settings: WearSettings,
) {
    // Lyrics with no timing have no line being sung: ambient shows the song's first line.
    val row = if (timeline.synced) {
        timeline.rows.getOrNull(timeline.activeIndex(positionMs)) as? WearTimeline.Vocal
    } else {
        timeline.rows.filterIsInstance<WearTimeline.Vocal>().firstOrNull()
    }
    // The same text the lyrics screen draws, translation included when it replaces.
    val text = row?.lead?.displayText(
        replaceTranslation = settings.translationMode == TranslationMode.Replace,
        replaceRomanization = settings.romanizationMode == RomanizationMode.Replace,
    ).orEmpty()
    Column(
        Modifier.fillMaxSize().padding(horizontal = metrics.diameterDp.dp * 0.105f),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text.ifEmpty { "Spicy Lyrics" },
            color = Color.White,
            fontFamily = LyricsFont,
            fontSize = metrics.ambientSp.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            lineHeight = metrics.ambientSp.sp * 1.14f,
        )
    }
}

/** The song page: cover, names, transport and where it is. */
@Composable
private fun SongPage(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    frame: LyricsFrame,
    backdropNs: () -> Long,
    secVersion: Long,
    onDone: () -> Unit,
    onSettings: () -> Unit,
) {
    val metrics = LocalWatchMetrics.current
    Box(Modifier.fillMaxSize().background(WearColors.Background)) {
        if (!ambient) ScreenBackdrop(state, settings, backdropNs)
        Player(
            state = state,
            repository = repository,
            settings = settings,
            metrics = metrics,
            frame = frame,
            overlay = false,
            open = 1f,
            haptics = settings.haptics,
            secVersion = secVersion,
            onDone = onDone,
            onSettings = onSettings,
        )
    }
}

/**
 * The player: a ring around the screen with the song's progress on it, the cover and names in the
 * middle, and play or pause under them. Dragging round the ring seeks, and the ring shows where
 * the finger is while it moves; a tap on the dark space closes it.
 *
 * The same view is the transport over the lyrics ([overlay]) and the second page, so the two can't
 * drift apart. The ring reads the frame clock's tick inside its draw block, so it moves with the
 * lyrics and recomposes nothing per frame; the times under the names update once a second.
 */
@Composable
private fun Player(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    metrics: com.tx24.spicyplayer.wear.ui.theme.WatchMetrics,
    frame: LyricsFrame,
    overlay: Boolean,
    open: Float,
    haptics: Boolean,
    secVersion: Long,
    onDone: () -> Unit,
    onInteract: () -> Unit = {},
    onSettings: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    fun tap() { if (haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val playing = state.clock?.playing == true
    val canSeek = state.clock?.canSeek == true
    val duration = state.track?.durationMs ?: 0L
    val accent = LocalAccent.current
    val ringInsetPx = with(density) { metrics.ringInsetDp.dp.toPx() }
    // Where the finger has dragged the ring to, until it lets go.
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val cover = remember(state.cover) { state.cover?.asImageBitmap() }
    // A press bounces the button it belongs to.
    val press = remember { MutableInteractionSource() }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(press) {
        press.interactions.collect { interaction ->
            pressed = when (interaction) {
                is PressInteraction.Press -> true
                is PressInteraction.Release, is PressInteraction.Cancel -> false
                else -> pressed
            }
        }
    }
    val bounce by animateFloatAsState(
        if (pressed) 0.88f else 1f,
        spring(dampingRatio = 0.5f, stiffness = 900f), label = "press",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (overlay) 0.78f else 0f))
            .graphicsLayer {
                alpha = open
                val s = 0.86f + 0.14f * open
                scaleX = s
                scaleY = s
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onDone() }, onLongPress = { onSettings() })
            },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(duration, canSeek) {
                    if (duration <= 0L || !canSeek) return@pointerInput
                    fun angleAt(position: Offset): Float {
                        val centre = Offset(size.width / 2f, size.height / 2f)
                        val dx = position.x - centre.x
                        val dy = position.y - centre.y
                        // -90° is the top, and the song plays clockwise from there.
                        val degrees = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                        return ((degrees + 360f) % 360f) / 360f
                    }
                    // Only a touch on the ring itself scrubs: taps around it belong to the
                    // buttons, and a finger in the middle is the play button's.
                    fun onRing(position: Offset): Boolean {
                        if (position.y > size.height * BOTTOM_BUTTONS) return false
                        val centre = Offset(size.width / 2f, size.height / 2f)
                        val radius = minOf(size.width, size.height) / 2f - ringInsetPx
                        val distance = (position - centre).getDistance()
                        return kotlin.math.abs(distance - radius) <= RING_GRAB.toPx()
                    }
                    // A gesture handler that only claims a touch beginning on the ring: one that
                    // covers the screen would take the buttons and the pages behind with it.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!onRing(down.position)) return@awaitEachGesture
                        down.consume()
                        var at = angleAt(down.position)
                        var moved = 0f
                        scrubbing = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                            moved += (change.position - change.previousPosition).getDistance()
                            // A finger that has travelled is scrubbing; one that hasn't is a tap.
                            if (moved < SCRUB_SLOP.toPx()) continue
                            onInteract()
                            scrubbing = at
                            val raw = angleAt(change.position)
                            // Crossing the top: follow the short way round.
                            if (raw - at > 0.5f) at -= 1f else if (at - raw > 0.5f) at += 1f
                            at = raw + (at - raw)
                            scrubbing = at
                        }
                        val target = scrubbing
                        scrubbing = null
                        when {
                            // A tap on the ring closes it, as a tap anywhere else does.
                            moved < SCRUB_SLOP.toPx() -> onDone()
                            target != null -> {
                                tap()
                                // Scrubbed against the whole song: the clock follows the phone's seek.
                                repository.seekTo((target * duration).toLong().coerceIn(0L, duration))
                            }
                        }
                    }
                },
        ) {
            // Read in the draw block: the ring redraws every frame the page's clock ticks,
            // without the transport recomposing per frame.
            frame.posesVersion
            val progress = if (duration > 0L) {
                (repository.clock.positionAt(SystemClock.elapsedRealtime()).toFloat() / duration).coerceIn(0f, 1f)
            } else 0f
            val shown = (scrubbing ?: progress).coerceIn(0f, 1f)
            val radius = size.minDimension / 2f - ringInsetPx
            val track = 4.dp.toPx()
            drawCircle(color = accent.copy(alpha = 0.16f), radius = radius, style = Stroke(track))
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 360f * shown,
                useCenter = false,
                topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(track, cap = StrokeCap.Round),
            )
            // The song's place on the ring, and the finger's own mark while it moves.
            val angle = Math.toRadians((-90f + 360f * shown).toDouble())
            val dot = Offset(
                size.width / 2f + (radius * cos(angle)).toFloat(),
                size.height / 2f + (radius * sin(angle)).toFloat(),
            )
            if (scrubbing != null) {
                drawCircle(color = Color.White, radius = 8.dp.toPx(), center = dot)
                drawCircle(color = accent, radius = 4.5.dp.toPx(), center = dot)
            } else {
                drawCircle(color = accent, radius = 3.5.dp.toPx(), center = dot)
            }
        }
        // The way into the settings: in the transport's top corner, inside the ring, where
        // neither the words nor the scrub can reach it.
        IconButton(
            onClick = { onSettings() },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.diameterDp.dp * 0.15f, top = metrics.diameterDp.dp * 0.115f)
                .size(36.dp),
        ) {
            Icon(Glyphs.Settings, contentDescription = "Settings", tint = WearColors.TextDim, modifier = Modifier.size(18.dp))
        }
        // A soft pool of shade behind the words and controls, so they read over the shader
        // instead of relying on whatever colour happens to be behind them.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 0.46f),
                    radius = size.height * 0.52f,
                ),
            )
        }
        Column(
            Modifier
                .align(Alignment.Center)
                .offset(y = if (overlay) 0.dp else (-metrics.diameterDp.dp * 0.04f))
                .fillMaxWidth()
                .padding(horizontal = if (overlay) metrics.diameterDp.dp * 0.175f else metrics.diameterDp.dp * 0.15f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cover != null) {
                Canvas(Modifier.size(metrics.coverDp.dp).clip(CircleShape)) {
                    drawImage(
                        image = cover,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(cover.width, cover.height),
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        filterQuality = FilterQuality.Medium,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            // Where the music comes from: a small chip, so it's never a mystery and never a
            // heading competing with the song's name.
            val player = state.track?.playerName.orEmpty()
            if (player.isNotEmpty()) {
                Text(
                    text = player.uppercase(),
                    color = WearColors.TextDim,
                    style = MaterialTheme.typography.labelSmall.copy(
                        textAlign = TextAlign.Center,
                        letterSpacing = 1.4.sp,
                        fontSize = 8.sp,
                    ),
                    maxLines = 1,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = state.track?.title.orEmpty().ifEmpty { "Nothing playing" },
                color = WearColors.Text,
                fontFamily = LyricsFont,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                letterSpacing = (-0.3).sp,
                lineHeight = 19.sp,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            // One meta line rather than three: who sings it, and where the song is. The time is
            // read once a second ([secVersion] changes), so the text doesn't rebuild per frame.
            val artist = state.track?.artist.orEmpty().ifEmpty { state.track?.playerName.orEmpty() }
            val currentMs = remember(secVersion, scrubbing, duration) {
                val p = if (duration > 0L) {
                    (repository.clock.positionAt(SystemClock.elapsedRealtime()).toFloat() / duration).coerceIn(0f, 1f)
                } else 0f
                ((scrubbing ?: p) * duration).toLong()
            }
            val meta = buildAnnotatedString {
                append(artist)
                if (duration > 0L) {
                    if (artist.isNotEmpty()) append("  ·  ")
                    withStyle(SpanStyle(color = if (scrubbing != null) accent else WearColors.TextFaint)) {
                        append("${time(currentMs.toFloat())} / ${time(duration.toFloat())}")
                    }
                }
            }
            Text(
                text = meta,
                color = WearColors.TextDim,
                style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The sync nudge where the lyrics are: the delay setting without opening the
            // settings, in 50 ms taps, shown only when the lyrics are word- or line-synced.
            val synced = state.lyricsMatch && state.lyrics?.status == WearStatus.READY &&
                state.lyrics?.type != WearSyncType.STATIC
            if (synced) {
                Spacer(Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(0.66f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text("lyrics", color = WearColors.TextFaint, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            tap()
                            onInteract()
                            settings.delayMs = (settings.delayMs - 50).coerceAtLeast(-1_000)
                        },
                        modifier = Modifier.size(30.dp),
                    ) { Text("−", color = accent, style = MaterialTheme.typography.labelLarge) }
                    Text(
                        if (settings.delayMs == 0) "in sync" else "${if (settings.delayMs > 0) "+" else "−"}${kotlin.math.abs(settings.delayMs)}",
                        color = accent,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.width(52.dp),
                        textAlign = TextAlign.Center,
                    )
                    IconButton(
                        onClick = {
                            tap()
                            onInteract()
                            settings.delayMs = (settings.delayMs + 50).coerceAtMost(1_000)
                        },
                        modifier = Modifier.size(30.dp),
                    ) { Text("+", color = accent, style = MaterialTheme.typography.labelLarge) }
                }
            }
            Spacer(Modifier.height(if (overlay) 4.dp else 6.dp))
            // Equal shoulders either side, so the play button sits on the screen's centre
            // whatever the icons do.
            Row(
                modifier = Modifier.fillMaxWidth(0.78f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = {
                            tap()
                            onInteract()
                            repository.command(WearCommandType.PREVIOUS)
                        },
                        modifier = Modifier.size(metrics.touchDp.dp),
                        interactionSource = press,
                    ) {
                        Icon(Glyphs.Previous, contentDescription = "Previous", tint = WearColors.Text, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = bounce; scaleY = bounce })
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    // The song's own light around the button: the one thing to press, lit.
                    Canvas(Modifier.size(metrics.playButtonDp.dp * 1.24f)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(accent.copy(alpha = 0.32f), accent.copy(alpha = 0.08f), Color.Transparent),
                            ),
                            radius = size.minDimension / 2f,
                        )
                    }
                    Box(
                        Modifier
                            .size(metrics.playButtonDp.dp)
                            .graphicsLayer { scaleX = bounce; scaleY = bounce }
                            .background(accent, CircleShape)
                            .clickable(interactionSource = press, indication = null) {
                                tap()
                                onInteract()
                                repository.command(WearCommandType.PLAY_PAUSE)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (playing) Glyphs.Pause else Glyphs.Play,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(metrics.playButtonDp.dp * 0.53f),
                        )
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = {
                            tap()
                            onInteract()
                            repository.command(WearCommandType.NEXT)
                        },
                        modifier = Modifier.size(metrics.touchDp.dp),
                        interactionSource = press,
                    ) {
                        Icon(Glyphs.Next, contentDescription = "Next", tint = WearColors.Text, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = bounce; scaleY = bounce })
                    }
                }
            }
        }
    }
}

/** What the screen says when there are no lyrics to show. */
@Composable
private fun Notice(
    state: WatchRepository.State,
    ambient: Boolean,
    metrics: com.tx24.spicyplayer.wear.ui.theme.WatchMetrics,
    askNote: String?,
    onAsk: () -> Unit,
    onDemo: (() -> Unit)? = null,
    onDemoStatic: (() -> Unit)? = null,
) {
    val track = state.track
    val (title, body) = when {
        state.lyrics?.status == WearStatus.NO_ACCESS -> "Allow notification access" to
            "Let Spicy Lyrics on your phone see what's playing; then the lyrics come here."
        track == null && !state.connected -> "No phone yet" to
            if (state.phoneKnown) {
                "The phone app is there but isn't answering. Open it once, then tap Ask again."
            } else {
                "Open Spicy Lyrics on your phone — both apps must be the same build."
            }
        track == null -> "Play something" to "The lyrics follow whatever plays on your phone."
        state.lyrics?.status == WearStatus.NO_SONG_INFO -> "The player doesn't name the song" to "Skip to the next one and back."
        state.lyrics == null || state.lyrics?.status == WearStatus.LOOKING -> "Looking for lyrics" to track.title
        state.lyrics?.status == WearStatus.NO_LYRICS -> "No lyrics for this song" to "${track.title} · ${track.artist}"
        state.lyrics?.status == WearStatus.FAILED -> "Couldn't load the lyrics" to "Open Spicy Lyrics on your phone to try again."
        !state.lyricsMatch -> "Getting the lyrics" to track.title
        state.lyrics?.type == WearSyncType.STATIC -> "These lyrics have no timing" to track.title
        else -> "Play something" to ""
    }
    // Scrollable with a centring weight on each side: on a 192dp screen the buttons are reachable
    // by a drag instead of being clipped off the circle.
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.diameterDp.dp * 0.115f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        // A quiet mark above the words, so the screen reads as ours rather than an error.
        Box(
            Modifier
                .size(36.dp)
                .background(LocalAccent.current.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyphs.Note, contentDescription = null, tint = LocalAccent.current, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
        )
        if (body.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = body,
                color = if (ambient) Color.White.copy(alpha = 0.6f) else WearColors.TextDim,
                style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
            )
        }
        if (askNote != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = askNote,
                color = LocalAccent.current,
                style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
            )
        }
        if (!ambient) {
            Spacer(Modifier.height(12.dp))
            // A row that wraps, so on a 192dp screen the demo button drops to its own line
            // instead of pushing the others off the circle.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (onDemo != null) {
                    Button(
                        onClick = onDemo,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LocalAccent.current,
                            contentColor = Color.Black,
                        ),
                    ) { Text("Demo song", style = MaterialTheme.typography.labelMedium) }
                }
                if (onDemoStatic != null) {
                    Button(
                        onClick = onDemoStatic,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WearColors.SurfaceHigh,
                            contentColor = WearColors.Text,
                        ),
                    ) { Text("Demo, no timing", style = MaterialTheme.typography.labelMedium) }
                }
                Button(
                    onClick = onAsk,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WearColors.SurfaceHigh,
                        contentColor = WearColors.Text,
                    ),
                ) { Text("Ask", style = MaterialTheme.typography.labelMedium) }
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/**
 * The screen's background, of the style the watch is set to: the phone's Kawarp still set flowing
 * again, the cover itself, the song's colours, or nothing. Its clock is the page's frame loop.
 */
@Composable
private fun ScreenBackdrop(
    state: WatchRepository.State,
    settings: WearSettings,
    timeNs: () -> Long,
) {
    val backdrop = remember(state.backdrop) { state.backdrop?.asImageBitmap() }
    val cover = remember(state.cover) { state.cover?.asImageBitmap() }
    SongBackdrop(
        style = settings.background,
        backdrop = backdrop,
        cover = cover,
        accent = LocalAccent.current,
        motion = settings.motion,
        dim = settings.backgroundDim.alpha,
        timeNs = timeNs,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Where the song is on the watch: the watch's own clock, from the phone's last position. */
internal fun currentPosition(repository: WatchRepository, settings: WearSettings): Long {
    return (repository.clock.positionAt(SystemClock.elapsedRealtime()) - settings.delayMs).coerceAtLeast(0L)
}

private fun time(ms: Float): String {
    val total = (ms / 1000).toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** How far from the ring a touch still counts as grabbing it. */
private val RING_GRAB = 26.dp
/** How far a finger has to travel on the ring before it's a scrub rather than a tap. */
private val SCRUB_SLOP = 8.dp
/** Below this share of the height the ring's own buttons sit, so the ring leaves their taps. */
private const val BOTTOM_BUTTONS = 0.80f
/** The background's own frame rate: a shader at sixty is most of a watch's GPU budget. */
private const val BACKGROUND_FRAME_NS = 1_000_000_000L / 24
private const val BACKGROUND_FRAME_MS = 1_000L / 24
/** Dimmed on the wrist the screen shows one line, so it only has to be read a few times a second. */
private const val AMBIENT_STEP_MS = 250L
/** A rightward swipe this far on the lyrics page dismisses the app. */
private const val DISMISS_SWIPE_DP = 56f
