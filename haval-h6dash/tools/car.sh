#!/usr/bin/env bash
# One script for a visit to the car: find the head unit on the hotspot, back up and update
# H6 Dash, record the car's log, catch the AC pop-up, pull what's needed for research, report.
#
#   tools/car.sh check     before leaving: APK signed right, tests' last result, adb present
#   tools/car.sh find      scan the hotspot for the head unit and connect (remembers the IP)
#   tools/car.sh install   back up the installed H6 Dash, install H6Dash.apk, launch it
#   tools/car.sh start     start recording the car's whole log in the background
#   tools/car.sh popup     10 s of screenshots + window lists: press an AC button meanwhile
#   tools/car.sh pull      drive logs, settings, and the car's own apps (read-only copies)
#   tools/car.sh dump      copy every GWM/Aptiv app and the vendor framework jars (background)
#   tools/car.sh fulldump  copy the whole head unit: /system, /vendor, /product as tar files,
#                          plus partition table, mounts and properties (background, root adb)
#   tools/car.sh popuptest yes   CHANGES THE CAR, only after the user agrees: switches off the car's
#                          climate screen (one screen of com.gwmv3.vehicle) for one pop-up capture,
#                          then switches it back on and checks; also put back on exit or Ctrl-C
#   tools/car.sh status    what's running: connection, log recording, app copy, full dump
#   tools/car.sh stop      stop recording
#   tools/car.sh report    summary of this session (tools/analyze_session.py)
#   tools/car.sh go        find + install + start + dump + fulldump, the usual first step at the car
#   tools/car.sh rollback  put back the H6 Dash that was installed before this session
#
# Apart from popuptest (only after a yes), nothing here changes a setting on the car: it installs H6 Dash and reads.
# Sessions go to ../car-logs/session-<date-time>/ (gitignored: logs hold GPS positions).
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
LOGS="${CAR_LOGS:-$(cd "$APP/.." && pwd)/car-logs}"
RECON="${CAR_RECON:-$(cd "$APP/.." && pwd)/recon}"
PKG=com.haval.h6dash
mkdir -p "$LOGS"
IPF="$LOGS/.car-ip"; SESSF="$LOGS/.session"

say() { printf '==> %s\n' "$*"; }
die() { printf '!! %s\n' "$*" >&2; exit 1; }
ip() { [ -f "$IPF" ] && cat "$IPF" || echo "${CAR_IP:-172.20.10.4}"; }
dev() { echo "$(ip):5555"; }
A() { adb -s "$(dev)" "$@"; }
session() {
  if [ -f "$SESSF" ] && [ -d "$(cat "$SESSF")" ]; then cat "$SESSF"; return; fi
  local s="$LOGS/session-$(date +%Y%m%d-%H%M)"; mkdir -p "$s"; echo "$s" > "$SESSF"; echo "$s"
}
connected() { A get-state >/dev/null 2>&1; }

