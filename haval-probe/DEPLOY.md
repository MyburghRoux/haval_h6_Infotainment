# Haval H6 — on-head-unit deployment (Step 1)

Read-only vehicle probe. Proves the real toolchain + API reach **without any
writes or verity changes**. Part of the staged plan in [`../HACKS.md`](../HACKS.md).

## The staircase (where this sits)
- **0. toolchain** — platform-signed APK installs & launches  ← proven by this app
- **1. read-only** — read CarProperties + Aptiv getters         ← **this app**
- 2. UI on glass — WebView wrapper of the POC
- 3. one controlled write — HVAC temp, parked, reversible
- 4. privileged fork — only if a needed perm is denied (verity/priv-app, breaks OTA)

## Prerequisites (one-time)
1. **Android SDK** with build-tools (apksigner, zipalign) and `adb` on PATH.
   Set `ANDROID_HOME` (default guess: `~/Library/Android/sdk`).
2. **Gradle wrapper**: run `gradle wrapper` once in this folder, or open it in
   Android Studio (it generates `gradlew`). `deploy.sh` falls back to a system
   `gradle` if no wrapper is present.
3. **Platform key**: put `platform.pk8` + `platform.x509.pem` in `keys/`
   (see `keys/README.md`).

## On the car (each session)
1. Car hotspot → **IP/TCP mode**. Laptop joins the car hotspot (`192.168.40.x`).
2. Head unit → Engineering Mode → enable **wireless ADB**.
3. Find the real IP: `arp -a | grep 192.168.40` (MAC starts `d2:40:ef`).
   Optional, to survive reboots this session: `adb shell setprop persist.adb.tcp.port 5555`
   (revert later — it keeps root ADB open).

## Run it
```bash
./deploy.sh 192.168.40.193        # ← your head unit's IP
```
That will: build → zipalign → **platform-sign** → `adb root` → `install -r` →
launch → stream `logcat -s HavalProbe`.

## What to look for (how you know it worked)
The app shows a report on-screen (and in logcat), in four tiers:

| Tier | Section | Means |
|------|---------|-------|
| **A** | SystemProperties (`aptiv.*`, VIN, fingerprint) | app runs & has system read access — should always pass |
| **B** | `Settings.System` `def_vehicle_*` / audio keys | confirms our decoded keys read back with real values |
| **C** | `CarPropertyManager` configs + reads (incl. HVAC `358614274` area 49/68) | **the real goal** — car API reachable; `uid=1000` in the header proves `android.uid.system` |
| **D** | `AptivConfigurationManager` getters (360/RVC/seat/speaker/wireless CarPlay…) | vendor API reachable |

- Header line `uid=1000` ⇒ platform signing took (shared system uid). `uid=10xxx`
  ⇒ it did **not** — Tier C/D will likely be denied (still a valid result).
- Tier C/D lines ending `ERR SecurityException` ⇒ the permission is
  `signature|privileged` and the app needs **priv-app placement** (that's the
  Step-4 fork — don't do it yet).
- Everything is wrapped in try/catch: one failure never blocks the rest.

## Safety
Read-only. No property is written, no setting changed, verity untouched.
Nothing here can change vehicle behaviour. Record the Tier-A/B/C values as your
baseline before any later write step.
