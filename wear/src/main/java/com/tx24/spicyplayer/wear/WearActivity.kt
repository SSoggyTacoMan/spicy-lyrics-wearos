package com.tx24.spicyplayer.wear

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.ambient.AmbientLifecycleObserver.AmbientLifecycleCallback
import com.tx24.spicyplayer.wear.anim.AmbientShift
import com.tx24.spicyplayer.wear.data.ButtonPresses
import com.tx24.spicyplayer.wear.data.OngoingSong
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.proto.WatchSource
import com.tx24.spicyplayer.wear.proto.WearCommand
import com.tx24.spicyplayer.wear.proto.WearStatus
import com.tx24.spicyplayer.wear.settings.BackgroundStyle
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.LocalAmbientShift
import com.tx24.spicyplayer.wear.ui.WearApp
import com.tx24.spicyplayer.wear.ui.theme.SpicyWearTheme
import com.tx24.spicyplayer.wear.ui.theme.appAccent
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The one screen: lyrics, the transport over them, and the settings behind a button.
 *
 * Ambient mode keeps the current line, plain white on black, without the sweep or the moving
 * background: a watch's dimmed screen repaints rarely, and a line that lags a beat reads better
 * than a flicker.
 */
const val ACTION_DEMO = "com.tx24.spicyplayer.wear.DEMO"
/** The demo with lyrics that have no timing, for the static page. */
const val ACTION_DEMO_STATIC = "com.tx24.spicyplayer.wear.DEMO_STATIC"
/** The tile's play/pause button opens the app with this action. */
const val ACTION_TOGGLE_PLAY = "com.tx24.spicyplayer.wear.TOGGLE_PLAY"
/** The activity-alias the tile's play/pause button launches (see the manifest). */
const val TILE_TOGGLE_ALIAS = "com.tx24.spicyplayer.wear.TileToggle"

/**
 * Debug/profile builds only: the demo intent can set the settings a measurement needs and open a
 * screen, so a watch can be measured and captured over adb without a hand on it.
 * Extras: `motion` (boolean), `background` (a [com.tx24.spicyplayer.wear.settings.BackgroundStyle]
 * name), `open` (`transport`, `player`, `seek`, `cover`, `browse`, `search`, `queue`, `recent`, `device`, `delay`,
 * `settings` or one of its pages, `settings/Text`), `probe` (boolean: the frame probe over the lyrics,
 * also logged under SpicyWear every ten seconds), `status` (`loading` or `failed`: the demo song without its lyrics).
 */
internal object DemoHooks {
    const val EXTRA_MOTION = "motion"
    const val EXTRA_BACKGROUND = "background"
    const val EXTRA_OPEN = "open"
    const val OPEN_TRANSPORT = "transport"
    const val OPEN_PLAYER = "player"
    const val OPEN_COVER = "cover"
    const val OPEN_BROWSE = "browse"
    /** The player with play held, on its seek dial. */
    const val OPEN_SEEK = "seek"
    const val OPEN_SETTINGS = "settings"
    const val EXTRA_PROBE = "probe"
    const val EXTRA_STATUS = "status"

    /** The demo without its lyrics, still loading or failed; with them for anything else. */
    fun status(intent: Intent?): WearStatus = when (intent?.getStringExtra(EXTRA_STATUS)) {
        "loading" -> WearStatus.LOOKING
        "failed" -> WearStatus.FAILED
        else -> WearStatus.READY
    }

    /** The frame probe is up. */
    val probe = MutableStateFlow(false)

    /** A screen to open, taken once by whoever shows it. */
    val open = MutableStateFlow<String?>(null)

    fun apply(intent: Intent, settings: WearSettings) {
        if (!BuildConfig.DEMO) return
        if (intent.hasExtra(EXTRA_MOTION)) settings.motion = intent.getBooleanExtra(EXTRA_MOTION, true)
        intent.getStringExtra(EXTRA_BACKGROUND)?.let { name ->
            com.tx24.spicyplayer.wear.settings.BackgroundStyle.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { settings.background = it }
        }
        open.value = intent.getStringExtra(EXTRA_OPEN)
        probe.value = intent.getBooleanExtra(EXTRA_PROBE, false)
    }
}

