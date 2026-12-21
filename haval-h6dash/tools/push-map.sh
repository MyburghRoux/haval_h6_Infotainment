#!/bin/sh
# Copies the offline map to the head unit, where H6 Dash's Map card reads it:
#   /sdcard/Android/data/com.haval.h6dash/files/maps/western-cape.pmtiles
# Needs adb to the car (export ANDROID_SERIAL=<ip>:5555). Make the file with tools/map-preview/README.md.
set -e
MAP="$(dirname "$0")/../../mapdata/western-cape.pmtiles"
DIR=/sdcard/Android/data/com.haval.h6dash/files/maps
[ -f "$MAP" ] || { echo "no map file at $MAP"; exit 1; }
adb shell mkdir -p "$DIR"
adb push "$MAP" "$DIR/western-cape.pmtiles"
adb shell ls -l "$DIR"
