# H6 Dash: technical reference

How H6 Dash reads the car, where each number comes from, and the tools for decoding new signals.
For what the app does and how to install it, see the [README](../../README.md).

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
Drive marks those with a small OBD. For the Perf page it also reads engine load (04),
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
| RPM | `ENGINE_RPM` 291504901 reads 0 on this H6. The dongle's rpm (PID 0C) when it's connected; else the vendor engine speed 0x21701811, LE16 = rpm × 8, about once a second (matched the dongle within ~15 rpm on the 2026-12-17 and 12-19 drives) | high, measured on the car |
| Gear | The vendor's gear call (0 P, 1 R, 2 N, 3 D, 4 M), which the stock GWM launcher uses, when the firmware has it; else `GEAR_SELECTION` 289408000. `CURRENT_GEAR` 289408001 adds the number in manual | high, present. Reverse also hands the screen to the car's own camera |
| Fuel % | `FUEL_LEVEL` 291504903 ÷ `INFO_FUEL_CAPACITY` 291504388 | medium: capacity may be absent, then shown as raw |
| Range | the cluster's own fuel range, Aptiv fn 1800 in km (what GWM's home screen reads, so it matches the dash); else `RANGE_REMAINING` 291504904: metres once any reading passes 2500 (or is too big for the fuel left), otherwise km | medium, not confirmed in recon |
| Odometer | `PERF_ODOMETER` 291504644 | high, present |
| Outside temp (top bar, Climate) | `ENV_OUTSIDE_TEMPERATURE` 291505923; else the cluster's fn 1809 (raw x 0.5 - 40, as GWM's home screen reads it) | high, present |
| Engine oil temp | The dongle (GWM mode 22). `ENGINE_OIL_TEMP` 291504900 read a fixed 101 in every 2026-12-16 dump, engine off and on, against the ECU's 93 °C oil (the coolant was 100 to 101 then): not trusted until a cold start shows it moving | low |
| Coolant | `ENGINE_COOLANT_TEMP` 291504897 if it ever answers, else a slot you assign | low: absent on this unit |
| Intake, gearbox, boost, battery volts | slots you assign on All data | needs one session with the engine running |
| Power split | Aptiv fn 193 / 194, read as torque levels from 0 to 100 per axle (the other open H6 app reads them as percent); the big numbers are each axle's share of the two. Anything outside 0 to 100 shows a dash | this H6 doesn't report it: 0 even while driving (checked 2026-12-17), so the Drive page shows which axle is engaged instead |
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

## A note on the climate property numbers

haval-monitor, HACKS.md and haval-probe call 358614274 `HVAC_TEMPERATURE_SET`. In Android's own
numbering (`VehiclePropertyIds`) that id is `HVAC_TEMPERATURE_CURRENT`; `HVAC_TEMPERATURE_SET` is
358614275, 356517120 is `HVAC_FAN_SPEED` (not `INFO_DRIVER_SEAT`), and `DISPLAY_BRIGHTNESS` is
289409539, not 289408068. The readings the recon saw
(16.0 on the left, 20.0 on the right) are also the AOSP sample VHAL's starting values. H6 Dash uses
the Android names on All data and reads climate from the Aptiv API first, so this only matters for
your other tools: 358614274 in haval-monitor's climate row is the current temperature, not the
set one.


## The amplifier's sound (2026-12-23)

All from our own recon of the head unit, in `CarSound.java`:

- **Calls:** `aptiv.support.car.AptivCarAudio`. DTS, bass boost and the equaliser go through
  `setTuningCommand(TuningCommands, count, 8 floats)`; balance, fade,
  speed volume, seat and DTS on/off have their own calls, which the car also remembers.
- **Limits:** GWM's Engineer Mode sound screen (labels as `name#min#max#scale`). The sound driver
  (`vendor.aptiv.audiocontrol@1.0-service`) passes tuning commands on unchecked, so `CarSound.allowed`
  checks each one. Equaliser gain is held to ±10 dB, as the car's own tone control.
- **Stock values:** `vendor/aptiv/audio/B01G_*_Speaker_Calibration.xml` (all four B01 files are the same).
  It lists whole car, front, rear and off. The listening mode isn't in it.
- **Read-back:** the car's own settings only. The library's getters for tuning
  commands only repeat what the same app sent, so the page says "sent", not "confirmed".
- **Reloads:** setting the seat or DTS makes the driver load the factory table; with DTS off it then sends the
  car's own bass, mid and treble again. The car makes that call itself at every start.
- **Levelling is off limits.** In the car (2026-12-23) switching ALE and the auto leveler off and on drove the volume
  to its maximum, and it stayed so until a head unit restart; 1.19 and 1.20 re-sent those values with every change and
  the volume climbed. Since 1.23 H6 Dash has no such command (`CarSound.allowed` refuses them, SoundTest checks it).
- **Only what changed is sent** (`CarSound.changes`), and DTS effects not while DTS is off.
- **Seat and speaker delays** were taken by the driver but made no difference to be heard, so they were removed in 1.23.
- **Switching the tuning off** undoes the changes, flattens the equaliser and, with DTS off, sends the car's own tone
  again. The factory's tone frequencies and widths are unknown; only a head unit restart surely brings those back.