class WearActivity : ComponentActivity() {
    private val ambient = MutableStateFlow(false)
    /** How far ambient text is moved, on screens that ask for burn-in protection. */
    private val ambientShift = MutableStateFlow(0 to 0)
    private var burnIn = false
    private var ambientUpdates = 0
    /** "Remove animations" or the battery saver, followed as they change. */
    private val lessMotion = LessMotion(this) { WearSettings.of(this).reducedMotion = it }
    private var ambientObserver: AmbientLifecycleObserver? = null
    private var repository: WatchRepository? = null
    private var flagsChanged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val repo = WatchRepository.of(this)
        repository = repo
        val settings = WearSettings.of(this)
        repo.romanizationWanted = settings.romanizationMode != com.tx24.spicyplayer.wear.settings.RomanizationMode.Off
        repo.helloFlags = { helloFlags(settings) }
        handleDemo(intent, repo)
        repo.start()
        // The tile's play/pause button: toggle the live player and show the app.
        if (intent?.action == ACTION_TOGGLE_PLAY || intent?.component?.className == TILE_TOGGLE_ALIAS) {
            repo.command(com.tx24.spicyplayer.wear.proto.WearCommandType.PLAY_PAUSE)
        }

        ambientObserver = AmbientLifecycleObserver(
            this,
            object : AmbientLifecycleCallback {
                override fun onEnterAmbient(ambientDetails: androidx.wear.ambient.AmbientLifecycleObserver.AmbientDetails) {
                    burnIn = ambientDetails.burnInProtectionRequired
                    ambientShift.value = 0 to 0
                    ambient.value = true
                }

                override fun onExitAmbient() {
                    ambient.value = false
                }

                override fun onUpdateAmbient() {
                    // The clock and the line follow from the position, which the loop re-reads.
                    if (burnIn) ambientShift.value = AmbientShift.offsetDp(++ambientUpdates)
                }
            },
        ).also { lifecycle.addObserver(it) }

        if (BuildConfig.DEMO) lifecycleScope.launch {
            while (true) {
                repo.tickDemo()
                delay(120)
            }
        }

        // The now-playing ongoing activity: the watch face lists the app while a song plays, so
        // one tap brings the lyrics back. It needs the notification grant on Android 13+.
        OngoingSong.ask(this)
        lifecycleScope.launch {
            // Only what the chip says: the clock ticking would post it again every time.
            repo.state.map { s -> s.track?.let { Triple(it.title, it.artist, s.clock?.playing == true) } }
                .distinctUntilChanged()
                .collect { song ->
                    if (song != null) OngoingSong.show(this@WearActivity, song.first, song.second, song.third)
                    else OngoingSong.hide(this@WearActivity)
                }
        }

