# Haval H6 (APTIV gwmv3) — Control & Decode Findings

Live reverse-engineering notes for the 2021 Haval H6 head unit (APTIV `gwmv3`,
Android 9 / API 28). Authorized personal-device research. Companion to
[`HACKS.md`](HACKS.md). All work so far is **read-only or user-initiated**; no
permanent system changes.

---

## 0. TL;DR — the big realization

The head unit exposes **two completely different control surfaces**:

1. **Standard AOSP `android.car` properties** (`HVAC_TEMPERATURE_SET`, etc.) —
   a **reference/"Toy Vehicle" layer**. `INFO_MAKE` literally returns
   `"Toy Vehicle"` (the AOSP sample VHAL default). Reads *mirror* real state,
   but **writes are swallowed** — they read back changed yet do nothing to the car.
   → This is why setting the AOSP HVAC temp "worked" but the A/C didn't move.

2. **APTIV vendor APIs** (`aptiv.support.car.*`) — the **real** control path,
   exactly what the car's own `com.gwmv3.vehicle` app uses. Named functions,
   clean setters. **This is what actually drives the car.**

**Therefore: we do NOT have to brute-force/diff every vendor value.** The real
functions are enumerated, by name, inside the vendor app — decoded below.

---

## 1. Platform access (confirmed on-device)

- App signed with the **AOSP platform test-key** (cert serial `b3998086d056cffa`,
  SHA-256 `c8a2e9bc…51192ab8`) + `sharedUserId="android.uid.system"` →
  **runs as `uid=1000` (system)**.
- `CarPropertyManager` binds; **984 property configs**; reads succeed; **zero
  `SecurityException`**. So a plain platform-signed app has full car access
  **without** a priv-app/verity fork.
- `aptiv.support.car.*` lives on the **boot classpath** (`/system/framework/*.jar`
  → real code in `*.vdex`/boot image), so a system-uid app can call it by reflection.

---

## 2. The real control APIs (`aptiv.support.car`)

Decoded from `com.gwmv3.vehicle` (`/system/priv-app/GwmVehicle/GwmVehicle.apk`).

### 2a. Bootstrap
```
AndroidCarClient androidClient = new AndroidCarClient(appContext, null /*Handler*/);
AptivCarClient   aptivClient   = new AptivCarClient(appContext,  null);
// from these the app obtains:
AptivCarHvacFunction    hvac    = app.getAptivCarHvacFunction();    // climate
AptivCarSettingFunction setting = app.getAptivCarSettingFunction(); // everything else
```
HVAC usage registers callbacks then `hvac.registerFunction(0)`.

### 2b. Climate — `AptivCarHvacFunction`
Call shapes (real signatures, verified on-car):
- `setHvacFunctionAction(int action, int onoff)` — toggles (onoff = 1/0, **not** boolean)
- `setHvacFunctionValue(int function, int value)` — levels/values
- `getHvacFunctionValue(int fn)` / `getHvacFunctionState(int fn)` — read back
- registration: `registerFunction(0)` + register value/state callbacks

| call | action/fn | meaning |
|---|---|---|
| action | 2 | **A/C** on/off |
| action | 3 | **Auto** |
| action | 4 | **Air recirculation** |
| action | 5 | **Dual zone** |
| action | 7 | **HVAC power** |
| action | 8 | AQS (air quality) |
| action | 9 | AIU |
| action | 10 | **Front defroster** |
| action | 11 | **Rear defroster** |
| action | 12 | Front windshield heat |
| action | 21 | Defog mode |
| action | 32 / 33 | fan auto / off group |
| action | 34 / 35 | driver-temp auto / max group |
| action | 36 / 37 | passenger-temp group |
| value | 19 | **Fan direction** |
| value | 20 | A/C comfort-curve mode |
| value | 38 | **Driver temperature (stepless)** |
| value | 39 | **Passenger temperature (stepless)** |
| value | 40 | **Fan speed (stepless)** |

**Temperature encoding:** value for fn 38/39 is **not °C** — it's
`AptivCarHvacFunction.toTemperatureValue(float tempC, int unit)` (a step index;
empirically 18.0 °C → `4`). Use that helper to convert.

