package com.tx24.spicyplayer.wear.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import com.tx24.spicyplayer.wear.BuildConfig
import com.tx24.spicyplayer.wear.anim.PictureHold
import com.tx24.spicyplayer.wear.proto.ClockSync
import com.tx24.spicyplayer.wear.proto.LocalPlayback
import com.tx24.spicyplayer.wear.proto.WatchClock
import com.tx24.spicyplayer.wear.proto.WatchSession
import com.tx24.spicyplayer.wear.proto.WatchSource
import com.tx24.spicyplayer.wear.proto.WearClock
import com.tx24.spicyplayer.wear.proto.WearCodec
import com.tx24.spicyplayer.wear.proto.WearCommand
import com.tx24.spicyplayer.wear.proto.WearCommandType
import com.tx24.spicyplayer.wear.proto.WearEnergy
import com.tx24.spicyplayer.wear.proto.WearLookup
import com.tx24.spicyplayer.wear.proto.WearLookupRequest
import com.tx24.spicyplayer.wear.proto.WearLyrics
import com.tx24.spicyplayer.wear.proto.WearNotices
import com.tx24.spicyplayer.wear.proto.WearPaths
import com.tx24.spicyplayer.wear.proto.WearPlayer
import com.tx24.spicyplayer.wear.proto.WearProgress
import com.tx24.spicyplayer.wear.proto.WearProtocol
import com.tx24.spicyplayer.wear.proto.WearQueue
import com.tx24.spicyplayer.wear.proto.WearRefusal
import com.tx24.spicyplayer.wear.proto.WearStatus
import com.tx24.spicyplayer.wear.proto.WearTrack
import com.tx24.spicyplayer.wear.settings.PhoneFont
import com.tx24.spicyplayer.wear.settings.WatchLook
import com.tx24.spicyplayer.wear.settings.WearSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * What the phone last told the watch, kept from the Data Layer so the app opens on the last song
 * even with the phone away, and the transport sent the other way.
 *
 * The song and lyrics are DataItems the phone writes; the clock comes as Messages while the app is
 * open, so it only has to be read once. Main thread: the Data Layer calls back here, and the
 * screen reads plain [StateFlow]s.
 *
 * A song playing on the watch itself ([WatchPlayback], with notification access granted) takes
 * the screen over the phone's: its names and clock come from the watch's own session, its lyrics
 * from the phone by a LOOKUP command, and the transport goes to the watch's player. Without the
 * grant, or with nothing playing on the watch, it's the phone's song as before.
 */
internal class WatchRepository private constructor(private val context: Context) {
    data class State(
        val track: WearTrack? = null,
        val lyrics: WearLyrics? = null,
        val clock: WearClock? = null,
        val cover: Bitmap? = null,
        val backdrop: Bitmap? = null,
        /** A phone with the app on it is reachable. */
        val connected: Boolean = false,
        /** The phone app is installed at all (a node advertises it). */
        val phoneKnown: Boolean = false,
        /** Why the last command didn't go. */
        val commandError: String? = null,
        /** The watch is switched off in the phone's settings. */
        val phoneOff: Boolean = false,
        /** The phone's [WearProtocol.VERSION]: 0 for one from before it, null before it's heard. */
        val phoneProtocol: Int? = null,
        /** Whose song is shown: the phone's, or one playing on this watch. */
        val source: WatchSource = WatchSource.PHONE,
        /** The watch may read its own players (notification access granted). */
        val watchAccess: Boolean = false,
        /** What the player of the song shown is up to, from a phone that says. */
        val player: WearPlayer? = null,
        /** How far the lookup for the song shown has got, while it's being looked for. */
        val progress: WearProgress? = null,
        /** How loud the song shown is along its length, for the background. */
        val energy: WearEnergy? = null,
        /** The player's queue for the song shown, from a phone that shares it. */
        val queue: WearQueue? = null,
    ) {
        /** The lyrics belong to the song being played. */
        val lyricsMatch: Boolean get() = lyrics != null && track != null && lyrics.key == track.key

        /**
         * What the settings page needs: the same state without the clock, the pictures and the
         * last command's error, which change on every tick or every tap and aren't drawn there.
         * Equal snapshots let the page skip recomposing while the song plays on.
         */
        fun forSettings(): State = copy(
            clock = null, cover = null, backdrop = null, commandError = null, player = null, progress = null, energy = null, queue = null,
        )
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** What the phone (or the demo) last said; [state] is this unless the watch's own song is shown. */
    private var phone = State()
        set(value) {
            field = value
            show()
        }

    /** The songs this watch showed before. */
    val recents: RecentSongs

    val clock = WatchClock()
    val sync = ClockSync()

    private val main = Handler(Looper.getMainLooper())
    /** Play services block until they answer, so their callbacks are made off the screen's thread. */
    private val io = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )
    /** One decode at a time, in the order asked: the song before its lyrics. */
    private val decoder = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
    /** The font can take a minute over Bluetooth, and must not hold a song up. */
    private val fontWorker = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
    /** What came in since the stored items were asked for: a stored one is older than these. Main thread. */
    private val heardLive = HashSet<String>()
    private var listening = false
    private var dataListener: DataClient.OnDataChangedListener? = null
    private var messageListener: MessageClient.OnMessageReceivedListener? = null
    private var capabilityListener: CapabilityClient.OnCapabilityChangedListener? = null
    private var phoneNode: Node? = null
    private var pendingClock: WearClock? = null
    private val cacheDir = File(context.filesDir, "now-playing").apply { mkdirs() }

    init {
        recents = RecentSongs(File(cacheDir, "recents"), io)
    }

    // The last song's pictures stay up while the next one's are on their way: the cover for as long
    // as it takes the eye to follow, the background until there's another to go to.
    private val coverHold = PictureHold<Bitmap>(COVER_HOLD_MS)
    private val backdropHold = PictureHold<Bitmap>(BACKDROP_HOLD_MS)
    private val letGo = Runnable { show() }

    // ---- The watch's own player -------------------------------------------------------------

    private data class LocalSong(
        val session: WatchSession,
        val track: WearTrack,
        val lyrics: WearLyrics,
        val clock: WearClock,
        /** The bitmap the player published, to notice a new one. */
        val art: Bitmap?,
        val cover: Bitmap?,
        val backdrop: Bitmap?,
    )

