#!/bin/sh
# Put the signed H6Dash.apk on a GitHub release "h6dash-<versionCode>", where Settings › Updates finds it.
# Run from haval-h6dash after building and signing. Uses your GitHub login from git's credential store.
set -e
REPO=MyburghRoux/haval_h6_Infotainment
APK=H6Dash.apk
CODE=$(grep -m1 'versionCode' app/build.gradle | tr -dc '0-9')
NAME=$(grep -m1 'versionName' app/build.gradle | sed 's/.*"\(.*\)".*/\1/')
TAG="h6dash-$CODE"
TOKEN=$(printf 'protocol=https\nhost=github.com\n\n' | git credential fill | sed -n 's/^password=//p')
[ -n "$TOKEN" ] || { echo "no GitHub login in git's credential store"; exit 1; }
API="https://api.github.com/repos/$REPO"
ID=$(curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" \
  "$API/releases" -d "{\"tag_name\":\"$TAG\",\"target_commitish\":\"$(git rev-parse --abbrev-ref HEAD)\",\"name\":\"H6 Dash $NAME\",\"body\":\"H6 Dash $NAME ($CODE)\"}" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @"$APK" "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=H6Dash-$NAME.apk" >/dev/null
echo "release $TAG with H6Dash-$NAME.apk is up"
