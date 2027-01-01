#!/usr/bin/env bash
# Opens the debug watch app's demo on a booted Wear OS emulator or watch and fails if any screen
# crashes it: the lyrics, the transport, the settings and the untimed page, or if a song leaves no
# now-playing chip for the watch face. Sends no input.
#
#   tools/wear_smoke.sh <adb-serial> <wear-debug.apk> [out-dir]
#
# Leaves a screenshot of each screen in out-dir.
set -euo pipefail

SERIAL="${1:?adb serial}"
APK="${2:?path to wear-debug.apk}"
OUT="${3:-build/wear-smoke}"
PKG="com.tx24.spicyplayer.next.debug"
ACT="$PKG/com.tx24.spicyplayer.wear.DebugDemo"
A=(adb -s "$SERIAL")

# A busy emulator now and then drops a connection ("error: closed"): try again before failing.
retry() {
  local _
  for _ in 1 2 3 4; do
    "$@" && return
    sleep 5
  done
  "$@"
}
shot() { "${A[@]}" exec-out screencap -p > "$1"; }
connected() { [ "$("${A[@]}" get-state 2>/dev/null)" = device ]; }

mkdir -p "$OUT"
retry "${A[@]}" install -r "$APK" >/dev/null
# Android 13+ asks for it over the first screen.
"${A[@]}" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
"${A[@]}" logcat -b crash -c

# show <name> <action> [extras…]: a fresh start of one screen, which must still be running after.
show() {
  local name="$1" action="$2"; shift 2
  "${A[@]}" shell am force-stop "$PKG"
  "${A[@]}" shell input keyevent KEYCODE_WAKEUP
  retry "${A[@]}" shell am start -W -a "$action" "$@" -n "$ACT" >/dev/null
  sleep 10
  # A picture to look at; the emulator refusing one isn't the app failing.
  retry shot "$OUT/$name.png" || echo "$name: no screenshot" >&2
  # Stop here if it's gone: some adb commands wait for ever for a device to come back.
  retry connected || { echo "$name: the emulator or watch is gone" >&2; exit 1; }
  # Read whole: a pipe into grep -q can fail under pipefail when it did find the crash.
  local crashes
  crashes="$(retry "${A[@]}" logcat -d -b crash)"
  if [[ $crashes == *"$PKG"* ]] || ! retry "${A[@]}" shell pidof "$PKG" >/dev/null; then
    echo "$name: the watch app crashed or is gone" >&2
    printf '%s\n' "$crashes" >&2
    "${A[@]}" logcat -d -t 2000 > "$OUT/$name-logcat.txt" || true
    exit 1
  fi
  echo "$name: ok"
}

show lyrics com.tx24.spicyplayer.wear.DEMO
# With a song on the screen, the watch face must have the chip that leads back to the lyrics.
posted="$(retry "${A[@]}" shell dumpsys notification)"
if [[ $posted != *"NotificationRecord("*"pkg=$PKG "* ]]; then
  echo "ongoing: the watch app posted no now-playing chip" >&2
  exit 1
fi
echo "ongoing: ok"
show loading com.tx24.spicyplayer.wear.DEMO --es status loading
show failed com.tx24.spicyplayer.wear.DEMO --es status failed
show transport com.tx24.spicyplayer.wear.DEMO --es open transport
show player com.tx24.spicyplayer.wear.DEMO --es open player
show seek com.tx24.spicyplayer.wear.DEMO --es open seek
show cover com.tx24.spicyplayer.wear.DEMO --es open cover
show browse com.tx24.spicyplayer.wear.DEMO --es open browse
show search com.tx24.spicyplayer.wear.DEMO --es open search
show queue com.tx24.spicyplayer.wear.DEMO --es open queue
show device com.tx24.spicyplayer.wear.DEMO --es open device
show delay com.tx24.spicyplayer.wear.DEMO --es open delay
show settings com.tx24.spicyplayer.wear.DEMO --es open settings
show settings-text com.tx24.spicyplayer.wear.DEMO --es open settings/Text
show settings-controls com.tx24.spicyplayer.wear.DEMO --es open settings/Controls
show untimed com.tx24.spicyplayer.wear.DEMO_STATIC

# Return to live playback without killing the process.
"${A[@]}" shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
  -n "$PKG/com.tx24.spicyplayer.wear.WearActivity" >/dev/null