    private val playback = WatchPlayback.of(context)
    private var local: LocalSong? = null
    private var localSeq = 0L
    /** The phone's answers for songs played on the watch, the last few kept. */
    private val lookups = object : LinkedHashMap<String, WearLyrics>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WearLyrics>?) = size > LOOKUPS_KEPT
    }
    /** The phone hasn't answered a LOOKUP in time: say so rather than "Looking" for ever. */
    private val lookupTimeout = Runnable {
        val song = local ?: return@Runnable
        if (song.lyrics.status == WearStatus.LOOKING) {
            local = song.copy(lyrics = song.lyrics.copy(status = WearStatus.FAILED))
            show()
        }
    }

    /** The phone's [WearProtocol.VERSION]; 0 until it answers a HELLO, as older builds never do. */
    private var phoneProtocol = 0
    private val told = context.getSharedPreferences("phone", Context.MODE_PRIVATE)
    /** What [phoneProtocol] was the last time a phone said: the screen goes by it until this one does. */
    private var lastProtocol = told.getInt(PROTOCOL, 0)
    private var helloTries = 0
    /** The last HELLO hasn't been answered: it goes again, a few times and ever later. */
    private val helloAgain = object : Runnable {
        override fun run() {
            if (!listening) return
            sendHello(quiet = true)
            WearProtocol.HELLO_RETRY_MS.getOrNull(++helloTries)?.let { main.postDelayed(this, it) }
        }
    }
    /** Commands the phone hasn't acknowledged yet, and what says so when it doesn't. */
    private val unanswered = HashMap<WearCommandType, Runnable>()

    /** Debug builds: a made-up song so the screen can be seen without a phone. */
    @Volatile private var demoOriginMs = 0L
    @Volatile private var demoPaused = false
    @Volatile private var demoPausedAtMs = 0L
    @Volatile private var demoStatic = false
    val demo: Boolean get() = BuildConfig.DEMO && demoOriginMs != 0L

    /** The lookup last heard of, for either song. */
    private var progress: WearProgress? = null
        set(value) {
            field = value
            show()
        }

    /** What the watch wants of the phone besides romanization, and what it says of itself ([WearCommand]'s HELLO flags). */
    var helloFlags: () -> Int = { 0 }

    /** The shown state: the watch's own song over the phone's, while it plays (or is held). */
    private fun show() {
        val song = local?.takeIf { !demo }
        val shown = if (song == null) {
            // The song's loudness and queue are for the song they came with, as is most of the player's.
            val key = phone.track?.key
            phone.copy(
                source = WatchSource.PHONE, watchAccess = playback.granted,
                player = phone.player?.during(key),
                energy = phone.energy?.takeIf { it.key == key },
                queue = phone.queue?.takeIf { it.key == key },
            )
        } else {
            phone.copy(
                track = song.track, lyrics = song.lyrics, clock = song.clock,
                cover = song.cover, backdrop = song.backdrop,
                source = WatchSource.WATCH, watchAccess = true,
                player = playback.volume().let { WearPlayer(song.track.key, it?.first, it?.second ?: 0, buffering = playback.buffering(song.session.id)) },
                energy = null,
                queue = null,
            )
        }
        val now = SystemClock.elapsedRealtime()
        val key = shown.track?.key
        val cover = coverHold.show(key, shown.cover, now)
        val backdrop = backdropHold.show(key, shown.backdrop, now)
        main.removeCallbacks(letGo)
        listOfNotNull(coverHold.remainingMs(shown.cover, now), backdropHold.remainingMs(shown.backdrop, now)).minOrNull()
            ?.let { main.postDelayed(letGo, it + 20L) }
        if (!demo && shown.track != null && (key != _state.value.track?.key || shown.cover !== recentCover)) {
            recentCover = shown.cover
            recents.add(shown.track, shown.cover)
        }
        _state.value = shown.copy(cover = cover, backdrop = backdrop, progress = progress?.takeIf { it.key == shown.track?.key && (shown.lyrics?.status ?: WearStatus.LOOKING) == WearStatus.LOOKING })
    }

    /** The cover [recents] last heard of. */
    private var recentCover: Bitmap? = null

    /** [status]: what became of the demo's lyrics; without them the screen shows what it shows for that. */
    fun startDemo(static: Boolean = false, status: WearStatus = WearStatus.READY) {
        if (!BuildConfig.DEMO) return
        demoOriginMs = SystemClock.elapsedRealtime()
        demoPaused = false
        demoStatic = static
        val track = Demo.track()
        val lyrics = if (status != WearStatus.READY) WearLyrics(track.key, status) else if (static) Demo.staticLyrics(track) else Demo.lyrics(track)
        val clock = Demo.clock(track, 0L, demoOriginMs, playing = true)
        this.clock.update(clock, 0L, demoOriginMs)
        phone = State(
            track = track, lyrics = lyrics, clock = clock,
            cover = Demo.cover, backdrop = Demo.backdrop,
            connected = true, phoneKnown = true, phoneProtocol = WearProtocol.VERSION,
            player = Demo.player(track), queue = Demo.queue(track),
        )
    }

    /** Drop the synthetic track before the next start reads the cache and live sessions. */
    fun stopDemo() {
        if (!demo) return
        demoOriginMs = 0L
        demoPaused = false
        clock.reset()
        phone = State()
    }

    /** Where the demo song is, whether it's playing or held. */
    private fun demoPosition(nowMs: Long): Long = if (demoPaused) {
        (demoPausedAtMs - demoOriginMs).coerceAtLeast(0L) % Demo.durationMs
    } else {
        (nowMs - demoOriginMs).coerceAtLeast(0L) % Demo.durationMs
    }

    /** The demo answers the transport too, so the screen can be tried with no phone. */
    private fun demoCommand(type: WearCommandType, arg: Long, nowMs: Long) {
        when (type) {
            WearCommandType.PLAY_PAUSE -> {
                if (demoPaused) demoOriginMs = nowMs - demoPosition(nowMs) else demoPausedAtMs = nowMs
                demoPaused = !demoPaused
            }
            WearCommandType.SEEK -> {
                if (demoPaused) demoPausedAtMs = nowMs - arg.coerceIn(0L, Demo.durationMs)
                else demoOriginMs = nowMs - arg.coerceIn(0L, Demo.durationMs)
            }
            WearCommandType.NEXT -> {
                val target = Demo.nextLineAfter(phone.lyrics, demoPosition(nowMs)) ?: return
                if (demoPaused) demoPausedAtMs = nowMs - target else demoOriginMs = nowMs - target
            }
            WearCommandType.PREVIOUS -> {
                val target = Demo.previousLineBefore(phone.lyrics, demoPosition(nowMs)) ?: return
                if (demoPaused) demoPausedAtMs = nowMs - target else demoOriginMs = nowMs - target
            }
            WearCommandType.PLAY_QUEUE_ITEM, WearCommandType.PLAY_SEARCH -> if (demoPaused) demoPausedAtMs = demoOriginMs else demoOriginMs = nowMs
            WearCommandType.VOLUME_UP, WearCommandType.VOLUME_DOWN -> phone.player?.let { player ->
                val step = if (type == WearCommandType.VOLUME_UP) 1 else -1
                phone = phone.copy(player = player.copy(volume = ((player.volume ?: 0) + step).coerceIn(0, player.volumeMax)))
            }
            else -> return
        }
    }

    /** Moves the demo song on, once every few hundred milliseconds is enough. */
    fun tickDemo() {
        if (!demo) return
        val track = phone.track ?: return
        val now = SystemClock.elapsedRealtime()
        val playing = !demoPaused
        val position = demoPosition(now)
        val old = phone.clock
        // Paused and unmoved: nothing changes, and a new state every tick would only keep the
        // screen recomposing (and drawing) for nothing.
        if (!playing && old != null && old.playing == playing && old.positionMs == position) return
        val clock = Demo.clock(track, position, now, playing = playing)
        this.clock.update(clock, 0L, now)
        phone = phone.copy(clock = clock)
    }

    /** Reads what the phone last left, then follows the Data Layer. */
    fun start() {
        if (listening) return
        listening = true
        // The demo song isn't in the cache: coming back from Settings must not wipe it.
        if (!demo) readCached { readItems() }
        runCatching {
            val listener = DataClient.OnDataChangedListener { events -> onData(events) }
            dataListener = listener
            Wearable.getDataClient(context).addListener(listener)
        }.onFailure { Log.w(TAG, "no Data Layer", it) }
        runCatching {
            val listener = CapabilityClient.OnCapabilityChangedListener { info ->
                val nodes = info.nodes.orEmpty()
                val before = phoneNode?.id
                phoneNode = nodes.firstOrNull()
                phone = phone.copy(connected = nodes.isNotEmpty(), phoneKnown = nodes.isNotEmpty() || phone.phoneKnown)
                // Back in reach, or another phone: it may take this watch for closed by now.
                if (phoneNode != null && phoneNode?.id != before) askForState()
            }
            capabilityListener = listener
            Wearable.getCapabilityClient(context).addListener(listener, WearPaths.PHONE_CAPABILITY)
        }
        runCatching {
            val listener = MessageClient.OnMessageReceivedListener { event ->
                // Whatever it is, the phone is there. Its HELLO goes on being asked for: a clock can
                // still be on its way to the app as it was before it closed.
                if (!phone.connected && !demo) phone = phone.copy(connected = true, phoneKnown = true)
                when (event.path) {
                    WearPaths.CLOCK -> {
                        // Only a phone with the watch switched on sends one, should its hello have got lost.
                        if (phone.phoneOff) phone = phone.copy(phoneOff = false)
                        WearCodec.decodeClock(event.data)?.let(::onClock)
                    }
                    // The phone's answer to a LOOKUP for the watch's own song.
                    WearPaths.LYRICS -> event.data.let { bytes ->
                        io.launch(decoder) { WearCodec.decodeLyrics(bytes)?.let { main.post { onLookupAnswer(it) } } }
                    }
                    WearPaths.PLAYER -> WearCodec.decodePlayer(event.data)?.let { if (!demo) phone = phone.copy(player = it) }
                    WearPaths.QUEUE -> event.data.let { bytes ->
                        io.launch(decoder) { WearCodec.decodeQueue(bytes)?.let { main.post { if (!demo) phone = phone.copy(queue = it) } } }
                    }
                    WearPaths.PROGRESS -> WearCodec.decodeProgress(event.data)?.let(::onProgress)
                    // The phone's answer to a ping, on the command path: its clock, stamped.
                    WearPaths.COMMAND -> {
                        val command = WearCodec.decodeCommand(event.data) ?: return@OnMessageReceivedListener
                        when (command.type) {
                            WearCommandType.PONG -> onPong(command.arg)
                            WearCommandType.HELLO -> onPhoneHello(command.arg.toInt())
                            WearCommandType.ACK -> command.answered?.let(::settle)
                            WearCommandType.NACK -> onRefused(command)
                            else -> Unit
                        }
                    }
                }
            }
            messageListener = listener
            Wearable.getMessageClient(context).addListener(listener)
        }
        playback.onChange = ::onLocal
        playback.start()
        main.post(refreshNodes)
        main.postDelayed(heartbeat, WearProtocol.HEARTBEAT_MS)
        askForState()
    }

    fun stop() {
        listening = false
        main.removeCallbacks(heartbeat)
        main.removeCallbacks(helloAgain)
        unanswered.values.forEach(main::removeCallbacks)
        unanswered.clear()
        runCatching { dataListener?.let { Wearable.getDataClient(context).removeListener(it) } }
        runCatching { messageListener?.let { Wearable.getMessageClient(context).removeListener(it) } }
        runCatching { capabilityListener?.let { Wearable.getCapabilityClient(context).removeListener(it) } }
        dataListener = null
        messageListener = null
        capabilityListener = null
        playback.onChange = null
        playback.stop()
        // Who plays on the watch is read again on the next start.
        if (local != null) {
            local = null
            main.removeCallbacks(lookupTimeout)
            followPhoneClock(SystemClock.elapsedRealtime())
            show()
        }
        // The lyrics carry on from the clock the watch already knows.
    }

    /** The song, the lyrics and the clock from the start, for a phone that may have been closed. */
    fun askForState() {
        helloTries = 0
        sendHello()
        main.removeCallbacks(helloAgain)
        main.postDelayed(helloAgain, WearProtocol.HELLO_RETRY_MS[0])
        relookUp()
    }

    /**
     * "Try again": lyrics that failed or weren't found are looked up anew, past what the phone kept.
     * Ones still being looked for are asked for too: the phone goes on with a lookup it's making,
     * and makes one it isn't.
     */
    fun askAgain() {
        askForState()
        val song = local
        when {
            song != null -> if (song.lyrics.status == WearStatus.NO_LYRICS) requestLookup(song.session, retry = true)
            phoneProtocol >= 1 && phone.track != null && phone.lyrics?.status in ASKED_ANEW -> send(WearCommand(WearCommandType.RETRY))
        }
    }

    /** A HELLO of ours is out, so the phone's is an answer to it. */
    private var greeting = false
        get() = field && SystemClock.elapsedRealtime() - greetedAtMs < GREETING_MS
    private var greetedAtMs = 0L

    private fun sendHello(quiet: Boolean = false) {
        greeting = true
        greetedAtMs = SystemClock.elapsedRealtime()
        val flags = helloFlags() or if (romanizationWanted) WearCommand.WANTS_ROMANIZATION else 0
        send(WearCommand(WearCommandType.HELLO, arg = WearProtocol.VERSION.toLong(), flags = flags), quiet)
    }

    /** The phone answered a HELLO, or says it answers again after being switched back on. */
    private fun onPhoneHello(version: Int) {
        main.removeCallbacks(helloAgain)
        phoneProtocol = version
        if (version != lastProtocol) {
            lastProtocol = version
            told.edit().putInt(PROTOCOL, version).apply()
        }
        phone = phone.copy(phoneProtocol = version)
        look?.let(::tellLook)
        // The phone's app started again while this one was open: it knows nothing of this watch yet.
        val answer = greeting
        greeting = false
        if (!phone.phoneOff) {
            if (!answer) askForState()
            return
        }
        phone = phone.copy(phoneOff = false)
        askForState()
    }

    private var look: WatchLook? = null

    /** Tells a phone that shows them what the watch's settings are now. */
    fun tellLook(look: WatchLook) {
        this.look = look
        if (listening && !demo && phoneProtocol >= WearProtocol.EXTRAS) send(WearPaths.LOOK, WearCodec.encodeWatchLook(look), quiet = true)
    }

    private fun onRefused(command: WearCommand) {
        val type = command.answered
        type?.let(::settle)
        if (type == WearCommandType.HELLO) main.removeCallbacks(helloAgain)
        if (command.refusal == WearRefusal.DISABLED) {
            if (!phone.phoneOff) phone = phone.copy(phoneOff = true)
            local?.takeIf { it.lyrics.status == WearStatus.LOOKING }?.let { song ->
                main.removeCallbacks(lookupTimeout)
                local = song.copy(lyrics = song.lyrics.copy(status = WearStatus.FAILED))
                show()
            }
            // Pings and hellos aren't asked for by hand: the screen says it's off by itself.
            if (type == null || type !in ANSWERED) return
        }
        // The song didn't move: back to where the phone has it.
        if (type == WearCommandType.SEEK && local == null) followPhoneClock(SystemClock.elapsedRealtime())
        phone = phone.copy(commandError = WearNotices.of(command.refusal))
    }

    /** The phone dealt with the last [type] sent. */
    private fun settle(type: WearCommandType) {
        unanswered.remove(type)?.let(main::removeCallbacks)
    }

    /** Lyrics come romanized by the phone; a change makes the kept answers the wrong kind. */
    var romanizationWanted = true
        set(value) {
            if (field == value) return
            field = value
            lookups.clear()
            local?.let { requestLookup(it.session) }
        }

    /** When the last ping left, so its answer can be timed (see [onPong]). */
    @Volatile private var lastPingSentMs = 0L

    fun command(type: WearCommandType, arg: Long = 0L) {
        // The demo song is the phone here: it answers the transport itself.
        if (demo) {
            demoCommand(type, arg, SystemClock.elapsedRealtime())
            if (type == WearCommandType.SEEK) clock.seekTo(arg, SystemClock.elapsedRealtime())
            return
        }
        // The watch's own song: its own player takes the transport (and the crown its volume).
        val song = local
        if (song != null && playback.command(song.session.id, type, arg)) {
            if (type == WearCommandType.VOLUME_UP || type == WearCommandType.VOLUME_DOWN) show()
            return
        }
        ask(WearCommand(type, arg))
        // The phone starts its last player for this, which may be gone or take its time.
        if (type == WearCommandType.PLAY_PAUSE && phone.lyrics?.status == WearStatus.WAITING) {
            expect("Start a song on your phone") { phone.clock?.playing == true || phone.lyrics?.status != WearStatus.WAITING }
        }
    }

    /** A command for the phone, and what's said when it doesn't come back. */
    private fun ask(command: WearCommand) {
        val type = command.type
        send(command)
        // A phone that acknowledges commands and hasn't this one never got it.
        if (phoneProtocol >= 1 && type in ANSWERED && listening) {
            settle(type)
            val late = Runnable {
                unanswered.remove(type)
                phone = phone.copy(commandError = WearNotices.NO_ANSWER)
            }
            unanswered[type] = late
            main.postDelayed(late, WearProtocol.ACK_TIMEOUT_MS)
        }
    }

    /** The phone reads what [WearProtocol.QUEUE] added. */
    val phoneTakesQueue: Boolean get() = demo || maxOf(phoneProtocol, lastProtocol) >= WearProtocol.QUEUE

    /** Plays the song [id] of the phone's queue. */
    fun playFromQueue(id: Long) {
        if (demo) return demoCommand(WearCommandType.PLAY_QUEUE_ITEM, id, SystemClock.elapsedRealtime())
        ask(WearCommand(WearCommandType.PLAY_QUEUE_ITEM, id))
        expectSong(WearNotices.of(WearRefusal.CANT_JUMP))
    }

    /** Has the phone's player find and play a song. */
    fun playSearch(title: String, artist: String = "") {
        if (title.isBlank()) return
        if (demo) return demoCommand(WearCommandType.PLAY_SEARCH, 0L, SystemClock.elapsedRealtime())
        ask(WearCommand.playSearch(title, artist))
        expectSong("The player didn't find it")
    }

    private var expected: Runnable? = null

    /** Players may take a command and do nothing with it: [otherwise] is said when the song is still the same in a while. */
    private fun expectSong(otherwise: String) {
        val before = phone.track?.key
        val startedAt = phone.clock?.positionMs ?: 0L
        // The same song from its start is an answer too.
        expect(otherwise) { phone.track?.key != before || (phone.clock?.positionMs ?: 0L) < startedAt }
    }

    private fun expect(otherwise: String, came: () -> Boolean) {
        expected?.let(main::removeCallbacks)
        expected = Runnable {
            expected = null
            if (listening && !came() && phone.commandError == null) phone = phone.copy(commandError = otherwise)
        }.also { main.postDelayed(it, NEW_SONG_WITHIN_MS) }
    }

    /** The screen closes. [keepsSong]: it stays on the watch face, so the phone keeps its name and clock coming. */
    fun sayBye(keepsSong: Boolean) {
        if (demo) return
        send(WearCommand(WearCommandType.BYE, flags = if (keepsSong && phoneProtocol >= WearProtocol.QUEUE) WearCommand.KEEPS_SONG else 0), quiet = true)
    }

    fun ping() {
        lastPingSentMs = SystemClock.elapsedRealtime()
        send(WearCommand(WearCommandType.PING), quiet = true)
    }

    private val _ping = MutableStateFlow<String?>(null)
    /** What came of "Test connection": shown under the button. */
    val pingNote: StateFlow<String?> = _ping.asStateFlow()
    private val pingTimedOut = Runnable { _ping.value = WearNotices.NO_ANSWER }

    /** A ping asked for by hand, whose answer (or lack of one) is said. */
    fun pingByHand() {
        if (demo) {
            _ping.value = "Demo song, no phone"
            return
        }
        _ping.value = "Pinging…"
        ping()
        main.removeCallbacks(pingTimedOut)
        main.postDelayed(pingTimedOut, WearProtocol.ACK_TIMEOUT_MS)
    }

    private fun answerPing(rttMs: Long) {
        if (_ping.value != "Pinging…") return
        main.removeCallbacks(pingTimedOut)
        _ping.value = "Answered in $rttMs ms"
    }

    private var clockReceivedAtMs = 0L

    /** How long ago the phone last said where the song is; null before it has. */
    fun clockAgeMs(nowMs: Long): Long? = clockReceivedAtMs.takeIf { it > 0L }?.let { nowMs - it }

    /** A PONG from the phone: the offset between the two clocks, measured (see ClockSync). */
    private fun onPong(phoneMs: Long) {
        val sent = lastPingSentMs
        if (sent == 0L) return
        val now = SystemClock.elapsedRealtime()
        sync.onPong(sent, phoneMs, now)
        answerPing(now - sent)
        // A phone that answers pings and never answered the hello is from before versions.
        if (phone.phoneProtocol == null) phone = phone.copy(phoneProtocol = 0)
        // The watch's own song runs on the watch's clock: the phone's offset doesn't apply to it.
        if (local == null) sync.offsetMs?.let { clock.setOffset(it, now) }
    }

    /** Clears the "command didn't go" note once it has been shown. */
    fun clearCommandError() {
        if (phone.commandError != null) phone = phone.copy(commandError = null)
    }

    fun seekTo(positionMs: Long) {
        command(WearCommandType.SEEK, positionMs)
        val now = SystemClock.elapsedRealtime()
        if (!demo) clock.seekTo(positionMs, now)
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            if (!listening) return
            ping()
            // Nothing says when a phone without the app in reach gets it: look again meanwhile.
            if (!phone.connected) refreshNodes.run()
            main.postDelayed(this, WearProtocol.HEARTBEAT_MS)
        }
    }

    private val refreshNodes = object : Runnable {
        override fun run() {
            io.launch {
                runCatching {
                    Tasks.await(
                        Wearable.getCapabilityClient(context).getCapability(WearPaths.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE),
                    ).nodes
                }.onSuccess { nodes ->
                    main.post {
                        phoneNode = nodes.firstOrNull()
                        phone = phone.copy(
                            connected = nodes.isNotEmpty(),
                            phoneKnown = nodes.isNotEmpty() || hasCached() || phone.phoneKnown,
                        )
                    }
                }.onFailure { Log.w(TAG, "capability lookup failed", it) }
            }
        }
    }

    private fun hasCached(): Boolean = File(cacheDir, "track").exists()

    private fun send(command: WearCommand, quiet: Boolean = false) {
        send(WearPaths.COMMAND, WearCodec.encodeCommand(command), quiet)
    }

    private fun send(path: String, bytes: ByteArray, quiet: Boolean) {
        val client = runCatching { Wearable.getMessageClient(context) }.getOrNull() ?: return
        val target = phoneNode
        if (target != null) {
            client.sendMessage(target.id, path, bytes).addOnFailureListener { fail(it.message, quiet) }
            return
        }
        // No capability answer yet: every node gets it, and the phone ignores what isn't its own.
        runCatching {
            Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) fail("no connected node", quiet) else nodes.forEach { node ->
                    client.sendMessage(node.id, path, bytes).addOnFailureListener { fail(it.message, quiet) }
                }
            }.addOnFailureListener { fail(it.message, quiet) }
        }
    }

    private fun fail(message: String?, quiet: Boolean = false) {
        // A heartbeat that doesn't come back is normal, not an error worth a toast: without an
        // answer the clock just falls back to the wall clocks.
        if (quiet || demo) return
        Log.i(TAG, "not sent: $message")
        main.post { phone = phone.copy(commandError = WearNotices.OUT_OF_REACH) }
    }

    // ---- The watch's own song ---------------------------------------------------------------

    /** The watch's players changed: pick the source again, and follow the watch's song if it wins. */
    private fun onLocal() {
        if (demo) {
            show()
            return
        }
        val pick = LocalPlayback.pick(playback.sessions, local?.session?.id, phonePlaying = phone.clock?.playing == true)
        val session = pick.session
        val now = SystemClock.elapsedRealtime()
        if (session == null) {
            if (local != null) {
                local = null
                main.removeCallbacks(lookupTimeout)
                followPhoneClock(now)
            }
            show()
            return
        }
        val before = local
        val track = session.track()
        val clock = session.clock(++localSeq)
        val sameSong = before != null && before.session.id == session.id && before.track.key == track.key
        local = if (sameSong) {
            before!!.copy(session = session, track = track, clock = clock)
        } else {
            LocalSong(session, track, lyricsFor(session), clock, art = null, cover = null, backdrop = null)
        }
        // Every read of the player's metadata is a new bitmap: the cover is read once per song,
        // and again only while it hasn't come.
        if (!sameSong || before?.art == null) readArt(session)
        this.clock.update(clock, 0L, now)
        show()
    }

    /** The lyrics for a song just started on the watch: known already, or asked of the phone. */
    private fun lyricsFor(session: WatchSession): WearLyrics {
        val key = session.key ?: return WearLyrics("", WearStatus.NO_SONG_INFO)
        lookups[key]?.let { return it }
        requestLookup(session)
        return WearLyrics(key, WearStatus.LOOKING)
    }

    private fun requestLookup(session: WatchSession, retry: Boolean = false) {
        val key = session.key ?: return
        Log.i(TAG, "asking the phone for the watch's song (${session.packageName})")
        val request = WearLookupRequest(
            session.title, session.artist, session.durationMs, session.album, romanize = romanizationWanted, retry = retry,
        )
        send(WearPaths.LOOKUP, WearCodec.encodeLookup(request), quiet = false)
        main.removeCallbacks(lookupTimeout)
        // No phone app advertises itself: no answer is coming, so don't keep the screen waiting.
        main.postDelayed(lookupTimeout, if (phone.connected) LOOKUP_TIMEOUT_MS else NO_PHONE_TIMEOUT_MS)
        if (local?.track?.key == key && local?.lyrics?.status.let { it == WearStatus.FAILED || it == WearStatus.NO_LYRICS }) {
            local = local?.copy(lyrics = WearLyrics(key, WearStatus.LOOKING))
            show()
        }
    }

    /** Asks again for the watch's song if the last answer didn't come or was a failure. */
    private fun relookUp() {
        val song = local ?: return
        if (song.lyrics.status == WearStatus.LOOKING || song.lyrics.status == WearStatus.FAILED) requestLookup(song.session)
    }

    private fun onProgress(progress: WearProgress) {
        if (demo) return
        this.progress = progress
        // The phone is still at it: a slow source isn't an answer that never came.
        val song = local ?: return
        if (progress.key != song.track.key || song.lyrics.status != WearStatus.LOOKING) return
        main.removeCallbacks(lookupTimeout)
        main.postDelayed(lookupTimeout, LOOKING_TIMEOUT_MS)
    }

    private fun onLookupAnswer(lyrics: WearLyrics) {
        if (!WearLookup.isWatchKey(lyrics.key)) return
        // A failure isn't kept: the next start of the song asks again.
        if (lyrics.status == WearStatus.READY || lyrics.status == WearStatus.NO_LYRICS) lookups[lyrics.key] = lyrics
        val song = local ?: return
        if (song.track.key != lyrics.key) return
        main.removeCallbacks(lookupTimeout)
        if (lyrics.status == WearStatus.LOOKING) {
            // The phone is on it: asking every source can take a while.
            main.postDelayed(lookupTimeout, LOOKING_TIMEOUT_MS)
            if (song.lyrics.status == WearStatus.READY) return
        }
        local = song.copy(lyrics = lyrics)
        show()
    }

    /** The player's cover, shrunk for the screen and the background, off the main thread. */
    private fun readArt(session: WatchSession) {
        val art = playback.cover(session.id) ?: return
        val song = local ?: return
        local = song.copy(art = art)
        val key = song.track.key
        io.launch {
            val pictures = runCatching {
                val readable = if (Build.VERSION.SDK_INT >= 26 && art.config == Bitmap.Config.HARDWARE) {
                    art.copy(Bitmap.Config.ARGB_8888, false)
                } else art
                val cover = Bitmap.createScaledBitmap(readable, LOCAL_COVER_PX, LOCAL_COVER_PX, true)
                // A few pixels across, filtered up by the background: the blur the phone would send.
                val backdrop = Bitmap.createScaledBitmap(readable, LOCAL_BACKDROP_PX, LOCAL_BACKDROP_PX, true)
                cover to backdrop
            }.getOrNull()
            main.post {
                val now = local ?: return@post
                if (now.track.key != key || now.art !== art) return@post
                if (pictures == null) {
                    // Read again with the player's next word: its picture may have been let go of.
                    local = now.copy(art = null)
                    return@post
                }
                local = now.copy(cover = pictures.first, backdrop = pictures.second)
                show()
            }
        }
    }

    /** Back to the phone's song: the clock reads the phone's stamps again. */
    private fun followPhoneClock(now: Long) {
        val clock = phone.clock
        if (clock != null && phone.track?.key == clock.key) {
            this.clock.update(clock, sync.offsetMs ?: 0L, now)
        } else {
            this.clock.reset()
        }
    }

    // ---- The phone's song -------------------------------------------------------------------

    private fun onData(events: DataEventBuffer) {
        // While the demo song runs, the Data Layer (a stale song, a clock) must not take the screen.
        if (demo) return
        for (event in events) {
            if (event.type == DataEvent.TYPE_DELETED) continue
            val path = event.dataItem.uri.path ?: continue
            heardLive += path
            onItem(path, DataMapItem.fromDataItem(event.dataItem).dataMap)
        }
    }

    /** What the phone stored before this app listened, which no change will tell of. */
    private fun readItems() {
        heardLive.clear()
        io.launch {
            val items = runCatching {
                val buffer = Tasks.await(
                    Wearable.getDataClient(context).getDataItems(android.net.Uri.parse("wear://*/spicy"), DataClient.FILTER_PREFIX),
                )
                try {
                    buffer.map { (it.uri.path ?: "") to DataMapItem.fromDataItem(it).dataMap }
                } finally {
                    buffer.release()
                }
            }.getOrElse { error ->
                Log.w(TAG, "couldn't read the stored song", error)
                return@launch
            }
            // The song before its lyrics and clock, the newest phone's last.
            val order = listOf(WearPaths.SETTINGS, WearPaths.FONT, WearPaths.TRACK, WearPaths.LYRICS, WearPaths.CLOCK, WearPaths.ENERGY)
            val sorted = items.sortedWith(compareBy({ it.second.getLong(WearPaths.KEY_STAMP) }, { order.indexOf(it.first) }))
            main.post { if (listening && !demo) sorted.forEach { (path, map) -> if (path !in heardLive) onItem(path, map) } }
        }
    }

    /**
     * A DataItem from the phone. Decoding (gzip, for the lyrics) and writing the cache happen off
     * the screen's thread, one item at a time so they arrive in the order they were sent.
     */
    private fun onItem(path: String, map: DataMap) {
        val payload = map.getByteArray(WearPaths.KEY_PAYLOAD) ?: return
        Diagnostics.payloadBytes[path] = payload.size
        val cover = map.getAsset(WearPaths.KEY_COVER)
        val backdrop = map.getAsset(WearPaths.KEY_BACKDROP)
        if (path == WearPaths.FONT) return onFont(payload, map.getAsset(WearPaths.KEY_FONT))
        io.launch(decoder) {
            when (path) {
                WearPaths.TRACK -> WearCodec.decodeTrack(payload)?.let { track ->
                    save("track", payload)
                    main.post { if (!demo) onTrack(track, cover, backdrop) }
                }
                WearPaths.LYRICS -> WearCodec.decodeLyrics(payload)?.let { lyrics ->
                    save("lyrics", payload)
                    main.post { if (!demo) phone = phone.copy(lyrics = lyrics) }
                }
                WearPaths.CLOCK -> WearCodec.decodeClock(payload)?.let { clock -> main.post { onClock(clock) } }
                WearPaths.ENERGY -> WearCodec.decodeEnergy(payload)?.let { energy -> main.post { if (!demo) phone = phone.copy(energy = energy) } }
                WearPaths.SETTINGS -> takeLook(payload)
            }
        }
    }

    /** The phone's look for the watch, whether or not the app is open. Any thread. */
    fun takeLook(payload: ByteArray) {
        val look = WearCodec.decodeLook(payload) ?: return
        main.post { WearSettings.of(context).takeFromPhone(look) }
    }

    /** The phone's lyrics font: fetched once and kept, so it's there with the phone away. */
    private fun onFont(payload: ByteArray, asset: Asset?) {
        val font = WearCodec.decodeFont(payload) ?: return
        io.launch(fontWorker) {
            val name = if (asset == null) "" else PhoneFont.save(context, asset.digest ?: "${font.name}${font.bytes}") {
                Tasks.await(Wearable.getDataClient(context).getFdForAsset(asset), ASSET_TIMEOUT_S, TimeUnit.SECONDS).inputStream
            }
            // One that couldn't be fetched or drawn leaves the last one be.
            if (name != null) {
                if (name.isEmpty()) PhoneFont.forget(context)
                main.post { WearSettings.of(context).phoneFont = name }
            }
        }
    }

    private fun onTrack(track: WearTrack, cover: Asset?, backdrop: Asset?) {
        if (phone.track?.key != track.key) {
            if (local == null) clock.reset()
            // The lyrics can arrive before their song: keep them if they're its own.
            val kept = phone.lyrics?.takeIf { it.key == track.key }
            phone = phone.copy(track = track, lyrics = kept, cover = null, backdrop = null)
            pendingClock?.let { late ->
                pendingClock = null
                onClock(late)
            }
        } else phone = phone.copy(track = track)
        loadAsset(track.key, cover, "cover") { phone = phone.copy(cover = it) }
        loadAsset(track.key, backdrop, "backdrop") { phone = phone.copy(backdrop = it) }
    }

    private fun onClock(clock: WearClock) {
        if (demo) return
        // It comes as a Message and as a DataItem, and the slower of the two is out of date.
        if (!clock.supersedes(phone.clock)) return
        if (phone.track?.key != clock.key) {
            // The clock for a song that isn't the one shown (yet): the song's DataItem may follow.
            if (clock.supersedes(pendingClock)) pendingClock = clock
            return
        }
        val wasPlaying = phone.clock?.playing == true
        phone = phone.copy(clock = clock)
        val now = SystemClock.elapsedRealtime()
        clockReceivedAtMs = now
        sync.onWallClock(clock, now, System.currentTimeMillis())
        if (local == null) {
            this.clock.update(clock, sync.offsetMs ?: 0L, now)
        } else if (clock.playing != wasPlaying) {
            // The phone starting to play takes over from a paused song on the watch.
            onLocal()
        }
    }

    /** A picture of the song's that's shown, or on its way: which it is, and the work of getting it. */
    private class Picture(val song: String, val digest: String?, var job: Job? = null, var shown: Boolean = false)

    private val pictures = HashMap<String, Picture>()

    /**
     * Gets the picture [name] for [song]. The phone sends the same ones again on every HELLO: one
     * that's up, or coming, is left alone. One that doesn't come (Bluetooth drops, the phone sleeps)
     * is tried again, for as long as its song is on.
     */
    private fun loadAsset(song: String, asset: Asset?, name: String, deliver: (Bitmap?) -> Unit) {
        val before = pictures[name]
        val digest = asset?.digest
        if (before != null && digest != null && before.digest == digest && before.song == song && (before.shown || before.job?.isActive == true)) return
        before?.job?.cancel()
        val picture = Picture(song, digest).also { pictures[name] = it }
        val file = File(cacheDir, name)
        if (asset == null) {
            // A song with no cover of its own must not show the previous song's: the cached
            // file is only for cold starts (see readCached), not a fallback in session.
            io.launch(pictureFiles) { file.delete() }
            deliver(null)
            return
        }
        // Reading, decoding and writing all happen off the main thread: a song change used to
        // freeze the screen while they ran. The picture is cached as it came, not re-encoded.
        picture.job = io.launch {
            for (wait in PICTURE_RETRY_MS) {
                delay(wait)
                val bytes = runCatching {
                    Tasks.await(Wearable.getDataClient(context).getFdForAsset(asset), ASSET_TIMEOUT_S, TimeUnit.SECONDS).inputStream?.use { it.readBytes() }
                }.getOrNull()
                val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (bitmap == null) {
                    Log.i(TAG, "the song's $name hasn't come yet")
                    continue
                }
                main.post {
                    // The song has moved on: its picture has nothing to do on this one.
                    if (pictures[name] !== picture || demo) return@post
                    picture.shown = true
                    deliver(bitmap)
                }
                // With the song it's of, so a cold start doesn't open one song on another's cover.
                withContext(pictureFiles) {
                    runCatching {
                        file.replaceWith { it.write(bytes) }
                        songOf(name).replaceWith { it.write(song.toByteArray()) }
                    }
                }
                return@launch
            }
        }
    }

    /** One write at a time, in order: the last song's pictures are the ones kept. */
    private val pictureFiles = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)

    private fun songOf(name: String) = File(cacheDir, "$name.song")

    /** The picture kept for [song], if it's that song's. */
    private fun cachedPicture(name: String, song: String?): Bitmap? {
        val of = songOf(name)
        // Kept by a build from before it was noted: taken as it is, once.
        if (of.exists() && runCatching { of.readText() }.getOrNull() != song) return null
        return File(cacheDir, name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }

    /** [cache] unless it's what's cached already; true when it was new. */
    fun cacheIfNew(path: String, payload: ByteArray): Boolean {
        val name = cacheName(path) ?: return false
        val cached = runCatching { File(cacheDir, name).takeIf { it.length() == payload.size.toLong() }?.readBytes() }.getOrNull()
        if (cached?.contentEquals(payload) == true) return false
        save(name, payload)
        return true
    }

    /** A DataItem the app isn't open for: the next launch (and the tile) opens on it. */
    fun cache(path: String, payload: ByteArray) {
        save(cacheName(path) ?: return, payload)
    }

    private fun cacheName(path: String): String? = when (path) {
        WearPaths.TRACK -> "track"
        WearPaths.LYRICS -> "lyrics"
        WearPaths.CLOCK -> "clock"
        else -> null
    }

    fun cachedTrack(): WearTrack? = runCatching {
        File(cacheDir, "track").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeTrack)
    }.getOrNull()

    fun cachedLyrics(): WearLyrics? = runCatching {
        File(cacheDir, "lyrics").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeLyrics)
    }.getOrNull()

    fun cachedClock(): WearClock? = runCatching {
        File(cacheDir, "clock").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeClock)
    }.getOrNull()

    private fun save(name: String, bytes: ByteArray) {
        runCatching { File(cacheDir, name).replaceWith { it.write(bytes) } }
    }

    /** [then]: once it's up, so what's read after it isn't put back. */
    private fun readCached(then: () -> Unit) {
        // Decoding the cached bitmaps is disk plus PNG work: off the main thread, like loadAsset.
        io.launch {
            val loaded = runCatching {
                val track = File(cacheDir, "track").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeTrack)
                val lyrics = File(cacheDir, "lyrics").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeLyrics)
                val cover = cachedPicture("cover", track?.key)
                val backdrop = cachedPicture("backdrop", track?.key)
                val clock = File(cacheDir, "clock").takeIf { it.exists() }?.readBytes()?.let(WearCodec::decodeClock)
                State(track = track, lyrics = lyrics, clock = clock, cover = cover, backdrop = backdrop)
            }.getOrNull()
            main.post {
                if (demo) return@post
                // Heard from the phone meanwhile: what it said is newer.
                if (loaded != null && (phone.track == null || loaded.clock?.supersedes(phone.clock) == true)) phone = phone.copy(
                    track = loaded.track, lyrics = loaded.lyrics, clock = loaded.clock,
                    cover = loaded.cover, backdrop = loaded.backdrop,
                )
                val clock = loaded?.clock
                val track = loaded?.track
                if (clock != null && track?.key == clock.key) {
                    sync.onWallClock(clock, SystemClock.elapsedRealtime(), System.currentTimeMillis())
                    if (local == null && phone.clock === clock) this@WatchRepository.clock.update(clock, sync.offsetMs ?: 0L, SystemClock.elapsedRealtime())
                }
                then()
            }
        }
    }

    companion object {
        private const val TAG = "SpicyWear"
        /** How long the watch waits for the phone's answer to a LOOKUP before saying it failed. */
        private const val LOOKUP_TIMEOUT_MS = 20_000L
        private const val PROTOCOL = "protocol"
        /** The same, once the phone has said it's looking. */
        private const val LOOKING_TIMEOUT_MS = 60_000L
        /** The states "Try again" has the phone look the song up from; null is lyrics that never came. */
        private val ASKED_ANEW = setOf(WearStatus.FAILED, WearStatus.NO_LYRICS, WearStatus.LOOKING, null)
        /** The commands made by hand, whose failing is worth a word. */
        private val ANSWERED = setOf(
            WearCommandType.PLAY_PAUSE, WearCommandType.NEXT, WearCommandType.PREVIOUS, WearCommandType.SEEK, WearCommandType.OPEN_ON_PHONE,
            WearCommandType.PLAY_QUEUE_ITEM, WearCommandType.PLAY_SEARCH, WearCommandType.CHOOSE_DEVICE,
        )
        /** The same, when no phone app is connected: just long enough for one to answer first. */
        private const val NO_PHONE_TIMEOUT_MS = 4_000L
        private const val LOOKUPS_KEPT = 8
        /** How long a phone's HELLO is an answer to ours, past the last retry; later it's the phone's own. */
        private const val GREETING_MS = 10_000L
        /** A picture or a font that takes longer than this to come over is given up on for now. */
        private const val ASSET_TIMEOUT_S = 30L
        /** The waits before each try for a picture that doesn't come. */
        private val PICTURE_RETRY_MS = longArrayOf(0L, 700L, 2_000L, 5_000L, 12_000L, 30_000L)
        private const val COVER_HOLD_MS = 1_800L
        private const val BACKDROP_HOLD_MS = 6_000L
        /** A player that hasn't started another song by now won't. */
        private const val NEW_SONG_WITHIN_MS = 6_000L
        private const val LOCAL_COVER_PX = 300
        private const val LOCAL_BACKDROP_PX = 24

        @Volatile private var instance: WatchRepository? = null

        fun of(context: Context): WatchRepository = instance ?: synchronized(this) {
            instance ?: WatchRepository(context.applicationContext).also { instance = it }
        }
    }
}