cmd_check() {
  local ok=1
  command -v adb >/dev/null || { echo "!! adb missing (brew install android-platform-tools)"; ok=0; }
  [ -f "$APP/H6Dash.apk" ] || { echo "!! $APP/H6Dash.apk missing"; ok=0; }
  local BT; BT="$(ls -d /opt/homebrew/share/android-commandlinetools/build-tools/* 2>/dev/null | sort -V | tail -1)"
  if [ -n "$BT" ] && [ -f "$APP/H6Dash.apk" ]; then
    if "$BT/apksigner" verify --print-certs "$APP/H6Dash.apk" 2>/dev/null | grep -q c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8; then
      echo "ok  H6Dash.apk is signed with the platform key ($(stat -f %z "$APP/H6Dash.apk") bytes, $(stat -f %Sm "$APP/H6Dash.apk"))"
    else echo "!! H6Dash.apk is not signed with the platform key"; ok=0; fi
  fi
  local R="$APP/tools/render-test/target/surefire-reports"
  if [ -d "$R" ]; then
    cat "$R"/*.txt 2>/dev/null | grep "Tests run" | awk -F'[:,]' '{r+=$2;f+=$4;e+=$6} END {printf "ok  last test run: %d tests, %d failed, %d errors\n", r, f, e}'
  fi
  local newer; newer="$(find "$APP/app/src" -newer "$APP/H6Dash.apk" -name '*.java' | head -3)"
  [ -n "$newer" ] && { echo "!! source changed after H6Dash.apk was built:"; echo "$newer"; ok=0; }
  [ $ok = 1 ] && echo "ok  ready for the car" || return 1
}

cmd_find() {
  local me mask net found=""
  if [ -n "${CAR_IP:-}" ]; then
    found="$CAR_IP"; say "trying $CAR_IP (from CAR_IP)"
  else
    me="$(ipconfig getifaddr en0 2>/dev/null)"; [ -n "$me" ] || die "no Wi-Fi address: join the phone's hotspot first"
    net="${me%.*}"
    say "Mac is $me; scanning $net.1-254 for the head unit (adb port 5555)"
    for i in $(seq 1 254); do
      [ "$net.$i" = "$me" ] && continue
      ( nc -z -G 1 "$net.$i" 5555 >/dev/null 2>&1 && echo "$net.$i" ) &
      [ $((i % 64)) = 0 ] && wait
    done > "$LOGS/.scan"; wait
    found="$(sort -u "$LOGS/.scan" | head -5)"; rm -f "$LOGS/.scan"
  fi
  [ -n "$found" ] || die "nothing answers on port 5555: is the head unit on the hotspot with root ADB on (Engineering Mode)?"
  for h in $found; do
    adb connect "$h:5555" >/dev/null 2>&1
    if [ "$(adb -s "$h:5555" shell getprop ro.product.device 2>/dev/null | tr -d '\r')" = "gwmv3" ]; then
      echo "$h" > "$IPF"; say "head unit at $h ($(adb -s "$h:5555" shell getprop ro.product.model | tr -d '\r'))"; return 0
    fi
  done
  die "found $found but none is the GWM head unit"
}

cmd_install() {
  connected || cmd_find
  local s; s="$(session)"
  A root >/dev/null 2>&1; sleep 2; adb connect "$(dev)" >/dev/null 2>&1; A wait-for-device
  local p; p="$(A shell pm path $PKG 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | head -1)"
  if [ -n "$p" ]; then
    A pull "$p" "$s/backup-H6Dash.apk" >/dev/null && say "backed up the installed H6 Dash to $s/backup-H6Dash.apk"
    A shell dumpsys package $PKG | grep -E "versionName|lastUpdateTime" | tr -d '\r' > "$s/backup-version.txt"
  else say "H6 Dash isn't installed yet"; fi
  say "installing $APP/H6Dash.apk"
  A install -r "$APP/H6Dash.apk" || die "install failed (signing key?)"
  local uid; uid="$(A shell dumpsys package $PKG | grep -m1 -o 'userId=[0-9]*' | tr -d '\r')"
  [ "$uid" = "userId=1000" ] && say "running as system uid 1000: car access OK" || echo "!! installed as $uid, not 1000"
  A shell am start -n $PKG/.MainActivity >/dev/null && say "H6 Dash launched"
}

cmd_start() {
  connected || cmd_find
  local s; s="$(session)"
  [ -f "$s/.logcat.pid" ] && kill -0 "$(cat "$s/.logcat.pid")" 2>/dev/null && { say "already recording to $s/logcat.txt"; return; }
  A logcat -d -v threadtime > "$s/logcat-before.txt" 2>/dev/null
  say "saved what the car already had ($(wc -l < "$s/logcat-before.txt" | tr -d ' ') lines)"
  ( while true; do
      adb connect "$(dev)" >/dev/null 2>&1
      echo "=== $(date) attach ===" >> "$s/logcat.txt"
      adb -s "$(dev)" logcat -v threadtime -T 1 >> "$s/logcat.txt" 2>&1
      echo "=== $(date) link lost ===" >> "$s/logcat.txt"; sleep 5
    done ) > /dev/null 2>&1 &
  echo $! > "$s/.logcat.pid"
  caffeinate -i -w "$(cat "$s/.logcat.pid")" >/dev/null 2>&1 &   # keep the Mac awake while recording (lid open)
  say "recording the car's log to $s/logcat.txt (reconnects by itself; tools/car.sh stop ends it)"
}

cmd_popup() {
  connected || cmd_find
  local s; s="$(session)/popup-$(date +%H%M%S)"; mkdir -p "$s"
  [ -n "${POPUP_NOTE:-}" ] && echo "$POPUP_NOTE" > "$s/note.txt"
  A shell dumpsys window windows | tr -d '\r' > "$s/windows-before.txt"
  A shell dumpsys activity activities | tr -d '\r' | grep -E "mResumedActivity|mFocusedActivity" > "$s/activity-before.txt"
  say "press an AC button on the dash now (10 s)"
  for i in $(seq 1 10); do
    A shell dumpsys window windows | tr -d '\r' > "$s/windows-$i.txt"
    A exec-out screencap -p > "$s/screen-$i.png" 2>/dev/null
    sleep 0.5
  done
  A shell dumpsys activity activities | tr -d '\r' | grep -E "mResumedActivity|mFocusedActivity" > "$s/activity-after.txt"
  say "saved to $s; windows that appeared:"
  grep -ohE "Window\{[0-9a-f]+ u0 [^}]+\}" "$s"/windows-[0-9]*.txt | sed -E 's/Window\{[0-9a-f]+ u0 //; s/\}//' | sort -u > "$s/.after"
  grep -ohE "Window\{[0-9a-f]+ u0 [^}]+\}" "$s/windows-before.txt" | sed -E 's/Window\{[0-9a-f]+ u0 //; s/\}//' | sort -u > "$s/.before"
  comm -13 "$s/.before" "$s/.after" | sed 's/^/    /'
}

# Idea from github.com/bobaoapae/haval-app-tool-multimidia (Coffee OS units): with the car's
# climate app disabled, the physical buttons still work and the pop-up's launch just fails. On
# gwmv3 the climate screen is one activity inside the main vehicle app, so only that component is
# switched off, never the app. Disabled components survive a reboot: the trap and the check after
# put it back, and `car.sh popuptest restore` does it by hand.
HVAC_ACT="com.gwmv3.vehicle/.screen.hvac.HvacActivity"
hvac_disabled() { A shell dumpsys package com.gwmv3.vehicle | tr -d '\r' | grep -A40 "disabledComponents:" | grep -q "screen.hvac.HvacActivity"; }
cmd_popuptest() {
  connected || cmd_find
  if [ "${1:-}" = restore ]; then A shell pm enable "$HVAC_ACT"; hvac_disabled && say "STILL DISABLED" || say "climate screen on"; return; fi
  [ "${1:-}" = yes ] || { say "this switches off the car's climate screen for one test; run 'car.sh popuptest yes' once agreed"; return 1; }
  trap 'A shell pm enable "$HVAC_ACT" >/dev/null 2>&1' EXIT INT TERM
  A shell pm disable "$HVAC_ACT" | tr -d '\r'
  hvac_disabled && say "climate screen switched off" || say "note: could not confirm it is off"
  POPUP_NOTE="car's climate screen switched off" cmd_popup
  A shell pm enable "$HVAC_ACT" | tr -d '\r'; trap - EXIT INT TERM
  if hvac_disabled; then say "WARNING: climate screen still off; run: tools/car.sh popuptest restore"; return 1; fi
  A shell am start -a com.gwmv3.vehicle.HVAC >/dev/null 2>&1 && sleep 2 && A shell input keyevent KEYCODE_BACK
  say "climate screen back on (opened it once to check)"
}

cmd_pull() {
  connected || cmd_find
  local s; s="$(session)"; mkdir -p "$s/drive" "$s/signals" "$s/apks" "$s/state"
  A pull "/sdcard/Android/data/$PKG/files/drive/." "$s/drive/" >/dev/null 2>&1 && say "drive logs: $(ls "$s/drive" | wc -l | tr -d ' ') file(s)"
  A pull "/sdcard/Android/data/$PKG/files/signals/." "$s/signals/" >/dev/null 2>&1 && say "signal recordings: $(ls "$s/signals" | wc -l | tr -d ' ') file(s)"
  # Logbook CSV exports and GPX tracks (hold places: car-logs is gitignored), plus the raw stores (root adb).
  mkdir -p "$s/logbook" "$s/tracks"
  A pull "/sdcard/Android/data/$PKG/files/logbook/." "$s/logbook/" >/dev/null 2>&1 && say "logbook exports: $(ls "$s/logbook" | wc -l | tr -d ' ') file(s)"
  A pull "/sdcard/Android/data/$PKG/files/tracks/." "$s/tracks/" >/dev/null 2>&1 && say "tracks: $(ls "$s/tracks" | wc -l | tr -d ' ') file(s)"
  for f in logbook.json tyres.json; do A shell cat "/data/data/$PKG/files/$f" 2>/dev/null | tr -d '\r' > "$s/state/$f"; [ -s "$s/state/$f" ] || rm -f "$s/state/$f"; done
  for ns in system global secure; do A shell settings list $ns | tr -d '\r' > "$s/state/settings-$ns.txt"; done
  A shell getprop | tr -d '\r' > "$s/state/getprop.txt"
  A shell dumpsys window windows | tr -d '\r' > "$s/state/windows.txt"
  A shell dumpsys sensorservice | tr -d '\r' > "$s/state/sensors.txt"
  A shell pm list packages -f | tr -d '\r' > "$s/state/packages.txt"
  # The car's own apps, for the AC pop-up (system UI), cameras (vehicle/AVM, camera service) and dashcam.
  for p in com.gwmv3.systemui com.android.systemui com.gwmv3.vehicle com.aptiv.camera com.gwmv3.dvr com.gwmv3.launcher; do
    local path; path="$(A shell pm path $p 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | head -1)"
    [ -n "$path" ] || continue
    A pull "$path" "$s/apks/$p.apk" >/dev/null 2>&1 && say "copied $p ($path)"
    local dir; dir="$(dirname "$path")"
    A shell ls "$dir/oat/arm64" 2>/dev/null | tr -d '\r' | grep -q . && A pull "$dir/oat" "$s/apks/$p-oat" >/dev/null 2>&1
  done
  say "saved to $s"
}

# Every app from GWM, Aptiv and their suppliers, plus the framework jars that hold the vendor
# API, into ../recon/dump-<date>/ (gitignored). Read-only copies, for decompiling on the Mac.
cmd_dump() {
  connected || cmd_find
  local D; D="$RECON/dump-$(date +%Y%m%d)"; mkdir -p "$D/apps" "$D/framework"
  A shell pm list packages -f | tr -d '\r' > "$D/packages.txt"
  ( grep -E "^package:/(system|vendor|product)/" "$D/packages.txt" \
      | grep -iE "gwm|aptiv|iflytek|beantech|citos|redbend|hanvon|carplay|androidauto|car" \
      | sed -E 's/^package:(.*)=(.*)$/\1 \2/' \
      | while read -r path pkg; do
          [ -f "$D/apps/$pkg.apk" ] && continue
          adb -s "$(dev)" pull "$path" "$D/apps/$pkg.apk" >/dev/null 2>&1 && echo "$pkg"
        done > "$D/pulled.txt"
    for j in $(adb -s "$(dev)" shell ls /system/framework 2>/dev/null | tr -d '\r' | grep -iE "aptiv|gwm|car|vehicle" ); do
      adb -s "$(dev)" pull "/system/framework/$j" "$D/framework/$j" >/dev/null 2>&1
    done
    echo "done $(date)" >> "$D/pulled.txt" ) > /dev/null 2>&1 &
  say "copying the car's GWM/Aptiv apps and vendor jars to $D in the background ($(grep -ciE 'gwm|aptiv|iflytek|beantech|citos|redbend|hanvon|carplay|androidauto|car' "$D/packages.txt") packages); 'done' appears in pulled.txt when finished"
}

# The whole head unit as it is on disk, for research at home: every partition the system runs
# from, streamed as tar over adb (read-only: tar only reads). Several GB over the hotspot, so it
# runs in the background; progress and 'done' go to progress.txt.
cmd_fulldump() {
  connected || cmd_find
  A root >/dev/null 2>&1; sleep 2; adb connect "$(dev)" >/dev/null 2>&1; A wait-for-device
  local DD="$RECON/dump-$(date +%Y%m%d)" D; D="$DD/full"; mkdir -p "$D"
  A shell cat /proc/partitions | tr -d '\r' > "$D/partitions.txt"
  A shell mount | tr -d '\r' > "$D/mounts.txt"
  A shell getprop | tr -d '\r' > "$D/getprop.txt"
  A shell ls -l /dev/block/by-name /dev/block/platform/*/by-name 2>/dev/null | tr -d '\r' > "$D/by-name.txt"
  A shell df -h | tr -d '\r' > "$D/df.txt"
  local hastar=0; A shell "tar --help >/dev/null 2>&1" && hastar=1
  ( # Let the app copy finish first (up to 20 min): both at once would share the hotspot.
    [ -f "$DD/pulled.txt" ] && for i in $(seq 1 240); do grep -q '^done' "$DD/pulled.txt" 2>/dev/null && break; sleep 5; done
    # This unit is system-as-root (/system lives on /), vendor is its own partition.
    for part in system vendor product odm; do
      A shell "[ -d /$part ] && [ -n \"\$(ls /$part 2>/dev/null)\" ]" || continue
      [ -s "$D/$part.tar" ] || [ -d "$D/$part" ] && continue
      echo "$(date +%T) $part start ($([ $hastar = 1 ] && echo tar || echo 'adb pull, no tar'))" >> "$D/progress.txt"
      if [ $hastar = 1 ]; then
        adb -s "$(dev)" exec-out "cd /$part/ && tar -cf - . 2>/dev/null" > "$D/$part.tar.part" \
          && [ -s "$D/$part.tar.part" ] && mv "$D/$part.tar.part" "$D/$part.tar"
        echo "$(date +%T) $part $(du -h "$D/$part.tar" 2>/dev/null | cut -f1)" >> "$D/progress.txt"
      else
        adb -s "$(dev)" pull -a "/$part/" "$D/$part" > "$D/$part.pull.txt" 2>&1
        echo "$(date +%T) $part $(du -sh "$D/$part" 2>/dev/null | cut -f1)" >> "$D/progress.txt"
      fi
    done
    echo "done $(date)" >> "$D/progress.txt" ) > /dev/null 2>&1 &
  say "full head unit copy to $D starts after the app copy ($(awk '$6=="/"||$6=="/vendor"{printf "%s %s used, ", $6, $3}' "$D/df.txt")$([ $hastar = 1 ] && echo tar || echo 'no tar: adb pull')); tools/car.sh status shows progress"
}

