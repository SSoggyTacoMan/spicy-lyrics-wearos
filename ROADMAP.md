# Spicy Lyrics for Wear OS — status and roadmap

A watch app for [Spicy Lyrics](https://spicylyrics.org): the same word-synced lyrics as the phone,
on a Galaxy Watch or Pixel Watch, with the transport on the wrist. Built as a fork of
[`spicylyrics/mobile`](https://github.com/spicylyrics/mobile) (AGPL-3.0), so the lyric sources,
matching, parsing and the lyric clock are the ones the phone already uses.

**Repository:** <https://github.com/SSoggyTacoMan/spicy-lyrics-wearos>
**App id:** `com.tx24.spicyplayer.next` (debug: `.debug`, profile: `.profile`)
**Watch:** Compose for Wear OS, min SDK 30, target SDK 36
**Phone:** the existing app plus a Wear bridge, the session picker fix, the Watch settings page,
and the phone polish pass in section 9.

---

## 1. Status at a glance

| Area | State |
|---|---|
| Word-synced lyrics on the watch | ✅ working, verified on the emulator and a Galaxy Watch 6 (demo, 60 fps, < 0.5% janky) |
| Phone → watch song, lyrics, clock | ✅ working (Data Layer) |
| Player (transport, seek dial, cover page, queue, device, search) | ✅ working on a Galaxy Watch 6 with Spotify on a Pixel 9, search included |
| Settings on the watch (25+ options) | ✅ working, verified |
| Bloom and Spring motion, from the phone's code | ✅ both implemented and seen on a Galaxy Watch 6 |
| Kawarp shader background on the watch | ✅ implemented; fallbacks for old/software GPUs. On a Galaxy Watch 6 it costs 7–8 ms of GPU time per frame when moving (over the 4 ms target) |
| Tile and complication | ✅ implemented; the tile is rendered on a Galaxy Watch 6, the complication not yet seen on a face |
| Ambient (wrist-down) | ✅ implemented, long lines wrap; not yet seen on a watch |
| Watch-face chip that opens the lyrics | ✅ implemented, stays while the song plays with the app closed; opens the lyrics on a Galaxy Watch 6 |
| Demo song for debug builds | ✅ working |
| Real phone + real watch pairing | ✅ working, Pixel 9 and Galaxy Watch 6 |
| Watch-local playback (Spotify on the watch) | ✅ built and unit-tested; not yet tried with a real player |
| Release signing, Play Store | ⛔ not started |

Local checks that pass: `:wearproto:test`, `:core:test`, `:app:assembleDebug`,
`:wear:assembleDebug`, `:wear:assembleProfile`.

Verified on the emulator (Wear OS 6, 454 px round, software GL): lyrics, duet tint, background
vocal lines, word sweep, line changes, transport ring with drag-to-seek, settings with the live
preview and the new *Now* section, the empty state, the demo song, paging to the song page.

---

## 2. How it works

```
┌──────────────── phone (:app) ────────────────┐        ┌────────────── watch (:wear) ─────────────┐
│ MediaSession (Spotify, YouTube Music, …)     │        │ WatchRepository                          │
│   ↓ notification access                      │        │   ├─ StateFlow<State> (track, lyrics,    │
│ NowPlayingHolder (follows the player,        │        │   │   clock, cover, backdrop, connected) │
│   looks lyrics up, keeps the lyric clock)    │        │   ├─ WatchClock (position from the       │
│   ↓ WatchFeed                                │        │   │   phone's stamps, eased)             │
│ WearBridge ── DataItems + Messages ─────────►│───────►│   └─ disk cache (opens with no phone)    │
│   ↑ WatchFeed commands                       │        │                                          │
│ WearCommandService ◄──── /spicy/cmd ─────────│◄───────│ LyricsCanvas ← WearAnimator ← lyrics     │
└──────────────────────────────────────────────┘        └──────────────────────────────────────────┘
```

**The phone looks things up; the watch draws.** The watch never calls a lyrics API and holds no
key. It also never asks Android what is playing: the phone's `MediaSession` is the only source,
which is why the transport names the player (e.g. `SPOTIFY`) above the title.

### The wire (Wear OS Data Layer)

| Path | Kind | Carries | When |
|---|---|---|---|
| `/spicy/track` | DataItem + assets | song, cover thumbnail, blurred cover for the shader | new song or cover |
| `/spicy/lyrics` | DataItem | gzipped lines with word times, credit line | lyrics arrive/change |
| `/spicy/clock` | Message + a DataItem now and then | position, phone elapsed/wall clock, speed, playing | play, pause, seek, and while open; stored on a change and every 30 s |
| `/spicy/cmd` | Message | play/pause, next, previous, seek, volume, a song from the queue or by name, the output picker, hello, bye, ping, retry; back: hello, pong, ack, nack | from the watch, and the phone's answers |
| `/spicy/player` | Message | volume, buffering, next song, the device it plays on | any of it changes |
| `/spicy/queue` | Message | up to 24 songs of the player's queue with tiny covers | it changes |
| `/spicy/lookup` | Message | a song playing on the watch, for the phone to look up; answered on `/spicy/lyrics` | from the watch |

DataItems wait for the watch when it isn't connected (so the tile and the next launch open on the
last song); Messages are never queued. Payloads are a versioned binary format with a gzipped
lyrics body and delta-encoded word and letter times — a whole song is a few kB.

**Time.** The phone stamps each position with its wall clock; the watch reads the song through
its own clock, compensating the measured offset (pings refine it). A correction under 400 ms is
eased over 350 ms; a seek snaps.

**Nothing runs for nobody.** The bridge is silent until the watch app says hello; the phone's
holder follows the player only while a lyric widget is placed or the watch app is open, and stops
55 s after the last heartbeat.

---

## 3. Session log — what was done, in order

### 3.1 Research and decisions (start)

- Read `spicylyrics/mobile` (Kotlin/Compose, `:core` is plain JVM) and the Spicy Lyrics developer
  API: `GET /v1/lyrics/{spotify|isrc|apple id}` with syllable/line/static sync, background vocals,
  duets, and attribution requirements.
- Established the two possible shapes: watch-only (needs ADB-granted notification access, no
  settings UI on Wear) and phone + watch. Chose **phone + watch**: the watch only draws.
- Chose to **fork `spicylyrics/mobile`** rather than rewrite: AGPL allows it; the sources and the
  renderer's maths are already there.
- Decided to share only plain Kotlin with the watch (`:wearproto`), never `:core` (it carries
  OkHttp/Retrofit/Kuromoji, which a watch shouldn't).

### 3.2 The first build (M0–M2)

- `:wearproto`: paths, models, commands, the lyric/song/clock payloads, a binary codec, the
  watch's clock offset (`ClockSync`, `WatchClock`), and the row model (`WearTimeline`: lead lines,
  background vocals, three-dot breaks). All tested on the JVM.
- Phone: `WearBridge` (writes track/lyrics/clock; sends commands' replies), `WearCommandService`
  (receives `/spicy/cmd` on the main thread), `WatchFeed` interface, and the integration with the
  existing `NowPlayingHolder` so the watch rides the same follower the home-screen widget uses.
- Watch: `WatchRepository` (Data Layer + disk cache), `WatchDataService` (keeps the tile and
  complication current with the app closed), `WearActivity`, a first `LyricsCanvas`.

### 3.3 First rendering, and the first four bugs

1. **Double motion at a line change.** The scroll had both an anchor term and an eased scroll, so
   each line change jumped and then slid. Fixed: one scroll in the lyrics' own coordinates.
2. **Sliced words.** The word lift moved the text but the clip stayed put, cutting the word into
   bright bars. Fixed: the clip moves with the lift and has room for it.
3. **Frame-rate-dependent easing.** `scroll += gap * 0.22` per frame ran twice as fast at 120 Hz.
   Fixed: time-based easing.
4. **Grey bands across words.** A "soft edge" band was drawn at the end of *every* word, not just
   the crossing one, and white-over-grey read as a stripe. Fixed: crisp syllable edges, one band.

### 3.4 Motion and background (the phone's own look)

- Ported the phone's **`BloomMotion`** (time-only, so seeks land on the right pose) and
  **`SpringSimulation`-style word motion**, plus `WearAnimator` (poses per frame: fill, scale,
  lift, glow; line opacity, scale, blur; dots).
- Ported the **Kawarp AGSL shader** for the watch (the phone's warp with its two finest noise
  fields dropped), plus the blurred-cover fallback and the colour-field fallback. The phone now
  sends a second asset: the raw blurred cover the shader samples.
- Added the settings the phone has: text size, line width, spacing, lines on screen, alignment,
  Bloom/Spring, amount (Full/Lite/Off), glow, distance blur, fade sung lines, break dots,
  romanization (off/under/replace), translation, background vocals, background style/dim/motion,
  lyric delay, tap-to-seek, keep-screen-on, haptics, reset.
- The settings screen gained a **live preview** of the lyrics at the top that redraws as you change
  them.

### 3.5 Fixed on the way

- **Ring swallowed every tap.** The seek ring's gesture covered the whole screen, so the gear and
  ✕ inside it could never be pressed — every tap scrubbed. Fixed twice over: the ring now claims
  only a touch that *begins* on the ring, and the two buttons were removed (tap closes the
  transport, long press opens settings).
- **Line changes reflowed.** The neighbours were a *different, one-row layout*, so each line
  change re-laid-out a line in one frame. Fixed: every line keeps its wrapping; neighbours are
  only 88% and dimmer, so a change is a grow and a brighten.
- **Lines vanished at the top.** The neighbour reaching under the clock was dropped; now it fades.
- **Opacity stepped at line start.** Added a 240 ms ramp.
- **The scroll wasn't the phone's.** Replaced the single spring with the phone's **ripple**: one
  curve (`cubic-bezier(0.4, 0.1, 0, 1)`), 480–750 ms depending on the room before the line, rows
  below setting off 25/44/56/63 ms later, and the move starting up to its length early.
- **Music source was invisible.** The transport now names the player (`SPOTIFY`), and
  **Settings → Now** shows phone state, player and lyric source, with a line saying music played
  on the watch itself isn't followed.

### 3.6 Performance

| Change | Why |
|---|---|
| Background shader 60 → 30 → 24 fps | the warp is slow; 24 reads the same |
| Background shade in its own layer | dim + vignette + text bed repainted with every warp frame |
| Sleep when paused/settled | a still screen was redrawn 60×/s |
| Only rows near the song get a pose | the animator built one per line of the whole song, every frame |
| A line at one tone is one draw | two of three rows are that, all the time |
| Rim mask instead of a clip | a clip cut glyphs; the mask costs one gradient a frame |
| Halos drop themselves when frames run long | halos were the first cost to go |
| A line at one tone is one draw | neighbours were drawn word by word, every frame |
| Halo = gradient disc, not blurred text | a blur pass per word per frame |
| Ambient steps at 4 Hz | a dimmed screen shows one line |

### 3.6b Second bug pass (after the first device-style testing)

- **The lyrics could freeze for good.** The "nothing is moving" sleep only re-checked itself
  inside the frame loop, so once it slept it never woke — a pause, and the screen stayed still
  until the app was reopened. It now wakes on the song moving or the crown turning.
- **The tile and complication rebuilt on every clock tick** — several times a minute — for a line
  that hadn't changed. They now refresh only on a new song or new lyrics.
- **Attribution was in the data and on no screen.** The API asks for the provider and, for
  community syncs, the uploader and maker; Settings → Now now carries that line.
- **A stale tile claimed to know the song.** Past ten minutes without a word from the phone, the
  tile says "Tap for the lyrics" instead of a line from an hour ago.
- **Settings were reachable only by a long press.** There's a quiet gear at the bottom of the
  lyrics now.
- **Tapping the transport could not close it** if the tap landed near the ring, which is most of
  the screen. A touch that doesn't travel is a tap (close); one that travels is a scrub (seek).
- **The preview showed made-up lyrics.** It shows the song being played, where there is one.

### 3.7 UI

- Transport, in the phone's look: white ink and no colour accent, a white progress ring on a
  faint track that thickens while dragged, a glass settings button, the title (two lines at most)
  and artist, the phone's bare white previous / play / next glyphs (skips move on, play morphs
  into pause, the phone's press bounce), elapsed and total time, and a glass −/+ sync capsule.
  Every size is a share of the screen, so it fits a 192 dp watch as well as a big one. The glyphs
  and glass are copies of the phone's, in `wear/.../ui/theme/TransportGlyphs.kt` and
  `SpicyChrome.kt`. (Rebuilt twice: the first layout overflowed the circle on the Galaxy Watch 6,
  the second still used Material-style tonal circles and an accent-coloured play button.)
- Settings in the phone's purple Settings theme: the lavender ramp with the logo's mark, lavender
  ink, tinted rows with hairline edges, the phone's toggles, dark select menus.
- Empty state: the logo's mark, the phone's type ramp, one white "Ask again" button and, in debug
  builds, two quiet text links under it (Demo song / Demo, no timing).
- Settings: the *Now* status pills, a live preview, section headers.
- Duet lines take the song's colour, softened, and lean to their side of the column as the
  phone's duet columns do; background vocals sit smaller under their line.

### 3.8 Publishing

- Split the work into 18 logical commits and pushed to a new public repo
  (`SSoggyTacoMan/spicy-lyrics-wearos`), then continued with smaller commits for each change.
- CI builds the watch app and runs the protocol tests.
- Screenshots of the lyrics and transport are in `docs/wear/` and the README.

---

## 4. Feature inventory

**Watch**
- Word-synced lyrics with Bloom (default) or Spring motion; three text sizes, three line widths,
  spacing, one/three/five lines, alignment.
- Background vocals, duet tint, three-dot breaks, romanization and translation under the line.
- Kawarp shader background (24 fps), still-cover fallback, colour fields, black; dim + motion.
- Transport ring with scrubbing, play/pause/skip, song page, ambient mode.
- Own settings, with a live preview; a *Now* page showing what is being followed.
- Tile (current line) and watch-face complication (song / line).
- Demo song in debug builds.

**Phone**
- `WearBridge`: song + cover + blurred cover + lyrics + clock; nothing when no watch.
- `WearCommandService`: transport commands, hello/bye/ping.
- Settings → Watch: on/off, status dot, romanize for the watch, build-pairing notes.
- Session picker fix: a buffering Connect player beats a paused local one.

### 3.9 Fidelity and small features (this pass)

- **Bloom caught up with the phone's:** the lyrics now run 33.5 ms behind the song's clock
  (`POSITION_SHIFT_MS`), a line-synced line lights whole with its own 300/400 ms tone instead of a
  wipe and glow, the break's dots fade with the group's leaving opacity instead of popping, and
  Spring mode lays lines out at its tighter 0.6 em gap.
- **Held words swell letter by letter, the phone's signature:** letter times travel the wire
  (codec v2), held words are measured per letter, the sweep edge keeps each syllable's pace
  (`BloomMotion.pacedShare`), and the renderer draws each letter with the phone's flame swell.
- **Static lyrics open as a scrolling text page** instead of a dead-end notice; the frame loop
  steps no word poses for them and skips the whole-song measurement.
- **Sync nudge in the transport** (−/+ 50 ms lyric delay) while synced lyrics show, and **tap a
  line to seek** without browsing first (the song's own line still opens the transport).

### 3.10 Second pass (same sitting)

- **Held words swell letter by letter**, the phone's signature: letter times on the wire (codec
  v2), per-letter measurement in the layout, and a per-letter draw with the phone's flame
  swell; the fill keeps each syllable's pace via `pacedShare`.
- **The scroll into a line is timed by the room before that line**, as the phone's
  `BloomMotion.scroll` does — the watch measured the gap before the line being sung, one line off.
- **Duet lines lean to their side** of the column (12%), as the phone's duet columns do, on the
  synced screen and the static page.
- **Tile play/pause button** (via a manifest activity-alias, since tile launch actions can't set an
  intent action) and **complication monochromatic + ranged (progress) variants**, all four types
  advertised in the manifest.
- **Now page shows the clock's health** (measured ping RTT vs wall-clock fallback).
- Cleanup: dead `lastClockSeq`/`RESUME_AFTER_MS`/`near` removed; one HELLO per app open.

### 3.11 Third pass

- **Ongoing activity** while the app is open and a song plays (watch face lists the app; removed on
  stop; POST_NOTIFICATIONS asked on open).
- **TalkBack reads the sung line** as a content description, updated only on line change; static
  lyrics announce the whole song.
- **Transport auto-close restarts on a touch** (scrub, buttons, sync nudge) instead of closing
  mid-interaction.
- **Font setting** on the watch: Bundled (Spicy) or System typeface, preview included.
- Fix: per-letter draw keeps each letter's row offset for wrapped held words.

### 3.13 Fifth pass

- **Perf:** no words are posed and the lyrics canvas draws nothing while the transport covers the
  lyrics (only the ring and seconds tick); the backdrop isn't redrawn when its motion setting is
  off. Both verified by the build and the frame-loop structure; frame times need the device.
- **"Open on the phone"** button on the watch's Settings → Phone, wiring the previously dead
  `OPEN_ON_PHONE` command to launching the phone's lyrics screen.

### 3.14 Sixth pass

- **Held words swell on real songs too:** the bridge now synthesizes letter times for words the
  source timed as whole words, mirroring the phone's `LetterSynthesizer` Bloom rules (held ≥ 1 s,
  2–7 graphemes, not RTL, never background; window +21/−40 ms), so word-synced lyrics get the
  letter-by-letter swell without syllable timing. `HeldWordLetters` in `:app`, 9 unit tests.
- **Translation can replace the line** on the watch (Off / Under / Replace), like the phone: the
  translation is drawn as the line's text, timed as a whole, in the synced and static pages.
- **Sideways swipe on the lyrics page dismisses the app** (the pager's first page has no page
  before it); vertical drags keep browsing/scrolling, and the swipe is off with the transport
  open or in ambient.
- Settings → Now shows the songwriters under the lyrics credit ("Written by: …"), matching the
  phone's footer.
- **Tile/complication refresh on play state change:** the clock arrives as a message and never
  triggered a rebuild, so pausing on the phone left the tile's play/pause button stale. A
  play/pause flip or new song key now rebuilds both, and every 15th clock tick while playing lets
  the complication's progress ring creep forward.
- Full CI check green after all of it: `assembleDebug testDebugUnitTest :core:test
  :wearproto:test :wear:assembleDebug :wear:lintDebug lintDebug` — 903 tests, 0 failures.

### 3.15 Eighth pass (perf and freshness)

- **Perf:** the phone encodes the clock once per tick instead of twice; motion-off poses cull rows
  far from the song like Bloom's (with a test); the lyrics canvas reuses its row-centre buffer
  across frames instead of allocating one per frame.
- **Freshness:** the tile and complication rebuild when play/pause flips (previously stale until
  the next song), and every 15th clock tick while playing so the progress ring creeps.
- Full CI check green again: 904 tests, 0 failures.

### 3.16 Ninth pass (consistency of what each surface shows)

- **Every surface shows the same text under Replace:** the settings preview, the tile, the
  complication, the ambient line and the TalkBack announcement of the static page all follow the
  watch's translation mode (and the preview also follows romanization-Replace).
- **Held-word synthesis matches the phone's junctions:** glued parts no longer merge across a
  hyphen/dash/slash or unspaced script (`startsNewWord` rule), with tests.
- **One `WearLine.displayText`** (in `:wearproto`, 7 tests) decides what every non-canvas surface
  shows — static page, ambient line, TalkBack announcement, tile, complication — so Replace modes
  behave identically everywhere and word spacing matches the lyrics layout.
- Test for the timeline's background grouping edges (a background line before the first lead joins
  it; an unmatched group joins the last).
