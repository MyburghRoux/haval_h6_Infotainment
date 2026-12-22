<div align="center">

# H6 Dash

**The app the 2021 Haval H6 head unit should have shipped with**

Live car data, climate and cabin controls, trips and fuel costs, off-road tools and automations,
running natively on the car's own 1920 × 720 screen.

[**Tour**](#tour) · [**Automations**](#automations) · [**Install**](#install) · [**Download**](https://github.com/MyburghRoux/haval_h6_Infotainment/releases/latest) · [**How it works**](#how-it-works) · [**Donate**](https://buymeacoffee.com/Myburgh.codes)

![Version](https://img.shields.io/badge/version-1.7-b3122e)
![Android](https://img.shields.io/badge/Android-9%20(API%2028)-3ddc84)
![Head unit](https://img.shields.io/badge/head%20unit-Aptiv%20gwmv3-555)
![Tests](https://img.shields.io/badge/off--car%20tests-99%20passing-2e7d32)
![Drive](https://img.shields.io/badge/layout-right--hand%20drive-444)

<img src="haval-h6dash/docs/screenshots/home.png" alt="H6 Dash Home page" width="100%">

</div>

---

## Contents

- [What it is](#what-it-is)
- [Tour](#tour)
  - [Home](#home) · [Drive](#drive) · [Off-road](#off-road) · [Comfort](#comfort) · [Trips](#trips) · [Vehicle](#vehicle)
- [Day and night](#day-and-night)
- [Automations](#automations)
- [Designed for the car](#designed-for-the-car)
- [Safety: what it may change](#safety-what-it-may-change)
- [Install](#install)
- [Updates and logs without a laptop](#updates-and-logs-without-a-laptop)
- [How it works](#how-it-works)
- [Build and test](#build-and-test)
- [Repository](#repository)
- [Support the project](#support-the-project)
- [Disclaimer](#disclaimer)

---

## What it is

The 2021 H6's head unit (Aptiv, Android 9) knows far more about the car than its own screens show:
tyre temperatures, oil temperature, wheel speeds, the AWD coupling, pedal positions, the 12 V
battery's health and the car's settings. H6 Dash reads all of it and presents it in one app made
for this screen and this car, laid out for **right-hand drive**: the driver's information and the
navigation sit nearest the driver.

It also controls the car through a short, tested allow-list: climate, seats, windows, sunroof and
sunshade, ambient light, drive settings and the theme. Every change is read back from the car and
confirmed on screen.

| | |
|---|---|
| **Pages** | 20 pages in 6 sections, plus a header with quick climate, fan, volume and now playing |
| **Reads** | Android car properties, Aptiv vendor functions, GPS, the motion sensor, and an optional Bluetooth OBD dongle |
| **Writes** | Only through one allow-list (`Controls.java`); a build test fails if a write appears anywhere else |
| **Runs** | Opens itself at start; a background service keeps the logbook, automations and watches going |
| **Needs** | Signing with the head unit's platform key (installs as the system user, uid 1000) |

---

## Tour

All screenshots are rendered by the off-car tests with demo data, at the screen's real 1920 × 720.

### Home

<img src="haval-h6dash/docs/screenshots/home.png" alt="Home" width="100%">

Day-to-day at a glance: speed and gear, fuel and range, windows and sunroof (with **Close all**,
which needs a second tap within 5 seconds), climate, this drive, and **quick climate**: a
temperature slider that sets both sides at once, a fan slider, and Auto, Recirculate, and air to the
head or to head and feet. Tap a card to open its page. The driver's side is on the right, as in the car.

### Drive

| Overview | Performance |
|---|---|
| <img src="haval-h6dash/docs/screenshots/drive.png" alt="Drive"> | <img src="haval-h6dash/docs/screenshots/perf.png" alt="Performance"> |

**Overview:** speed dial with gear, rpm and boost; temperatures (coolant, oil, gearbox, intake);
fuel and range; the 12 V battery; tyres with pressure and temperature; and the driveline: which
axle is engaged and whether a wheel is spinning. The drive-mode chip opens drive mode, steering
and auto stop-start.

**Performance:** pedals (brake, accelerator, torque), engine load, throttle, airflow and live
fuel economy; a G-meter; peaks since the last reset; and **acceleration timers** for 0–60 and
0–100 km/h from a standstill and 80–120 km/h rolling, timed from the car's own speed.

<img src="haval-h6dash/docs/screenshots/road-watch.png" alt="Road watch" width="100%">

**Road watch:** a **pothole memory**. A sharp jolt on an otherwise smooth road is saved with its
place and direction, and the next time you drive towards it the header warns "Pothole ahead",
about 250 m before. Hard brakes and big jolts are kept as snapshots: 30 seconds before and 10 after.

### Off-road

| Trail | Air down and track |
|---|---|
| <img src="haval-h6dash/docs/screenshots/trail.png" alt="Trail"> | <img src="haval-h6dash/docs/screenshots/air-down.png" alt="Air down and track"> |

**Trail:** an air-down helper with target pressures for road, gravel, sand and rocks, and how much
to let out of each tyre; the driveline and terrain mode; altitude, barometer, heading and steering
angle; pitch and roll with a tilt alarm; daylight left, worked out on the car with no internet; and
the 360 module's **side cameras** shown inside the page.

**Air down and track:** the tilt alarm's limits; a **GPS track recorder** that writes GPX files
(they open in Google Earth, Gaia or OsmAnd) and shows **the way back**; and the slow-puncture watch.

<img src="haval-h6dash/docs/screenshots/trail-log.png" alt="Trail log" width="100%">

**Trail log:** each off-road run with distance, climb and descent, highest and lowest point,
steepest pitch and roll, and wheel-spin moments; daylight left; an arrow and distance **back to the
tar**; and a surface reading. After 20 seconds of rough road, or wheels slipping in Normal, Eco or
Sport, it suggests switching to Off-road.

### Comfort

| Climate | Cabin |
|---|---|
| <img src="haval-h6dash/docs/screenshots/climate.png" alt="Climate"> | <img src="haval-h6dash/docs/screenshots/cabin.png" alt="Cabin"> |

**Climate:** power, A/C, auto, recirculation, dual zone and both defrosts; fan 1–7; air direction;
each side's temperature, set by swiping up or down on the number or with − / +; seat heat; and the
four windows, the sunroof and the sunshade, a tap each to open or close, with Open all and Close all. The car's own climate pop-up no longer covers H6 Dash when you change
something.

**Cabin:** the head-up display's height and brightness; the **sunroof** (tilt, open, close, stop) and
**sunshade**; ambient light, the phone charger, and the door and tailgate status.

| Auto climate | Sound |
|---|---|
| <img src="haval-h6dash/docs/screenshots/auto-climate.png" alt="Auto climate"> | <img src="haval-h6dash/docs/screenshots/sound.png" alt="Sound"> |

**Auto climate:** arrive cool, recirculation in tunnels and on dusty roads, and the sunshade; see
[Automations](#automations).

**Sound:** a 5-band **equaliser** (Flat, Bass, Vocal, Bright, Road presets, or set your own) and
**loudness** (Low, Medium, High), which lifts quiet songs, podcasts and calls above road noise. Both
work on everything played through the head unit: CarPlay, Bluetooth and USB. Off means the sound is
exactly as before.

### Trips

| Trips | Fuel |
|---|---|
| <img src="haval-h6dash/docs/screenshots/trips.png" alt="Trips"> | <img src="haval-h6dash/docs/screenshots/fuel.png" alt="Fuel"> |

**Trips:** three trip meters (this drive, this tank, and Trip A), each with distance, economy, fuel
used, average speed and time.

**Fuel:** range left from your own consumption, the cost of a fill, fuel costs by week and month,
and a **fill-up log**. When the fuel goes up while you're standing, the Trips button **flashes**;
press it to enter the pump slip (litres and price). Readings in the first two minutes after a start
are ignored, so a settling gauge never counts as a fill-up.

<img src="haval-h6dash/docs/screenshots/logbook.png" alt="Logbook" width="100%">

**Logbook:** every drive, from engine on to engine off, with distance, time, economy, cost and top
speed, tagged Business or Private (tap to change); weekly, monthly and 30-day totals; and **CSV
export**. Drives are recorded even when H6 Dash's screen is closed.

### Vehicle

| Settings | Health |
|---|---|
| <img src="haval-h6dash/docs/screenshots/settings.png" alt="Settings"> | <img src="haval-h6dash/docs/screenshots/health.png" alt="Health"> |

**Settings:** the head unit and cluster **theme**; Android Auto and wireless CarPlay; the automation
switches; drive mode, steering, auto stop-start, stability control and Expert mode; **Reset all
trips** (which also clears the logbook, after keeping a backup); **Send logs**; **Updates**; and
**Open H6 Dash at start**.

**Health:** the 12 V battery from the car's own battery sensor (voltage, health, charge, and lows
with the engine off), engine warm-up from oil and coolant, short-trip count, and an **engine health
check** from the OBD dongle that explains each reading in plain words.

| Service | Car settings |
|---|---|
| <img src="haval-h6dash/docs/screenshots/service.png" alt="Service"> | <img src="haval-h6dash/docs/screenshots/car-settings.png" alt="Car settings"> |

**Service:** the car's service countdown, the four tyres, and the **slow-puncture watch**, which
learns how your tyres behave and warns when one falls behind the other three.

**Car settings:** around 90 of the car's own settings read live and grouped like its settings app
(off-road and diff locks, Expert mode, driving, lights, comfort), each with a shortcut into the car's
own screen.

| All data | Test |
|---|---|
| <img src="haval-h6dash/docs/screenshots/all-data.png" alt="All data"> | <img src="haval-h6dash/docs/screenshots/test.png" alt="Test"> |

**All data:** every signal the car offers (127 on this H6), searchable, with **Mark values** and
**Changed only** to find which signal moves when you do something; gauges you can assign; the OBD
dongle; and **Save report**.

**Test:** every car function the head unit's library knows, with its value's name, plus
**Diagnostic logging** (off by default) and **Record all signals**, which is how new signals are
decoded.

---

## Day and night

<img src="haval-h6dash/docs/screenshots/home-night.png" alt="Home at night" width="100%">

| Drive at night | Climate at night |
|---|---|
| <img src="haval-h6dash/docs/screenshots/drive-night.png" alt="Drive at night"> | <img src="haval-h6dash/docs/screenshots/climate-night.png" alt="Climate at night"> |

The day look is the cream of the headliner with the paint's red; the night look is black trim with
cream text, so the screen doesn't light up the cabin. **Automatic** switches at the real sunset and
sunrise for where the car is, worked out on the car. Tap the clock to choose Automatic, Day or Night;
the choice is remembered.

---

## Automations

Each one has its own switch, runs once per drive, and **stops the moment you change the same
thing yourself**, leaving your setting in place.

| Automation | What it does |
|---|---|
| **Arrive cool** | After a hot park, A/C on, 16 °C and fan 6 for 1–5 minutes, then your own temperature and fan come back. The time depends on how hot the cabin got, worked out from the outside temperature, how long you were parked, and the sun. Only after you've actually been away (doors locked, or parked 15 minutes or more), never on a quick restart. |
| **Hot-day air dump** | Above 30 °C after a hot park, the sunroof tilts for a minute to let the heat out, then closes. |
| **Sunshade** | Closes the sunshade once a drive when the sun is over 50° and it's 28 °C or more outside; open it again and it stays open. |
| **Recirculate by itself** | In tunnels, on dusty gravel roads, and at spots you've saved (a smoky stretch, a dump, a factory), then fresh air again after. |
| **Drive mode at start** | Off, Normal or Eco: set at every start while parked, and set again if the car puts its own mode back. |
| **Automatic seat heating** | Below a temperature you choose, at the level you choose. |
| **Close all when leaving** | Switch the engine off with a window, the sunroof or the sunshade open, and they close 3 seconds later. |
| **Open H6 Dash at start** | H6 Dash opens on Home a few seconds after the head unit starts. |

The last park (when, how hot outside, what was set) is kept in a file on the head unit, so the
automations make the right call even after the head unit restarts.

---

## Designed for the car

Every page follows the same in-car UX rules ([docs/UX.md](haval-h6dash/docs/UX.md)), drawn from
Android Automotive's design guidelines, the NHTSA distraction guidelines and ISO 15008:

- **Readable at arm's length:** body text 22 px and nothing under 16 px on the 12.3" screen; key
  values are the biggest thing on each card.
- **Easy to hit on a bumpy road:** buttons 56–64 px tall, header controls react across the full
  76 px header, and switches sit far enough apart that a miss never lands on the neighbour.
- **Glanceable:** one idea a card, at most six controls a card, one line of explanation; what you
  use while driving sits on the right, nearest the driver.
- **Contrast** of 4.5 : 1 for text in both looks; colour never carries meaning alone.

---

## Safety: what it may change

- **One allow-list.** Everything H6 Dash sends to the car goes through `Controls.java`.
  `WriteGuardTest` fails the build if a car write, system setting or shell command appears
  anywhere else.
- **Parked-only actions.** Resets, updates, renaming and similar actions only work below 8 km/h.
- **Read-back.** Every change is read back from the car for up to 4 seconds and shown in green
  (confirmed), amber (sent, not confirmed) or red (not sent).
- **The OBD dongle only reads.** Reading fault codes is allowed; clearing them, and every other
  command that would change the engine computer, is refused in code before it reaches the dongle.
- **Quiet by default.** No logging and no drive files unless Diagnostic logging is switched on.
- **Recovers by itself.** If the car service or vendor API stops answering, H6 Dash reconnects.
  If a value stops coming, it shows a dash instead of an old number. Speed and rpm have their own
  reader, so a slow reading elsewhere can't freeze them.

---

## Install

H6 Dash must be signed with the head unit's platform key, so the unit accepts it as a system app.
The 2021 H6 ships a test-keys build (the public AOSP test key); the key files stay out of this
repository.

1. Turn on ADB over Wi-Fi in the car's Engineering Mode, and put the head unit and your laptop on
   the same network (a phone hotspot works).
2. Download `H6Dash-<version>.apk` from the [latest release](https://github.com/MyburghRoux/haval_h6_Infotainment/releases/latest)
   (or use `haval-h6dash/H6Dash.apk`), then install and launch:

```bash
adb connect <car-ip>:5555
adb root && adb connect <car-ip>:5555
adb install -r H6Dash-1.3.apk
adb shell am start -n com.haval.h6dash/.MainActivity
```

Or, from `haval-h6dash/`, use `bash deploy.sh <car-ip> --prebuilt`, which checks that the unit installed it as the system
user. `tools/car.sh go` does a full car visit: finds the head unit, backs up the installed version,
installs, and records the session (see `CAR-VISIT.md`).

Useful launch options:

```bash
adb shell am start -n com.haval.h6dash/.MainActivity --ez demo true   # demo data, to see the layout
adb shell am start -n com.haval.h6dash/.MainActivity --ei tab 18      # open on a page (18 = Home)
```

To remove it: `adb uninstall com.haval.h6dash`.

---

## Updates and logs without a laptop

**Send logs** (Vehicle › Settings): the head unit opens a small page on your phone's hotspot for
15 minutes. Open the address it shows on your phone, enter the 4-digit code, and download a zip
of the logbook, tracks, settings and log. Ten wrong codes close it.

**Updates** (Vehicle › Settings): checks this repository's
[releases](https://github.com/MyburghRoux/haval_h6_Infotainment/releases) for a newer
`h6dash-<version>` build, then installs it while parked. Before installing, it checks that the
release is a newer H6 Dash signed with the same key.

> [!NOTE]
> The head unit's Android has a built-in list of the apps allowed to install updates, and H6 Dash
> isn't on it. Installs from the shell skip that list, so H6 Dash installs its update through the
> head unit's own wireless-debugging connection (127.0.0.1:5555), the same way `adb install` does
> from a laptop. That needs wireless debugging left on; if it's off, install over ADB as above.

Publishing a release: `haval-h6dash/tools/release.sh` uploads `H6Dash.apk` as release `h6dash-<versionCode>`.

---

## How it works

<table>
<tr><td width="50%" valign="top">

**The head unit**

| | |
|---|---|
| Integrator | Aptiv, platform `gwmv3` |
| Chip | Renesas R-Car H3, arm64 |
| Android | 9 (API 28), `userdebug` test-keys build |
| Screen | 1920 × 720, 160 dpi |
| Access | root ADB over Wi-Fi, enabled in Engineering Mode |

</td><td width="50%" valign="top">

**What H6 Dash talks to**

- **Android car service**: speed, rpm, gear, fuel, odometer, outside temperature
- **Aptiv vendor API**: climate, seats, windows, tyres, driveline, settings, theme (the same calls the car's own apps make)
- **Aptiv camera service**: the 360 module's side cameras
- **GPS and motion sensor**: altitude, heading, pitch and roll, potholes
- **Bluetooth OBD dongle** (optional): coolant, boost, engine load, fault codes

</td></tr>
</table>

Because the build uses the public AOSP test key, an app signed with it installs as the **system
user** and can use the same vendor APIs as GWM's own apps. Everything H6 Dash needed was found by
taking the head unit apart, read-only: decoding the car's own apps, recording signals on drives,
and matching them to what the car did.

- **[Technical reference](haval-h6dash/docs/TECHNICAL.md)**: where every number comes from, the OBD dongle, decoding new signals
- **[Head unit research](https://github.com/MyburghRoux/haval_h6_Infotainment/blob/research/docs/HEAD-UNIT-RESEARCH.md)**: ADB and root, system recon, the install whitelist, themes, app compatibility
- **[Full recon report](https://github.com/MyburghRoux/haval_h6_Infotainment/blob/research/recon/HEAD_UNIT_RECON.md)**: the 17-section system reconnaissance

---

## Build and test

```bash
cd haval-h6dash
./gradlew assembleRelease                      # JDK 17 and the Android SDK
zipalign -f -p 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
apksigner sign --key platform.pk8 --cert platform.x509.pem --out H6Dash.apk aligned.apk
```

Plain Android, no AndroidX. `android.car` and Aptiv's `aptiv.support.car` are reached by reflection,
so it builds without either SDK.

**99 off-car tests** in `haval-h6dash/tools/render-test` run the real page code on the desktop and
render every page to PNG (the screenshots here come from them). They cover each page with demo data,
no car, a simulated live car and garbage values; the trip, fuel, logbook, automation and puncture
logic; and the write guard.

```bash
cd haval-h6dash/tools/render-test && mvn test -Dout.dir=/path/to/shots
```

Developer notes: [haval-h6dash/README.md](haval-h6dash/README.md).

---

## Repository

| Branch | What |
|---|---|
| `main` | **H6 Dash**: the app, its tests, screenshots and tools, in [`haval-h6dash/`](haval-h6dash/) |
| [`research`](https://github.com/MyburghRoux/haval_h6_Infotainment/tree/research) | How the head unit was opened up, the system reconnaissance, the command reference, possible modifications and a browser mock-up |
| [`docs/hacks-master-list`](https://github.com/MyburghRoux/haval_h6_Infotainment/tree/docs/hacks-master-list) | Earlier experiments: the first live-data app, the signing probe and a WebView dashboard |

---

## Support the project

H6 Dash is free. If it is useful to you and you would like to help with its development, you can make a donation:

[![Buy me a coffee](https://img.shields.io/badge/Buy%20me%20a%20coffee-donate-ffdd00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/Myburgh.codes)

---

## Disclaimer

> [!WARNING]
> A personal project for one car (a 2021 South African H6 2.0T 4x4), not a GWM or Aptiv product.
> Installing it means signing with the head unit's platform key and running as the system user,
> and it can change climate, windows and drive settings. Other H6 firmware may differ. You are
> responsible for anything you change on your own car, and modifying the head unit may affect your
> warranty.
