# haval-h6dash — H6 Dash

A native dashboard for the 2021 Haval H6 head unit (APTIV gwmv3,
Android 9, 1920×720). Eight tabs, laid out for right-hand drive (the driver's
information sits on the right): **Drive, Trip, Trail, Climate, Camera, Vehicle, All data, Perf**.

It matches the approved concept screens in `concepts/full-set/`.

It reads standard `android.car` properties and the Aptiv vendor functions
(`getVehicleFunctionValue/State`, `getHvacFunctionValue`, `getVehicleGear`, and the
`toTemperatureValue` converter), the same read path `haval-monitor` already proved on
this unit.

**It writes to the car only through Climate controls** (see below), which are off until
the driver turns them on. Those go through one allow-list (`Controls.java`): the climate
calls the car's own app makes, and seat and steering-wheel heat. Nothing else is written:
no car properties, no system settings, no GWM feature flags, no shell commands, and the
OBD dongle still refuses to clear fault codes. `WriteGuardTest` fails the build if a write
appears anywhere else. Buttons such as "Open climate controls", "Open in car" and "Open
dashcam" open the car's own apps.

## Install (5 minutes)

Root ADB over WiFi resets every power cycle. Turn it back on in Engineering Mode
first, the same as for haval-monitor.

```bash
cd haval-h6dash
bash deploy.sh <car-ip> --prebuilt   # installs H6Dash.apk from this folder, launches it, tails the log
```

`deploy.sh` checks the install afterwards. It says `installed as system uid (1000): car access OK`
when the unit accepted the platform signature. If it says the install failed with
`SHARED_USER_INCOMPATIBLE`, the APK isn't signed with this unit's platform key, and the
`haval-probe/keys/README.md` in your repo covers the platform key.

Or by hand:

```bash
adb connect <car-ip>:5555
adb root
adb connect <car-ip>:5555
adb install -r H6Dash.apk
adb shell am start -n com.haval.h6dash/.MainActivity
adb logcat -s H6Dash                  # what the app found: car service, vendor API, GPS
```

Handy launch options:

```bash
adb shell am start -n com.haval.h6dash/.MainActivity --ez demo true    # made-up data, to see the layout
adb shell am start -n com.haval.h6dash/.MainActivity --ez demo false   # back to live data
adb shell am start -n com.haval.h6dash/.MainActivity --ei tab 1        # open on a tab (0 = Drive, 1 = Trip … 6 = All data, 7 = Perf)
```

To build from source instead: `bash deploy.sh <car-ip>` (Gradle, same setup as
haval-monitor). `tools/build-linux.sh` builds the same APK on Linux without the
Android SDK.

## Send me what the car reports

On **All data**, tap **Save report**. It writes every signal the car offers, with its
value right now (and, for vendor functions, the car's own state word: 64 means
normal), plus connection and GPS status, to one text file. It only reads.
The button shows how many signals it saved, and the line under the search box
shows where. Then:

```bash
adb pull /sdcard/Android/data/com.haval.h6dash/files/h6dash-report.txt
```

If the line under the search box shows a `/data/...` path instead (the unit can keep
system apps away from shared storage), pull that path; root ADB can read it.

One report parked and one with the engine running is enough to map coolant,
intake, gearbox, boost and battery volts.

## Roll back

```bash
adb uninstall com.haval.h6dash
```

That removes the app and its saved settings. Nothing on the car changes, because
the app never wrote anything.

## What the first start should show

1. The top-left chip turns **LIVE** within a few seconds. **WAITING** means the
   car service answered but no value has arrived yet. **NO DATA** means neither
   the car service nor the vendor API connected; `logcat -s H6Dash` says why.
   The app retries every 10 s, three times, and again whenever you come back
   to it from another screen. If the vendor API stops answering for 15 s, the app
   connects to it again by itself. The line under the search box on
   All data says the same in one place: car service, vendor API, climate.