Seat via HVAC presenter too: `setDriverSeatWarmerLevel`, `setDriverSeatVentilationLevel`,
`setPassSeatWarmerLevel`, `setPassSeatVentilationLevel` (int levels).

### 2c. Everything else — `AptivCarSettingFunction`
```
setting.setVehicleFunctionValue(int functionId, int value);   // write
int v = setting.getVehicleFunctionValue(int functionId);      // read
int s = setting.getVehicleFunctionState(int functionId);      // availability
// AptivCarHvacSettingBase.getState(s) / .getReason(s) decode the state word
```

---

## 3. Decoded function map (`AptivCarSettingFunction` ids)

Pulled from the vendor app's own debug strings — **names are APTIV's, not guessed.**

### Comfort
| id | function |
|---|---|
| 144 | FUNCTION_COMFORT_FRONT_WASH_WIPE_TIME |
| 145 | FUNCTION_COMFORT_REAR_DOOR_OPENING_REMOTE_ONOFF |
| 146 | FUNCTION_COMFORT_WIRELESS_POWER_CHARGER_ONOFF |
| 147 | FUNCTION_COMFORT_SEAT_WELCOME_ONOFF |
| 148 | FUNCTION_COMFORT_ELECTRIC_SIDE_STEP_ONOFF |
| 149 | FUNCTION_COMFORT_STEER_WHEEL_HEAT_ONOFF |
| 150 | FUNCTION_COMFORT_REARVIEW_MIRROR_FOLD_MODE |
| 151 | FUNCTION_COMFORT_TERRAIN_SPECIAL_MODE |
| 152 | FUNCTION_COMFORT_ROOF_MODE_ONOFF |
| 153 | FUNCTION_COMFORT_APPROACH_LAMP_ONOFF |

### Seats
| id | function |
|---|---|
| 64 | FUNCTION_SEAT_HEATING_DRIVER |
| 65 | FUNCTION_SEAT_HEATING_PASSENGER |
| 66 | FUNCTION_SEAT_VENTILATION_DRIVER |
| 67 | FUNCTION_SEAT_VENTILATION_PASSENGER |
| 68 | FUNCTION_SEAT_MASSAGE_DRIVER (per app) |
| 75 | FUNCTION_SEAT_SUPPORT_POSITION_DRIVER |

### Driving
| id | function |
|---|---|
| 48 | FUNCTION_DRIVING_UNLOCK_MODE |
| 49 | FUNCTION_DRIVING_SPEED_LOCK_MODE |
| 50 | FUNCTION_DRIVING_DROWSINESS_DETECTION_ONOFF |
| 51 | FUNCTION_DRIVING_SUPER_LOCK_ONOFF |
| 52 | FUNCTION_DRIVING_SMART_START_STOP_ONOFF |
| 53 | FUNCTION_DRIVING_FLAMEOUT_UNLOCK_ONOFF |
| 55 | FUNCTION_DRIVING_TAB_SWITCH_ONOFF |
| 56 | FUNCTION_DRIVING_DST_SWITCH_ONOFF |
| 57 | FUNCTION_DRIVING_DRIVING_MODE |
| 58 | FUNCTION_DRIVING_EPS_STEERING_MODE |
| 63 | FUNCTION_DRIVING_DRIVING_MODE_MEMORY_ONOFF |

### HUD
| id | function |
|---|---|
| 128 | FUNCTION_HUD_SWITCH_ONOFF |
| 129 | FUNCTION_HUD_THEME |
| 130 | FUNCTION_HUD_HEIGHT |
| 131 | FUNCTION_HUD_BRIGNTNESS *(sic)* |
| 132 | FUNCTION_HUD_ROTATE_ANGLE |

