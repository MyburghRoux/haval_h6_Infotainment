#!/usr/bin/env bash
# After tools/car.sh pull: decompile the car's own apps and list where the AC pop-up is likely
# made, and any stored setting that gates it. Read-only: works on the copies on the Mac.
#   tools/find_popup.sh [session-folder]
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LOGS="$(cd "$HERE/../.." && pwd)/car-logs"
S="${1:-$(cat "$LOGS/.session" 2>/dev/null)}"
[ -d "$S/apks" ] || { echo "!! no $S/apks: run tools/car.sh pull first"; exit 1; }
command -v jadx >/dev/null || { echo "!! jadx missing (brew install jadx)"; exit 1; }
OUT="$S/decompiled"; mkdir -p "$OUT"
for apk in "$S"/apks/*.apk; do
  n="$(basename "$apk" .apk)"
  [ -d "$OUT/$n" ] || { echo "==> decompiling $n"; jadx -q -d "$OUT/$n" "$apk" >/dev/null 2>&1; }
done
R="$S/popup-candidates.txt"; : > "$R"
{
  echo "# Files that touch climate AND put something on screen"
  grep -rlE -i "hvac|climate|aircondition" "$OUT"/*/sources 2>/dev/null \
    | xargs grep -lE "addView\(|PopupWindow|Dialog|TYPE_SYSTEM|TYPE_APPLICATION_OVERLAY|2038|2003|2010|showPopup|showHvac|show\(\)" 2>/dev/null \
    | grep -vE "/R\.java$|/androidx/|/android/support/|/com/google/|/kotlin/|/okhttp3/" \
    | sed "s#$OUT/##"
  echo
  echo "# Stored settings read near climate code (a switch for the pop-up would be one of these)"
  grep -rhoE "Settings\.(System|Global|Secure)\.get(Int|String|Long)\([^,]+, *\"[A-Za-z0-9_.]+\"" "$OUT"/*/sources 2>/dev/null \
    | grep -oE "\"[A-Za-z0-9_.]+\"" | sort | uniq -c | sort -rn | grep -iE "hvac|ac_|air|climate|popup|pop|show|tip|toast|dialog"
  echo
  echo "# Methods and strings that name a pop-up or the climate panel"
  grep -rhoE "(show|hide|dismiss|update)[A-Za-z]*(Hvac|Climate|Ac|Air)[A-Za-z]*|(Hvac|Climate|Air)[A-Za-z]*(Pop|Dialog|Window|Panel|Float|Toast)[A-Za-z]*" "$OUT"/*/sources 2>/dev/null \
    | sort | uniq -c | sort -rn | head -40
} >> "$R"
cat "$R"
echo "==> saved to $R"
