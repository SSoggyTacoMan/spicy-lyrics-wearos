package com.tx24.spicyplayer.wear

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.ambient.AmbientLifecycleObserver.AmbientLifecycleCallback
import com.tx24.spicyplayer.wear.data.OngoingSong
import com.tx24.spicyplayer.wear.data.WatchRepository
import com.tx24.spicyplayer.wear.settings.WearSettings
import com.tx24.spicyplayer.wear.ui.WearApp
import com.tx24.spicyplayer.wear.ui.theme.SpicyWearTheme
import com.tx24.spicyplayer.wear.ui.theme.appAccent
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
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

class WearActivity : ComponentActivity() {
    private val ambient = MutableStateFlow(false)
    private var ambientObserver: AmbientLifecycleObserver? = null
    private var repository: WatchRepository? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val repo = WatchRepository.of(this)
        repository = repo
        val settings = WearSettings.of(this)
        repo.romanizationWanted = settings.romanizationMode != com.tx24.spicyplayer.wear.settings.RomanizationMode.Off
        // The demo before start(): start() skips the cached song while the demo runs, so the cache
        // (read asynchronously) can't land on top of the made-up one.
        if (intent?.action == ACTION_DEMO) repo.startDemo()
        if (intent?.action == ACTION_DEMO_STATIC) repo.startDemo(static = true)
        repo.start()
        // The tile's play/pause button: toggle the phone's player (or the demo) and show the app.
        if (intent?.action == ACTION_TOGGLE_PLAY || intent?.component?.className == TILE_TOGGLE_ALIAS) {
            repo.command(com.tx24.spicyplayer.wear.proto.WearCommandType.PLAY_PAUSE)
        }

        ambientObserver = AmbientLifecycleObserver(
            this,
            object : AmbientLifecycleCallback {
                override fun onEnterAmbient(ambientDetails: androidx.wear.ambient.AmbientLifecycleObserver.AmbientDetails) {
                    ambient.value = true
                }

                override fun onExitAmbient() {
                    ambient.value = false
                }

                override fun onUpdateAmbient() {
                    // The clock and the line follow from the position, which the loop re-reads.
                }
            },
        ).also { lifecycle.addObserver(it) }

        lifecycleScope.launch {
            while (true) {
                repo.tickDemo()
                delay(120)
            }
        }

        // The now-playing ongoing activity: the watch face lists the app while a song plays, so
        // one tap brings the lyrics back. It needs the notification grant on Android 13+.
        OngoingSong.ask(this)
        lifecycleScope.launch {
            repo.state.collect { s ->
                val track = s.track
                if (track != null) {
                    OngoingSong.show(this@WearActivity, track.title, track.artist, s.clock?.playing == true)
                } else {
                    OngoingSong.hide(this@WearActivity)
                }
            }
        }

        setContent {
            val state by repo.state.collectAsStateWithLifecycle()
            // A change in Settings may need the phone to look the lyrics up again with
            // romanization. The first run only repeats what onCreate already set, so it asks
            // for nothing — onStart has already said hello.
            val initialRomanization = remember(settings) { settings.romanizationMode }
            LaunchedEffect(settings.romanizationMode) {
                repo.romanizationWanted = settings.romanizationMode != com.tx24.spicyplayer.wear.settings.RomanizationMode.Off
                if (settings.romanizationMode != initialRomanization) repo.askForState()
            }
            val isAmbient by ambient.collectAsStateWithLifecycle()
            val accent = appAccent(state.track?.colors.orEmpty(), settings.accent)
            SpicyWearTheme(accent) {
                WearApp(
                    state = state,
                    repository = repo,
                    settings = settings,
                    ambient = isAmbient,
                    onDismiss = { finish() },
                )
            }
            // The screen stays up while the lyrics are read, unless the watch is told otherwise.
            LaunchedEffect(state.clock?.playing, settings.keepScreenOn, isAmbient) {
                val keep = settings.keepScreenOn && state.clock?.playing == true && !isAmbient
                if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        repository?.start()
        repository?.askForState()
    }

    /** The demo song can be asked for again while the screen is already up (debug builds only). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_DEMO) repository?.startDemo()
        if (intent.action == ACTION_DEMO_STATIC) repository?.startDemo(static = true)
        if (intent.action == ACTION_TOGGLE_PLAY || intent.component?.className == TILE_TOGGLE_ALIAS) {
            repository?.command(com.tx24.spicyplayer.wear.proto.WearCommandType.PLAY_PAUSE)
        }
    }

    override fun onStop() {
        super.onStop()
        repository?.stop()
        repository?.command(com.tx24.spicyplayer.wear.proto.WearCommandType.BYE)
        OngoingSong.hide(this)
    }
}
