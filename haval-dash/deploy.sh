#!/usr/bin/env bash
# Rebuild POC -> bundle -> build APK -> platform-sign -> install -> launch.
# Step-2 dev loop ("UI on glass").
# Usage:  ./deploy.sh <car-ip>        (default 192.168.40.161)
set -euo pipefail
cd "$(dirname "$0")"

# --- env autodetect (so this runs in a fresh terminal with nothing exported) ---
if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ]; then
  for c in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
    [ -d "$c/build-tools" ] && { export ANDROID_HOME="$c"; break; }
  done
fi
if [ -z "${JAVA_HOME:-}" ]; then
  J17=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  [ -d "$J17" ] && export JAVA_HOME="$J17"
fi

CAR_IP="${1:-${CAR_IP:-192.168.40.161}}"
PORT=5555
PKG=com.haval.dash
ACT="$PKG/.MainActivity"

# --- platform key: use this project's, else reuse the probe's (same key) ---
KEY=keys/platform.pk8; CERT=keys/platform.x509.pem
if [ ! -f "$KEY" ] || [ ! -f "$CERT" ]; then
  if [ -f ../haval-probe/keys/platform.pk8 ]; then
    KEY=../haval-probe/keys/platform.pk8; CERT=../haval-probe/keys/platform.x509.pem
    echo "==> using platform key from ../haval-probe/keys"
  else
    echo "!! Missing platform key. Put platform.pk8 + platform.x509.pem in keys/"
    echo "   (see ../haval-probe/keys/README.md)"; exit 1
  fi
fi

echo "==> target: $CAR_IP:$PORT"

# --- locate android build-tools ---
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
APKSIGNER="$BT/apksigner"; ZIPALIGN="$BT/zipalign"
[ -x "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools — set ANDROID_HOME"; exit 1; }

# --- rebuild the POC and refresh the bundled assets ---
echo "==> building web UI (vite) + bundling into assets"
( cd ../haval-h6-poc && npm run build >/dev/null )
rm -rf app/src/main/assets/web
mkdir -p app/src/main/assets/web
cp -R ../haval-h6-poc/dist/. app/src/main/assets/web/

# --- build (unsigned release) ---
GRADLE="./gradlew"; [ -x "$GRADLE" ] || GRADLE="gradle"
echo "==> building APK ($GRADLE assembleRelease)"
$GRADLE assembleRelease
UNSIGNED="app/build/outputs/apk/release/app-release-unsigned.apk"
[ -f "$UNSIGNED" ] || { echo "build output missing: $UNSIGNED"; exit 1; }

# --- align + platform-sign ---
echo "==> zipalign + apksigner (platform test-key)"
R="app/build/outputs/apk/release"
rm -f "$R/aligned.apk" "$R/dash-signed.apk"
"$ZIPALIGN" -p -f 4 "$UNSIGNED" "$R/aligned.apk"
"$APKSIGNER" sign --key "$KEY" --cert "$CERT" --out "$R/dash-signed.apk" "$R/aligned.apk"
SIGNED="$R/dash-signed.apk"
"$APKSIGNER" verify --print-certs "$SIGNED" | grep -i "Signer #1 certificate DN" || true

# --- connect + root (adb root restarts adbd -> reconnect) ---
echo "==> adb connect + root"
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" root >/dev/null 2>&1 || true
sleep 2
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" wait-for-device

# --- install: full uninstall first ---
# On this head unit's WebView build, update-in-place (install -r) corrupts the
# WebView data-dir lock and every launch after the first throws crbug/558377.
# A clean uninstall + install avoids it and launches reliably.
echo "==> uninstall (clean) + install"
adb -s "$CAR_IP:$PORT" uninstall "$PKG" >/dev/null 2>&1 || true
adb -s "$CAR_IP:$PORT" install "$SIGNED"

# --- launch + logcat ---
echo "==> launch + logcat (Ctrl-C to stop)"
adb -s "$CAR_IP:$PORT" logcat -c || true
adb -s "$CAR_IP:$PORT" shell am start -n "$ACT" >/dev/null
adb -s "$CAR_IP:$PORT" logcat -s HavalDash:I AndroidRuntime:E chromium:E