### Lighting (ambient / adaptive / pixel)
| id | function |
|---|---|
| 16 | FUNCTION_LIGHT_BATTERY_SAVE_DELAY_TIME |
| 17 | FUNCTION_LIGHT_DOME_LAMP_DELAY_TIME |
| 19 | FUNCTION_LIGHT_FOLLOW_ME_HOME_DELAY_TIME |
| 20 | FUNCTION_LIGHT_AMBIENT_STATIC_ONOFF |
| 21 | FUNCTION_LIGHT_AMBIENT_DYNAMIC_ONOFF |
| 22 | FUNCTION_LIGHT_AMBIENT_RHYTHM_ONOFF |
| 23 | FUNCTION_LIGHT_AMBIENT_COLOR |
| 24 | FUNCTION_LIGHT_AMBIENT_BRIGHTNESS |
| 25 | FUNCTION_LIGHT_SPORT_MODE |
| 26 | FUNCTION_LIGHT_SEEK_VEHICLE |
| 27 | FUNCTION_LIGHT_PARK_LAMP_ONOFF |
| 32 | FUNCTION_LIGHT_PIXEL_LAMP_SWITCH_ONOFF |
| 33 | FUNCTION_LIGHT_BEND_ADAPTIVE_LIGHTING_ONOFF |
| 34 | FUNCTION_LIGHT_GLARE_FREE_PEDESTRIAN_ONOFF |
| 35 | FUNCTION_LIGHT_GLARE_FREE_DRIVER_ONOFF |
| 36 | FUNCTION_LIGHT_AUTO_POWER_FOR_TUNNEL_ONOFF |
| 37 | FUNCTION_LIGHT_VIRTUAL_INSTRUMENT_ONOFF |
| 38 | FUNCTION_LIGHT_SPEED_LIMIT_ONOFF |
| 39 | FUNCTION_LIGHT_VEHICLE_DISTANCE_ONOFF |
| 40 | FUNCTION_LIGHT_VEHICLE_WIDE_ONOFF |
| 41 | FUNCTION_LIGHT_DYNAMIC_ZEBRA_ONOFF |
| 42 | FUNCTION_LIGHT_STEERING_MARKER_ONOFF |
| 43 | FUNCTION_LIGHT_VEHICLE_LAUNCH_LOGO_ONOFF |
| 44 | FUNCTION_LIGHT_CUSTOMER_SETTINGS_ONOFF |

*(Light ids 16–44 share numeric space with other groups; they are read through
the Lightings presenter, so treat the group by context.)*

### Intelligent / ADAS
| id | function |
|---|---|
| 80 | FUNCTION_INTELLIGENT_PEDESTRIAN_ASSIST |
| 81 | FUNCTION_INTELLIGENT_COLLISION_ASSIST |
| 82 | FUNCTION_INTELLIGENT_JUNCTION_ASSIST_ONOFF |
| 83 | FUNCTION_INTELLIGENT_FRONT_CROSS_ONOFF |
| 84 | FUNCTION_INTELLIGENT_FRONT_CROSS_BRAKE_ONOFF |
| 85 | FUNCTION_INTELLIGENT_FORWARD_COLLISION_SENSITIVITY |
| 86 | FUNCTION_INTELLIGENT_AUTO_EVASIVE_STEERING_ONOFF |
| 87 | FUNCTION_INTELLIGENT_LANE_SUPPORT_ONOFF |
| 88 | FUNCTION_INTELLIGENT_LANE_SUPPORT_FORM |
| 89 | FUNCTION_INTELLIGENT_EMERGENCY_LANE_KEEPING_ONOFF |
| 90 | FUNCTION_INTELLIGENT_EVASIVE_ONOFF |
| 91 | FUNCTION_INTELLIGENT_LANE_SUPPORT_WARNING_FORM |
| 92 | FUNCTION_INTELLIGENT_LANE_SUPPORT_SENSITIVITY |
| 96 | FUNCTION_INTELLIGENT_LANE_CHANGE_ASSIST_ONOFF |
| 97 | FUNCTION_INTELLIGENT_DOOR_OPEN_WARNING_ONOFF |
| 98 | FUNCTION_INTELLIGENT_REAR_COLLISION_WARNING_ONOFF |
| 99 | FUNCTION_INTELLIGENT_REAR_CROSS_ONOFF |
| 100 | FUNCTION_INTELLIGENT_REAR_CROSS_BRAKE_ONOFF |
| 101 | FUNCTION_INTELLIGENT_TRAFFIC_SIGN_ONOFF |
| 102 | FUNCTION_INTELLIGENT_TRAFFIC_SIGN_WARNING_ONOFF |
| 103 | FUNCTION_INTELLIGENT_SPEED_LIMIT_ONOFF |
| 104 | FUNCTION_INTELLIGENT_TRAFFIC_SIGN_SENSITIVITY |
| 105 | FUNCTION_INTELLIGENT_HIGH_WAY_ASSIST_ONOFF |
| 106 | FUNCTION_INTELLIGENT_AUTO_LANE_CHANGE_ONOFF |
| 107 | FUNCTION_INTELLIGENT_HIGH_WAY_ASSIST_WARNING_FORM |
| 108 | FUNCTION_INTELLIGENT_HIGH_WAY_ASSIST_SENSITIVITY |

