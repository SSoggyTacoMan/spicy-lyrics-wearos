# Spicy Lyrics for Wear OS — status and roadmap

A watch app for [Spicy Lyrics](https://spicylyrics.org): the same word-synced lyrics as the phone,
on a Galaxy Watch or Pixel Watch, with the transport on the wrist. Built as a fork of
[`spicylyrics/mobile`](https://github.com/spicylyrics/mobile) (AGPL-3.0), so the lyric sources,
matching, parsing and the lyric clock are the ones the phone already uses.

**Repository:** <https://github.com/SSoggyTacoMan/spicy-lyrics-wearos>
**App id:** `com.tx24.spicyplayer.next` (debug: `.debug`, profile: `.profile`)
**Watch:** Compose for Wear OS, min SDK 30, target SDK 36
**Phone:** the existing app plus a Wear bridge; nothing about the phone's own behaviour changed
except the session picker and the Watch settings page.

---

## 1. Status at a glance

| Area | State |
|---|---|
| Word-synced lyrics on the watch | ✅ working, verified on the emulator |
| Phone → watch song, lyrics, clock | ✅ working (Data Layer) |
| Transport (play/pause/skip/seek ring) | ✅ working |
| Settings on the watch (20+ options) | ✅ working, verified |
| Bloom and Spring motion, from the phone's code | ✅ both implemented; Bloom verified, Spring unit-tested only |
| Kawarp shader background on the watch | ✅ implemented; fallbacks for old/software GPUs |
| Tile and complication | ✅ implemented; not yet seen on a watch |
| Ambient (wrist-down) | ✅ implemented; not yet seen on a watch |
| Demo song for debug builds | ✅ working |
| Real phone + real watch pairing | ⛔ not yet tried |
| Watch-local playback (Spotify on the watch) | ⛔ designed, not built |
| Release signing, Play Store | ⛔ not started |

Local checks that pass: `:wearproto:test` (30 tests), `:core:test`, `:app:assembleDebug`,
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
| `/spicy/clock` | DataItem + Message | position, phone elapsed/wall clock, speed, playing | play, pause, seek, and while open |
| `/spicy/cmd` | Message | play/pause, next, previous, seek, hello, bye, ping | from the watch |

DataItems wait for the watch when it isn't connected (so the tile and the next launch open on the
last song); Messages are never queued. Payloads are a versioned binary format with a gzipped
lyrics body and delta-encoded word and letter times — a whole song is a few kB.

**Time.** The phone stamps each position with its wall clock; the watch reads the song through
its own clock, compensating the measured offset (pings refine it). A correction under 400 ms is
eased over 350 ms; a seek snaps.

**Nothing runs for nobody.** The bridge is silent until the watch app says hello; the phone's
holder follows the player only while a lyric widget is placed or the watch app is open, and stops
a minute after the last heartbeat.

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

- Transport: the player's name in a small chip, a bold title, one meta line
  (`M83 · 1:02 / 1:22`), and prev / play / next on equal shoulders so the play button sits on the
  screen's centre whatever the icons do; the song's light behind play, and a soft pool of shade so
  the words read over the shader. Ring with a thumb, drag to seek, tap anywhere to close.
- Empty state: note glyph, tighter copy, one accent button.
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
- Settings → Device → Watch: on/off, status dot, romanize for the watch, build-pairing notes.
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

### 3.12 Fourth pass

- **No-timing demo** (`DEMO_STATIC` / "Demo, no timing" button) with a romanization and a
  translation on one line, so the static page can be looked at without a phone.
- Verified `:wear:assembleRelease` and `assembleRelease` (R8) build clean with the new
  `wear-ongoing` dependency; CI's exact check command passes locally.
- Fix: "Getting the lyrics" notice wins over the no-timing one on a payload mismatch; dropped a
  per-clock-message debug log; README's watch section lists the current feature set.

---

## 5. Verification matrix

| Thing | How | Result |
|---|---|---|
| Lyrics, sweep, duet, background vocals | emulator screenshots | ✅ |
| Line change motion | emulator frames across changes | ✅ (after the reflow fix) |
| Transport + ring scrub | emulator taps | ✅ |
| Settings + preview + Now | emulator | ✅ |
| Empty state / demo | emulator | ✅ |
| Spring style | unit tests only | ⚠️ not seen |
| Kawarp on a real GPU | — | ⚠️ emulator falls back (software GL) |
| Ambient | — | ⚠️ not seen |
| Tile / complication | — | ⚠️ not seen |
| Phone + watch pairing | — | ⛔ not tried |
| Frame times on Exynos W930 | — | ⛔ not measured |

---

## 6. Roadmap

### P0 — prove it on the real watch (next)

- [ ] Pair the debug phone build with the debug watch build; play Spotify on the phone and open
      the watch app.
- [ ] Measure the lyrics screen: `adb shell dumpsys gfxinfo com.tx24.spicyplayer.next.debug
      framestats` on a release/profile build; target 60 fps with < 5% janky frames.
- [ ] Measure the Kawarp shader: with and without `Background → moving`; if it costs more than
      ~4 ms a frame, drop to 20 fps or a half-resolution warp.
- [ ] Check ambient: wrist down shows one line, wrist up resumes; check burn-in shift.
- [ ] Check the tile and complication on a real watch face; confirm they refresh on song change.
- [ ] Battery: an hour of lyrics with the screen on, and an hour with the app closed.

### P1 — follow the watch's own player

The one case the current design can't serve: Spotify for Wear OS playing *on the watch*.

- [ ] `WatchPlayerListener : NotificationListenerService` in the watch app (manifest permission
      `BIND_NOTIFICATION_LISTENER_SERVICE`, exported).
- [ ] `WatchPlayback`: active sessions, the playing one, metadata, position, transport. A local
      clock built from `PlaybackState` reports (port `LyricClock`'s rules or reuse the watch clock
      with local stamps).
- [ ] Repository priority: watch-local playing session → phone; otherwise phone.
- [ ] Lyrics for a watch-local song: a new `/spicy/cmd` type `LOOKUP(title, artist, durationMs)`;
      the phone resolves it through its own `BackgroundLyrics` and answers with `/spicy/lyrics`
      under a key like `watch:<title>\u001f<artist>`. The watch shows "Looking for lyrics" until
      it arrives.
- [ ] Transport commands go to the watch's `MediaController` when following a local session.
- [ ] Settings → Now says which source is being followed ("This watch" / "Phone"), and explains
      the one-time grant.
- [ ] Grant, once, not per use:
      `adb shell cmd notification allow_listener com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.data.WatchPlayerListener`
      (persists across reboots and app updates; lost on uninstall or revoke).
- [ ] Graceful degradation: with no grant, behave exactly as today.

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
- [ ] A release CI job producing both APKs, versioned together.
- [ ] Play Store listing for the watch app (Wear OS, phone app required).
- [x] Attribution: the credit line (provider, uploader/maker, songwriters) shows under Settings → Now.
- [ ] Rotate any key that was ever pasted into a chat; use `sl_pk_` publishable keys only.

### Backlog (not scheduled)

- Fonts: the phone offers a custom lyrics font; the watch now offers Bundled/System (a custom
  font file would have to travel the wire as an asset).
- RTL and complex scripts on the watch.
- Multi-language romanization policy per script.
- Phone-side preview of what the watch will show.
- Synced settings between phone and watch (today the watch owns its own).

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
  -n com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.WearActivity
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

- **No watch-local playback yet** (P1). Music started on the watch itself isn't followed; the
  phone is the source of truth.
- **No lyrics fetching on the watch**: it cannot work without the phone, by design (keys and
  sources stay on the phone).
- **Kawarp needs Android 13+ and a hardware canvas**; older watches get the drifting still.
- **Neighbours are ellipsized** only when a line runs beyond two rows (the layout steps the type
  down first).
- **The ticker is the phone's session**: if the phone's player reports a stale position, the watch
  follows the phone's corrections, not the audio.
- **Untested battery** on a real watch; the shader is the main unknown.
