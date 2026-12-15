# Related projects (checked 2026-12-12)

What's out there for GWM/Haval head units and similar Android 9 car screens, and
what each one means for H6 Dash. Nothing here was copied into the app.

## Closest matches

**yyn0210/haval-launcher ("简洛桌面", H6Launcher)**, checked 2026-12-13. Read
from its public source; nothing copied.
- A third-party home screen for the third-generation H6 on the same Aptiv GWM V3
  head unit, also 1920x720, Android 9, platform-signed and running as the system
  user, plain `android.*` views with no AndroidX. It is the closest match found:
  same car generation, same unit, same approach as H6 Dash.
- **Speed:** its notes say it follows GWM's own launcher, decompiled, which reads
  `PERF_VEHICLE_SPEED` (0x11600207) as **km/h**, not Android's standard m/s, and
  adds about 3% plus 1.3 km/h to match the instrument cluster. H6 Dash now starts
  from km/h and checks itself against GPS (see the Speed row in README.md).
- **Drive mode:** it lists Aptiv function 57 as 0 = standard, 1 = sport,
  6 = eco on its cars. H6 Dash shows that as a hint when you name a mode, since
  the ZA firmware's off-road modes may use other numbers.
- **Invalid values:** -128 on one-byte channels and 0xFFFF on tyre channels mean
  "no value". H6 Dash already shows a dash for both.
- **Axle torque (193/194):** it accepts only 0 to 100 and shows them as percent,
  which matches FINDINGS calling them shares. H6 Dash had labelled them Nm; it now
  shows the split and the two raw levels without a unit.
- **Barometer (186):** it reads a one-byte value at 0.59 kPa a step (171 is
  100.9 kPa). H6 Dash's old decoder would have shown a dash for that; it now uses
  the same scale for readings from 100 to 254.
- **Altitude:** its notes say GWM's own off-road widget takes altitude from GPS
  (NMEA), not from function 196, which is what H6 Dash already does.
- **Its probe report (docs, 2026-11-05):** on that car the diff lock functions
  (187–191, 197, 198) answer 0 with state "not exist", and axle torque 193/194
  answers 0 with state "not accessible". Tyres read in Pa (225090) with state 64,
  normal. H6 Dash now uses the state word the same way (only once the car shows
  it uses one). Its tilt came from AutoNavi's navigation broadcasts, which the ZA
  unit doesn't have (no AutoNavi app in the recon package list).
- **Engine torque:** it reads two vendor float properties, engine net torque
  (291507471) and an estimated torque (291504877). The ZA recon doesn't list the
  car's properties, so H6 Dash only names them in All data; if they show a value
  there with the engine running, they're worth a gauge.
- **Gear:** it reads the gear from the vendor API's `getVehicleGear()`
  (0 P, 1 R, 2 N, 3 D, 4 M), like the stock launcher. H6 Dash now does the same
  when the call exists and falls back to `GEAR_SELECTION`, so reverse is caught
  even if the standard property turns out to be a sample value.
- **Climate:** its decompile of the stock launcher reads HVAC 16 / 17 as the
  setpoint in tenths of a degree and HVAC 18 as fan 0 to 7, and treats
  recirculation values 1 and 2 both as "on". H6 Dash keeps FINDINGS' 38 / 39 / 40
  first (seen on this car) and falls back to 16 / 17 / 18; recirculation 2 no
  longer shows a dash. Still read only.
- It also locks editing above 5 km/h, which matches H6 Dash's parked-only lists.
- Its function names for 196 (altitude) and 261/262 (drive-mode config) differ
  from the names in this unit's own function list, so H6 Dash doesn't use them.

**DSp (Dargo Split), Haval Dargo** — RuStore app `ru.freedgi.dspremote`, v3.6,
6 Dec 2026, paid after a 7-day trial, closed source.
- It runs on the stock Android 9 GWM head unit of the pre-facelift Dargo without
  reflashing, which is the same generation of GWM software as the H6.
- It installs over USB first, then updates over WiFi, and does split screen,
  sound profiles, a climate and seat-heat sidebar, and instrument-cluster music
  and navigation prompts.
- **Engine data (knock, catalyst temperature, fault codes) comes from an OBD-II
  adapter, not from the head unit.** That's a strong hint that GWM doesn't expose
  coolant and boost to apps in a named way on this generation either, which
  matches FINDINGS §8.
- Takeaway: if the DIFF session doesn't find coolant and boost in the vendor
  properties, a Bluetooth OBD-II adapter (ELM327 type) read by H6 Dash is the
  proven fallback. Standard mode-01 PIDs cover coolant (05), intake temp (0F),
  manifold pressure for boost (0B) and battery voltage (42).