cmd_status() {
  local s; s="$(session)"
  connected && say "connected to $(dev)" || say "NOT connected to the head unit"
  if [ -f "$s/.logcat.pid" ] && kill -0 "$(cat "$s/.logcat.pid")" 2>/dev/null; then
    say "recording the car's log: $(wc -l < "$s/logcat.txt" 2>/dev/null | tr -d ' ') lines ($s)"
  else say "not recording"; fi
  local DD="$RECON/dump-$(date +%Y%m%d)"
  [ -f "$DD/pulled.txt" ] && say "app copy: $(grep -vc '^done' "$DD/pulled.txt") apps, $(du -sh "$DD/apps" 2>/dev/null | cut -f1)$(grep -q '^done' "$DD/pulled.txt" && echo ', finished' || echo ', still copying')"
  [ -f "$DD/full/progress.txt" ] && say "full dump: $(tail -1 "$DD/full/progress.txt")" && \
    for f in "$DD"/full/*.part; do [ -f "$f" ] && say "  copying $(basename "$f" .tar.part): $(du -h "$f" | cut -f1) so far"; done
  [ -d "$DD/full" ] && [ ! -f "$DD/full/progress.txt" ] && say "full dump: waiting for the app copy to finish"
  return 0
}

cmd_stop() {
  local s; s="$(session)"
  if [ -f "$s/.logcat.pid" ]; then
    local pid; pid="$(cat "$s/.logcat.pid")"
    pkill -P "$pid" 2>/dev/null; kill "$pid" 2>/dev/null; rm -f "$s/.logcat.pid"
    pkill -f "adb -s $(dev) logcat -v threadtime -T 1" 2>/dev/null
    say "stopped recording ($(wc -l < "$s/logcat.txt" 2>/dev/null | tr -d ' ') lines in $s/logcat.txt)"
  else say "not recording"; fi
}

cmd_report() { python3 -I "$HERE/analyze_session.py" "${1:-$(session)}"; }

cmd_rollback() {
  connected || cmd_find
  local b; b="$(session)/backup-H6Dash.apk"
  [ -f "$b" ] || die "no backup in this session"
  A install -r -d "$b" && say "put back the earlier H6 Dash" && A shell am start -n $PKG/.MainActivity >/dev/null
}

case "${1:-}" in
  check) cmd_check ;; find) cmd_find ;; install) cmd_install ;; start) cmd_start ;;
  popup) cmd_popup ;; popuptest) shift; cmd_popuptest "$@" ;; pull) cmd_pull ;; stop) cmd_stop ;; report) shift; cmd_report "$@" ;;
  rollback) cmd_rollback ;; dump) cmd_dump ;; fulldump) cmd_fulldump ;;
  status) cmd_status ;;
  go) rm -f "$SESSF"; cmd_find && cmd_install && cmd_start && cmd_dump && cmd_fulldump ;;
  new) rm -f "$SESSF"; say "next command starts a new session" ;;
  *) sed -n '2,23p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
