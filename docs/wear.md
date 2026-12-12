# The Wear OS app

<p align="center">
  <img src="wear/lyrics.png" width="260" alt="Word-synced lyrics on a Galaxy Watch" />
  &nbsp;&nbsp;
  <img src="wear/transport.png" width="260" alt="The transport, with the progress ring" />
</p>

`/wear` is the watch half of Spicy Lyrics: word-synced lyrics for whatever is playing on the
phone, with the transport on the wrist. The phone does the looking up; the watch draws.

- **Phone** (`:app`): `com.tx24.spicyplayer.wear.WearBridge` writes the song, its lyrics and the
  clock to the Wear OS Data Layer, and `WearCommandService` takes the watch's commands.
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

Letter times come from the source when it times syllables; for word-synced lyrics the phone
synthesizes them for held words (held a second or more, two to seven letters, not RTL, never
background vocals), mirroring its own renderer's rules, so the watch's letter-by-letter swell
fires on any synced song.
| `/spicy/clock` | DataItem + Message | position, speed and playing | play, pause, seek, and while the watch is open |
| `/spicy/cmd` | Message | play/pause, next, previous, seek, volume up/down, hello, bye, ping — and the phone answers ping with pong | from the watch (pong from the phone) |

DataItems wait for the watch when it isn't connected, so the tile and the next launch open on
the last song. Messages aren't queued: a stale clock is worse than none.

**Time.** The phone stamps every clock payload with its wall clock. The watch reads the song's
position from that stamp and its own clock, so Bluetooth delays don't shift the lyrics. The watch
also pings every 30 s and the phone answers with pong stamped with its `elapsedRealtime`; the
shortest round trip among the last few pings wins and measures the offset between the two clocks
(`ClockSync.onPong`), so timing doesn't rely on the wall clocks alone. Until a ping has answered,
the offset comes from the wall clocks. A new position that disagrees by less than 400 ms is eased
in over 350 ms rather than jumped to.

**Nothing runs for no one.** The bridge is silent until the watch app says hello (or a watch
with it is found); the phone's holder follows the player only while a lyric widget is placed or
the watch app is open, and stops a minute after the watch's last heartbeat.

**The session the phone follows.** `bestSession` prefers a live local player with a song, then a
live remote one (Spotify Connect), and treats buffering and skipping as playing rather than
falling back to a paused session. That keeps Spotify working while it changes device or starts a
track. Music played **offline on the watch itself** is not a phone session, so the watch has
nothing to follow until playback moves to the phone.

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
  clock, one soft edge runs along each row, words lift as they start and held ones swell letter by
  letter — each letter fills at its own syllable's pace, swells and pushes its neighbours — and a
  finished line dims back after a moment. Spring is the
  other renderer: each word fills through its own width, swells, lifts and throws a halo on
  springs. `Settings → Motion → Style` switches; `Amount` (Full / Lite / Off) drops the halos or
  all motion.
- A long line is measured at full size and stepped down until it needs no more than two rows,
  rather than becoming a page of text.
- Breaks in the singing show three dots that fill in turn and close away before the next line.
- The crown or a drag scrolls the lyrics, with momentum, snapping to lines and ticking haptically as
  it crosses them; the scroll is bounded by the first and last lines, so it can't leave the song,
  and after four seconds the lyrics return to the line being sung. While a song plays, each new
  line gives a soft haptic tick (the Haptics setting turns it off). A tap on a line seeks there —
  any line while browsing, or straight onto a line that isn't the one being sung; a tap on the song's
  own line, or anywhere else, opens the transport. A rightward swipe on the first page (where the
  pager has no page before it) leaves the app.
- Lyrics with no timing open as a plain scrolling text page instead: the crown or a finger scrolls
  it, and since no word is ever sung the page steps no poses — the frame loop only moves the
  backdrop, and the whole-song measurement is skipped.
- The transport is a ring around the edge with the song's progress on it; dragging round the ring
  seeks and shows a thumb and the target time. Only a touch that starts on the ring scrubs, so
  the buttons and the pages behind keep their own taps. Inside it: the cover, the song's name, one
  meta line (artist and time), a small −/+ lyric-sync nudge (50 ms taps) when the lyrics are synced,
  and previous / play / next, each with a press bounce. It opens with
  a spring scale and fade over the lyrics, and closes after nine seconds. A tap closes it, a long
  press opens the settings — the same long press the lyrics take. The second page of the pager is
  the same transport full-screen; there the crown turns the phone's volume (one step per detent).
- A failed command (or no phone to send it to) says so in a short line at the bottom for a few
  seconds instead of failing silently; a heartbeat ping that isn't answered is not an error and
  says nothing.
- Ambient (wrist down) shows the current line plain white on black.

The background is the phone's Kawarp shader, run on the watch from the blurred cover the phone
sends. It is the phone's AGSL (domain warp, vignette, saturation, dithering and the CSS grading)
with the two finest noise fields dropped, which is what a watch's GPU can afford, and the warp
clock slowed for a wrist. Watches without a GPU canvas (or a software
emulator) get the blurred cover itself, drifting slowly; with no cover at all the song's colour is
built into a few soft fields. `Settings → Background` offers Kawarp, the still cover, the song's
colours and black, plus its dim and motion.

The words are measured once per line, each word on its own. A line at one tone — both neighbours,
most of the time — is a single draw; only the line with a word mid-sweep goes word by word, and
only the crossing word uses a gradient. A halo is a soft disc behind the word, not a blurred copy
of its glyphs: a gradient costs a fraction of a blur pass on a watch.

