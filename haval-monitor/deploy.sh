#!/usr/bin/env bash
# Build → platform-sign → (clean) install → launch → tail logcat.
# Native vehicle monitor (reads real CarProperty data).
# Usage:  ./deploy.sh <car-ip>        (default 172.20.10.4)
set -euo pipefail
cd "$(dirname "$0")"

# --- env autodetect (fresh terminal, nothing exported) ---
if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ]; then
  for c in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
    [ -d "$c/build-tools" ] && { export ANDROID_HOME="$c"; break; }
  done
fi
if [ -z "${JAVA_HOME:-}" ]; then
  J17=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  [ -d "$J17" ] && export JAVA_HOME="$J17"
fi

CAR_IP="${1:-${CAR_IP:-172.20.10.4}}"
PORT=5555
PKG=com.haval.monitor
ACT="$PKG/.MainActivity"

# --- platform key: this project's, else reuse the probe's (same key) ---
KEY=keys/platform.pk8; CERT=keys/platform.x509.pem
if [ ! -f "$KEY" ] || [ ! -f "$CERT" ]; then
  if [ -f ../haval-probe/keys/platform.pk8 ]; then
    KEY=../haval-probe/keys/platform.pk8; CERT=../haval-probe/keys/platform.x509.pem
    echo "==> using platform key from ../haval-probe/keys"
  else
    echo "!! Missing platform key (keys/platform.pk8 + .x509.pem). See ../haval-probe/keys/README.md"; exit 1
  fi
fi

echo "==> target: $CAR_IP:$PORT"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
APKSIGNER="$BT/apksigner"; ZIPALIGN="$BT/zipalign"
[ -x "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools — set ANDROID_HOME"; exit 1; }

GRADLE="./gradlew"; [ -x "$GRADLE" ] || GRADLE="gradle"
echo "==> building ($GRADLE assembleRelease)"
$GRADLE assembleRelease
R="app/build/outputs/apk/release"
UNSIGNED="$R/app-release-unsigned.apk"
[ -f "$UNSIGNED" ] || { echo "build output missing: $UNSIGNED"; exit 1; }

echo "==> zipalign + apksigner (platform test-key)"
rm -f "$R/aligned.apk" "$R/monitor-signed.apk"
"$ZIPALIGN" -p -f 4 "$UNSIGNED" "$R/aligned.apk"
"$APKSIGNER" sign --key "$KEY" --cert "$CERT" --out "$R/monitor-signed.apk" "$R/aligned.apk"
SIGNED="$R/monitor-signed.apk"
"$APKSIGNER" verify --print-certs "$SIGNED" | grep -i "Signer #1 certificate DN" || true

echo "==> adb connect + root"
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" root >/dev/null 2>&1 || true
sleep 2
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" wait-for-device

# clean install (uninstall first — avoids stale-state surprises on this unit)
echo "==> uninstall (clean) + install"
adb -s "$CAR_IP:$PORT" uninstall "$PKG" >/dev/null 2>&1 || true
adb -s "$CAR_IP:$PORT" install "$SIGNED"

echo "==> launch + logcat (Ctrl-C to stop)"
adb -s "$CAR_IP:$PORT" logcat -c || true
adb -s "$CAR_IP:$PORT" shell am start -n "$ACT" >/dev/null
adb -s "$CAR_IP:$PORT" logcat -s HavalMonitor:I AndroidRuntime:E CarService:W
