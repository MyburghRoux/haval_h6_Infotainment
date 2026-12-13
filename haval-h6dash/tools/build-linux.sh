#!/usr/bin/env bash
# Builds H6 Dash without the Google SDK (Ubuntu: apt install aapt dalvik-exchange zipalign apksigner openjdk).
# Needs ANDROID_JAR = an API-28 android.jar (Robolectric android-all 9 works) and the platform test key.
set -euo pipefail
cd "$(dirname "$0")/.."
ANDROID_JAR="${ANDROID_JAR:?set ANDROID_JAR to an API 28 android.jar}"
KEY="${KEY:-../haval-probe/keys/platform.pk8}"; CERT="${CERT:-../haval-probe/keys/platform.x509.pem}"
OUT=build-linux; rm -rf "$OUT"; mkdir -p "$OUT/classes"
SRC=app/src/main
aapt package -f -M "$SRC/AndroidManifest.xml" -S "$SRC/res" -I "$ANDROID_JAR" -F "$OUT/res.apk"
javac -nowarn -Xlint:-options --release 8 -encoding UTF-8 -classpath "$ANDROID_JAR" \
      -d "$OUT/classes" $(find "$SRC/java" -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output="$OUT/classes.dex" "$OUT/classes"
cp "$OUT/res.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q -j unsigned.apk classes.dex)
zipalign -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --key "$KEY" --cert "$CERT" --out "$OUT/H6Dash.apk" "$OUT/aligned.apk"
apksigner verify --print-certs "$OUT/H6Dash.apk" | head -3
echo "built $OUT/H6Dash.apk"