        setContent {
            // Only the slices the app shell reads are collected here: the clock ticks every 120 ms
            // and must not recompose the shell (or the settings list) with it.
            val accentColors by remember(repo) {
                repo.state.map { it.track?.colors.orEmpty() }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(emptyList())
            val playing by remember(repo) {
                repo.state.map { it.clock?.playing == true }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(false)
            // A change in Settings may need the phone to look the lyrics up again with
            // romanization. The first run only repeats what onCreate already set, so it asks
            // for nothing: onStart has already said hello.
            val initialRomanization = remember(settings) { settings.romanizationMode }
            LaunchedEffect(settings.romanizationMode) {
                repo.romanizationWanted = settings.romanizationMode != com.tx24.spicyplayer.wear.settings.RomanizationMode.Off
                if (settings.romanizationMode != initialRomanization) repo.askForState()
            }
            // The phone's Watch page shows the watch's settings as they are.
            val look = settings.look()
            LaunchedEffect(look) { repo.tellLook(look) }
            // The phone hears of what it should send.
            val flags = helloFlags(settings)
            val initialFlags = remember(settings) { flags }
            LaunchedEffect(flags) {
                if (flags == initialFlags && !flagsChanged) return@LaunchedEffect
                flagsChanged = true
                // A run of changes (a reset, the phone's look coming in) is told once.
                delay(HELLO_SETTLE_MS)
                // Closed meanwhile, a hello would have the phone take it for open again; opening it says hello anyway.
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) repo.askForState()
            }
            val isAmbient by ambient.collectAsStateWithLifecycle()
            val accent = appAccent(accentColors, settings.accent)
            val shift by ambientShift.collectAsStateWithLifecycle()
            SpicyWearTheme(accent) {
                CompositionLocalProvider(LocalAmbientShift provides shift) {
                    WearApp(
                        repository = repo,
                        settings = settings,
                        ambient = isAmbient,
                        onDismiss = { finish() },
                    )
                }
            }
            // The screen stays up while the lyrics are read, unless the watch is told otherwise.
            LaunchedEffect(playing, settings.keepScreenOn, isAmbient) {
                val keep = settings.keepScreenOn && playing && !isAmbient
                if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lessMotion.start()
        repository?.start()
        repository?.askForState()
    }

    private val buttonPresses = ButtonPresses()
    private val pressesOver = Runnable { buttonPresses.settled()?.let { repository?.command(it) } }

    /** A spare side button, where the watch has one the system doesn't keep ([ButtonPresses]). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode !in KeyEvent.KEYCODE_STEM_1..KeyEvent.KEYCODE_STEM_3) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            buttonPresses.press(event.eventTime)
            window.decorView.removeCallbacks(pressesOver)
            window.decorView.postDelayed(pressesOver, ButtonPresses.WAIT_MS)
        }
        return true
    }

    private fun handleDemo(intent: Intent, repo: WatchRepository) {
        if (!BuildConfig.DEMO) return
        val action = intent.action
        if (intent.component?.className == "com.tx24.spicyplayer.wear.DebugDemo" &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 &&
            (action == ACTION_DEMO || action == ACTION_DEMO_STATIC)
        ) {
            repo.startDemo(static = action == ACTION_DEMO_STATIC, status = DemoHooks.status(intent))
            DemoHooks.apply(intent, WearSettings.of(this))
        } else if (repo.demo) {
            repo.stop()
            clearDemo(repo)
            repo.start()
            repo.askForState()
        }
    }

    private fun clearDemo(repo: WatchRepository) {
        DemoHooks.open.value = null
        DemoHooks.probe.value = false
        repo.stopDemo()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        repository?.let { handleDemo(intent, it) }
        if (intent.action == ACTION_TOGGLE_PLAY || intent.component?.className == TILE_TOGGLE_ALIAS) {
            repository?.command(com.tx24.spicyplayer.wear.proto.WearCommandType.PLAY_PAUSE)
        }
    }

    override fun onStop() {
        super.onStop()
        val shown = repository?.state?.value
        val track = shown?.track
        val clock = shown?.clock?.let { it.copy(positionMs = repository?.clock?.positionAt(SystemClock.elapsedRealtime()) ?: it.positionMs) }
        val stays = WearSettings.of(this).onWatchFace && OngoingSong.allowed(this) && track != null && clock?.playing == true && repository?.demo == false
        repository?.stop()
        repository?.sayBye(keepsSong = stays && shown?.source == WatchSource.PHONE)
        if (stays) OngoingSong.leave(this, track!!, clock!!)
        else OngoingSong.hide(this)
        if (!isChangingConfigurations) repository?.takeIf { it.demo }?.let(::clearDemo)
        lessMotion.stop()
    }

    private companion object {
        const val HELLO_SETTLE_MS = 600L
    }
}

/** What a hello says of this watch. Outside the activity: the repository keeps it, and would keep the activity with it. */
private fun helloFlags(settings: WearSettings): Int {
    val moving = settings.shownMotion && settings.background != BackgroundStyle.Black
    return (if (moving) WearCommand.WANTS_ENERGY else 0) or
        (if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) WearCommand.NO_SHADER else 0)
}