- Final full CI check of the pass: 914 tests, 0 failures; `:wear:assembleDebug`, both lint tasks
  and both APKs build clean.

### 3.17 Tenth pass (resume)

- **Fix:** swipe-dismiss fires only on *rightward* swipes — leftward on the first page is the
  pager's gesture to the song page and could have closed the app mid-swipe.
- **Demo** has translations on more lines, the held word included, so translation Replace is
  visible mid-song in debug builds.
- **Delight:** a soft `SegmentTick` as each line is reached while playing (off with Haptics);
  ambient stays silent. `:wear:assembleProfile` and `:wear:assembleRelease` re-verified clean.

### 3.18 The phone half (2026-12-25)

Built and unit-tested only. No phone or watch was attached (`adb devices -l` was empty), so nothing
here has been seen on a device: see *Needs user* under P0.

- **The phone knows how the watch is doing.** `WatchState` with a pure reducer replaces the sticky
  "paired" flag: devices connected now, the ones with the app in reach, each open watch and when it
  was last heard, both protocol versions, the last song and sync, the last error. A watch closes on
  its own timer after 55 s of silence, and the player is let go unless a widget or another watch
  wants it. Settings → Watch opens on a live status card with one action per state; the
  Device row and Copy debug info read the same state.
- **Sending.** One send at a time off the main thread, with waiting clocks replaced; pictures and
  lyrics packed once; the lyrics no longer rebuilt for every line sung; clock DataItems only on a
  change and every 30 s. Clock messages go to the open watches by ID, with no node query each.