### RE300 (terrain/drive)
| id | function |
|---|---|
| 294 | FUNCTION_RE300_DRIVING_MODE |
| 313 | FUNCTION_RE300_WADE_MODE_ONOFF |

> Full raw extraction kept at
> `scratchpad/.../vendor-decode/func-map-clean.txt`. More groups exist in the
> app (energy, parking, expert-mode, offroad tyre temps, PM2.5) — same
> extraction method applies; this is the confirmed subset so far.

---

## 4. Raw vendor CarProperties (empirical, from the DIFF tool)

The `haval-monitor` snapshot→change-on-car→diff reverse-mapper confirmed which
raw properties mirror real HVAC (these are the vendor VHAL ids, not the API):

| id (hex / dec) | area | observed |
|---|---|---|
| `0x2540203d` / 624959549 | 49 (driver) | temp index, `8 → 4` at 18 °C |
| `0x2540203e` / 624959550 | 68 (pass.) | temp index, `8 → 4` at 18 °C |
| `0x2140203a` / 557850682 | 16777216 | HVAC mode int, `3 → 4` |
| `0x2141b008` / 557953032 | global | **packed HVAC state array** (whole panel) |
| `0x21709c15` / 561028117 | global | HVAC message blob (byte[]) |
| 320865540 | 1,2 | `HVAC_DEFROSTER` (standard; mirrors real) |
| 354419977/78 | 117 | `HVAC_DUAL_ON` / `HVAC_AUTO_ON` (standard; mirror) |

**Interpretation:** standard HVAC props mirror state on *read*; the vendor
`0x25…`/`0x21…` props are the live state. Direct writes to vendor props are a
possible control path, but the **clean/supported** path is the Aptiv API (§2).

---

## 5. Methodology (so this is repeatable)

1. **Platform-signed system app** (`haval-monitor`) reads all CarProperties.
2. **Snapshot → change the function on the car's own UI → Diff** reveals exactly
   which property moved (the reverse-mapper). Good for *confirming* a lever.
3. **Decompile the vendor app** (`jadx GwmVehicle.apk`) to read the *named*
   function map and the real API calls — the bulk decode, no guessing.
4. Cross-check: API function name ↔ diffed raw property ↔ live value.

Decode source: `com.gwmv3.vehicle` priv-app, decompiled with jadx (937 classes).
Vendor framework (`aptiv.support.car`, `aptiv.core`) ships as boot `*.vdex`;
the APK's own debug strings already name every function it calls.

---

## 6. Next steps

- Wire `haval-monitor`'s CONTROL tab to the **Aptiv APIs** (reflection into
  `AptivCarHvacFunction` / `AptivCarSettingFunction`) instead of raw AOSP HVAC
  props — then controls actually drive the car.
- Implement `toTemperatureValue()` (or reuse via reflection) for temp steps.
- Validate one real write (A/C on, or driver temp) parked/engine-off, read back.
- Extend the function map with the remaining presenters (energy, parking,
  expert-mode, offroad) using the same grep.

---

## 7. Live telemetry for an informative app (read-only)