2. Drive: speed, rpm, fuel, range and odometer from standard properties; gear from
   the vendor API when it offers it, as GWM's own home screen does.
   Engine oil temperature fills in. Coolant, intake, gearbox and boost read
   "see All data" until you assign them there (see below).
3. Trail: altitude, heading and speed from GPS, worked out the same way as
   Engineering Mode. The card title shows the satellite count. Tyres, barometer
   and diff locks come from the vendor API. A diff lock the car says it doesn't
   have is greyed out, not shown as open.
4. The app fills the whole 1920x720 screen. If the car keeps its own top bar
   and left rail showing over it, the dashboard shrinks to fit the space beside
   them (`logcat` says `system bars take l=100 t=80 …`). To leave the app, tap
   the **HAVAL / H6 Dash** wordmark at top left: it opens the car's home screen.
   Recon also shows a swipe strip on the left edge that should bring the car's
   rail back. Check both once while parked.
5. The power split shows zero while parked. That's what FINDINGS.md saw too: it
   needs the car moving. If the car marks axle torque as not available (another
   H6 does), the card says "no torque reported" instead.
6. Climate: set the two sides of the car's own climate screen to different
   temperatures (say 19 and 23) and check that the right-hand number in the app
   matches your side, the driver's. The car's climate service names its zones
   "driver" and "passenger", and the only other app that reads them comes from a
   left-hand-drive market, so on a right-hand-drive H6 they could come out the
   wrong way round. If they're swapped, tap either seat panel while parked and
   pick "No, swap the two sides" (kept in the app only; seat heat and ventilation
   swap with it).

## Car visits: tools/car.sh

`CAR-VISIT.md` is the step-by-step for a visit. `tools/car.sh go` finds the head unit on the
hotspot, backs up the installed H6 Dash, installs `H6Dash.apk` and records the car's log;
`popup` captures the AC pop-up's window, `pull` copies drive logs, settings and the car's own
apps (read-only), `report` summarises the session (`tools/analyze_session.py`), and
`rollback` puts the previous H6 Dash back, and `dump` (part of `go`) copies every GWM/Aptiv app and
the vendor framework jars to `../recon/dump-<date>/` (local only, not in git). `tools/find_popup.sh` decompiles the copied apps
and lists where the AC pop-up is likely made.

**Drive log:** while connected to the car, H6 Dash writes one CSV line a second to
`Android/data/com.haval.h6dash/files/drive/` on the head unit: raw and scaled speed, the
display-speed property 291504648, GPS speed, rpm, gears, torque split and its state, drive
mode, climate, and the last control result. No position is recorded. One file per start,
the last 20 kept.

## Climate controls (new, test on the car first)

On the Climate tab, **Controls OFF / ON** (bottom right) turns them on; the choice is kept.
With controls on, the same tiles change the car:

- **Power, A/C, Auto, Recirculate, Dual zone, Front/Rear defrost**: tap to switch
  (vendor climate actions 7, 2, 3, 4, 5, 10, 11).