**havaleiros/hassio-haval-h6-to-mqtt** (Brazil, Haval H6) and
**nirnachmani/GWM-ANZ-HA** (Australia/NZ, Tank 500 PHEV).
- Both read GWM's cloud API (the MY GWM app's backend): GPS position, fuel level,
  A/C, seats, windows, plus remote commands behind the app PIN.
- Both are tied to their region's API endpoints; a Russian owner reported the
  Brazilian one didn't work for them. South Africa is untested.
- Takeaway: a different route (phone or Home Assistant, not the screen). Not
  useful for a live dashboard, but possibly useful later for "is the car locked".
- Source: Home Assistant community thread "GWM Tank 300/500 car integration".

**itvv/haval-debug** (mirrored on gitee as kfape/haval-debug), Haval Dargo.
- It gets a debug-mode APK onto the car by pointing the car's app-update check
  at a laptop running nginx.
- Takeaway: not needed here, because the H6 already has root ADB over WiFi.

**bobaoapae/haval-app-tool-multimidia** (Brazil).
- A Haval head unit tool listed in search results. Its page wouldn't load and
  GitHub access to it isn't available from here, so it's unread. Worth a look on
  your side.

## Same class of head unit, other brands

**Geely/Belgee X50 (ECARX E02), habr.com article 930138.**
- Same screen (1920×720) and Android 9.
- They enabled ADB over WiFi on port 5555 with an app, then used LSPosed for
  system tweaks.
- A kernel thread killed navigation apps over a memory limit. If H6 Dash or a
  navigator ever gets killed at random on the H6, check `dmesg` for a similar
  GWM/Aptiv memory watchdog. H6 Dash itself is small (about 115 KB, no WebView).

**HKG Gen5W reverse engineering** (cantcs/HKG_Gen5W_ReverseEngineer) and
**Hyundai head unit custom apps** (Hackaday, July 2022).
- Kia/Hyundai head units: firmware unpacking and custom apps.
- These are methods, not code we can reuse.

**BYD Dolphin hacking** (wheregoes/byd-dolphin-hacking).
- Developer mode and ADB on BYD. Same idea as the H6 Engineering Mode route.

## Android car API references

**islem19/Android-Automotive-Info-App** (GPLv3).
- A sample that reads speed, gear, fuel, VIN and outside temperature through
  CarPropertyManager, with the permission each one needs.
- Takeaway: matches H6 Dash's permission list. Its code is GPL, so nothing was
  copied.

**nkh-lab/car-api-hello-world.**
- A minimal android.car client. Same API shape H6 Dash calls by reflection.

**CANdash** (nmullaney/candash).
- A Tesla Model 3/Y instrument cluster on a phone, fed by a CANserver box on the
  CAN bus.
- UI ideas worth stealing later: tap the speed to switch to a performance view,
  a resettable "max power / max regen" meter, and red warning backgrounds.

## What went into the app (2026-12-13)

Three additions came out of the projects above. All read only.

- **Perf tab: acceleration timer and peaks.** From CANdash's performance view and its
  resettable max meters. Built only on what the H6 already gives reliably (speed four times
  a second, rpm, the gauges), so it works without any new car signal.
- **Engine load, throttle, airflow and fuel flow from the OBD dongle.** DSp gets its engine
  data from an OBD-II adapter rather than the head unit, and the H6 doesn't name these signals
  either. Standard mode-01 PIDs 04, 11, 10 and 5E cover them, so the existing dongle backup
  reads them too and the Perf tab shows them.
- **Reading fault codes (OBD modes 03 and 07).** Also from DSp, which lists fault codes among
  what its adapter reads. Reading codes changes nothing in the engine computer; clearing them
  (mode 04) stays refused in Elm.java.

Left for later: service reminders (needs typing in an interval, which the app keeps to parked
use), an altitude trace on Trail, and the MY GWM cloud data (locked, fuel) from the
Home Assistant projects, which needs the phone app's account and a region that works.

## Not found

- No public project that uses `aptiv.support.car` or the `com.gwmv3.*` apps on
  the H6. The repo's FINDINGS.md is ahead of what's public.
- No public list of the H6's vendor property ids for coolant or boost.

## Speed on the car (2026-12-15)

The first drive with H6 Dash showed speed that was wrong and jumped about. The head
unit's own log (`VHAL.TRANSLATER: vhal receive speed message`) next to its GPS
speed (`$GNVTG`) showed why: `PERF_VEHICLE_SPEED` ran about 17.8 times the GPS
speed across the whole drive (300 at 16.3 km/h, 409 at 22.7 km/h, 0 when stopped).
That is the raw CAN count at 0.05625 km/h a step, a common scale for wheel-speed
signals, not km/h as the launcher notes above say. H6 Dash took it as km/h, so it
showed numbers like 251 km/h, and anything over 300 was thrown out and replaced by
GPS speed, which made it jump between the two. The app now starts from 0.05625 km/h
steps and still lets GPS pick km/h or m/s if another firmware sends those.
