#!/usr/bin/env bash
# Measures the watch app's renderer on a connected watch over adb, with no hand on the watch:
# the profile build's demo song, with the moving background on and off, then the transport.
#
#   tools/wear_measure.sh <adb-serial> [seconds-per-run] [out-dir]
#
# Needs `./gradlew :wear:assembleProfile` (the minified build with the demo song). Writes the raw
# `dumpsys gfxinfo … framestats` of each run and a screenshot of each screen to out-dir, and
# prints a summary line per run. Sends no input: keep the screen awake some other way (e.g. a
# watch on its charger with stay_on_while_plugged_in set).
set -euo pipefail

SERIAL="${1:?adb serial of the watch}"
SECONDS_PER_RUN="${2:-20}"
OUT="${3:-build/wear-measure}"
PKG="com.tx24.spicyplayer.next.profile"
ACT="$PKG/com.tx24.spicyplayer.wear.DebugDemo"
APK="wear/build/outputs/apk/profile/wear-profile.apk"
A=(adb -s "$SERIAL")

mkdir -p "$OUT"
"${A[@]}" install -r "$APK" >/dev/null
"${A[@]}" shell cmd package compile -m speed -f "$PKG" >/dev/null

# run <name> <extras…>: open the demo with extras, reset the stats, wait, then capture.
run() {
  local name="$1"; shift
  "${A[@]}" shell am start -W -a com.tx24.spicyplayer.wear.DEMO "$@" -n "$ACT" >/dev/null
  sleep 3
  "${A[@]}" shell dumpsys gfxinfo "$PKG" reset >/dev/null
  sleep "$SECONDS_PER_RUN"
  "${A[@]}" shell dumpsys gfxinfo "$PKG" framestats > "$OUT/$name.gfxinfo.txt"
  "${A[@]}" exec-out screencap -p > "$OUT/$name.png"
  local total janky p50 p90 p95 p99 gpu50 gpu90
  total=$(grep -m1 "Total frames rendered" "$OUT/$name.gfxinfo.txt" | awk '{print $4}')
  janky=$(grep -m1 "Janky frames:" "$OUT/$name.gfxinfo.txt" | sed 's/.*: //')
  p50=$(grep -m1 "^50th percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $3}')
  p90=$(grep -m1 "^90th percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $3}')
  p95=$(grep -m1 "^95th percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $3}')
  p99=$(grep -m1 "^99th percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $3}')
  gpu50=$(grep -m1 "^50th gpu percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $4}')
  gpu90=$(grep -m1 "^90th gpu percentile" "$OUT/$name.gfxinfo.txt" | awk '{print $4}')
  echo "$name: frames=$total janky=$janky p50=$p50 p90=$p90 p95=$p95 p99=$p99 gpu50=$gpu50 gpu90=$gpu90"
}

run lyrics-kawarp-moving --ez motion true --es background kawarp
run lyrics-kawarp-still --ez motion false --es background kawarp
run lyrics-black --ez motion false --es background black
run transport --ez motion true --es background kawarp --es open transport
run settings --es open settings
python3 "$(dirname "$0")/wear_framestats.py" "$OUT"/*.gfxinfo.txt
# Leave the watch on its defaults.
"${A[@]}" shell am start -W -a com.tx24.spicyplayer.wear.DEMO --ez motion true --es background kawarp -n "$ACT" >/dev/null

# Return to live playback without killing the process.
"${A[@]}" shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
  -n "$PKG/com.tx24.spicyplayer.wear.WearActivity" >/dev/null
