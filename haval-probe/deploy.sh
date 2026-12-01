#!/usr/bin/env bash
# Build → platform-sign → install → launch → tail logcat.  Step-1 dev loop.
# Usage:  ./deploy.sh <car-ip>        (default 192.168.40.193)
set -euo pipefail
cd "$(dirname "$0")"

# --- env autodetect (so this runs in a fresh terminal with nothing exported) ---
# Android SDK: honour an existing ANDROID_HOME, else the brew cmdline-tools path.
if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ]; then
  for c in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
    [ -d "$c/build-tools" ] && { export ANDROID_HOME="$c"; break; }
  done
fi
# JDK 17: AGP 8.2.2 needs it. Honour an existing JAVA_HOME, else the brew openjdk@17.
if [ -z "${JAVA_HOME:-}" ]; then
  J17=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  [ -d "$J17" ] && export JAVA_HOME="$J17"
fi

CAR_IP="${1:-${CAR_IP:-192.168.40.193}}"
PORT=5555
PKG=com.haval.probe
ACT="$PKG/.MainActivity"
KEY=keys/platform.pk8
CERT=keys/platform.x509.pem

echo "==> target: $CAR_IP:$PORT"

# --- locate android build-tools (apksigner / zipalign) ---
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
APKSIGNER="$BT/apksigner"; ZIPALIGN="$BT/zipalign"
[ -x "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools — set ANDROID_HOME"; exit 1; }

# --- platform key present? ---
if [ ! -f "$KEY" ] || [ ! -f "$CERT" ]; then
  echo "!! Missing $KEY / $CERT"
  echo "   Drop the AOSP platform test-key here (see keys/README.md):"
  echo "     keys/platform.pk8   keys/platform.x509.pem"
  exit 1
fi

# --- build (unsigned release) ---
GRADLE="./gradlew"; [ -x "$GRADLE" ] || GRADLE="gradle"
echo "==> building ($GRADLE assembleRelease)"
$GRADLE assembleRelease
UNSIGNED="app/build/outputs/apk/release/app-release-unsigned.apk"
[ -f "$UNSIGNED" ] || { echo "build output missing: $UNSIGNED"; exit 1; }

# --- align + platform-sign ---
echo "==> zipalign + apksigner (platform test-key)"
rm -f app/build/outputs/apk/release/aligned.apk app/build/outputs/apk/release/probe-signed.apk
"$ZIPALIGN" -p -f 4 "$UNSIGNED" app/build/outputs/apk/release/aligned.apk
"$APKSIGNER" sign --key "$KEY" --cert "$CERT" \
  --out app/build/outputs/apk/release/probe-signed.apk \
  app/build/outputs/apk/release/aligned.apk
SIGNED="app/build/outputs/apk/release/probe-signed.apk"
"$APKSIGNER" verify --print-certs "$SIGNED" | grep -i "Signer #1 certificate DN" || true

# --- connect + root (adb root restarts adbd → reconnect) ---
echo "==> adb connect + root"
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" root >/dev/null 2>&1 || true
sleep 2
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" wait-for-device

# --- install (root bypasses the GWM install whitelist) ---
echo "==> install"
adb -s "$CAR_IP:$PORT" install -r -g "$SIGNED" || adb -s "$CAR_IP:$PORT" install -r "$SIGNED"

# --- launch + logcat ---
echo "==> launch + logcat (Ctrl-C to stop)"
adb -s "$CAR_IP:$PORT" logcat -c || true
adb -s "$CAR_IP:$PORT" shell am start -n "$ACT" >/dev/null
adb -s "$CAR_IP:$PORT" logcat -s HavalProbe:I AndroidRuntime:E CarService:W PackageManager:W