- **Failures keep their reason.** `BackgroundLyrics` and the holder carry the lyrics screen's own
  notice, so an error is no longer shown as "no lyrics"; the watch gets it as a `WearFailure` and
  says it in the phone's words. A hello retries what failed; Ask again also goes past a cached
  "no lyrics".
- **Protocol 1, compatible both ways:** version in the hello and its answer, ack/nack with the
  reason, retry, `/spicy/lookup`. Old and new payloads are tested against each other.
- **Lookups for the watch's own song** (`WatchLookups`): one per song, latest wins, cancelled on
  bye, the last eight kept, names cleaned as the phone's own are so both share the caches.
- **Found on the way and fixed:** the watch's romanization wish never reached the lookup unless a
  widget wanted it too; a play/pause from the tile was lost when it woke the phone app; a song's
  length arriving after its title never reached the watch; music stopping on the phone left "Getting
  the lyrics" on the watch; a fresh watch app didn't get the song already stored.
- Not possible as planned: the Data Layer has no listener for a watch connecting (`NodeClient` only
  answers when asked). The app coming into reach is heard through its capability; for the rest the
  settings page asks every 15 s while open.
- Full CI check green, plus `:wear:assembleRelease`: app 426 tests (5 skipped), core 473 (9 skipped,
  live-network), wearproto 92, 0 failures; 0 lint errors.

### 3.19 The watch half (2026-12-25/26)

Built, linted and unit-tested; no watch or phone was attached, so none of it has been seen on a
device.

- **Motion matches the phone's values** (`GoldenPoseTest`, `LineToneTest`): whole words only lift
  and settle back after the line; held words ease back instead of vanishing and swell as one run
  across glued syllables, judged by the phone's rules (a second or more, two to seven letters, not
  RTL, never background vocals); the fill's strip keeps the spaces across wrapped rows; the break's
  dots last to the next line; a line at rest is as dim as the phone's (Bloom 0.18, lit 0.94), dims
  back after its delay, and lines beside the song aren't dimmed a second time.
- **Spring scrolls as the phone's Spring does:** the whole column at once, on its
  cubic-bezier(0.4, 0, 0, 1), longer the further it goes; a seek in either style jumps.
- **Fixed:** turning the crown mid-song jumped the lyrics back to where the song was opened (the
  hand's scroll was never told where the column had got to). Past the first and last lines the
  column now resists and springs back.
- **Fixed:** the tile's play/pause button had no picture (its drawables weren't registered).
- **Never-die:** `WearCodec` fuzzed (truncated, flipped and random payloads; oversized counts
  rejected before allocating); the watch's cache files are replaced in one step.
- **Ambient:** one line and the time, whichever page was up; moved a few dp each minute where the
  screen asks for burn-in protection.
- **Less motion** ("Remove animations" or battery saver): no word or scroll motion, a still
  background; the saved settings aren't touched. The words ease up over 300 ms on opening, a new
  song and waking.
- **Settings redraw:** the settings page follows the song and connection, not the clock, and the
  ongoing-activity chip is posted only when what it says changes (re-measure on the watch).

**Performance.**

- **Kawarp's likely over-budget cause:** the third-size warp layer had no offscreen buffer, so it
  only scaled the drawing and the shader still ran for every pixel. It now renders offscreen at a
  third of the size; the shade over it is cached too. Needs re-measuring on the watch.
- **Quality governor:** halos, then background frames, then the background's motion are shed while
  frames run long, and taken back after about ten quiet seconds (`QualityGovernor`, tested).
- **Power** setting: Smooth, Balanced (16 fps background), Battery (still background, no halos).
- **Off the screen's thread:** DataItem and lookup decoding, cache writes; covers are cached as
  received instead of re-encoded as PNG. A repeated song no longer rebuilds the tile.
- **Frame discipline:** Spring now sleeps only once its springs have settled (it froze mid-move
  after 8 still frames); ambient paused or without words never wakes on a timer; `FramePathTest`
  (10,000 frames, allocations and time) and `PausedFramesTest`.
- **Frame probe** (debug/profile): `--ez probe true` on the demo intent.

**Around the lyrics.**

- Back closes the transport, then the song page, before leaving. A tapped line flashes and the ring
  eases to a seek. Dragging the ring shows the time and line there; tapping the times shows what's
  left. "Open on phone", the source and the timing on the song page; a volume note for the crown.
- First-run checklist, one-time gesture hint, a Gestures list, "Ping phone", protocol and last-heard
  rows, an "update the phone/watch app" note, "Phone not connected · synced … ago" on stale lyrics
  and the tile, a pill for short notes, a confirmed reset, a dot on changed rows.
- **Fixed:** right-to-left words got no box, so the line being sung drew nothing for them; they now
  fill from the right with their letters joined.
- **Fixed:** some cover colours gave an accent below 4.5:1 on black (`AccentContrastTest`).
- TalkBack labels, state and actions; lyrics can follow the system font size; four haptics with one
  meaning each and a preview; "Copy diagnostics" (debug/profile); feature matrix in `docs/wear.md`.
- The release workflow also builds, checks and attaches a signed watch APK; the watch's version now
  matches the phone's and `tools/validate_release_version.py` checks it.

**Seen on a Wear OS 6 emulator** (round, 192 dp, 2026-12-26; software GPU, so no frame times):
lyrics, transport, song page, settings and their search, first-run checklist, ambient and wake, the
untimed page, the tile with a song, Hebrew and Arabic lines (an Arabic word split over two
syllables stays joined), and the largest system font. No frames drawn in 10 s on the settings page
with the demo playing, or on the lyrics while paused. Two bugs found and fixed there:

- A left swipe never reached the song page from the lyrics: the swipe-to-close handler took every
  sideways drag.
- With the largest font on a small watch the transport ran past the ring and cut off "In sync".

Full check on this code (2026-12-26), the CI command plus `:wear:assembleRelease`:
`BUILD SUCCESSFUL`. Tests: app 426 (5 skipped), core 473 (9 skipped, live-network), wearproto 134,
wear 6, 0 failures. Both lint reports have 0 errors.

**Still open:** everything under *Needs user* and P0; package, signing keys, Play listing and key
rotation (P4, owner); whether to localise at all (P10, owner); visual judgement on a watch (transport
polish, typography at the extremes, duet choreography, tile look, screenshots); and the items marked
#18 in P8/P9, which need the phone app to send more.

### 3.20 Phone and watch together (2026-12-26)

On branch `mobile/watch-parity`, after #17 (the phone polish, with #16) was merged.

- **Settings, both ways.** The phone's Watch page shows a watch with the lyrics running on it and every setting the
  watch has, in tabs with one-tap choices. The last change on either side stands. A new watch app starts
  from the phone's own settings.
- **From the phone:** its lyrics font, the volume, buffering, the next song, how a lookup is getting on, and
  the song's loudness for the moving background. Protocol version 2; a version 1 app on either side
  carries on without them (a new phone app was run with the old watch app on the real pair).
- **Watch controls laid out again** after trying them on a Galaxy Watch 6, twice: the ring at the rim, play dead centre,
  one button at the foot, touch areas of 48 dp, room between everything, nothing that shifts. More room
  between the lyrics' lines too. The settings are a short menu with a page for each subject. Break dots had grown with the space between lines and were larger
  than the text; they're the phone's size now.
- **Tried on the Galaxy Watch 6 with Spotify on the Pixel 9** (the build before the last layout): play, pause,
  next, previous and the next song's name work. Dragging the ring always sought to where the drag began;
  fixed (`RingScrub`), not yet tried again there. Still to try on the watch: the last layout, seek,
  translations, ambient, startup time (a release-like build), settings both ways, the font, volume,
  buffering, lookup steps and loudness.
- **Motion set to None no longer flashes.** Words lit whole and lines swapped in one frame, up to 0.75 s early.
- **The thread at 10-20% of a core** (section 9) was the moving background following the animated cover, blurring
  12 frames a second at 128 px. At 64 px it looks the same: on a Pixel 9's big core a frame went from 2.8 to
  0.6 ms, and packing it from 1.9 to 0.3 ms.

### 3.12 Fourth pass

- **No-timing demo** (`DEMO_STATIC` / "Demo, no timing" button) with a romanization and a
  translation on one line, so the static page can be looked at without a phone.
- Verified `:wear:assembleRelease` and `assembleRelease` (R8) build clean with the new
  `wear-ongoing` dependency; CI's exact check command passes locally.
- Fix: "Getting the lyrics" notice wins over the no-timing one on a payload mismatch; dropped a
  per-clock-message debug log; README's watch section lists the current feature set.

### 3.21 Away from the screens (2026-12-27)

