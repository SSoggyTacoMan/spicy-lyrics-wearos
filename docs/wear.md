# The Wear OS app

<p align="center">
  <img src="wear/lyrics.png" width="260" alt="Word-synced lyrics on a Wear OS watch" />
  &nbsp;&nbsp;
  <img src="wear/transport.png" width="260" alt="The player, with the progress ring" />
  &nbsp;&nbsp;
  <img src="wear/cover.png" width="260" alt="The cover page" />
</p>

`/wear` is the watch half of Spicy Lyrics: word-synced lyrics for whatever is playing on the
phone, with the player on the wrist. The phone does the looking up; the watch draws.

- **Phone** (`:app`): `com.tx24.spicyplayer.wear.WearBridge` writes the song, its lyrics and the
  clock to the Wear OS Data Layer, and `WearCommandService` takes the watch's messages. The parts
  that decide anything are plain Kotlin with tests of their own: `WatchState` (what's known about
  the watch), `WearOutbox` and `ClockGate` (what is sent, and when), `WatchLookups` (songs playing
  on the watch) and `WatchPayloads` (lyrics and failures as the watch takes them).
- **Shared** (`:wearproto`): the wire format (`WearCodec`), its models, the watch's clock
  (`WatchClock`, `ClockSync`), the rows the watch scrolls (`WearTimeline`) and how they animate
  (`WearAnimator` and the phone's `BloomMotion`). Plain Kotlin, so its tests run without an
  Android SDK.
- **Watch** (`:wear`): `WatchRepository` reads the Data Layer, `LyricsCanvas` draws, and
  `WearSettings` keeps the watch's own display settings.

## What goes over the connection

| Path | Kind | What | When |
|---|---|---|---|
| `/spicy/track` | DataItem | the song, its cover, and the blurred cover the watch's background shader samples | a new song, or a new cover |
| `/spicy/lyrics` | DataItem | the lines, word and letter times included, and the credit | the lyrics arrive or change |
| `/spicy/clock` | Message, and now and then a DataItem | position, speed and playing | play, pause, seek, and every few seconds while the watch is open; stored on a change and every 30 s |
| `/spicy/cmd` | Message | play/pause, next, previous, seek, volume up/down, hello, bye, ping, open on phone, retry, play a song from the queue, play a song by its name, choose the output device; the phone answers with pong, hello, ack and nack | from the watch, and the phone's answers |
| `/spicy/lookup` | Message | title, artist, album and length of a song playing on the watch, whether to romanize it, and whether to ask past what's kept | from the watch |
| `/spicy/player` | Message | the player's volume and its highest step, whether it's buffering, the next song in its queue, the device it plays on, and whether it takes a song by name | any of it changes, and on a hello |
| `/spicy/queue` | Message | the player's queue from the song playing on: up to 24 songs, each with a tiny cover while they fit in 72 kB together | the queue or the song changes, and on a hello |
| `/spicy/progress` | Message | how far a lyric lookup has got, for either song | with each step |
| `/spicy/energy` | DataItem | how loud the song is along its length, one byte every half second | the song has an analysis, and the watch's background moves |
| `/spicy/settings` | DataItem | the look the phone sets for the watch, as named values | it changes, and on a hello |
| `/spicy/look` | Message | the settings the watch has now, for the phone to show | from the watch, on opening and when one changes |
| `/spicy/font` | DataItem | the phone's own lyrics font (up to 6 MB) | another is picked |
| `/spicy/lyrics` | Message | the lyrics for that song, keyed `watch:<title>\u001f<artist>`: first "looking", then the answer | the phone's answers to a lookup |

Letter times come from the source when it times syllables; for word-synced lyrics the phone
synthesizes them for held words (held a second or more, two to seven letters, not RTL, never
background vocals), mirroring its own renderer's rules, so the watch's letter-by-letter swell
fires on any synced song.

**Versions.** `WearProtocol.VERSION` travels in a hello's argument and in the phone's answer to it;
a build from before it was sent counts as 0. Everything it added is appended, so either half can be
the older one:

- A failed lookup carries a `WearFailure` after the credit: the reason (no sources on, offline, rate
  limited, server error, sources unavailable, unknown track, couldn't be displayed, unknown) and
  whether asking again could help. An older watch stops reading before it and shows its general
  message; a reason this build doesn't know reads as unknown.
- The phone answers each command with an ack, or a nack saying why not (the watch is switched off,
  no notification access, nothing playing, a player that can't seek). The watch says so, and "Your
  phone didn't answer" when neither comes in 4 s.
- A lookup is laid out as a command, since an older phone reads every message as one whatever its
  path and would otherwise take it for a transport command. The answer is a Message rather than the
  `/spicy/lyrics` DataItem, so the phone song's lyrics stay where they are.

- Version 2 added `/spicy/player`, `/spicy/progress`, `/spicy/energy`, `/spicy/settings` and
  `/spicy/font`, all from the phone. The Messages go only to a watch that says it's version 2, and an
  older one ignores the DataItems. A newer watch with an older phone shows what it always did: "Volume
  up" without a level, the bundled font, its own settings. The
  look travels as names and values, so a setting, or a choice, only one side knows is left alone.
  The hello's flags also say whether the background moves and whether the watch can run its shader.

- Version 3 added `/spicy/queue`, the device in `/spicy/player`, and the commands and refusals that go
  with them (`PLAY_QUEUE_ITEM`, `PLAY_SEARCH`, `CHOOSE_DEVICE`). A version 3 watch with an older phone
  leaves the queue, the device page and the search out of the player, and has the next song's name from
  version 2. A bye now says whether the song stays on the watch face, so the phone goes on sending it;
  an older phone reads the bye it always did.

**Sending.** One send at a time, packed off the main thread. A clock still waiting is replaced by the
next one and goes behind the song it belongs to. The cover and the lyrics are packed once and kept
while they stay the same; the lyrics are rebuilt only when the song, the lyrics, the notice or the
romanization changes. A hello, or the watch coming back into reach, sends them again with a new
stamp, so the watch hears of them even if nothing in them changed.

DataItems wait for the watch when it isn't connected, so the tile and the next launch open on
the last song. Messages aren't queued: a stale clock is worse than none.

**Translations.** The watch draws the translation each line carries. Besides the source's own,
the phone sends the one on its lyrics screen, and with "Translate automatically" on it translates
what it looks up for the watch, with the screen closed too: the same translator, consent and cache
as the screen (`AutomaticTranslation`), and nothing without them. A song playing on the watch
itself waits at most 4 s for it. The phone's widget still shows only the source's own.

**Time.** The phone stamps every clock payload with its wall clock. The watch reads the song's
position from that stamp and its own clock, so Bluetooth delays don't shift the lyrics. The watch
also pings every 18 s and the phone answers with pong stamped with its `elapsedRealtime`; the
shortest round trip among the last few pings wins and measures the offset between the two clocks
(`ClockSync.onPong`), so timing doesn't rely on the wall clocks alone. Until a ping has answered,
the offset comes from the wall clocks. A new position that disagrees by less than 400 ms is eased
in over 350 ms rather than jumped to. A clock stamped before the one the watch has is dropped: it
comes by two roads, and the slower one would pull the song back.

**Nothing runs for no one.** The bridge is silent until a watch app says hello. The phone's holder
follows the player only while a lyric widget is placed or a watch app is open, and each watch counts
as closed when it says bye or has been quiet for 55 s (`WearProtocol.OPEN_FOR_MS`, on a timer of its
own). A hello goes again after 1, 2, 4 and 8 s until it's answered by a hello, whatever else the phone
sends meanwhile; until then the screen goes by the version the phone last had. The lyrics say the phone isn't
connected only once it has been out of reach for 8 s. Switching the watch off in the
phone's settings stops all of it at once and tells an open watch, which says so.

**Failures.** The phone keeps the reason the lyrics screen would show (`NoticeKind`) through
`BackgroundLyrics` and `NowPlayingHolder`, and the watch shows the same headline with one short line
of its own (`WearNotices`), with "Try again" where that could help. A hello makes a lookup that failed, or was
never made, again; "Try again" (retry) also goes past a cached "no lyrics".

**A new song.** The holder hands the watch the first timed lyrics a source gives and swaps in better
ones as they come, rather than waiting for every source ranked above it. While a watch is open and the
phone's lyrics screen isn't, it also looks up the next three songs in the player's queue, so most song changes
have their lyrics in the cache already. The lyrics the phone's screen found are kept for the holder
(`ScreenLyrics`), and if the screen finds none in 12 s the holder looks for itself.

**The session the phone follows.** `bestSession` prefers a live local player with a song, then a
live remote one (Spotify Connect), and treats buffering and skipping as playing rather than
falling back to a paused session. That keeps Spotify working while it changes device or starts a
track. Music played **on the watch itself** is followed by the watch, not the phone (see
[Where the music comes from](#where-the-music-comes-from)).

## On the watch face

While a song plays the app is an ongoing activity (`OngoingSong`): the watch face shows it as a chip, and
a tap opens the lyrics. With "Song on the watch face" on (`Settings → Controls`) the chip stays after the
app is closed: the watch's bye asks the phone to go on sending the song, and `WatchDataService` keeps the
chip on it. It goes at the song's end, after ten minutes paused, or when the setting is switched off.

One UI Watch also lists the phone's own player there, as it does for every phone app with a media session,
and a tap on that one opens the watch's Media Controller. It belongs to the system and no app can point it
elsewhere, which is why the app keeps a chip of its own.

## Building and installing

Both halves must come from the same variant: a debug watch app talks to a debug phone app, and a
release watch app to a release phone app. Both builds share the application id
(`com.tx24.spicyplayer.next`) and, locally, the debug keystore.

```sh
# debug, for development
./gradlew :app:assembleDebug :wear:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r wear/build/outputs/apk/debug/wear-debug.apk

# release-like, for measuring: signed with the debug key locally
./gradlew :app:assembleRelease :wear:assembleRelease
```

The GitHub-release phone APK is signed with the project's release key, not the debug key. A
watch app built on your machine is signed with the debug key, so it cannot pair with that APK.
For a real pair use both builds from this repository, both debug or both release; the Data Layer
requires the same package **and** the same signature on both devices.

The watch app is not standalone: it needs the phone app with notification access granted.

## The watch's settings, on the phone

Settings → Watch shows the watch's screen with the song that's on, and under it the watch's own
settings as they are now, to change from there. `LookSettings` in `:wearproto` lists the ones both sides
know; `LookMetrics` gives both the same sizes, so the preview is honest.

- **The last change has it.** The watch tells the phone its settings on opening and whenever one changes
  (`/spicy/look`). A choice made on the phone goes to the watch with the time it was made (`pickedAt`), and
  the watch takes each once (`LookSync`), so a change on either side stands until the other side makes one.
  A watch that's away gets it when it's back, over what was changed on it meanwhile: the two clocks aren't compared.
- **Following the phone.** What the phone's own lyrics settings suggest (`PhoneLookDefaults`) is where a new
  watch app starts, and with "Follow my phone's lyrics settings" on it goes on applying to whatever nobody has set for
  the watch. Only settings somebody has touched on the phone suggest anything. The watch can stop following
  too (`Settings → Phone`). "Reset to match my phone" drops every choice made for the watch, on both sides.
- **An updated watch app** from before this keeps what was set on it.
- **The font.** The font file picked for the phone's lyrics goes over once and is kept on the watch; until
  it has come, or if it's over 6 MB, the bundled face is drawn.

## The screen

- The line being sung sits a little above the middle (exactly the middle when only one line is
  shown), at the watch's own text size; the lines around it keep their own wrapping, a size down
  and dimmer, fading into the screen's rim rather than being cut off under the clock. A line
  coming up from below grows and brightens over a moment instead of changing shape in a frame,
  which is what makes the change of line read as the song moving. The duet partner's line takes
  the song's colour, softened, and leans to its side of the column, as the phone's duet columns
  do. `Settings → Lines on
  screen` chooses the line alone, three lines or five; `Text size`, `Line width`, `Line spacing`
  and `Alignment` shape it further.
- Bloom, the default, uses the phone's `BloomMotion`: the lyrics run 33.5 ms behind the song's
  clock, one soft edge runs along each row, words lift as they start and settle after their line,
  and held ones (a second or more, two to seven letters, not right to left, never background
  vocals) swell letter by letter, as one word across glued syllables, then ease back. A finished
  line dims back after a moment; lines at rest are as dim as the phone's. Spring is the
  other renderer: each word fills through its own width, swells, lifts and throws a halo on
  springs, and the column moves as one block as the line starts. `Settings → Motion → Style` switches; `Amount` (Full / Lite / Off) drops the halos or
  all motion.
- Under Spring a word is done before the next one starts (`SpringMotion.sweepEnds`), its swell settles
  within itself, and the column moves on a critically damped spring that keeps its speed from one line
  into the next. A line finishes its last word before the column leaves it.
- A long line steps down by 8% to save a row and past that wraps onto more rows, never under 14 sp nor
  under about three quarters of the chosen size (`LineFit`). It's never cut off.
- Breaks in the singing show three dots that fill in turn, each swelling and glowing as a slow wave runs
  through them, and close away before the next line. The row is lower than a line of words and the
  next line is on the screen under it, so a break doesn't look like the song's end.
- As a song starts, and as the screen opens, a strip with its cover, name and artist stands in the
  clock's place for 3.6 s, and one along the bottom names the next song. The next song is named again in
  the last half minute (`SongStrips`; songs under 75 s are left alone). A tap on the first opens the
  player, on the second the queue. `Settings → Controls` has a switch for each.
- A new song keeps the last one's background until its own cover has come (`PictureHold`), so the screen
  goes from one to the other rather than through black, and the words fade out before the new ones come up.
- Until a song's lyrics are here the screen shows its name at the top and three breathing dots
  (`LoadingDots`, the phone's too), and says nothing else: they come up after 0.45 s, so a quick song change
  has none. After 30 s it's a failure, said as one, with "Try again".
- The words are laid out a few rows ahead of the song first and the rest behind it, so a long song doesn't
  hold the screen up.
- Right-to-left words fill from the right and are cut out of the whole line, so joined letters
  stay joined across syllables.
- The words ease up over 300 ms on opening, on a new song and on waking.
- The crown or a drag scrolls the lyrics, with momentum, snapping to lines and ticking haptically as
  it crosses them; the scroll is bounded by the first and last lines, so it can't leave the song,
  and after four seconds the lyrics return to the line being sung. While a song plays, each new
  line gives a soft haptic tick (the Haptics setting turns it off). A tap on a line seeks there:
  any line while browsing, or straight onto a line that isn't the one being sung; a tap on the song's
  own line, or anywhere else, opens the player over the lyrics. A rightward swipe on the first page (where the
  pager has no page before it) leaves the app. A tapped line lights for a moment, and a seek moves
  the ring and lyrics at once. Past the first and last lines the column resists and springs back.
  The first time synced lyrics show, a note says what a tap and a long press do.
- Back closes the seek dial, then the player over the lyrics, then goes from the cover or the list to the
  player, then to the lyrics, before it leaves the app.
- Lyrics with no timing open as a plain scrolling text page instead: the crown or a finger scrolls
  it, and since no word is ever sung the page steps no poses. The frame loop only moves the
  backdrop, and the whole-song measurement is skipped.
- **The player** is the page to the right of the lyrics, and the same view opens over them on a tap. It's
  laid out on the circle: every part has its own place, measured from the centre as a share of the screen,
  so a long name moves nothing. A white progress ring runs along the rim. Inside it: the song's name
  and artist, one line each; play on a white disc dead centre, turning into pause,
  with the phone's skip glyphs either side; one line under it, the device the music plays on when that isn't
  the phone, else the elapsed and total time (a tap swaps the length for what's left); and two buttons at the foot, the device and the queue (the settings over the lyrics, and with an older phone).
  A song, artist or device whose name doesn't fit rolls sideways here, on the cover page, in the lyrics' strips and in the lists (a name there takes two lines first) (`RollingText`), and ends in an ellipsis with less motion asked for.
  The glass is smaller than the area that takes the touch, which is never under 48 dp. The glyphs and
  glass are copies of the phone's (`ui/theme/Glyphs.kt` and `ui/theme/SpicyChrome.kt` in `:wear`); keep
  them in step with `ui/controls/TransportGlyphs.kt` and `ui/theme/SpicyTokens.kt` in `:app`. Over the
  lyrics it closes after nine seconds, or on a tap; a long press opens the settings, as on the lyrics.
- **Seeking.** Holding play turns the whole screen into a dial (`SeekDial`): everything but the ring steps
  aside for the time it would go to and the line sung there. The finger can lift first. Then a turn round
  the screen, anywhere on it, moves through the song, one turn for the whole of it, and letting go plays
  from there; or the crown moves it a second a click, and it plays 1.5 s after the last one. Left alone for
  5 s, tapped without a turn, or on back, it closes and nothing moves. Dragging the ring itself
  seeks too, to where it's let go.
- **Swipe up** from the player for the cover over the whole screen, with the song's name at its foot. Two
  taps pause or play, a push to the side changes the song, the cover following the finger.
- **Swipe down** for the list: search, the queue, the device, the songs this watch has shown, the
  lyrics' delay, "Open on phone" and the settings. A row is there only when it leads somewhere. Search
  takes a song by voice or keyboard, looks among the queue and the recent songs, and offers to have the
  phone's player look for it, where that player takes a song by name. Spotify says it does, but acts only
  for the assistant (a name, a link and a media ID were all ignored), so with it the search stays in the
  queue, and a recent song can be started only while it's in there. There's no music library: the watch
  only shows what the player on the phone shares.
- **The queue** shows the song that's on and what comes after it, with covers; a tap plays one. **Playing
  on** names the device with its volume and opens the phone's own output picker ("Choose on phone"):
  Android lets no app move another app's music. A player that can't do one of these says so.
- **Side buttons.** On a watch with a button the system leaves to apps, one press plays or pauses, two
  skip and three go back (`ButtonPresses`). A Galaxy Watch keeps both of its own.
- On the player and the cover the crown turns the volume (one step per detent, with the level shown beside
  the crown and in words), the player's own where it plays elsewhere, such as Spotify Connect; a player
  that sets its own says so.
- While the player is buffering an arc turns round the pause button, once it has taken 0.4 s. While
  lyrics are being looked for, the notice says how it's going: what's saved on the phone, how many
  sources have answered of how many asked, or that they're found and being made ready.
- A failed command (or no phone to send it to) says so in a short line at the bottom for a few
  seconds instead of failing silently; a heartbeat ping that isn't answered is not an error and
  says nothing.
- If the phone drops out of reach, the lyrics kept from before say "Phone not connected" and how
  long ago they were synced; the tile does the same after ten minutes of silence.
- Ambient (wrist down) shows the current line and the time, plain on black, whichever page was up, a long
  line wrapped over up to five rows, moved a few dp each minute where the screen asks for burn-in protection. Paused, or with no
  synced words, nothing wakes it on a timer.
- With "Remove animations" or the watch's battery saver on, nothing moves or grows and the background holds still.
  Motion set to None does the same for the lyrics alone; with "Smooth scrolling" off the words still move and
  the column jumps to its line; "Moving background" is its own switch. Words still fill as they're sung and a new line fades in where it stands: switched
  on and off in a frame, they flicker. The saved settings aren't touched.

The background is the phone's Kawarp shader, run on the watch from the blurred cover the phone
sends. It is the phone's AGSL (domain warp, vignette, saturation, dithering and the CSS grading)
with the two finest noise fields dropped, which is what a watch's GPU can afford, and the warp
clock slowed for a wrist. The clock is the phone's (`MotionClock` in `:core`): with the song's loudness
from the phone it runs faster and swells through loud passages, and it nearly stops with the music. The
phone looks the loudness up only while the watch app is open with a moving background, and not at all with
its own Beat reactive background off. Watches without a GPU canvas (or a software
emulator) get the blurred cover itself, drifting slowly; with no cover at all the song's colour is
built into a few soft fields. `Settings → Background` offers Kawarp, the still cover, the song's
colours and black, plus its dim and motion.

The words are measured once per line, each word on its own. A line at one tone (both neighbours,
most of the time) is a single draw; only the line with a word mid-sweep goes word by word, and
only the crossing word uses a gradient. A halo is a soft disc behind the word, not a blurred copy
of its glyphs: a gradient costs a fraction of a blur pass on a watch.

**The scroll is the phone's.** Under Bloom, a move into the next line takes 480–750 ms, longer after a pause
and shorter when the line follows straight on, on the phone's own cubic-bezier(0.4, 0.1, 0, 1).
The rows below the line set off 25, 44, 56 and 63 ms after it, one after another, so the column
bends into place rather than sliding as a block, and the move may begin up to its own length
before the line starts, so the words arrive with the voice.

**What keeps it smooth.** One frame clock drives the lyrics, the background and the transport's
ring: nothing recomposes per frame (the position is passed as a `() -> Long` and read only in
draw blocks, and the time text updates once a second), and the whole-song layout is measured off
the main thread. The background shader renders into an offscreen buffer a third of the screen and
scales it up, redrawing at 24 fps; its shade (the dim, the vignette and the bed under the words) is
a buffer of its own that only repaints when the screen changes. A paused, settled screen stops drawing
altogether (zero frames in ten seconds while paused) and only checks the position a few times a
second. While the transport covers the lyrics, no word is posed and the lyrics canvas draws nothing;
only the ring and the seconds tick. With the background's motion off, the backdrop isn't redrawn
either. If frames keep running long (over 21 ms), `QualityGovernor` sheds one thing at a time:
the halos, then background frames (24 → 20 → 16 fps), then the background's motion and distance
blur, and takes them back after about ten seconds on time. `Settings → Performance → Power` caps
it: Smooth, Balanced (16 fps background) or Battery (still background, no halos). `FramePathTest`
keeps the animator's allocations and time small over a long song.
There's a baseline profile in the APK, so `adb install` gets the precompiled classes; finish with
`adb shell cmd package compile -m speed -f <pkg>`.

## Where the music comes from

The phone app reads the **phone's** media session: whatever Android reports as playing, which is
usually Spotify (including Spotify Connect) and can be any other player with a media session.
That's what notification access is for on the phone.

The watch can also follow a player **on the watch itself** (Spotify for Wear OS, say). Android
only lets an app read another app's media session with notification access, and Wear OS has no
settings page for that, so it's granted once over adb:

```sh
adb shell cmd notification allow_listener com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.data.WatchPlayerListener
```

(`com.tx24.spicyplayer.next` for a release build, `.profile` for a profile build.) The grant lasts
through reboots and app updates and goes with an uninstall or
`adb shell cmd notification disallow_listener …`. With it, `WatchPlayerListener` (an empty
notification listener, there only for the grant) lets `WatchPlayback` read the watch's sessions:

- A session **playing on the watch** wins over the phone. One the watch was following that's
  paused stays on screen while the phone isn't playing either, so the transport can start it
  again; once the phone plays, the phone's song is back (`LocalPlayback.pick` in `:wearproto`).
  The watch's mirror of the phone's player (`com.samsung.android.wearable.media.sessions` on a
  Galaxy Watch, `com.google.android.wearable.media.sessions` on others) is never one of these:
  that song is the phone's, and the phone's own feed has it with better timing.
- Its names and position come from the watch's own `MediaController`; the position runs through
  the same `WatchClock` as the phone's, stamped on the watch's clock with no offset.
- Its lyrics come from the phone: the watch asks on `/spicy/lookup`, the phone cleans the names as it
  does its own songs' and looks it up as the widget does (`BackgroundLyrics`: the Lyrics Manager,
  the song's chosen source, the disk cache, then the sources) and answers on `/spicy/lyrics`.
  `WatchLookups` runs one lookup per song however often it's asked for, drops it once the watch has
  moved on or closed, and keeps the last eight answers apart from the phone's own song. The watch
  shows the loading dots until the answer, says the lookup failed after 20 s without a word from
  the phone (60 s once it has said it's looking; 4 s, and "Phone app not found", when no phone app
  is connected), keeps the last few answers of its own, and asks again on "Try again" or when the
  phone comes back. The watch still never calls a lyrics API or holds a key.
- The transport (play/pause, skip, seek, and the crown's volume on the player) goes to the
  watch's player and the watch's own volume.

Without the grant nothing of this runs and the watch follows the phone exactly as before.
`Settings → About` says which is being followed ("This watch" / "Phone"), which player and lyric
source, the lyrics' credit line (provider, who uploaded or made it) and its songwriters, and
shows the grant command when it isn't given.

## On the phone: Settings → Watch

The page opens on a card that says how the watch is doing, kept current from `WearBridge.state`:

| State | When | What it offers |
|---|---|---|
| Off | "Send lyrics to the watch" is off | Turn on |
| Needs notification access | the phone can't see its players | Open notification access |
| Connected | a watch app is open (hello, then heartbeats) | Check again |
| Watch app closed | a watch in reach has the app, not open | Open on the watch, Check again |
| No watch app yet | a watch is connected, no matching app answers | How to install, Check again |
| No watch found | nothing is connected; names the last watch seen | Bluetooth settings, Check again |
| No watch set up | the phone has never seen a watch and has no Wear OS service | Check again; the text says to pair one first |
| The watch isn't getting the lyrics | the last send failed | Send again |
| Couldn't check for a watch | Play services failed | Check again |

Until the watch app has answered, the card also lists the four steps there are (notification access, a
watch in reach, the app on it, the app open), ticked as far as they're done (`WatchStep` in
`WatchStatusText.kt`), so what's left is always the first one without a tick. "Open on the watch" sends the
watch a link only the watch app of the same build answers.

It's read from what's connected now; only the last watch's name, ID and time are kept, to name it.
The Data Layer tells when an app comes into reach but not when a bare watch connects, so the page
asks again every 15 s while it's open. Settings → Advanced → Copy debug info has a "Watch" section
with the same state, both protocol versions and when something was last sent, without device IDs.

## Settings

Settings are on the phone too ([above](#the-watchs-settings-on-the-phone)). On the watch (the gear in the player, the list over it, or a long press on the lyrics) they are in the
same activity as the lyrics (a navigation destination, not a second activity), so opening them
doesn't tell the phone the watch has gone. Values are Compose state as well as preferences, so a
change redraws the lyrics behind the settings immediately; they live in one `WearSettings`
instance. A round screen shows about three rows, so the settings are a short menu and a page for each
subject (`SettingsPage`), every page a destination of its own that a swipe leaves. They wear the phone's
purple: the lavender ramp and ink, tinted rows with a hairline edge and the phone's toggles. A choice opens
over the whole screen with the chosen one lit.

- **Text**: a live preview, size (Small to Giant), lines on screen (one / three / five), spacing, alignment, font
  (the bundled Spicy face, the watch's own, or the phone's once it has sent one), width, following the
  watch's font size (off by default).
- **Motion**: animations (Full / Lite / None), Bloom or Spring, smooth scrolling, glow, fade sung lines, dots in breaks, distance blur.
- **Words**: romanization (off / under each line / replace the line), translation (off / under /
  replace the line), background vocals.
- **Background**: Kawarp, still cover, song colours or black; moving; dim; accent; power mode.
- **Controls**: lyric delay as a −/+ stepper (50 ms taps, both directions), the song's name at the start and
  the next song at the end, tap a line to seek, the song on the watch face, keep the screen on, haptics (and "Try the haptics": a detent, a line, a choice, a refusal), and every gesture the app takes.
- **Phone**: connection state, open the phone's lyrics screen, reload the lyrics, following the phone's settings and undoing what was changed here,
  test the connection and see the round trip. Debug and profile builds can copy diagnostics, which are also logged
  under `SpicyWear`.
- **About**: what's being followed and how, the credits, where the song comes from, and the reset (a second
  tap confirms).

A row that differs from a new install has a small dot. `Settings → About` also shows the lyrics'
timing, how long ago the phone was heard, both protocol versions and the drawing quality, and says
to update whichever app is older.

Empty and error states say what to do in one short sentence and their buttons fit a 192dp screen
(the column scrolls if it still doesn't fit). Before the first song the empty state is a short
checklist: the phone app found, answering, then something playing. "Distance blur" blurs lines by
their distance from the sung one.

**Screen readers.** The sung line is read as it changes; the lyrics page offers actions to show the
controls, open the player and open the settings; the ring is an adjustable song position;
transport buttons name the player; switches, choices and changed rows are announced; short notes
are live regions. Cover accents are lightened until they read on black (4.5:1).

## Phone and watch features

| Phone feature | On the watch |
|---|---|
| Word-synced, line-synced and untimed lyrics | Supported |
| Bloom and Spring motion, motion amount | Adapted to the watch's size |
| Romanization and translation (under, replace) | Supported; the phone sends them |
| Duets, background vocals, break dots | Supported |
| Right-to-left lyrics | Supported |
| Kawarp background, still cover, song colours, black | Adapted: fewer noise fields, a third resolution |
| Lyric sources, Lyrics Manager, per-song choice | On the phone; the watch shows the answer |
| Lyric delay | The phone's, plus the watch's own nudge |
| Tap a line to seek, transport, volume | Supported, with the volume's level |
| Custom lyric font | Supported up to 6 MB; bundled or system font otherwise |
| Settings sync from the phone | Supported for the look they share; the watch's own changes stay |
| Loudness-driven background | Supported, slower for a wrist |
| Animated covers, Spotify Canvas | Not on the watch |
| Queue | Supported where the player shares it: up to 24 songs, and playing one of them |
| Playing On (the device line) | Supported, with the volume; choosing another is done on the phone |
| Smooth scrolling | Supported, synced |
| Search | By name, in the player on the phone; with Spotify, in its queue; no library |
| Credits pages, share cards | Not on the watch |

## Which build talks to which

The Data Layer only carries data between apps with the **same package name and signature** on
both devices. A debug watch build (`com.tx24.spicyplayer.next.debug`) therefore only talks to a
debug phone build, and a release watch build to a release phone build. A phone app built before
the watch existed has no bridge and advertises no capability, so the watch says "No phone yet"
however long it waits. Install both halves from the same source and variant.

## Debugging

`adb shell am start -a com.tx24.spicyplayer.wear.DEMO -n com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.DebugDemo`
opens a made-up song (`Demo.kt`) in debug and profile builds, for looking at the screen with no
phone. The demo also supplies a cover, so the background shader has something to warp, and it
answers the transport (play/pause, seek, next, previous) itself; while the demo runs, Data Layer
updates and the cached song don't overwrite it. `com.tx24.spicyplayer.wear.DEMO_STATIC` opens the same
words without timing. Both actions require the protected DebugDemo alias in debug or profile
builds. Leaving the app or launching it normally returns to live playback.

For measuring and capturing a watch with no hand on it, the demo intent also takes extras (debug
and profile builds only, `DemoHooks` in `WearActivity.kt`): `--ez motion false|true` sets
Background → Moving background, `--es background kawarp|cover|song|black` the background style
(both are saved, as if set in Settings), `--es status loading|failed` leaves the song without its lyrics, and `--es open <page>` opens one of `transport` (the player
over the lyrics, which stays up here), `player`, `seek`, `cover`, `browse`, `search`, `queue`, `recent`, `device`, `delay` or
`settings` (`settings/Text` and so on for one of its pages):

```sh
adb shell am start -a com.tx24.spicyplayer.wear.DEMO --ez motion false --es open transport \
  -n com.tx24.spicyplayer.next.profile/com.tx24.spicyplayer.wear.DebugDemo
```

`:wear:assembleProfile` is the release code with the demo song enabled and the debug key, which
is how to measure the renderer without a phone. On the `wear6` emulator (454×454, host GPU
Metal) it renders the lyrics at about 56 fps with ~1.4% janky frames (90th percentile 26 ms), the
transport at ~57 fps with ~4% janky, and renders **0 frames in 10 s while paused**. The
emulator's software renderer cannot run a `RuntimeShader`, so it takes the blurred-still fallback
and is not a guide to a real watch's GPU.

`tools/wear_smoke.sh <serial> <wear-debug.apk>` opens the demo's lyrics, player, its pages, settings and
untimed page on an emulator or watch and fails if one of them crashes the app; CI runs it on the
oldest and newest Wear OS the app supports.

Debug builds send nothing to analytics, and the bridge logs under `SpicyWear`.

## Not done yet

- The live tile and the watch-face complication read what the phone last sent and refresh on
  their own schedule (a tile cannot animate per word); the tile shows the current line and a
  play/pause button, the complication the song, its line, its mark in one tint, or the song's
  progress as a ranged value.
- Music played on the watch needs the one-time adb grant above; the tile and complication still
  show the phone's song.
- The Kawarp fallback on pre-Android-13 watches is a drifting still, not the warp.
- Publishing to the Play Store needs the release keystore and a store listing.