- **Temperature**: − / + on each side, half a degree a tap (vendor climate values 38/39,
  in the car's own steps; 16 to 32 °C).
- **Fan**: tap a bar for that speed, 1 to 7 (value 40). Turning the fan off is Power.
- **Air direction**: tap to step through face, face and feet, feet, feet and screen,
  screen (value 19).
- **Seat heat / ventilation**: tap a bar for that level; tap the lit top bar again for off
  (functions 64 to 67). **Wheel heat** tile: on/off (function 149).
  Seat ventilation and Wheel heat are hidden, and never sent, when the car says they
  aren't fitted (its NOT_EXIST state); this H6 has neither.

Each change is logged (`adb logcat -s H6Dash` shows `control: sent …` and `confirmed by the
car` or `car did not confirm`) and read back for up to 4 seconds; the result shows above the
buttons in green (car confirmed), amber (sent, not confirmed) or red (not sent). In demo
mode nothing is sent. If the climate sides were swapped, the controls follow the swap. With
controls on, only a seat panel's title row asks which side is the driver's.

Untested on the car so far: the calls are the ones FINDINGS decoded from the car's own
climate app, but whether each one moves the car, and whether the car's AC pop-up appears
when H6 Dash changes something, is what the first test will show.

## Trip

The Trip tab has three trip meters, worked out in the app from the odometer, speed and
fuel gauge. The app doesn't read or reset the car's own trip computer.

- **This drive** (right, the driver's side) starts again each time the ignition comes on,
  and after 30 minutes without the app running.
- **This tank** starts again when the fuel gauge jumps up by 8% or more while parked.
- **Trip A** only starts again when you tap Reset Trip A (parked only, and it asks first).

Distance comes from adding up speed until the odometer has moved 5 km, then from the odometer.
Fuel used comes from the fuel gauge's drops, times the tank size the car reports (or 61 L
if it doesn't, marked with ≈). The gauge moves in steps, so average economy only shows after
20 km and 2 L. Treat it as a guide, not the cluster's figure. The trips are kept when the app closes.

## Perf

The Perf tab (last in the bar, so the other tab numbers didn't change) has three cards.

- **Acceleration** (right, the driver's side): 0–60 and 0–100 km/h from a standstill, and
  80–120 km/h rolling. The app times them from the car's own speed, which it reads four times
  a second, and works out the moment each speed was passed from the readings either side. Expect
  them to be right to about a tenth of a second, not to the hundredth a timing box gives.
  - 0–60 and 0–100: stop fully (the line says "ready: go when you like"), then go. The clock
    starts as the car passes 1 km/h.
  - 80–120: be below 80 ("ready: speed up through 80"), then accelerate through it.
  - A run is dropped if the speed falls 5 km/h below its best so far (you lifted off), stops
    climbing for 3 s (you settled at a cruise), takes over 30 s, or the speed stops coming in
    for 2 s. While a run is going its row turns amber with the
    clock running.
  - The last time and the best time are kept when the app closes. **Reset best times** clears them
    (parked only, and it asks first).
  - The car's speed signal can lag a little behind GPS; the times are still fine for comparing
    one run against another on this car.
- **Peaks** (middle): top speed, highest rpm, most boost, hottest coolant, oil and intake air
  since the last **Reset peaks** (or since the app started). Boost and the temperatures show once
  their gauges have a source (the car, a slot you assigned, or the OBD dongle).
- **Engine** (left): engine load, throttle, airflow, fuel flow and economy right now. The head
  unit doesn't share these, so they come from the OBD dongle only (see below); without one the
  card says so. Fuel flow comes from the engine's own fuel rate (PID 5E) when it answers, else it
  is worked out from airflow (PID 10) for petrol at 14.7:1, marked ≈ (reads a little low at full
  throttle, where the engine runs richer). Economy shows above 5 km/h.

Nothing on this tab is sent to the car. Renders: renders/live-perf.png (after a launch),
renders/live-perf-timing.png (mid-run), renders/live-obd-perf.png (engine card from a dongle),
renders/demo-7.png.

## Night look

At night the screen goes black with an ice-blue accent (concept D), so the OLED panel isn't
lighting up the cabin. It follows the car's night flag, the same one that dims the car's own
screens when the headlights come on. It waits 3 seconds before going dark and 20 seconds before
going light again, so a tunnel or a bridge doesn't make it flicker. Warnings (cold engine, low
fuel, a low tyre, reverse) stay amber in both looks.

Tap the clock (top right) while parked to choose: Automatic, Day or Night. If the car never
sends the night flag, Automatic stays in the day look; pick Night by hand then.
Renders: renders/night-0.png to night-6.png.

## OBD backup (optional, needs a Bluetooth dongle)

If the head unit never shows coolant, boost or the others, a cheap Bluetooth ELM327 dongle
(the "OBD2 Bluetooth" plug, about R150 to R400) in the OBD port under the dash can fill them in.

1. Plug the dongle in and switch the ignition on.
2. All data tab > OBD DONGLE > Choose dongle (parked). Pick it from the paired list, or
   Search for a new dongle. If the car asks for a PIN, it's usually 1234 or 0000.
3. The line under the button says what it's doing, and which gauges it's giving.

What it reads (standard OBD mode 01): coolant (PID 05), manifold pressure (0B, turned
into boost against the outside pressure, from PID 33 or else the car's own barometer),
intake air (0F), module voltage (42) and engine oil (5C, which many cars don't answer).
The car's own value always wins; the dongle only fills a gauge the car leaves empty, and
Drive marks those with a small OBD. For the Perf tab it also reads engine load (04),
throttle (11), airflow (10) and fuel rate (5E), each only if the engine says it has it.

**Fault codes.** If the engine light comes on, tap **Read fault codes** on the OBD card
(parked, ignition on). The app asks once for the stored codes (OBD mode 03) and the pending
ones (mode 07), and lists them under the button with a plain meaning for the common standard
codes (P0301 "misfire on cylinder 1", P0420 "catalytic converter below threshold"…); others say
which system they belong to, and whether they're a standard code or one of GWM's own. The codes
also go into the Save report file. Look a GWM-specific code (P1xxx, U1xxx…) up in a workshop
tool or with the dealer.

The app can't clear codes. Modes 03 and 07 only report; mode 04 (clear codes and reset the
engine's readiness tests), mode 08 (run a test) and every other mode are refused in the code
before anything reaches the dongle (see Elm.java and ObdTest).

Not yet tried on the H6: whether this head unit's Bluetooth lets apps open a serial link
(it's built for phones), and which PIDs GWM's engine computer answers. Bluetooth LE-only
dongles (some "iOS" ones) won't work; the classic Bluetooth kind does.

## Where every value comes from

Each vendor function also has a state word. Once the car marks any of them as normal
(64), the app hides values it marks as not on this car, not available or invalid,
because those still read 0. Another H6 on this unit reads 0 for diff locks it doesn't
have and for axle torque it doesn't share. All data shows the reason next to such a
value, and the report says whether state words are in use.

| Screen value | Source | Confidence |
|---|---|---|
| Speed | `PERF_VEHICLE_SPEED` 291504647. On this H6 it carries the raw CAN count, 0.05625 km/h a step (on a 2026-12-15 drive the car said 409 while GPS said 22.7 km/h). Taken that way until 8 seconds of driving above 12 km/h with GPS shows it is plain km/h or m/s instead; the answer is kept. Falls back to GPS speed | high, measured on the car; unit checks itself |
| RPM | `ENGINE_RPM` 291504901 | high, present |
| Gear | The vendor's gear call (0 P, 1 R, 2 N, 3 D, 4 M), which the stock GWM launcher uses, when the firmware has it; else `GEAR_SELECTION` 289408000. `CURRENT_GEAR` 289408001 adds the number in manual | high, present. Reverse also hands the screen to the car's own camera |
| Fuel % | `FUEL_LEVEL` 291504903 ÷ `INFO_FUEL_CAPACITY` 291504388 | medium: capacity may be absent, then shown as raw |
| Range | the cluster's own fuel range, Aptiv fn 1800 in km (what GWM's home screen reads, so it matches the dash); else `RANGE_REMAINING` 291504904: metres once any reading passes 2500 (or is too big for the fuel left), otherwise km | medium, not confirmed in recon |
| Odometer | `PERF_ODOMETER` 291504644 | high, present |
| Outside temp (top bar, Climate) | `ENV_OUTSIDE_TEMPERATURE` 291505923; else the cluster's fn 1809 (raw x 0.5 - 40, as GWM's home screen reads it) | high, present |
| Engine oil temp | `ENGINE_OIL_TEMP` 291504900 | high, present |
| Coolant | `ENGINE_COOLANT_TEMP` 291504897 if it ever answers, else a slot you assign | low: absent on this unit |
| Intake, gearbox, boost, battery volts | slots you assign on All data | needs one session with the engine running |
| Power split | Aptiv fn 193 / 194, read as torque levels from 0 to 100 per axle (the other open H6 app reads them as percent); the big numbers are each axle's share of the two. Anything outside 0 to 100 shows a dash | confirmed live, 0 when parked; scale from that app |
| Diff locks | Aptiv fn 191 front, 188 centre, 190 rear; a lock the car marks as not on this car is greyed out | named in the car's own off-road screen |
| Barometer | Aptiv fn 186: a reading from 100 to 254 is a one-byte value at 0.59 kPa a step (171 is 100.9 kPa, how the other open H6 app reads it); larger numbers are taken as hPa or Pa | named; scale from that app, check it against the car's own off-road screen |
| Tyre pressure / temperature | Aptiv fn 160–163 / 164–167 | named, scale unconfirmed: Pa (another H6 reports 225090 for 2.25 bar), tenths of a kPa, kPa or bar×10 are recognised; 65535 is the car's "no value" and shows a dash; if the number fits none of those, the car's raw number shows, dimmed, marked "raw" |
| Battery SOC | Aptiv fn 225 | named |
| Drive mode chip | Aptiv fn 57 (fn 294 on some trims) | named; the numbers' meaning isn't in any app on the unit, so the chip says "Mode N". Tap it while parked to name that number after the car's own display (Eco, Sport, Snow…); the name is kept in the app only and also shows on the Vehicle tab's Driving mode row. The list mentions that another H6 app reads 0 as standard, 1 as sport and 6 as eco (see RESEARCH.md) |
| Climate toggles (read; see Climate controls for writes) | Aptiv HVAC 2 A/C, 3 Auto, 4 Recirc (1 and 2 both count as recirculating), 5 Dual, 7 Power, 10/11 defrost (the car's own climate app reads these); the standard HVAC props only while the vendor climate API isn't ready, because FINDINGS shows that layer is the AOSP sample VHAL | high |
| Set temperatures | Aptiv HVAC 38 / 39 step index, turned into °C by the car's own converter (`AptivCarHvacFunction.toTemperatureValue`, which only converts and sends nothing) when it agrees that 18 °C is step 4, otherwise by °C = 16 + 0.5 × index; All data's report says which. If 38 / 39 are silent: HVAC 16 / 17 in tenths of a degree (215 = 21.5 °C, what the stock launcher reads on another H6). Last resort: `HVAC_TEMPERATURE_SET` 358614275 | high |
| Fan | Aptiv HVAC 40, else HVAC 18 (0 to 7, the stock launcher's channel), else `HVAC_FAN_SPEED` 356517120 | high |
| Airflow (under Fan) | Aptiv HVAC 19, else `HVAC_FAN_DIRECTION` 356517121: 0 face, 1 face and feet, 2 feet, 3 feet and windscreen, 4 windscreen, 7 automatic (the other H6 app's decompile of the stock launcher). Anything else shows nothing | named |
| Seat heat / ventilation, wheel heat | Aptiv fn 64–67, 149 | named |
| Cabin temp | 358614273 if the unit ever reports it (not an AOSP id, not in the unit's list), so expect a dash | low |
| Altitude | NMEA GGA mean-sea-level height, else `Location.getAltitude()` (GPS ellipsoid height, labelled "m GPS"); "m last fix" once GPS drops, "m est." from the barometer when there is no GPS height at all | high: same listener Engineering Mode uses |
| Heading | GPS bearing when moving faster than 1.5 m/s | high |
| Satellites | `GnssStatus` callback, used-in-fix count | high |
| Pitch / roll | Android gravity sensor, else accelerometer (ASM330LHH IMU, Aptiv sensor driver) | read wrong on the first drive with the old maths (which assumed the sensor's axes match the screen); now independent of how the sensor is mounted, not yet checked on the car |
| Vehicle tab | every readable Aptiv setting function, grouped as the car's own settings app groups them. A row shows "—" when nothing comes back, and "not on this car" or "not available now" when the car returns a number but its own availability code says it isn't real, so a missing feature never reads as Off or Open | high, read-only |
| Camera tab | Camera2 list; the 360 and reversing views run in the car's EVS service, so the list may be empty | expected empty |

## Mapping coolant, boost and the rest (one drive)

The H6 keeps these in raw vendor properties that nobody has named yet. The All
data tab has the haval-monitor DIFF method built in:

1. Cold engine, parked: open **All data**, tap **Mark values**.
2. Start the engine and let it warm up for 10 minutes, or go for a short drive.
3. Tap **Changed only: on**. Only properties that moved since the mark stay listed.
4. A value that climbs steadily from about ambient to about 90 is coolant. Tap
   it and pick **Coolant**. If the raw number looks like Kelvin × 10, use factor
   0.1 and offset −273.15. The dialog shows the raw value and examples.
5. Boost moves with throttle and drops at idle. Intake air tracks outside temp
   plus a few degrees.

The assignment is saved on the head unit and survives app updates (`install -r`).
The pick-a-slot list and the mode-name list only open below 8 km/h; while
moving, a tap shows "You can do this once the car is parked".

## If tilt reads wrong

The app doesn't assume how the motion sensor sits in the dash. It needs two
directions, and works both out:

- **Up**: press **Set level here** on flat ground (the card says "set level on
  flat ground" until there is a level). Until then it uses the average
  direction of gravity over 2 minutes of driving above 15 km/h, since roads
  average out level.
- **Forward**: learned while driving. Each second the car speeds up or brakes
  by more than 1 m/s² in a straight line (GPS heading steady), the push the
  sensor feels is a sample of forward. After 12 samples that agree it's used,
  and it keeps refining. Until then forward is guessed from the usual
  mountings (screen layout, or the car layout sensor drivers use).

Pitch is then the lean of gravity along forward (nose up +), roll the lean
along right (left side down +). The button only works on the button (a stray
tap on the card can't move the level). Each gauge shows the steepest angle
since the level was last set. If nose-up shows as nose-down, use **Invert
pitch** on All data; if a climb moves the roll gauge, **Swap pitch/roll**.
The drive log records pitch, roll and the raw sensor values every second, and
the report's tilt line says where up and forward came from.

The motion sensor can't tell leaning from the car's own push: braking at
0.3 g reads as about 17° nose down. Read the gauges stopped or crawling.

## Files

- `app/src/main/java/com/haval/h6dash/`: the app (plain Android, no AndroidX,
  reflection into `android.car` and `aptiv.support.car`).
- `H6Dash.apk`: built and signed with the platform test key (v1 + v2 + v3).
- `renders/`: each tab rendered at 1920×720: `demo-*` (demo data), `nocar-*` (no car),
  `live-*` (a simulated car feeding real values through the app's read path) and
  `stress-*` (garbage values, which should show as "—") and `night-*` (the night look).
- `tools/render-test/`: the 74 off-car tests behind those renders; see its README.
- `concepts/full-set/`: the six approved concept screens.
- `RESEARCH.md`: related projects and what's useful from them.

## A note on the climate property numbers

haval-monitor, HACKS.md and haval-probe call 358614274 `HVAC_TEMPERATURE_SET`. In Android's own
numbering (`VehiclePropertyIds`) that id is `HVAC_TEMPERATURE_CURRENT`; `HVAC_TEMPERATURE_SET` is
358614275, 356517120 is `HVAC_FAN_SPEED` (not `INFO_DRIVER_SEAT`), and `DISPLAY_BRIGHTNESS` is
289409539, not 289408068. The readings the recon saw
(16.0 on the left, 20.0 on the right) are also the AOSP sample VHAL's starting values. H6 Dash uses
the Android names on All data and reads climate from the Aptiv API first, so this only matters for
your other tools: 358614274 in haval-monitor's climate row is the current temperature, not the
set one.