On branch `wearos-nonui-roadmap`, beside 3.20 and clear of the files it changes. Found by reading
the code and pinned with JVM tests, except the complication's progress and TalkBack, which the JVM
can't build; none of it has been seen on a watch.

- **Fixed:** the phone could stop sending to the watch until its app restarted, once Play services
  cancelled a call: the outbox took that for its own end.
- **Fixed:** a lookup for a song playing on the watch that broke was never answered, and that song
  could not be asked for again. It's now a failure like any other.
- **Fixed:** after the phone restarted, the watch went on using the clock offset from before it, for
  minutes. An answer to an earlier ping no longer moves the clock either.
- **Fixed:** the progress complication failed every time it was asked for (a value needs a text or a
  picture beside it), and the icon one was never offered, its type misnamed in the manifest.
- **Fixed:** a line listed after a later one could hide the line being sung.
- **TalkBack** names the tile's play/pause button.
- **Strings** of the tile, the complication and the ongoing activity are in `strings.xml`.
- **Budgets:** `WearCodecBudgetTest` holds a song's size on the wire (a DataItem takes 100 kB), its
  packing and unpacking, and the search for the line being sung.
- **Docs:** installing the watch app, and the full check before a release.

### 3.22 The player, readable lines and calmer song changes (2026-12-28)

Merged as #21, with the last fixes in #23. Seen on the Wear OS 6 and phone emulators, then on a Galaxy Watch 6 with
Spotify on a Pixel 9; the section 5 table says what those two still have to show.

- **The watch's player** has pages: the controls, the cover (up), a list (down) with search, queue, device,
  recent songs and the lyrics' delay. Holding play opens a seek dial. `WearProtocol` 3 carries the
  queue, the device and their commands; either half still works with an older one.
- **The lyrics screen** names the song as it starts and the next one before it ends, wraps long lines at a
  size that stays readable (`LineFit`) instead of shrinking or cutting them, and keeps the next line in
  sight during a break, whose dots now breathe.
- **Spring** sings one word at a time and a line is finished before the view leaves it, on the phone and the
  watch, from the same `SpringMotion`. Before, words that overlapped in the source filled together and their swell
  ran on over the next three.
- **Smooth scrolling** is a switch on both, on by default.
- **Loading says nothing**: three breathing dots under the song's name, on both, where there were a headline, a
  count of sources and an "Ask again" button. Only a failure has words, and its button is "Try again".
- **Lyrics sooner on the watch**: the first timed lyrics show while better ones are still looked for, the next songs
  in the queue are looked up ahead, a source that's down is left alone for a while, and a long song's words are laid
  out as they're needed. On a Galaxy Watch 6 that layout took 2.4 s for the demo song (10.5 s in a debug build).
- **Lyrics that never came** when the watch app was opened again with the phone's lyrics screen already up: the
  holder forgot what the screen had found. It keeps it now.
- **Song changes on the phone** keep the old page and background until the new ones are ready, a song just seen has
  its lyrics back at once, and coming back from the settings looks nothing up.
- **Missing backgrounds**: a player names a cover before it has it. It was asked for once; now again, for the
  page, the widget and the watch.
- **Playing On**: the device under the artists, on both.
- **The watch-face chip** stays while the song plays and leads to the lyrics. It was never posted before, so One UI
  showed the player's own media controls instead.
- **Names that don't fit** roll sideways on the watch: the player, the cover page, the strips and the lists.
- **Found on the real pair and fixed:** the watch said the phone was gone for a moment as it opened, the device and the
  volume went away at each song change, a line-synced song's lines lit in steps, and on the phone the
  new cover slid in twice (Spotify sends an empty picture first) and the last song's lines showed for a
  moment under the new title. With two apps showing one song (Spotify on another device, and a remote for it) the
  one with a volume to turn is followed, so the queue and the volume stay.
- **Settings → Watch** shows what's left to set up as steps, opens the app on the watch, and "Reset all
  settings" is in Advanced → Backup.
- **Demo links** moved from the watch's empty state to Settings → About.

---

## 5. Verification matrix

| Thing | How | Result |
|---|---|---|
| Lyrics, sweep, duet, background vocals | emulator screenshots | ✅ |
| Line change motion | emulator frames across changes | ✅ (after the reflow fix) |
| Player + ring scrub | emulator taps | ✅ |
| Seek dial, cover, list, queue, recent, device, delay pages | emulator, demo song | ✅ layout; ✅ queue, device, volume and seek on a Galaxy Watch 6 with Spotify; search too, which with Spotify stays in the queue (it takes songs by name, link or media ID from the assistant only) |
| Side buttons | emulator key events | ✅ one press and two |
| Song and next-song strips | emulator | ✅ |
| Song changes, Watch page steps, settings reset | phone emulator, made-up player | ✅ |
| Watch-face chip | Galaxy Watch 6 | ✅ pill, card, and a tap opens the lyrics |
| Open on the watch from the phone | Pixel 9 and Galaxy Watch 6 | ✅ the phone's page goes from "Watch app closed" to "Connected", with the watch asleep too |
| Settings and back on the phone | Pixel 9, Spotify | ✅ fades back onto the line being sung, no lyrics lookup |
| Settings + preview + Now | emulator | ✅ |
| Empty state / demo | emulator | ✅ |
| Spring style | emulator recordings, unit tests | ✅ one word at a time; about 42 fps on a Galaxy Watch 6 (debug build, while recording) |
| Right-to-left lyrics | emulator | ✅ Hebrew and Arabic |
| Kawarp on a real GPU | Galaxy Watch 6 | ✅ |
| Ambient | emulator | ✅ one line and wake; burn-in shift not seen; ⚠️ not on a real watch: on its charger a Galaxy Watch 6 turns the screen off instead, so it has to be worn |
| Translations and romanization on the watch | Galaxy Watch 6, demo song | ✅ centred under their line; ⚠️ not with a real song, nor right to left |
| Tile / complication | emulator | ✅ tile; ⚠️ complication not seen |
| Phone + watch pairing, settings both ways | Pixel 9 and Galaxy Watch 6 | ✅ |
| Song changes on the phone | Pixel 9, Spotify | ✅ no flash, no old lines; a debug build drops frames right after an install |
| Frame times on Exynos W930 | — | ⛔ not measured |

---

## 6. Roadmap

### P0 — prove it on the real watch (next)

- [x] Pair the debug phone build with the debug watch build; play Spotify on the phone and open
      the watch app. *Done 2026-12-26 (Pixel 9 and Galaxy Watch 6): the watch showed the lyrics of
      the song playing on the phone. The transport, seeking and Spotify Connect still need trying
      by hand. Earlier: watch half done (2026-12-19): `./gradlew :wear:assembleDebug` then
      `adb -s <watch> install -r wear/build/outputs/apk/debug/wear-debug.apk`; the package shows
      `WatchPlayerListener`, `LyricsTileService` and `NowPlayingComplicationService` registered
      (`dumpsys package com.tx24.spicyplayer.next.debug`). No phone appears in `adb devices -l`.
      The watch is paired with a Pixel 9, but that phone advertises no `spicy_lyrics_phone`
      capability, so no same-signature debug phone build is on it. Pairing is left for the user.*
- [x] Measure the lyrics screen: `adb shell dumpsys gfxinfo com.tx24.spicyplayer.next.debug
      framestats` on a release/profile build; target 60 fps with < 5% janky frames.
      **Met.** See *P0 measurements* below: about 60 fps (1216–1223 frames in 20 s) and
      0.08–0.33% janky frames on every lyrics run.
- [x] Measure the Kawarp shader: with and without `Background → moving`; if it costs more than
      ~4 ms a frame, drop to 20 fps or a half-resolution warp. **Measured: moving costs 7–8 ms
      of GPU time per frame over black (GPU p50 19–21 ms against 12–13 ms), and the still
      background costs 1–3 ms.** This is over the 4 ms line, though the screen still holds
      60 fps with 0.33% janky frames. The backdrop already redraws at 24 fps, so 20 fps alone
      saves little. The half-resolution warp is the open follow-up below.
- [x] Kawarp over budget *(3.19: the warp now really renders at a third size, offscreen.
      Re-measured 2026-12-26: within budget, see below)*: try a half-resolution warp (render at 216×216 and scale up) and
      re-measure with `tools/wear_measure.sh`.
- [ ] Check ambient: wrist down shows one line, wrist up resumes; check burn-in shift
      *(implemented 3.19; one line and wake seen on the emulator, the wrist gesture and burn-in shift
      not)*.
      *Needs the user (see below).*
- [ ] Check the tile and complication on a real watch face; confirm they refresh on song change.
      *Tile with the phone's song, refreshed after a song change, seen 2026-12-26; its button and
      the complication still need a hand. Earlier: tile rendered over adb (see below); the complication and refresh on song change need the user.*
- [ ] Battery: an hour of lyrics with the screen on, and an hour with the app closed.
      *Needs the user.*
- [x] Settings page redraws at the demo tick *(Fixed, 3.19: the page follows the state without the
      clock. 0 frames in 10 s on the emulator with the demo playing; frame times not re-measured on
      the watch.)* with about 60 ms UI-thread frames
      (96–98% janky, GPU p50 5 ms). Find what invalidates the list each tick (state, the
      `Preview`, or `TimeText`) and make it redraw only on change. Stripping the clock from the
      state passed in did not help (measured, reverted).

#### Re-measured (Galaxy Watch 6, 2026-12-26)

Profile build from `mobile/phone-polish`, `tools/wear_measure.sh`, 20 s a run, on a wireless
charger.

| Run | Frames | Janky | Frame p50 / p99 | GPU p50 |
| --- | --- | --- | --- | --- |
| Lyrics, Kawarp moving | 1221 | 0.16% | 25 / 38 ms | 13 ms |
| Lyrics, Kawarp still | 1248 | 0.00% | 34 / 38 ms | 14 ms |
| Lyrics, black background | 1220 | 0.08% | 25 / 38 ms | 14 ms |
| Transport | 1270 | 0.08% | 32 / 38 ms | 14 ms |
| Settings | 0 | - | - | - |

