# 🚀 Haval H6 Head Unit — Hacks & Modifications Master List

> Consolidated from full recon of the **2021 Haval H6 (APTIV `gwmv3`, Android 9 userdebug, root ADB)**.
> Every item is grounded in a verified finding in [`recon/`](recon/). Commands assume wireless ADB up + `adb root`.

**Risk legend:** 🟢 safe & reversible · 🟡 reversible but test carefully · 🔴 advanced / brick or OTA risk · ⚠️ vehicle-behavior / safety-relevant

**Prereq for everything:** Engineering Mode → wireless ADB switch → `adb connect <car-ip>:5555 && adb root`.

---

## 🔑 Tier 0 — the platform-signing unlock (the master key)

**Finding:** `ro.build.tags=test-keys`, fingerprint `…:userdebug/test-keys`. The OS was signed with the **public, well-known AOSP platform key** (`platform.x509.pem`/`.pk8`, shipped openly in AOSP source).

**Consequence:** build your own APK, sign it with that same public platform key, declare `android:sharedUserId="android.uid.system"`, and it is accepted as a **platform app** — inheriting signature-level permissions normally reserved for GWM/APTIV. With root to place it in priv-app space / the whitelist, this promotes a dozen "needs Frida / impossible" items into "write a normal app that calls the official `android.car` API" (`android.car.jar` is on-device).

**✅ VERIFIED (confirmed):** all three stock system APKs are signed with the public **AOSP platform test-key** —
```
Owner/Issuer: EMAILADDRESS=android@android.com, CN=Android, O=Android, Mountain View, CA, US
Serial: b3998086d056cffa
SHA-256: C8:A2:E9:BC:CF:59:7C:2F:B6:DC:66:BE:E2:93:FC:13:F2:FC:47:EC:77:BC:6B:2B:0D:52:C1:1F:51:19:2A:B8
```
This is the well-known AOSP `testkey`/`platform` cert (`build/target/product/security/platform.{pk8,x509.pem}`), whose **private key is public**. → Signing your own APK with it + `sharedUserId=android.uid.system` yields a real platform app. **Tier 0 is confirmed buildable.** (Re-check any pulled APK: `keytool -printcert -file <extracted CERT.RSA>`.)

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

## G. Engineering-Mode / AptivConfiguration API (decompiled from `GwmEngineerMode.apk`)

Reverse-engineered from the Engineer Mode app. **Two access classes:**
- **Root-only** — plain `settings put system <key> <value>` (no signing needed).
- **Platform-signed (Tier 0)** — `aptiv.car.configuration.AptivConfigurationManager` / `aptiv.support.car.AptivCarSetting(Function)` calls; need system perms.

> ⚠️ **DECODED — these are timing/calibration values, NOT on/off enables.** The screen is `VehicleDelayFragment` (array `vehicle_delay_setting`); its adapter shows each as a **free-text integer** a technician types. There is **no enable/disable decode in the app** — the meaning lives in the ESP/vehicle firmware. Defaults: eps_steering=3000, smart_start_stop=1000, wireless_charger=1000, hud_onoff=500, hud_hight=500, steer_wheel_heat=1000, forward_assist=1000, side_assist=1000, lane_support=1000, traffic_sign=1000, expert_esp=760, expert_driver=300. **Blind writes change timing/behavior of real ADAS/drivetrain functions — unsafe.** `def_offroad_*` and `def_custom_tai_enable` ARE boolean (0/1). To actually enable/disable a feature, use the provisioning configs in §G-prov below, not these.