Goal: surface everything the CAN bus exposes. These are **read** via
`AptivCarSettingFunction.getVehicleFunctionValue(id)` / `getVehicleFunctionState(id)`
(the same handle the control tab uses) — so our app can show them live now.

### Drivetrain / 4WD (off-road fragment, fn ids)
| id | signal |
|---|---|
| **193** | **FRONT_AXLE_TORQUE** (front/rear split, front share) |
| **194** | **REAR_AXLE_TORQUE** (rear share) |
| 191 | FRONT_DIFFERENTIAL_LOCK_STATE |
| 188 | MIDDLE_DIFFERENTIAL_LOCK_STATE |
| 189 | MIDDLE_DIFFERENTIAL_LOCK_STATE_CITY |
| 190 | REAR_DIFFERENTIAL_LOCK_STATE |
| 186 | BAROMETER_PRESSURE |

### Tyres (fn ids)
| id | signal |
|---|---|
| 160–163 | TIRE_PRESSURE FL / FR / RL / RR |
| 164–167 | TIRE_TEMPERATURE FL / FR / RL / RR |
| 184 / 185 | pressure / temperature unit |
| 168–183 | per-corner value/threshold colour codes (UI hints) |

### Battery / energy
| id | signal |
|---|---|
| 225 | INFORMATION_SOC (state of charge) |
| 227 | INFORMATION_SOC_SOH_SUL |
| (dialog) | INFORMATION_SOC_U_BATT (12V/HV voltage) |
| 288–299, 309 | NewEnergy flow group (`getVehicleFunctionValueArray(309)` for flow) |

Full lists: `recon/decode/offroad-telemetry-map.txt`,
`recon/decode/aptiv-function-map.txt` (writable),
`recon/decode/aptiv-function-map-superset.txt` (superset, verify names).

**Coolant / engine temps, turbo boost, gearbox/diff oil temps** are not named in
this app; they live in raw **vendor CarProperties** (`0x21…`/`0x25…`) and the
standard `android.car` mirrors — identify each with the `haval-monitor` DIFF
reverse-mapper, then label it here.

### Project direction
This is being built as a **full informative Haval app** (self-launched for now).
Priority is live read-out (coolant, torque split, tyres, battery, everything on
the bus); comfort **controls are secondary**. A later phase targets
**Haval-gatekept features** via `AptivConfigurationManager` provisioning
(`getConfigOmniviewSystem`, `getConfigReverseVideo`, `getConfigVoiceRecognition`,
`getConfigDriverSeat`, … — read now; provisioning-write is the unlock to explore).

---

## 8. Engine / powertrain signals — where they are (and aren't)

Checked against the live `dumpsys car_service` config list and the GwmVehicle
function vocabulary (143 names):

- **Coolant temperature: NOT a named signal.** Standard `ENGINE_COOLANT_TEMP`
  (291504897) is **absent** from this unit's property list, and no Aptiv
  `FUNCTION_*` names it. It lives among the **927 vendor CAN properties**
  (`0x2x…`). → find it by running the **DIFF reverse-mapper with the engine
  running**: snapshot cold, let it warm up, DIFF — the prop that climbs is coolant.
- **Present as standard CarProperties** (should read real, already surfaced in
  LIVE → Powertrain): `ENGINE_OIL_TEMP` (291504900), `ENGINE_RPM` (291504901),
  `PERF_VEHICLE_SPEED` (291504647), `FUEL_LEVEL` (291504903),
  `ENV_OUTSIDE_TEMPERATURE` (291505923), `PERF_ODOMETER` (291504644),
  `GEAR_SELECTION` (289408000), `IGNITION_STATE` (289408009).
- **Turbo boost, gearbox/diff oil temps**: same story as coolant — vendor CAN
  props, reverse-map with the engine running / car moving.
- **4WD torque split confirmed live** (Aptiv fn 193/194) but reads `0` parked —
  needs the car moving to show a split (verified the read path works via logcat).

**Method to complete the engine telemetry:** one engine-running session with the
DIFF tool. Snapshot → change the condition (start engine / drive) → DIFF labels
each vendor prop. Then add the discovered ids to the LIVE dashboard with units.