The moving background now costs no more GPU time than black, and the idle settings page draws
nothing. RenderThread time per frame reads higher than on 2026-12-19 (about 15 ms against 5 ms)
with the frame rate unchanged; the cause hasn't been looked into.

#### P0 measurements (Galaxy Watch 6, 2026-12-19)

Device: SM-R930 (Galaxy Watch 6), Wear OS 6 / SDK 36, 432×432, Skia (OpenGL) pipeline, over
wireless adb, on its charger with `stay_on_while_plugged_in` already set (unchanged). The build
was the profile build (`com.tx24.spicyplayer.next.profile`: R8-minified, demo song enabled),
compiled with `cmd package compile -m speed -f`.

Commands:

```sh
./gradlew :wear:assembleProfile
tools/wear_measure.sh <watch-serial> 20 build/wear-measure2   # 20 s per run, no input sent
python3 tools/wear_framestats.py build/wear-measure2/*.gfxinfo.txt
```

Each run opens the demo with
`am start -a com.tx24.spicyplayer.wear.DEMO --ez motion … --es background … [--es open transport|settings]`
(debug/profile-only extras, see `DemoHooks`). It waits 3 s, runs `dumpsys gfxinfo <pkg> reset`,
waits 20 s, then saves `dumpsys gfxinfo <pkg> framestats` and `screencap -p`. The raw files are
in `build/wear-measure2/` (second run, quoted below) and `build/wear-measure/` (first run).

The summary over all frames in each 20 s window, from the `dumpsys` summary and histograms:

| Run | Frames | Janky | Frame p50 / p99 | GPU p50 | Slow UI thread |
| --- | --- | --- | --- | --- | --- |
| Lyrics, Kawarp moving | 1216 | 0.33% | 31 / 61 ms | 19 ms | 3 |
| Lyrics, Kawarp still | 1218 | 0.08% | 34 / 42 ms | 15 ms | 0 |
| Lyrics, black background | 1221 | 0.16% | 22 / 29 ms | 12 ms | 1 |
| Transport over moving Kawarp | 1223 | 0.00% | 29 / 40 ms | 18 ms | 0 |
| Settings (top of list) | 158 | 96.84% | 57 / 73 ms | 5 ms | 153 |

The first run agrees: GPU p50 was 21, 14 and 13 ms for moving, still and black. "Frame" time
runs from the intended vsync to GPU completion through a deep buffer queue, so a p50 above
16.7 ms is consistent with 60 fps. The janky count is the measure that matters. In the moving
and transport runs, the `90th gpu percentile: 4950ms` lines are frames with no GPU timestamp
(they land in the last histogram bucket), not real 5 s frames.

Per-phase medians from the last ~120 frames that `framestats` keeps
(`tools/wear_framestats.py`, ms):

| Run | Input+anim | Layout | Record | RenderThread | GPU |
| --- | --- | --- | --- | --- | --- |
| Lyrics, black | 1.3 | 0.1 | 2.6 | 4.4 | 12.4 |
| Lyrics, Kawarp still | 1.3 | 0.1 | 2.7 | 5.0 | 14.4 |
| Transport | 0.9 | 0.1 | 2.8 | 4.7 | 18.6 |
| Settings | 21.8 | 0.3 | 16.2 | 11.5 | 4.6 |

The lyrics renderer's own UI-thread work is small: about 4 ms a frame for recomposition,
layout and recording together. The cost is on the GPU, and the moving warp accounts for most
of it. Settings is the opposite: the UI thread spends about 38 ms per redraw.

Screenshots (`build/wear-measure2/`): `lyrics-kawarp-moving.png`, `lyrics-kawarp-still.png`,
`lyrics-black.png`, `transport.png` (the transport: cover, SPOTIFY chip, "Midnight City (Demo)",
M83 · 0:24 / 1:22, the sync nudge and in-sync label, prev/pause/next), `settings.png` (Now:
Following / Phone "Demo song", Player Spotify, Lyrics Spicy Lyrics, Clock Demo), `tile.png`,
and `debug-demo-nogrant.png` (the debug app's demo without the notification grant).

Tile, over the Wear debug surface:

```sh
adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile \
  --ecn component com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.ui.tile.LyricsTileService
#   → result=1, data="Index=[0]"
adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SYSUI --es operation show-tile --ei index 0
adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation remove-tile \
  --ecn component com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.ui.tile.LyricsTileService
#   → "Tile(s) removed."
```

The tile bound and rendered its empty state, "Play something". That is expected: the debug app
has no song, because no phone is paired and the demo song isn't shared with the tile. SysUI logs
`LEGACY ENTER/LEAVE EVENT IS NO MORE ALLOWED if current OS >= Baklava` for the tile. Harmless
today, but the tile should stop relying on enter/leave events. The tile was removed again
afterwards, so the watch's tile list is as it was.

Complication: `DEBUG_SURFACE --es operation set-complication` needs a watch face that supports the
debug surface. It answered `FavoriteOperationException: Watch face package is not installed`, and
Samsung's faces don't take it. The provider is registered for
`ACTION_COMPLICATION_UPDATE_REQUEST` with SHORT_TEXT, LONG_TEXT, MONOCHROMATIC and RANGED_VALUE.
Putting it on a face needs the face's own editor.

Deviations from "no settings changed": `pm grant <pkg> android.permission.POST_NOTIFICATIONS` for
the debug and profile apps (a runtime app permission; the app's own dialog was covering the
screen), and one `input keyevent KEYCODE_HOME` on the watch to leave the tile view. No reboot, no
watch settings, and the phone was never touched.

#### Needs user (physical watch interaction)

- Install a debug phone build on the paired Pixel 9 (or connect it over adb), then pair it with
  the debug watch build. Play Spotify on the phone and check that lyrics, sync and the transport
  follow it, including Spotify Connect.
- Ambient: wrist down shows one line, wrist up resumes, and the burn-in shift works. This needs
  the wrist gesture and eyes on the dimmed screen.
- Complication on a real face: add it with the face's editor (short text, ranged progress,
  monochromatic), then check that it and the tile refresh on a song change.
- Tile with a real song: the play/pause button toggles the phone's player.
- Battery: an hour of lyrics with the screen on and an hour with the app closed, off the
  charger.
- Watch-local playback (P1) with a real player: run
  `adb shell cmd notification allow_listener com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.data.WatchPlayerListener`,
  play Spotify for Wear OS on the watch, and check that the watch's song wins over the phone's,
  lyrics arrive via the phone, and the transport and seek drive the watch player. This needs
  the paired debug phone for the lookup.
- Touch feel: tap-to-seek, crown scrolling and the sync nudge by hand.
- The phone half (3.18), with the paired debug builds:
  - Settings → Watch goes through its states: notification access off and on, watch app
    opened and closed, watch out of reach and back, Bluetooth off, a watch without the app. TalkBack
    reads the card once per change.
  - Closing the watch app by force (no bye) shows it closed within a minute, and the player is let go.
  - Out of reach mid-song and back: the lyrics catch up, and an old clock doesn't pull them back.
  - Airplane mode on the phone, then Ask again: the watch says "You're offline", and the lyrics come
    once it's back online.
  - Seek with a player that doesn't allow it (Spotify Free): the line returns and the watch says why.
  - Switching the watch off and on in the phone's settings while the watch app is open.

### P1 — follow the watch's own player

The one case the current design can't serve: Spotify for Wear OS playing *on the watch*.

- [x] `WatchPlayerListener : NotificationListenerService` in the watch app (manifest permission
      `BIND_NOTIFICATION_LISTENER_SERVICE`, exported). *Registered on the watch (`dumpsys
      package`: `…wear.data.WatchPlayerListener … permission BIND_NOTIFICATION_LISTENER_SERVICE`).*
- [x] `WatchPlayback`: active sessions, the playing one, metadata, position, transport. A local
      clock built from `PlaybackState` reports (port `LyricClock`'s rules or reuse the watch clock
      with local stamps). *`wear/.../data/WatchPlayback.kt`. The pure picking and clock rules are
      in `wearproto/.../proto/LocalPlayback.kt` (`LocalPlaybackTest`, 13 tests).*
- [x] Repository priority: watch-local playing session → phone; otherwise phone.
      *`LocalPlayback.pick`, tested. `WatchRepository` merges the two states.*
- [x] Lyrics for a watch-local song: a new `/spicy/cmd` type `LOOKUP(title, artist, durationMs)`;
      the phone resolves it through its own `BackgroundLyrics` and answers with `/spicy/lyrics`
      under a key like `watch:<title>\u001f<artist>`. The watch shows "Looking for lyrics" until
      it arrives. *`WearCommandType.LOOKUP` appended (old ordinals unchanged), `WearCodec`
      round-trip tests, `WearBridge.onLookup` and `WatchLookupAnswerTest`. The watch gives up
      after 20 s and shows the failure instead of "Looking" for ever. Not yet run against a
      real phone (needs the user, see P0). Since 3.18 the watch asks on `/spicy/lookup` and
      `WatchLookups` answers; the old command is still read.*
- [x] Transport commands go to the watch's `MediaController` when following a local session.
      *`WatchPlayback` sends play/pause/skip/seek to the followed local session's
      `transportControls`. Compiled and linted. Not yet tried against a real watch player
      (needs the user, see P0).*
- [x] Settings → Now says which source is being followed ("This watch" / "Phone"), and explains
      the one-time grant. *Without the grant, the explanation shows the `allow_listener`
      command. In the demo, the row says "Demo song" (`settings.png`).*
- [x] Grant, once, not per use:
      `adb shell cmd notification allow_listener com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.data.WatchPlayerListener`
      (persists across reboots and app updates; lost on uninstall or revoke). *Documented in
      `docs/wear.md` and shown on the watch. Not run on this watch, so its settings stay
      untouched.*
- [x] Graceful degradation: with no grant, behave exactly as today. *On the watch, without the
      grant (`enabled_notification_listeners` has no spicy entry), the debug app opens and runs
      the demo with no errors in logcat (`debug-demo-nogrant.png`). `WatchPlayback` never calls
      `MediaSessionManager` without the grant.*

