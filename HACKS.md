# 🚀 Haval H6 Head Unit — Hacks & Modifications Master List

> Consolidated from full recon of the **2021 Haval H6 (APTIV `gwmv3`, Android 9 userdebug, root ADB)**.
> Every item is grounded in a verified finding in [`recon/`](recon/). Commands assume wireless ADB up + `adb root`.

**Risk legend:** 🟢 safe & reversible · 🟡 reversible but test carefully · 🔴 advanced / brick or OTA risk · ⚠️ vehicle-behavior / safety-relevant

**Prereq for everything:** Engineering Mode → wireless ADB switch → `adb connect <car-ip>:5555 && adb root`.

---

## 🔑 Tier 0 — the platform-signing unlock (the master key)

**Finding:** `ro.build.tags=test-keys`, fingerprint `…:userdebug/test-keys`. The OS was signed with the **public, well-known AOSP platform key** (`platform.x509.pem`/`.pk8`, shipped openly in AOSP source).

**Consequence:** build your own APK, sign it with that same public platform key, declare `android:sharedUserId="android.uid.system"`, and it is accepted as a **platform app** — inheriting signature-level permissions normally reserved for GWM/APTIV. With root to place it in priv-app space / the whitelist, this promotes a dozen "needs Frida / impossible" items into "write a normal app that calls the official `android.car` API" (`android.car.jar` is on-device).

**Verify first:** compare a stock APK's signer to the AOSP test-key —
```bash
keytool -printcert -jarfile recon/apks/GwmEngineerMode.apk    # or apksigner verify --print-certs
# match SHA-256 against AOSP build/target/product/security/testkey (platform.x509.pem)
```

### Car-control surface (via a platform-signed app + `android.car` API)