| # | Hack | Risk | Access | Key / API |
|---|------|------|--------|-----------|
| G1 | **Wireless CarPlay enable** (defeats "wired-only") | 🟡 | Tier 0 | `AptivConfigurationManager.setConfigCarplayWirelessEnable(true)` |
| G2 | **Wireless/any Android Auto enable** | 🟡 | Tier 0 | `setConfigAndroidAutoEnable(true)` / `setConfigCarplayEnable` |
| G3 | **Switch theme by package name** | 🟢 | root | `settings put system def_aptiv_config_current_theme_package_name <pkg>` |
| G4 | **HUD timing/height calibration** (NOT an enable) | ⚠️ | root | `def_vehicle_hud_onoff`, `def_vehicle_hud_hight` (raw ms/code) |
| G5 | **Lane/blind-spot/forward/traffic-sign *delay* calibration** (NOT enables) | ⚠️ | root | `def_vehicle_lane_support`, `def_vehicle_side_assist`, `def_vehicle_forward_assist_support`, `def_vehicle_traffic_sign_onoff` (raw) |
| G6 | **Start-stop / heated-wheel / Qi charger *timing*** | ⚠️ | root | `def_vehicle_smart_start_stop_onoff`, `def_vehicle_steer_wheel_heat_onoff`, `def_vehicle_wireless_power_charger_onoff` (raw) |
| G7 | **EPS steering / ESP / driver-mode *calibration*** | ⚠️ | root | `def_vehicle_eps_steering_mode`, `def_expert_esp_mode`, `def_expert_driver_mode` (raw) |
| G8 | **Off-road info screen + axle-torque display** | 🟢 | root | `def_offroad_information_enable` (0/1), `def_offroad_drive_axle_torque_enable` (0/1) |
| G9 | **Off-road torque-curve tuning (full map)** | ⚠️ | Tier 0 | `AptivCarSettingFunction.setTorqueK/T/X/Y`; `SETTING_OFFROAD_TORQUE_K1..K7`, `T1..T3` |
| G10 | **Steering-wheel / hard-key remap** | 🟡 | Tier 0 | `setUserDefinedHardKeyType()` |
| G11 | **Voice recognition enable** | 🟢 | Tier 0 | `setConfigVoiceRecognitionEnable(true)` |
| G12 | **HVAC: fan speed set, cabin temp read** | 🟡 | Tier 0 | `setFanSpeed()`, `getTemperature()`, `getFanSpeedSetStatus()` |
| G13 | **DTC read / clear** (built-in, no dongle) | 🟢 | app | Engineer Mode `dtc` screen; or `CarDiagnosticManager` (T0.1) |
| G14 | **Diagnostic reads** (board/project code, SW/HW/GP/VIP versions, part#, VIN, prod date, AUX-tank fuel resistance) | 🟢 | Tier 0 | `AptivConfigurationManager.get*`, `getAUXTankFuelResistance()` |
| G15 | **E2E protection / SecOC (CAN auth) state** | 🔴 | Tier 0 | `get/setE2EState`, `get/setSecOCState` — read OK, write dangerous |
| G16 | **Factory USB mode** | 🟡 | Tier 0 | `get/setFactoryUSBMode()` |
| G17 | **Reset NVM (factory-reset vehicle config)** | 🔴 | Tier 0 | `AptivCarSetting.resetNVM()` — nukes config, last resort only |
| G18 | **Log-level control (per APTIV module) + purge logs** | 🟢 | Tier 0 | `vendor.aptiv.system.AptivLogControl` setApModuleLevel/removeAllLogs/restart |

> The wireless-ADB switch itself lives in Engineer Mode's `swinfo` screen behind a **password dialog** (`EnableAdbFragment`); on match it flips `service.adb.tcp.port`. (Password not recovered — out of scope.)

### §G-prov — Hardware provisioning configs (fully decoded, `AptivConfigurationManager`, Tier 0)

Clean enums (unlike the raw delay keys above). These are what the car *thinks* it has — they map to the `CUSTOMER_CONFIG_*` settings. Only meaningful where the hardware is physically fitted.

| Config | API (`get`/`set`) | Valid values (decoded) | This car |
|--------|-------------------|------------------------|----------|
| 360 surround (AVM) | `…ConfigOmniviewSystem` | 0=none, 1=360 | 1 |
| Reversing camera | `…ConfigReverseVideo` | 0=none, 1=cam, 2=+static lines, **3=+dynamic guide lines** | — |
| Seats | `…ConfigSeatHeatingCoolingMassage` | 1=heat, 2=vent, 3=massage, 4=heat+vent, 5=heat+vent+massage | — |
| Speakers / amp | `…ConfigSpeakerAmplifier` | 2=6spk, 4=8spk, 6=10spk, 7=ext-amp+brand | 4 |
| Drive side | `…ConfigDriveHandleType` | LHD / RHD | RHD |
| Wireless CarPlay | `…ConfigCarplayWirelessEnable` | bool (see G1) | — |
| Android Auto / CarPlay / Voice | `…ConfigAndroidAutoEnable` / `…ConfigCarplayEnable` / `…ConfigVoiceRecognitionEnable` | bool | — |
| Project code (read) | `getConfigProjectCode` | int | 51 |

### §G-vr — Voice-assistant customization (root-only, `settings put system`, from `GwmSetting`)

| # | Hack | Risk | Key |
|---|------|------|-----|
| G19 | **Custom wake word** | 🟢 | `def_vr_custom_wake_up_word` (+ `def_vr_hello_wakeup_enable`, `def_vr_one_shot_enable`) |
| G20 | **Car calls you by name** | 🟢 | `def_vr_owner_name_customize` + `def_vr_owner_name_customize_enable` |
| G21 | **Mic keep-awake duration / wake persistence** | 🟢 | `def_vr_keep_awake_duration`, `def_wake_up_saved` |
| G22 | **Announcement toggles** (low fuel/battery, weather, commute, congestion, parking, maintenance, HVAC) | 🟢 | `def_vr_broadcast_*` (11 keys) + `def_vr_broadcast_overall_enable` |
| G23 | **VR info on cluster / speaker-position focus / voice persona** | 🟢 | `def_vr_cluster_info_enable`, `def_vr_speaker_position_mode`, `def_vr_pronunciation_type`/`_image_type` |

### §G-misc — Other decoded capabilities

| # | Hack | Risk | Access | How |
|---|------|------|--------|-----|
| G24 | **Hidden audio capture** (BT call / media-out / mic-in dump) | 🟡 | app (AudioManager) | `audioManager.setParameters("Dump_BT_CALL=true" / "MediaOUT_Dump=true" / "MicIn_Dump=true")` — privacy-sensitive, own device |
| G25 | **Cluster & info-display brightness** | 🟢 | Tier 0 | `AptivCarSetting.setClusterBrightness()`, `setInfoBrightness()` |
| G26 | **Chime volume / max-volume cap / sound-field position** | 🟢 | Tier 0 | `setChimeVolume()`, `setDefaultVolumeMax()`, `setSoundFieldValue()` |
| G27 | **SMS notification sound toggle** | 🟢 | root | `settings put system def_sms_sound_switch <0/1>` |

> **Install whitelist is framework-level** (PackageManagerService `sInstallPackageArray`), not in the PackageInstaller app — confirmed no app-side bypass. Root `adb install` / rish `pm install` remains the only path.

---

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

---

## ✅ Step-1 result — on-head-unit probe (2026-12-01)

First real on-device test (`haval-probe`, read-only, platform-signed). **The Tier-0 premise is confirmed on hardware.**

- **`uid=1000` — platform test-key signing works.** The APK runs as `android.uid.system`. `sharedUserId` accepted; signature matched the framework cert (`c8a2e9bc…51192ab8`).
- **CarPropertyManager fully reachable: 984 configs, reads succeed, ZERO `SecurityException`.** Running as system grants the `signature|privileged` car perms without priv-app placement → **Step 4 (priv-app/verity fork) is likely unnecessary** for read *and* write.
- **HVAC live:** `358614274` area 49 = **16.0°C**, area 68 = **20.0°C**; `358614275` area 49 = 16.0. These are the exact props the Climate screen targets → Step 3 (controlled write) de-risked.
- **`def_vehicle_*` confirmed NOT toggles** — `hud_onoff=500`, `lane_support=1000`, `eps_steering_mode=3000` are calibration/timing values. Only real boolean seen: `def_offroad_information_enable=1`. `android.car.*` audio keys `<not set>`.
- **Tier D `aptiv.car.configuration.AptivConfigurationManager` → `ClassNotFoundException`** — not on the default app classpath. Vendor config API needs a different path (vendor `<uses-library>`, or in-process from a vendor/system app). Exploratory; not blocking.
- Misc: `INFO_MAKE` (286261505) returns AOSP default `"Toy Vehicle"` — APTIV never set a real make string.

**Baseline captured** (record before any write step): driver/passenger HVAC setpoints 16.0 / 20.0 °C.

**Next:** Step 2 (WebView UI on glass) or Step 3 (one controlled, reversible HVAC write) — both now unblocked without the priv-app fork.
