package com.tx24.spicyplayer.wear.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import com.tx24.spicyplayer.wear.BuildConfig
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.proto.WearCommandType
import com.tx24.spicyplayer.wear.proto.WearStatus
import com.tx24.spicyplayer.wear.proto.WearSyncType
import com.tx24.spicyplayer.wear.proto.WearTimeline
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.background.SongBackdrop
import com.tx24.spicyplayer.wear.ui.lyrics.LyricsCanvas
import com.tx24.spicyplayer.wear.ui.theme.Glyphs
import com.tx24.spicyplayer.wear.ui.theme.LocalAccent
import com.tx24.spicyplayer.wear.ui.theme.LyricsFont
import com.tx24.spicyplayer.wear.ui.theme.WearColors
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The watch's screen: the lyrics with the transport a tap away, and the song on the next page.
 * Settings open on their own screen.
 */
@Composable
internal fun WearApp(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    onOpenSettings: () -> Unit,
) {
    // The clock is drawn on the lyrics page only, so the player can use the whole screen.
    AppScaffold(timeText = {}) {
        val pager = rememberPagerState(pageCount = { 2 })
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        // No page dots: they'd sit on the last line of the lyrics.
        HorizontalPagerScaffold(pagerState = pager, pageIndicator = null) {
            HorizontalPager(
                state = pager,
                flingBehavior = PagerDefaults.snapFlingBehavior(state = pager),
                rotaryScrollableBehavior = null,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (page) {
                    0 -> LyricsPage(state, repository, settings, ambient, onOpenSettings)
                    else -> SongPage(
                        state, repository, settings, ambient,
                        onDone = { scope.launch { pager.animateScrollToPage(0) } },
                        onSettings = onOpenSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsPage(
    state: WatchRepository.State,
    repository: WatchRepository,
    settings: WearSettings,
    ambient: Boolean,
    onOpenSettings: () -> Unit,
) {
    var controls by remember { mutableStateOf(false) }
    val timeline = remember(state.lyrics, settings.backgroundVocals) {
        state.lyrics?.let { WearTimeline(it) }
    }
    val showsLyrics = timeline != null && state.lyricsMatch && timeline.rows.isNotEmpty() && timeline.synced
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val fontSize = remember(settings.textSize, widthDp, settings.linesShown) {
        // One line on its own can take the screen; three lines share it.
        val focus = settings.linesShown == com.tx24.spicyplayer.wear.settings.LinesShown.One
        val share = if (focus) 0.118f else 0.086f
        (widthDp * share * settings.textSize.scale).coerceIn(12f, if (focus) 42f else 34f).sp
    }
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(repository, settings, ambient) {
        // Read every frame, outside composition: only the canvas redraws. Dimmed on the wrist the
        // screen only ever shows the one line, so four reads a second are enough there and the
        // display can stay in its low-power state.
        while (true) {
            if (ambient) {
                position = currentPosition(repository, settings)
                kotlinx.coroutines.delay(AMBIENT_STEP_MS)
            } else {
                withFrameNanos { position = currentPosition(repository, settings) }
            }
        }
    }
    LaunchedEffect(controls) {
        if (!controls) return@LaunchedEffect
        kotlinx.coroutines.delay(9_000)
        controls = false
    }
    val lyricAlpha by animateFloatAsState(if (controls) 0f else 1f, tween(180), label = "lyrics")

    Box(
        Modifier
            .fillMaxSize()
            .background(WearColors.Background)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (showsLyrics) controls = !controls },
                    onLongPress = { onOpenSettings() },
                )
            },
    ) {
        if (!ambient) ScreenBackdrop(state, settings)
        when {
            showsLyrics && timeline != null && ambient -> AmbientLine(timeline, position)
            showsLyrics && timeline != null -> LyricsCanvas(
                timeline = timeline,
                lyricsKey = state.lyrics?.key.orEmpty(),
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
                positionProvider = { position },
                onSeek = { target -> if (settings.tapToSeek) repository.seekTo(target) },
                onTap = { controls = true },
                onLongPress = onOpenSettings,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = lyricAlpha },
            )
            else -> Notice(
                state, ambient,
                onSettings = onOpenSettings,
                onAsk = repository::askForState,
                onDemo = if (BuildConfig.DEMO) repository::startDemo else null,
            )
        }
        if (!ambient) {
            if (controls) {
                Player(
                    state = state,
                    repository = repository,
                    overlay = true,
                    haptics = settings.haptics,
                    onDone = { controls = false },
                    onSettings = onOpenSettings,
                )
            } else {
                TimeText(modifier = Modifier.align(Alignment.TopCenter))
                if (state.track != null && state.clock?.playing == false) {
                    Icon(
                        Glyphs.Pause,
                        contentDescription = "Paused",
                        tint = WearColors.TextFaint,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 44.dp, end = 30.dp).size(11.dp),
                    )
                }
                // Long press is the shortcut, not the only door.
                if (showsLyrics) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(34.dp),
                    ) {
                        Icon(
                            Glyphs.Settings,
                            contentDescription = "Settings",
                            tint = WearColors.TextFaint,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The line being sung, plain white on black, for ambient mode. */
@Composable
private fun AmbientLine(timeline: WearTimeline, positionMs: Long) {
    val row = timeline.rows.getOrNull(timeline.activeIndex(positionMs)) as? WearTimeline.Vocal
    val text = row?.lead?.words?.joinToString(separator = "") { word ->
        (if (word.attached) "" else " ") + word.text
    }?.trim().orEmpty()
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text.ifEmpty { "Spicy Lyrics" },
            color = Color.White,
            fontFamily = LyricsFont,
            fontSize = 21.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 24.sp,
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
    onDone: () -> Unit,
    onSettings: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(WearColors.Background)) {
        if (!ambient) ScreenBackdrop(state, settings)
        Player(
            state = state,
            repository = repository,
            overlay = false,
            haptics = settings.haptics,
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
 * drift apart.
 */
@Composable
private fun Player(
    state: WatchRepository.State,
    repository: WatchRepository,
    overlay: Boolean,
    haptics: Boolean,
    onDone: () -> Unit,
    onSettings: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    fun tap() { if (haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val playing = state.clock?.playing == true
    val canSeek = state.clock?.canSeek == true
    val duration = state.track?.durationMs ?: 0L
    val progress = rememberProgress(repository, duration)
    val accent = LocalAccent.current
    // Where the finger has dragged the ring to, until it lets go.
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val shown = (scrubbing ?: progress).coerceIn(0f, 1f)
    val currentMs = (shown * duration).toLong()
    val cover = remember(state.cover) { state.cover?.asImageBitmap() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (overlay) 0.78f else 0f))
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
                        val radius = minOf(size.width, size.height) / 2f - RING_INSET.toPx()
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
                                onScrub(repository, (target * duration).toLong().coerceIn(0L, duration))
                            }
                        }
                    }
                },
        ) {
            val radius = size.minDimension / 2f - RING_INSET.toPx()
            val track = 4.dp.toPx()
            drawCircle(color = Color.White.copy(alpha = 0.12f), radius = radius, style = Stroke(track))
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 360f * shown.coerceIn(0f, 1f),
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
                .offset(y = if (overlay) 0.dp else (-9).dp)
                .fillMaxWidth()
                .padding(horizontal = if (overlay) 40.dp else 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cover != null && !overlay) {
                Canvas(Modifier.size(56.dp).clip(CircleShape)) {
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
                fontSize = if (overlay) 17.sp else 18.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                letterSpacing = (-0.3).sp,
                lineHeight = if (overlay) 19.sp else 20.sp,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            // One meta line rather than three: who sings it, and where the song is.
            val artist = state.track?.artist.orEmpty().ifEmpty { state.track?.playerName.orEmpty() }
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
                            repository.command(WearCommandType.PREVIOUS)
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Glyphs.Previous, contentDescription = "Previous", tint = WearColors.Text, modifier = Modifier.size(24.dp))
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    // The song's own light around the button: the one thing to press, lit.
                    Canvas(Modifier.size(if (overlay) 72.dp else 76.dp)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(accent.copy(alpha = 0.32f), accent.copy(alpha = 0.08f), Color.Transparent),
                            ),
                            radius = size.minDimension / 2f,
                        )
                    }
                    Box(
                        Modifier
                            .size(if (overlay) 58.dp else 62.dp)
                            .background(accent, CircleShape)
                            .clickable {
                                tap()
                                repository.command(WearCommandType.PLAY_PAUSE)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (playing) Glyphs.Pause else Glyphs.Play,
                            contentDescription = if (playing) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(31.dp),
                        )
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = {
                            tap()
                            repository.command(WearCommandType.NEXT)
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Glyphs.Next, contentDescription = "Next", tint = WearColors.Text, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

private fun onScrub(repository: WatchRepository, target: Long) {
    repository.seekTo(target.coerceAtLeast(0L))
}

@Composable
private fun rememberProgress(repository: WatchRepository, durationMs: Long): Float {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(repository, durationMs) {
        while (true) {
            withFrameNanos {
                progress = if (durationMs > 0) {
                    (repository.clock.positionAt(SystemClock.elapsedRealtime()).toFloat() / durationMs).coerceIn(0f, 1f)
                } else 0f
            }
        }
    }
    return progress
}

/** What the screen says when there are no lyrics to show. */
@Composable
private fun Notice(
    state: WatchRepository.State,
    ambient: Boolean,
    onSettings: () -> Unit,
    onAsk: () -> Unit,
    onDemo: (() -> Unit)? = null,
) {
    val track = state.track
    val (title, body) = when {
        state.lyrics?.status == WearStatus.NO_ACCESS -> "Allow notification access" to
            "Open Spicy Lyrics on your phone and let it see what's playing; then the lyrics come here."
        track == null && !state.connected -> "No phone yet" to
            if (state.phoneKnown) {
                "The phone app is there but isn't answering. Open it once, then tap Ask again."
            } else {
                "Open Spicy Lyrics on your phone. The watch and the phone need the same build (both debug or both release)."
            }
        track == null -> "Play something" to "The lyrics follow whatever plays on your phone."
        state.lyrics?.status == WearStatus.NO_SONG_INFO -> "The player doesn't name the song" to "Skip to the next one and back."
        state.lyrics == null || state.lyrics?.status == WearStatus.LOOKING -> "Looking for lyrics" to track.title
        state.lyrics?.status == WearStatus.NO_LYRICS -> "No lyrics for this song" to "${track.title} · ${track.artist}"
        state.lyrics?.status == WearStatus.FAILED -> "Couldn't load the lyrics" to "Open Spicy Lyrics on your phone to try again."
        state.lyrics?.type == WearSyncType.STATIC -> "These lyrics have no timing" to track.title
        !state.lyricsMatch -> "Getting the lyrics" to track.title
        else -> "Play something" to ""
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 26.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A quiet mark above the words, so the screen reads as ours rather than an error.
        Box(
            Modifier
                .size(44.dp)
                .background(LocalAccent.current.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyphs.Note, contentDescription = null, tint = LocalAccent.current, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(10.dp))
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
        if (!ambient) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDemo != null) {
                    Button(
                        onClick = onDemo,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LocalAccent.current,
                            contentColor = Color.Black,
                        ),
                    ) { Text("See a demo song", style = MaterialTheme.typography.labelMedium) }
                    Spacer(Modifier.width(6.dp))
                }
                Button(
                    onClick = onAsk,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WearColors.SurfaceHigh,
                        contentColor = WearColors.Text,
                    ),
                ) { Text("Ask", style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.width(6.dp))
                IconButton(onClick = onSettings, modifier = Modifier.size(38.dp)) {
                    Icon(Glyphs.Settings, contentDescription = "Settings", tint = WearColors.TextDim, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * The screen's background, of the style the watch is set to: the phone's Kawarp still set flowing
 * again, the cover itself, the song's colours, or nothing.
 */
@Composable
private fun ScreenBackdrop(state: WatchRepository.State, settings: WearSettings) {
    val backdrop = remember(state.backdrop) { state.backdrop?.asImageBitmap() }
    val cover = remember(state.cover) { state.cover?.asImageBitmap() }
    SongBackdrop(
        style = settings.background,
        backdrop = backdrop,
        cover = cover,
        accent = LocalAccent.current,
        motion = settings.motion,
        dim = settings.backgroundDim.alpha,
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

private val RING_INSET = 18.dp
/** How far a finger has to travel on the ring before it's a scrub rather than a tap. */
private val SCRUB_SLOP = 8.dp

/** How far from the ring a touch still counts as grabbing it. */
private val RING_GRAB = 26.dp
/** Below this share of the height the ring's own buttons sit, so the ring leaves their taps. */
private const val BOTTOM_BUTTONS = 0.80f

/** Dimmed on the wrist the screen shows one line, so it only has to be read a few times a second. */
private const val AMBIENT_STEP_MS = 250L