| # | Capability | Risk | Permission(s) | Notes |
|---|-----------|------|---------------|-------|
| T0.1 | **Live OBD-II frames + DTC clear, NO dongle** | 🟢 read | `CAR_DIAGNOSTICS`, `CLEAR_CAR_DIAGNOSTICS` | `CarDiagnosticManager` — real data to replace the POC's simulated ELM327 |
| T0.2 | **Live telemetry read** | 🟢 | `CAR_SPEED`, `CAR_MILEAGE`, `CAR_ENERGY(_PORTS)`, `CAR_POWERTRAIN`, `CAR_ENGINE_DETAILED`, `CAR_TIRES`, `CAR_DYNAMICS_STATE`, `CAR_DRIVING_STATE`, `CAR_EXTERIOR_ENVIRONMENT`, `CAR_INFO` | `CarPropertyManager` |
| T0.3 | **Mock the whole vehicle HAL (dev mode)** | 🟢 | `CAR_MOCK_VEHICLE_HAL` | inject fake speed/gear/fuel to drive dashboards safely while parked |
| T0.4 | **GWM vendor property read/write** | 🟡 | `CAR_VENDOR_EXTENSION` | the byte-array props in `car_props.txt` |
| T0.5 | **Official instrument-cluster rendering** | 🟡 | `CAR_INSTRUMENT_CLUSTER_CONTROL`, `CAR_DISPLAY_IN_CLUSTER`, `BIND_INSTRUMENT_CLUSTER_RENDERER_SERVICE` | supported path, better than `am start --display 1` (#1) |
| T0.6 | **Turn-by-turn nav into the cluster** | 🟡 | `CAR_NAVIGATION_MANAGER` | `CarNavigationStatusManager` |
| T0.7 | **Body control: climate/windows/seats/mirrors/doors/lights** | ⚠️ | `CONTROL_CAR_CLIMATE/WINDOWS/SEATS/MIRRORS/DOORS/EXTERIOR_LIGHTS` | parked-only, one at a time; scriptable scenes (e.g. "close up + fold + lock") |
| T0.8 | **Vehicle Map Service pub/sub** | 🟡 | `VMS_PUBLISHER`, `VMS_SUBSCRIBER` | publish custom data layers / subscribe to car broadcasts |
| T0.9 | **Act as a projection receiver** | 🟡 | `CAR_PROJECTION`, `ACCESS_CAR_PROJECTION_STATUS`, `BIND_PROJECTION_SERVICE` | AA/CarPlay-style sink |
| T0.10 | **Storage monitoring** | 🟢 | `STORAGE_MONITORING` | watch eMMC wear/IO |

### Other platform-signed / framework-service hacks

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| T0.11 | **Replace the voice assistant** | 🟡 | register own `VoiceInteractionService`; wake-word → car API / nav / TTS | `voiceinteraction` service |
| T0.12 | **Smart-unlock (TrustAgent)** | 🟡 | unlock features when phone/BT/trusted-WiFi present | `trust` service |
| T0.13 | **Digital key / NFC experiments** | 🔴 | OMAPI `ISecureElementService` + NFC card-emulation | `com.android.se`, NFC actions in dumpsys |
| T0.14 | **Custom quick-settings tiles** | 🟢 | handle `android.service.quicksettings.action.QS_TILE` (ad-block / dashcam / camp-mode) | QS_TILE action handled |
| T0.15 | **Trigger system behaviors by broadcast** | 🟢 | `am broadcast` → `com.gwmv3.bluetooth.action.DIAL`/`.START_CONTACTS_DIALPAD`, `com.gwmv3.media.action.PITS`, `ACTION_POWER_CONNECTED/DISCONNECTED` | custom actions in dumpsys |
| T0.16 | **Stage own signed OTA / recovery control** | 🔴 | Red Bend path + `system_update`/`recovery` services | brick risk; persistent system change without cable |

> **Flagship safe build:** a platform-signed **"H6 Companion"** app — develop with `CAR_MOCK_VEHICLE_HAL` (T0.3), read real data via `CarDiagnosticManager`/`CarPropertyManager` (T0.1/T0.2), render a live gauge **in the instrument cluster** (T0.5), expose custom QS tiles (T0.14) + a voice command (T0.11). All official APIs, OTA-safe, no verity disable.

---

## A. Display & UI

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 1 | **Push an app to the instrument cluster / rear screen** | 🟡 | `am start --display 1 -n <pkg>/<activity>` (cluster), `--display 2` (rear) | 2 extra HDMI layer stacks live & `state ON` (`display_input.txt`) |
| 2 | **Verity-free system re-skin (RRO overlays)** | 🟡 | `pm install overlay.apk` → `cmd overlay enable <pkg>`; revert `cmd overlay disable` | `MODIFY_THEME_OVERLAY` + `CHANGE_OVERLAY_PACKAGES` granted; `/vendor/overlay` SELinux ctx |
| 3 | **Reclaim wasted 112px + true fullscreen** | 🟢 | `settings put global policy_control immersive.full=<pkg>`; revert `…=null` | Panel 1920×720 but app area only 1920×608 (`display_input.txt`) |
| 4 | **Tall scrollable dashboard (portrait canvas)** | 🟡 | Build app targeting the virtual canvas | Compositor reports "largest app 1920×1766" |
| 5 | **Day/night auto-theming** | 🟡 | RRO (#2) + cron/ambient-light trigger to swap light↔dark | RRO support (#2) + sensors HAL |
| 6 | **Custom boot animation / startup logo** | 🟡 | RRO or `bootanimation.zip` in a writable path | `debug.sf.nobootanimation=1`, resource-driven |
| 7 | **Launch hidden factory/app screens** | 🟢 | `am start -n com.gwmv3.engineermode/.screen.main.EngineerModeActivity`; also `.dvr`, `.photo/.view.DisplayTestActivity`, radio, dlna | Activity list (`package_dumpsys.txt`) |

## B. Vehicle Data & Sensors

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 8 | **Live vehicle-data dashboard (real bus)** | 🟡 | App reading `CarPropertyService` (gear/fuel/odo/HVAC) + SOME/IP; feed the POC with real data | `car_props.txt` writable props; 9 SOME/IP services |
| 9 | **SOME/IP bus explorer / decoder** | 🟡 | Passive logger on `eth1_2…` VLANs; map service IDs → controls; start from ETS harness | ~10 ECUs answering (`network.txt` ARP); `/system/etc/someip/ets/` |
| 10 | **GPS + g-force trip/track logger (GPX)** | 🟢 | Termux/app reading GNSS + IMU | `gnsshal_1_1` + `ASM330LHH` 6-axis IMU live |
| 11 | **Dashcam you control** | 🟡 | Automate `com.gwmv3.dvr/.MainActivity` or pipe EVS surround cams to own recorder | `VIDEO_DATA_RECORDER=1`, `OMNIVIEW_SYSTEM=1`, EVS HAL |
| 12 | **HVAC setpoint control via CarProperty** | 🟡 | Write prop `358614274/275` (areas 49/68, 16.0–32.0 °C) | `car_props.txt` |
| 13 | **Mock-location / GPS spoof sandbox** | 🟡 | Enable dev mock provider as root | `ro.allow.mock.location=0` (flippable) |
| 14 | **Read `CUSTOMER_CONFIG_*` feature map** | 🟢 | `settings list` — know exactly what hardware is provisioned | `settings_list.txt` |
| 15 | **Off-road torque coefficients (understand only)** | ⚠️ | `SETTING_OFFROAD_TORQUE_K1..K6` (all 1.1) — drivetrain, read-first | `settings_list.txt` |

## C. Audio & Media

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 16 | **Hardware 4K-class video playback** | 🟢 | VLC/MPV using Renesas HW decode | H.265/VP9/H.264/VC1 in `media_codecs.xml` |
| 17 | **Audio DSP tuning** | 🟢 | `settings put global android.car.*` — CLARIFI, DTS, IESS, Natural Sound, 3-band EQ, speed-comp volume | `settings_list.txt` global block |
| 18 | **Newer Bluetooth AVRCP (album art/metadata)** | 🟢 | `setprop persist.bluetooth.enablenewavrcp true` | prop currently `false` |
| 19 | **FM/DAB + song recognition button** | 🟢 | `broadcastradio@1.1` HAL + `SongRecognitionActivity` | processes + `package_dumpsys.txt` |
| 20 | **Custom TTS voice announcements** | 🟢 | Script Google TTS: fuel low, drive-time, welcome-by-name | `com.google.android.tts` installed |

## D. Connectivity & Casting

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 21 | **Phone → dash screen mirroring** | 🟢 | Finish `com.softmedia.receiver`; `am start … Settings$WifiDisplaySettingsActivity` | Cast 8008/8009, AirPlay 7001/7100, DLNA 3500/3600 already listening; WiFi Display activity |
| 22 | **SSH into your car** | 🟢 | `sshd` in Termux; reach over `wlan0`/home WiFi | Termux + root + full `/vendor/bin` |
| 23 | **Ad-blocking DNS for the car hotspot** | 🟡 | Point the running `dnsmasq` at a blocklist / Pi-hole in Termux | `dnsmasq` serving `192.168.40.193:53` |
| 24 | **Car as NAS / media server** | 🟡 | Syncthing/Jellyfin in Termux on the empty partitions | `/autonavi` 20 GB (1%) + `/tencent` 13 GB (empty) |

## E. System, Privacy & Automation

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 25 | **Self-contained auto-installer (no laptop)** | 🟢 | rish `pm install` watched-folder script; whitelist bypassed | Termux + rish deployed |
| 26 | **Surgically block telemetry (appops)** | 🟢 | `cmd appops` revoke net/loc/bg from `com.beantechs.datatrackservice`, Tencent SOTA, `cloudlog` | `appops.xml` live |
| 27 | **Freeze bloat (reversible)** | 🟢 | `pm disable-user --user 0 <pkg>`; revert `pm enable` | — |
| 28 | **Cron automations** | 🟢 | Termux cron: purge `/aptivlog` (93%!), backup settings, reopen ADB | `/aptivlog` 93% full |
| 29 | **Persistent wireless ADB** | 🟡 | `setprop persist.adb.tcp.port 5555` (keeps root ADB open across reboots — security tradeoff) | `init.rc.txt` trigger |
| 30 | **Factory diagnostic binaries** | 🟡 | Run `UpperTester` (UDS/DoIP), `SensorsExtTest`, `memtool`, `ramoops_logger` as root | `/vendor/bin` (`hardware_vendor.txt`) |

## F. Research tier

| # | Hack | Risk | How | Evidence |
|---|------|------|-----|----------|
| 31 | **Frida on `system_server`** | 🔴 | Live-patch UI/vehicle behavior, no file writes | userdebug + root; H6 GT community method |
| 32 | **Custom launcher (8:3 aware)** | 🟡 | Dudu Desktop PRO Haval ed. / self-built; raid `to.sok.*` tools already installed | `to.sok.settings`/`to.sok.wifi` in `/data/app` |

---

## ⚠️ Hard limits (don't fight these)
- `/system` & `/vendor` are **dm-verity read-only**; AVB `device_state=locked`, `sys.oem_unlock_allowed=0` → **no Magisk/Xposed, no permanent `/system` writes without `disable-verity`** (🔴 breaks OTA).
- Install whitelist blocks on-device installers → always use root `adb install` / rish `pm install`.
- Wireless ADB **resets every power cycle** unless #29 applied.
- Anything in column ⚠️ touches real vehicle behavior — change one thing at a time, keep a revert path, screenshot settings before dealer visits/OTAs.

## 🎯 Suggested build order
1. 🟢 Quick wins: #3 fullscreen, #17 audio, #18 AVRCP, #7 hidden screens, #14 feature map
2. 🟢 Server: #22 SSH + #23 ad-block + #28 cron (self-managing car PC)
3. 🟡 Flash: #2 RRO theme, #21 casting, #1 cluster push
4. 🟡 The showpiece: #8 + #1 — live telemetry gauge **on the instrument cluster**
5. 🔴 Only with full backup + OTA loss accepted: #31 Frida, permanent system mods
