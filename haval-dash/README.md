# haval-dash — Step 2 (UI on glass)

A fullscreen WebView app that runs **on the head unit** and shows the burgundy
POC dashboard, bundled inside the APK (no dev server, no network needed). This
is the second rung of the staged plan in [`../HACKS.md`](../HACKS.md): prove the
real UI renders on the hardware. No car reads/writes yet — that's Step 3.

```
./deploy.sh 192.168.40.161     # rebuild UI → bundle → sign → install → launch
```

## How it works
- The POC (`../haval-h6-poc`) is built with Vite (`base: './'`, `target: es2015`
  for the Android-9 WebView) and copied into `app/src/main/assets/web/`.
- `MainActivity` is a plain `Activity` (no AndroidX) hosting a single fullscreen,
  immersive, landscape `WebView` that loads
  `file:///android_asset/web/index.html`.
- JS `console.*` and load errors are piped to logcat (`adb logcat -s HavalDash`).
- `window.Dash.ping()` is a stub JS bridge proving the JS↔native channel; Step 3
  extends it into car-property read/write.

## Signing
Platform test-key, same as `haval-probe`. `deploy.sh` reuses
`../haval-probe/keys/` automatically, so there's nothing to download again.
(Step 2 doesn't strictly need system identity — it's a plain WebView — but we
keep the same signing so the Step-3 car bridge drops in without re-architecting.)

## Prerequisites
Same toolchain as `haval-probe` (Android SDK build-tools, JDK 17, Gradle wrapper
included). `deploy.sh` autodetects `ANDROID_HOME` + `JAVA_HOME`.

## Not included
`gradlew`'s not needed to regenerate — the wrapper is committed. Signing keys are
git-ignored (reused from `../haval-probe/keys`).