**The scroll is the phone's.** A move into the next line takes 480–750 ms, longer after a pause
and shorter when the line follows straight on, on the phone's own cubic-bezier(0.4, 0.1, 0, 1).
The rows below the line set off 25, 44, 56 and 63 ms after it, one after another, so the column
bends into place rather than sliding as a block, and the move may begin up to its own length
before the line starts, so the words arrive with the voice.

**What keeps it smooth.** One frame clock drives the lyrics, the background and the transport's
ring: nothing recomposes per frame (the position is passed as a `() -> Long` and read only in
draw blocks, and the time text updates once a second), and the whole-song layout is measured off
the main thread. The background shader draws into a layer a third of the screen and scales it up,
redrawing at 24 fps; its shade — the dim, the vignette and the bed under the words — is a layer of
its own that only repaints when the screen changes. A paused, settled screen stops drawing
altogether — zero frames in ten seconds while paused — and only checks the position a few times a
second. While the transport covers the lyrics, no word is posed and the lyrics canvas draws nothing —
only the ring and the seconds tick. With the background's motion off, the backdrop isn't redrawn
either. And if frames keep taking longer than a frame's worth (over 21 ms for forty-five in a row),
the halos switch themselves off until the watch catches up — the lyrics stay, the glow goes.
There's a baseline profile in the APK, so `adb install` gets the precompiled classes; finish with
`adb shell cmd package compile -m speed -f <pkg>`.

## Where the music comes from

The phone app reads the **phone's** media session — whatever Android reports as playing, which is
usually Spotify (including Spotify Connect) and can be any other player with a media session.
That's what notification access is for on the phone. The watch is only a screen for it: it never
looks for a player itself.

So music played **on the watch** is not followed. The Spotify app for Wear OS is a separate player
on the watch, and Android only lets an app read another app's media session with notification
access, which Wear OS has no settings page for. `Settings → Now` shows which phone and which
player are being followed, the lyrics' credit line (provider, who uploaded or made it) and its
songwriters, and says so in as many words.

## Settings

Settings are **on the watch** (the gear in the transport, or a long press on the lyrics), in the
same activity as the lyrics — a navigation destination, not a second activity — so opening them
doesn't tell the phone the watch has gone. Values are Compose state as well as preferences, so a
change redraws the lyrics behind the settings immediately; they live in one `WearSettings`
instance. The lyrics group has a live preview at the top.

- **Lyrics**: text size (Small to Giant), line width (Narrow / Normal / Wide), line spacing,
  lines on screen (one / three / five), alignment, font (the bundled Spicy face or the watch's
  own).
- **Motion**: Bloom or Spring, amount (Full / Lite / Off), glow, distance blur, fade sung lines,
  break dots.
- **Words**: romanization (off / under each line / replace the line), translation (off / under /
  replace the line), background vocals.
- **Background**: Kawarp, still cover, song colours or black; dim; moving background.
- **Timing**: lyric delay as a −/+ stepper (50 ms taps, both directions), tap a line to seek,
  keep the screen on, haptics.
- **Phone**: connection state, ask the phone again (with a "Asking the phone…" / "Looking for the
  phone…" note), open the phone's lyrics screen, reset the settings.

Empty and error states say what to do in one short sentence and their buttons fit a 192dp screen
(the column scrolls if it still doesn't fit). "Distance blur" blurs lines by their distance from
the sung one.

## Which build talks to which

The Data Layer only carries data between apps with the **same package name and signature** on
both devices. A debug watch build (`com.tx24.spicyplayer.next.debug`) therefore only talks to a
debug phone build, and a release watch build to a release phone build. A phone app built before
the watch existed has no bridge and advertises no capability, so the watch says "No phone yet"
however long it waits. Install both halves from the same source and variant.

## Debugging

`adb shell am start -a com.tx24.spicyplayer.wear.DEMO -n com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.WearActivity`
opens a made-up song (`Demo.kt`) in debug and profile builds, for looking at the screen with no
phone. The demo also supplies a cover, so the background shader has something to warp, and it
answers the transport (play/pause, seek, next, previous) itself; while the demo runs, Data Layer
updates and the cached song don't overwrite it. `com.tx24.spicyplayer.wear.DEMO_STATIC` (or the
"Demo, no timing" button on the empty state) opens the same words with no timing, for the static
lyrics page.

`:wear:assembleProfile` is the release code with the demo song enabled and the debug key, which
is how to measure the renderer without a phone. On the `wear6` emulator (454×454, host GPU
Metal) it renders the lyrics at about 56 fps with ~1.4% janky frames (90th percentile 26 ms), the
transport at ~57 fps with ~4% janky, and renders **0 frames in 10 s while paused**. The
emulator's software renderer cannot run a `RuntimeShader`, so it takes the blurred-still fallback
and is not a guide to a real watch's GPU.

Debug builds send nothing to analytics, and the bridge logs under `SpicyWear`.

## Not done yet

- The live tile and the watch-face complication read what the phone last sent and refresh on
  their own schedule (a tile cannot animate per word); the tile shows the current line and a
  play/pause button, the complication the song, its line, its mark in one tint, or the song's
  progress as a ranged value.
- Standalone playback on the watch (Spotify offline, for example) has no phone media session to
  follow.
- The Kawarp fallback on pre-Android-13 watches is a drifting still, not the warp.
- ~~Ongoing-activity integration, so the app returns with a tap on the watch face.~~ Done: while
  the app is open and a song plays, the watch face lists the app as an ongoing activity.
- Publishing to the Play Store needs the release keystore and a store listing.