Full CI check after P1 (2026-12-19, current code): `./gradlew assembleDebug testDebugUnitTest
:core:test :wearproto:test :wear:assembleDebug :wear:lintDebug lintDebug` → `BUILD SUCCESSFUL`,
EXIT=0. Tests: app 389 (5 skipped), core 473 (9 skipped, live-network), wearproto 76, 0 failures.
That includes `WatchLookupAnswerTest` (4), `LocalPlaybackTest` (13) and `WearCodecTest` (14).
Both lint reports have 0 errors.

### P2 — finish the motion fidelity

- [x] **Letter-by-letter swell for held words.** Letter times travel the wire (codec v2), held
      words are measured per letter, and the renderer draws each letter with the phone's flame
      swell — fill at its syllable's pace, swell, sideways push, glow. Words without letter times
      draw whole, as before.
- [x] Bloom's `reach`/gap rules at row ends (checked against the phone's: identical), plus the
      gaps found on the way — the 33.5 ms `POSITION_SHIFT_MS` behind the song's clock, the
      line-synced line lit whole with its 300/400 ms tone, and the dots' leaving fade — now ported.
- [x] The dots' breath and exit (ported; breath/exit math identical to the phone's).
- [x] Spring style against the phone's springs (frequency/damping identical to the phone's;
      layout gap now Spring's tighter 0.6 em, not Bloom's 0.8).

### P3 — the watch experience around the lyrics

- [x] Ongoing activity while the app is open and a song plays: the watch face lists the app, one
      tap returns to the lyrics. Removed on stop, since the phone goes quiet then.
- [x] Tile: play/pause action (a button that launches a toggle alias into the app; cover isn't
      possible — tile resources only take bundled resource ids), and a fresher current line
      (refresh on song change today).
- [x] Complication: monochromatic (the app's mark) and ranged (song progress) variants, advertised
      in the manifest alongside the text types.
- [x] Swipe-to-dismiss from the lyrics page (a sideways swipe on the first page, where the pager has no page before it).
- [x] Seek by tapping a line **without** browsing first — a tap on a line that isn't the one
      being sung seeks there; the song's own line still opens the transport.
- [x] Lyrics for **static** lyrics (no timing): a scrolling text page (crown/drag), no word
      poses stepped and no whole-song measurement for them.
- [x] Translation mode on the watch: Off / Under / Replace (Replace draws the translation, timed as a whole).
- [x] A "sync nudge" while the lyrics are on screen: −/+ 50 ms in the transport under the meta
      line, live on the watch's clock.

### P4 — release

- [ ] Decide the package story: keep `com.tx24.spicyplayer.next` (upstream) or ship as a separate
      id; a separate id means a separate Play listing and key request.
- [ ] Release signing: one keystore for both APKs (the Data Layer requires the same signature).
- [x] A release CI job producing both APKs, versioned together. *(3.19: `android-release.yml`; not run yet, the next tag runs it.)*
- [ ] Play Store listing for the watch app (Wear OS, phone app required).
- [x] Attribution: the credit line (provider, uploader/maker, songwriters) shows under Settings → Now.
- [ ] Rotate any key that was ever pasted into a chat; use `sl_pk_` publishable keys only.

### Polish programme (P5–P10)

Everything above is about *what* the watch can do; this programme is about how it feels while
doing it — motion that matches Spicy Lyrics Mobile frame for frame, frames that stay inside the
budget, and screens finished to the phone's standard rather than a port of it. P0 unlocks the real
numbers P6 needs; the rest can run in parallel with P0/P1 and P4. Every target is measured on a
real watch with `:wear:assembleProfile` (or a release build) and a same-variant phone build; the
software-GL emulator is only a smoke check. Tick boxes as work lands.

---

### P5 — motion: match the phone frame for frame

The watch already shares Bloom's curves and timing (`wearproto/.../anim/WearAnimator.kt`,
`RippleScroll.kt`, `ManualScroll.kt`, `RotaryDetent.kt`), but parity was checked by eye and by
unit tests, not by comparing a running phone against a running watch.

- [ ] **Side-by-side capture rig.** *(Needs a phone or emulator and a watch to capture)* Add a `tools/` script that plays `wear/.../data/Demo.kt` at
      fixed timestamps on the phone emulator and on the watch, captures frames at 60 fps, and diffs
      the normalised poses (line centre offset, word fill fraction, lift, scale, glow alpha, line
      opacity) against a tolerance. This turns "looks like the phone" into a number and catches
      regressions in `WearAnimator`/`BloomMotion` and the scroll classes.
- [x] **Golden-pose tests in `:wearproto`.** *(3.19: `GoldenPoseTest`, `LineToneTest`,
      `BloomAnimatorTest` pin the phone's values for the lift, the letter swell and run, the sweep
      edge and 33.5 ms shift, dim delay, rest tones, dot exit, wrapped rows and Spring's opacity
      ramp. The divergences the audit found are fixed.)*
- [x] **Spring style parity.** *(3.19: springs and the 0.6 em gap were already the phone's; the
      scroll now is too, and seeks jump. The phone's Fade Away Previous Lines, which hides sung
      lines and scrolls them on a spring, has no watch setting; "Fade sung lines" is only the
      dimming.)*
- [x] **Animated background vocals.** *(3.19: the phone's Bloom moves them as other words, only
      dimmer, and never splits them; the watch now does the same.)* Give background lines the phone's own motion (smaller lift,
      delayed fill, dimmer glow) instead of a static smaller row; check lines shared with duets.
- [ ] **Duet choreography.** *(The phone has no duet crossfade to match; a new design to judge by eye)* Lean/crossfade as the sung side flips between duet partners, timed to
      the partner line's start rather than snapping on the frame boundary.
- [ ] **Enter and focus transitions.** *(Code in, 3.19: the 300 ms ease on opening, new song and
      wake; top lines already fade under the clock. Not seen on a watch.)* Opening mid-song or waking from ambient eases in from dim to
      the centred line over ~300 ms instead of popping; a new line arriving from the top fades out
      rather than clipping (the bottom already grows in).
- [ ] **Crown and touch scrolling feel.** *(3.19: hand scroll starts where the column is; rubber
      band past the ends. Momentum and feel need the watch.)* Tune `RotaryDetent`/`ManualScroll` momentum, rubber-band
      at song ends and line snap at 60 Hz; cancel a line-change scroll the instant a finger lands,
      resuming follow after the existing 4 s idle.
