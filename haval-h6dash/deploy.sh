#!/usr/bin/env bash
# Build → platform-sign → install → launch → tail logcat.
# H6 Dash: read-only dashboard for the head unit.
# Usage:  ./deploy.sh <car-ip>              build with Gradle, then install
#         ./deploy.sh <car-ip> --prebuilt   install the APK in this folder (H6Dash.apk), no build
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
MODE="${2:-build}"
PORT=5555
PKG=com.haval.h6dash
ACT="$PKG/.MainActivity"

# --- platform key: this project's, else reuse the probe's (same key) ---
KEY=keys/platform.pk8; CERT=keys/platform.x509.pem
if [ ! -f "$KEY" ] || [ ! -f "$CERT" ]; then
  if [ -f ../haval-probe/keys/platform.pk8 ]; then
    KEY=../haval-probe/keys/platform.pk8; CERT=../haval-probe/keys/platform.x509.pem
    echo "==> using platform key from ../haval-probe/keys"
  else
    if [ "$MODE" != "--prebuilt" ]; then echo "!! Missing platform key (keys/platform.pk8 + .x509.pem). See ../haval-probe/keys/README.md"; exit 1; fi
  fi
fi

echo "==> target: $CAR_IP:$PORT"
if [ "$MODE" = "--prebuilt" ]; then
  SIGNED="H6Dash.apk"
  [ -f "$SIGNED" ] || { echo "!! $SIGNED not found next to deploy.sh"; exit 1; }
else
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
  APKSIGNER="$BT/apksigner"; ZIPALIGN="$BT/zipalign"
  [ -x "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools: set ANDROID_HOME, or use --prebuilt"; exit 1; }
  # gradlew may lose its execute bit when copied, so run it through sh.
  if [ -f ./gradlew ]; then GRADLE="sh ./gradlew"; else GRADLE="gradle"; fi
  echo "==> building ($GRADLE assembleRelease)"
  $GRADLE assembleRelease
  R="app/build/outputs/apk/release"
  UNSIGNED="$R/app-release-unsigned.apk"
  [ -f "$UNSIGNED" ] || { echo "build output missing: $UNSIGNED"; exit 1; }
  echo "==> zipalign + apksigner (platform test-key)"
  rm -f "$R/aligned.apk" "$R/h6dash-signed.apk"
  "$ZIPALIGN" -p -f 4 "$UNSIGNED" "$R/aligned.apk"
  "$APKSIGNER" sign --key "$KEY" --cert "$CERT" --out "$R/h6dash-signed.apk" "$R/aligned.apk"
  SIGNED="$R/h6dash-signed.apk"
fi

echo "==> adb connect + root"
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" root >/dev/null 2>&1 || true
sleep 2
adb connect "$CAR_IP:$PORT" >/dev/null || true
adb -s "$CAR_IP:$PORT" wait-for-device

# Update in place (keeps your gauge assignments). Only if that fails, e.g. a
# different signing key, remove the old copy and install clean.
echo "==> install"
if ! adb -s "$CAR_IP:$PORT" install -r "$SIGNED"; then
  echo "==> update refused, doing a clean install"
  adb -s "$CAR_IP:$PORT" uninstall "$PKG" >/dev/null 2>&1 || true
  adb -s "$CAR_IP:$PORT" install "$SIGNED" || {
    echo "!! install failed. SHARED_USER_INCOMPATIBLE means the APK isn't signed with this unit's platform key."
    exit 1
  }
fi

# The app needs the system uid (1000) to read the car; that comes from the platform key.
UID_LINE="$(adb -s "$CAR_IP:$PORT" shell dumpsys package "$PKG" 2>/dev/null | grep -m1 -o 'userId=[0-9]*' || true)"
case "$UID_LINE" in
  userId=1000) echo "==> installed as system uid (1000): car access OK" ;;
  "") echo "!! couldn't read the installed package's uid (dumpsys) - carrying on" ;;
  *) echo "!! installed as $UID_LINE, not 1000: the APK wasn't signed with this unit's platform key, so car data will stay empty" ;;
esac

echo "==> launch + logcat (Ctrl-C to stop)"
adb -s "$CAR_IP:$PORT" logcat -c || true
adb -s "$CAR_IP:$PORT" shell am start -n "$ACT" >/dev/null
adb -s "$CAR_IP:$PORT" logcat -s H6Dash:V AndroidRuntime:E