- [ ] **Ambient transition.** *(3.19: wake eases in and the page and transport state are kept;
      entering ambient still cuts, since Wear doesn't promise animation frames once ambient.)*
      Wrist-down dims to the one line over ~200 ms instead of cutting;
      wrist-up restores the previous scroll and transport state. Keep the 0-frames-when-static
      guarantee.
- [~] **Scale by screen size.** *(Type and columns already derive from the diameter; comparing screen sizes needs devices)* Derive type sizes, glow radii and motion distances from one dp
      scale in `WatchMetrics`/`WearDisplay` referenced to the 56 px desktop equivalent, so round and
      square watches look identical in proportion.
- [x] **Reduced motion.** *(3.19: `LessMotion`, `WearSettings.shownEffects`/`shownMotion`.)* When the system "Remove animations" accessibility toggle (or watch
      battery saver) is on, default Motion Amount to Off and the backdrop to static without
      overwriting the user's saved setting.

---

### P6 — performance: stay inside the frame budget

Exit criteria on the real watch: **60 fps target, ≤ 1% janky frames, p95 frame ≤ 16.6 ms** while
singing and scrolling; **Kawarp ≤ 4 ms GPU**; **≤ 3% battery/hour** with the screen on and
**≤ 0.5%/hour** with the app closed; **first lyric ≤ 800 ms** from cache and ≤ 2 s from the phone.

- [~] **Hardware baseline first.** *(P0 measurements; SurfaceFlinger latency and a re-run after 3.19 need the watch)* Capture `dumpsys gfxinfo <pkg> framestats`,
      `dumpsys SurfaceFlinger --latency`, and GPU timing for Kawarp with `Background → moving`
      on/off; write the numbers into this file. Fix the worst offender before adding polish.
- [x] **Built-in frame probe (debug/profile only).** *(3.19: `--ez probe true`.)* A hidden long-press or ADB-triggered overlay
      showing rolling frame ms, p95, dropped frames and active draw passes, logged under `SpicyWear`
      so numbers can be captured off-device without guessing.
- [x] **Adaptive quality governor.** *(3.19: `QualityGovernor`; the level is in Settings → Now.)* Extend the existing "halos drop when frames run long" into one
      hysteresis-driven controller: halo → glow → shader fps (24→20→16) → distance blur → static
      cover, stepping back up only after a quiet window. Show the current level as a diagnostic line
      in Settings → Now.
- [x] **Power modes.** *(3.19: Settings → Performance; Smooth stays the default until P0 shows battery pressure.)* `Settings → Performance`: Smooth (60 fps, everything on), Balanced (30 fps
      backdrop, halos on), Battery (60 fps lyrics, backdrop 12 fps or static, motion Off at settle).
      Pick Balanced as default only if P0 shows battery pressure.
- [~] **Zero-allocation frame path.** *(3.19: `BloomPlan` caches the fixed per-line work; the animator allocates about 5 kB a frame under Bloom and 2 kB under Spring (`FramePathTest`). Poses and the draw path's brushes are still new each frame; pool them only if a watch shows GC jank.)* Audit `LyricsFrame.kt`, `LyricsCanvas.kt` and `WearAnimator`
      for per-frame allocations (Paint/Path/arrays/capturing lambdas/layout copies); reuse buffers
      across frames; add a JVM test that steps 10,000 frames and asserts the hot path doesn't grow
      observable allocations.
- [x] **Decode and measure off the frame thread.** *(3.19.)* Lyrics gzip decode, whole-song layout, cover
      decode/downscale and blurred-cover sampling must finish on a background dispatcher before
      publishing state; the UI thread only swaps the prepared result.
- [x] **Cover memory.** *(Checked 3.19: one 300 px cover (~360 kB) and one 180 px backdrop, below the watch's 432 px, nothing else cached. RGB_565 would band the gradients to save 64 kB, so not done.)* Downscale thumbnails to the watch's real display size, use `RGB_565` for
      the blurred shader input, cap the decoded-cover cache at a few MB and drop it on low memory.
- [~] **Data Layer economy.** *(The phone's side is in since 3.18; the watch's wakeups and the cover
      sizes are open.)* Throttle the phone's clock messages (≈4/s max, immediate on
      play/pause/seek), never resend unchanged track/lyrics assets, and shrink cover assets again if
      P0 shows slow pairing. Debounce wakeups on the watch so one song arrival doesn't trigger
      several redraws. *(Watch wakeups done in 3.19; cover sizes
      wait for P0.)*
- [ ] **Cold start.** *(Needs a watch to measure)* Measure launcher/tile tap to first drawn lyric; cut anything on the startup
      path (theme, font registration, settings reads, disk-cache parse); pre-warm the bundled font;
      target first frame ≤ 400 ms.
- [x] **Frame-loop discipline tests.** *(3.19: `PausedFramesTest`; ambient waits instead of ticking when nothing moves. The 0-frames count itself is a watch measurement.)* Keep the paused/settled 0-frames/10 s guarantee, prove only
      changed layers redraw, and ensure ambient with a static line never wakes for a clock tick.
- [x] **CI perf smoke.** *(3.19: `FramePathTest`.)* A JVM micro-benchmark over a 5-minute synthetic song (upper bound on
      animator + timeline time per simulated frame, e.g. < 4 ms on CI) to catch algorithmic
      regressions; real numbers still come from hardware.

---

### P7 — UI craft: every screen looks finished

- [x] **One visual language.** *(3.19: buttons, toggle, surfaces, glass, settings rows (`SpicyRows.kt`) and haptics are in `wear/ui/theme`.)* Pull watch chrome into a small `Spicy*`/watch component set in
      `wear/ui/theme` (button, toggle, slider row, section header, chip/card) so settings, transport,
      empty state and toasts share radii, spacing, type and motion; remove one-off styles from
      `SettingsScreen.kt`.
- [x] **Cover-derived theme.** *(Accent from the cover, AA contrast tested in 3.19; the tile has no tintable mark)* Tint controls, transport ring, settings accents and the tile's mark
      from the cover's main colour (the phone's cover-colour idea), falling back to the current
      accent; verify AA contrast on the small screen.
- [x] **Typography at every size.** *(3.19: under 210 dp the transport keeps its base size, one title line and no source line; larger screens cap the font scale at 1.15. Checked at 192 dp with the largest font on an emulator.)* Scale all chrome from `WearDisplay`/`WatchMetrics` so bold
      titles don't clip on 192 dp or at max font scale; test the smallest and largest text settings.
- [x] **Transport polish.** *(3.20: laid out again on the circle, with a buffering arc and larger targets; seen in CI's emulator screenshots, see 3.20 for the watch)* Blurred cover and scrim behind the panel; large cover with a short
      parallax/scale when opened; ring with subtle inner shadow and a thumb that grows while
      dragging; elapsed/remaining time swap on tap; pressed/disabled/loading states on prev/play/next
      (spinner while the phone reports buffering/connecting); consistent 48 dp touch targets.
- [x] **Scrub preview.** *(3.19)* While dragging the ring, show the lyric line at the target position above
      it (`1:12 · And I will always…`) with a haptic detent as it crosses line starts; release
      seeks, cancel returns. The lyrics canvas stays asleep underneath as it does today.
- [x] **Song page.** *(3.19: credit, timing, open on phone, sync nudge; look not seen on a watch)* Second page matches the phone's listening screen: cover, title/artist, credit
      (provider, uploader/maker, songwriters), sync-quality badge, "Open on phone", sync nudge —
      no dead space and no duplicate transport.
- [x] **Settings look.** *(3.19: section icons, search by name, changed dot, confirmed reset; values stay under their labels, which fit a round screen better than a right column. Not seen on a watch.)* Section icons, consistent row height and dividers, right-aligned values;
      preview panel keeps the rim fade and renders the current song (or demo); Reset asks for
      confirmation; a subtle dot marks rows changed from default; add search once the list exceeds
      one screen.
- [x] **Empty and error states as designed screens.** *(Glyph, headline, one line, one button; 3.18/3.19)* One glyph, one sentence, one primary action,
      secondary line naming what to check (notification access on the phone, notification
      permission on the watch, same build variant); "Looking for the phone…" animates rather than
      jumping between spinner and label.
- [x] **Toast and failed-command pill.** *(3.19)* Rounded pill with a small icon and auto-dismiss, never
      covering the rim or crown affordance; name the likely cause (Spotify Free limit, phone asleep,
      disconnected).
- [~] **Tile and complication.** *(3.19: tile button pictures fixed; "Looking for lyrics", "No lyrics for this one" and "Last synced" states; the look needs a watch face)* Match app type/spacing (current line only, faded ends); distinct
      syncing/no-song placeholders; the tile's play/pause state must read at a glance on light and
      dark watch faces.
- [x] **Screenshots refreshed** *(3.19: from the Wear OS 6 emulator, 384 px)* in `docs/wear/` and the README once the pass lands.

---

### P8 — UX: fewer taps, clearer feedback

- [x] **First-run onboarding.** *(3.19: one checklist card that ticks itself, not three)* Three short watch cards (install + grant on phone → play something
      → open the app) with live detection of the bridge; if the phone app is old or lacks the bridge
      capability, say "Update the phone app" instead of waiting forever; remember completion.
- [x] **Bridge version handshake.** *(3.18 and 3.19: both sides name the older app.)* Add protocol version/capability fields to the hello message so
      mismatched builds say exactly what's wrong; stay backward compatible with today's hello.
- [x] **Connection health at a glance.** *(3.18 and 3.19.)* Settings → Now shows followed source (phone/watch),
      player, last clock age, ping RTT, bridge version; a "Ping phone" button with visible
      round-trip feedback; failed commands name the likely cause.
- [x] **Discoverability.** *(3.19: hint and Gestures list)* Keep the gear calm but findable; a one-time hint points out
      tap-a-line-to-seek and the ring; add a "Gestures" row in Settings listing every gesture (tap
      line, long-press settings, swipe to close, ring scrub, crown volume on the song page).
- [x] **Seek confidence.** *(3.19)* Tapping a line flashes the target line and animates the ring toward the
      new position instead of jumping on the phone's confirmation; if the player refuses, return
      to the previous line with the explanation pill.
- [x] **Transport behaviour.** *(3.19: back closes the transport; the lyric view is a saved setting)* Auto-close restarts on any touch (exists); stay open while dragging;
      back closes the transport before leaving the app; remember the preferred lyric view.
- [x] **Smart defaults from the phone.** *(3.20: `PhoneLookDefaults`, from the settings somebody has touched on the phone. The phone's own lyric delay is already in the clock it sends)* On first pairing, mirror the phone's lyric delay,
      romanization and translation preferences into untouched watch defaults; the settings sync
      toggle in P9 covers ongoing changes.
- [x] **Connectivity honesty.** *(3.19)* Show "Phone not connected · last synced 2 min ago" on the empty
      state and tile; never present a stale line confidently (the 10-minute rule already applies)
      and explain how to refresh.
- [x] **Volume feedback.** *(3.20: the level beside the crown and in words, the player's own where it plays elsewhere)* On the transport's full-screen page, the crown's volume steps show a
      small level indicator, plus an "Open on phone" affordance so users don't have to leave.

---

### P9 — parity with Spicy Lyrics Mobile

- [x] **Settings sync.** *(3.20: both ways, the last change stands; every watch setting is on the phone's Watch page)* One-way phone → watch sync for the display settings both share (text size,
      line width, spacing, lines shown, alignment, motion style/amount, glow, fade, break dots,
      romanization/translation mode, background style/dim/motion, lyric delay, haptics) with a
      master toggle and per-setting override. Send as a compact payload on a queued DataItem
      (`/spicy/settings`) so it arrives when the watch reconnects.
- [x] **Custom font as an asset.** *(3.20: up to 6 MB, kept on the watch)* Send the phone's chosen lyric font file over the Data Layer
      (`/spicy/font`, size-capped, falls back to Bundled) so the watch can render the phone's custom
      font; list it in the font setting as "From phone".
- [x] **Translation as the phone shows it.** *(Phone side on `mobile/phone-polish`: the screen's translation goes to the watch, and "Translate automatically" covers background and watch-song lookups; unseen on a watch)* Phone computes and sends per-line translations and
      romanizations in the lyrics payload when the watch's mode needs them, so Under/Replace work
      for every provider the phone supports without any network call from the watch; cached on disk
      with the existing lyrics cache (bump `CACHE_VERSION` if the payload form changes).
- [x] **Background energy parity.** *(3.20: `/spicy/energy`, on the phone's own `MotionClock`; no animated covers on the watch)* Carry the phone's audio-analysis loudness envelope with the
      clock/analysis payload so the watch's Kawarp pulses with loud passages like the phone's
      `BackgroundMotion.kt`. Animated covers/Canvas on the watch only if P0/P6 budgets allow;
      otherwise the still cover with a slow drift.
- [x] **Ambient artwork on fallback watches.** *(The held still already zooms and turns slowly)* For pre-Android-13 or no-GPU watches, replace the
      drifting still with a slow zoom/pan (Ken Burns) so the background still feels alive without
      AGSL.
- [x] **Phone-side watch preview.** *(3.20: a watch with the lyrics running on it, over the settings)* A watch-sized preview card/screen in the phone app showing how
      the chosen settings will look, with "Send to watch", and notes for options the watch can't do
      (e.g. shader on old watches).
- [x] **Lyric diagnostics on the watch.** *(3.20: how many sources have answered, shown while waiting)* Song page shows which source answered and the sync
      quality (not just the credit); an "Ask the phone again" command clears the phone's cache for
      this song and re-looks up *(done, 3.18)*; "Waiting for lyrics" shows progress steps (matched → syncing) from
      phone messages instead of a bare spinner.
- [x] **Queue awareness.** *(3.20: the next song; 3.22: the whole queue, where the player shares it)* If the phone's MediaSession exposes a queue, show the next track's title
      on the song page (no full queue UI unless reliable across Spotify and YouTube Music).
- [x] **Feature matrix in docs.** *(3.19)* A table in `docs/wear.md` mapping every phone setting/feature to
      watch support (supported / adapted / not planned / not possible), so parity claims stay
      honest.

---

### P10 — accessibility, localization, reliability

- [~] **TalkBack pass on every screen.** *(3.19: labels, ranges, actions and live regions in code; a pass with TalkBack on a watch is left)* Transport buttons announce role/state/action ("Pause,
      Spotify", "Seek, 1:02 of 3:20"); the ring exposes an adjustable range with seek actions;
      settings rows announce value and change action; decorative preview is `invisibleToUser`;
      toasts are live regions; custom actions for "Open settings" and "Open song page".
- [x] **Font scale and contrast.** *(3.19: "Follow system font size", accent contrast tested; text over bright cover backgrounds needs eyes)* Respect system font scale in chrome (lyrics keep their own
      size with a "Follow system" option); verify AA contrast for text over every background style
      and cover tint.
- [x] **Haptics policy.** *(3.19: `WatchHaptics` and a preview)* Distinct, consistent patterns for detents, line ticks and confirms,
      following Wear haptics guidance; add a short haptic preview in settings.
- [~] **Strings and locales.** *(3.21: the tile, complication and ongoing activity are extracted. The screens wait for #18, and translating at all is the owner's decision)* Move remaining hardcoded strings into `strings.xml`, add plurals
      for time/counts, mirror chrome in RTL while lyrics keep their own direction, and add a
      pseudo-localization check for layout expansion.
- [x] **RTL and complex scripts in lyrics.** *(3.19: RTL fill and boxes; chrome mirroring waits for translations. Not seen on a watch)* Right-to-left line layout, bidi isolation per
      line/word, romanization placement for RTL scripts, and word sweep direction matching the
      script's direction.
- [x] **Never-die background paths.** *(3.19: fuzz tests, atomic cache writes, tile pictures
      registered; tile, complication and data service reviewed for missing assets and clocks.)*
      Review `WatchDataService`, tile, complication and ambient
      for safety on missing assets/settings/clock; fuzz `WearCodec` decode with truncated and
      corrupt payloads in unit tests; unknown protocol fields are ignored gracefully.
- [x] **CI test matrix.** *(3.19, merged in #15: `tools/wear_smoke.sh` opens each screen on Wear OS 3
      (API 30) and 6 (API 36) emulators in `android-ci.yml`; both passed. Newer Wear OS images are
      not covered, and hardware quirks wait for a real watch.)* Keep timeline/animator/scroll/display unit tests and add emulator smoke
      runs at the min SDK (30) and latest Wear OS; record hardware quirks (Galaxy Watch W930,
      Pixel Watch) in `docs/wear.md`.
- [x] **Diagnostics export.** *(3.19: Copy diagnostics)* A debug/profile "Copy diagnostics" row in Settings with bridge
      version, last payload sizes, clock RTT, frame p95, active quality level and device model, so
      bug reports are actionable like the phone's debug info.

---

### Backlog (not scheduled)

Scoped into the polish programme above: custom fonts (P9), RTL and complex scripts (P10), synced
settings (P9), phone-side preview (P9). Still unscheduled:

- Multi-language romanization policy per script.
- A watch-side standalone lyrics cache for songs played from the watch itself (depends on P1).
- Animated Cover / Spotify Canvas on the watch (only if P6 hardware numbers leave room).
- Watch face complication with a small lyric ticker (limited by watch-face refresh rules).

---

## 7. Building, installing, testing

```sh
# full check
./gradlew assembleDebug testDebugUnitTest :core:test :wearproto:test :wear:assembleDebug lintDebug

# the two APKs
./gradlew :app:assembleDebug :wear:assembleDebug

# install
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r wear/build/outputs/apk/debug/wear-debug.apk     # over Wi-Fi debugging on the watch

# a demo song with no phone (debug/profile builds)
adb shell am start -a com.tx24.spicyplayer.wear.DEMO \
  -n com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.DebugDemo
```

**Build pairing.** The Wear Data Layer only talks between apps with the same package **and**
signature. Both halves must come from the same variant: debug ↔ debug, release ↔ release. A watch
APK built locally is debug-signed, so it will not pair with a release-signed phone APK.

**Where things live**

```
app/src/main/java/com/tx24/spicyplayer/wear/   WearBridge, WatchFeed, WearCommandService
wearproto/                                     wire format, watch clock, timeline, motion, ripple
wear/                                          the watch app (UI, renderer, background, tile, settings)
docs/wear.md                                   the watch app in prose
docs/wear/*.png                                screenshots
```

---

## 8. Known limitations

- **Watch-local playback** (P1) is built and unit-tested but not tried with a real player.
- **No lyrics fetching on the watch**: it cannot work without the phone, by design (keys and
  sources stay on the phone).
- **Kawarp needs Android 13+ and a hardware canvas**; older watches get the drifting still.
- **The queue, search and the device's name** are only as good as the player on the phone: many share no
  queue, few take a song by name, and the device's name is read from the player's own media notification.
- **The system's Media Controller** also shows the phone's player on a Galaxy Watch's face. An app can't
  change where that one leads.
- **Side buttons** reach the app only on watches with a button the system doesn't keep. A Galaxy Watch has none.
- **The ticker is the phone's session**: if the phone's player reports a stale position, the watch
  follows the phone's corrections, not the audio.
- **Untested battery** on a real watch; the shader is the main unknown.
- **Two watches open at once** are both treated as the one that said hello last: with an old and a new
  watch app, both get what the last one can take.

---

## 9. Phone polish (branch `mobile/phone-polish`)

A pass over the phone half (`:app` and `:core`) after read-only audits of the renderer, lookup,
UI/UX, accessibility, widgets and Wear bridge, and a comparison with Spicy Lyrics on desktop.
Checked on the JVM, with debug and R8 release builds, on an Android 15 emulator (a silent test
player, and a test accessibility service standing in for TalkBack), and for smoothness and the
watch bridge on a Pixel 9 and a Galaxy Watch 6.

### Done

- **Lookup:** response and TTML size limits; old disk picks dropped; a damaged pick is asked
  again; fetch-ahead uses a queued song's saved Spotify ID; romaji, background-vocal and Genius
  settings re-render off the main thread; long mixes from LRCMux keep their times; a queued
  source (503) is asked again on its own; a song left on "You're offline" is looked up again
  once a network works; .ttml/.lrc files over 4 MB are skipped.
- **Renderer:** the upstream syllable-kerning fix; taps on folding background vocals reach the
  line under them; flings from past an end leave at the right speed; credits don't rest
  half-faded.
- **Watch and widget:** watch seeks are clamped, the widget's cover pictures are made off the
  main thread, a queued song reads as still being looked for, and widget settings only accept the
  app's own widgets. The pass's own lighter clock writes and off-thread sending were replaced by
  the bridge rework in 3.18, merged into this branch.
- **Accessibility:** TalkBack reads the lyrics line by line and seeks from them, and reads the
  song, the credits and the loading state; seek bar, sliders, swatches, cover gestures and
  pop-ups work with it; controls stay up and ambient mode stays off while it's on; "Remove
  animations" stills the UI animations and backgrounds, keeps words in place and jumps from line
  to line.
- **UX and copy:** notification access can be put off and the page says why it's empty; "no
  sources" opens Sources; Back closes the big cover; restore and clear-all ask first; plainer
  Lyrics Manager and Advanced wording.

### Seen on the emulator

- [x] First-run "Not now", the empty page with its allow button, and allowing access from it.
- [x] Lyrics from a public source for a test song, and picture-in-picture on leaving.
- [x] With the test service: each line with "Seek here" and "Singing now", the seek bar's value
      and setting it, the cover's play and skip actions, the title, artist and credits.
- [x] A new song in airplane mode shows "You're offline"; turning it off brings the lyrics in
      without a tap.
- [x] The lyrics with animations removed (still backdrop, duet lines, break dots), and the
      Advanced page's new rows with their two-tap confirm.

### Needs a phone

- [ ] TalkBack walkthrough: lyrics navigation, double-tap to seek, scrolling past the screen,
      pop-ups, the seek bar.
- [ ] "Remove animations" on: that lines jump and words stay put, by eye.
- [ ] With "Translate automatically" on and the phone's screen off, the watch shows the next
      song's translation.
- [x] Smoothness on a minified build (Pixel 9, 2026-12-26): 27105 frames, 61 missed their
      deadline (0.23%), frame p50 11 ms and p99 29 ms, GPU p50 3 ms. Paused with the moving
      background and an animated cover it keeps drawing at 60 fps, as designed.
- [ ] Startup time on a release build. A debug build started in the background right after an
      update missed Android's deadline once, while still loading its code.
- [x] With lyrics up and playing, one background thread held about 20% of a core besides the
      render and main threads. *(3.20: the animated cover's frames, blurred at half the size now.)*

### Needs the Spicy Lyrics client key

Builds here had a blank `SPICY_LYRICS_CLIENT_KEY`, so Spicy Lyrics lookups were off.

- [ ] Run `RUN_SPICY_LYRICS_PROVIDER_TEST=1` with the key exported.
- [ ] See the queued (503) retry and "Lyrics are on the way" against the real API.
- [ ] A release APK for daily use (the release workflow requires the key).

### Ideas not taken up (owner's call)

- A setting to leave the lyrics area empty, rather than a notice, for songs with no lyrics.
- Larger touch targets for the widget's buttons (changes the widget's layout).
- A romanization choice per script (section 6's backlog) is a new feature, not polish.

