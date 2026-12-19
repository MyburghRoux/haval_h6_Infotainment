# Car visit checklist (about 25 minutes)

The Mac side is one script, `tools/car.sh`; Claude runs it, you do the car side. It installs
H6 Dash and reads. Never run `popuptest`: on 2026-12-16 it crashed the car's system UI on every
climate change (it was undone at once). The pop-up is handled by H6 Dash itself now (see below). Sessions go to `../car-logs/` and dumps to `../recon/dump-<date>/`,
both kept out of git (GPS positions, GWM's code). The whole visit was rehearsed against a
stand-in head unit on 2026-12-16, including the failure cases.

## To do this visit
- [ ] Install the update: speed fix, less log spam, climate controls, drive log, new tilt maths.
- [ ] **Full head unit dump** (`/` about 1.7 GB, `/vendor` 167 MB). Runs in the background
      after the app copy; `tools/car.sh status` shows progress; wait for "done" before leaving.
- [ ] Test every climate control (step 3).
- [ ] Catch the AC pop-up, and with your yes, try switching off the car's climate screen (step 4).
- [ ] Drive: speed against GPS and the cluster, tilt check (step 5).

## Before leaving
- `tools/car.sh check` says "ready for the car" (APK signed with the platform key, 74 tests
  passed, no code changed after the APK was built). Bring the charger; keep the Mac's lid open.

## At the car
1. **Connect** (you): engine running, phone hotspot on, Mac and head unit both on it. If the
   head unit was switched off since last time, turn root ADB back on in Engineering Mode.
2. **Install and record** (Mac, 1 to 2 minutes): `tools/car.sh go` finds the unit, starts a new
   session, backs up the installed H6 Dash, installs the new one (uid 1000 check), launches
   it, records the car's log, then copies the car's apps and the full dump in the background.
   If the scan finds nothing but the unit's IP is known: `CAR_IP=172.20.10.x tools/car.sh go`.
3. **Climate controls** (you, 5 minutes). Climate tab, tap **Controls OFF** to turn them on.
   Tap each, and watch the line above the buttons (green = the car confirmed, amber = sent but
   no change, red = not sent). Note whether the car's own AC pop-up appears:
   - A/C off, then on
   - Recirculate on, then off
   - Auto on (then off if it was off)
   - Dual zone on, then off
   - Front defrost on, then off; Rear defrost on, then off
   - Fan: tap bar 2, then bar 4
   - Air direction: tap twice
   - Driver +, then −; Passenger +, then −
   - Driver seat heat: tap bar 1, then tap it again (off)
   - Power off, then on
4. **AC pop-up** (done 2026-12-16/17). Decoded and built into H6 Dash (PopupGuard); the
   check is under "A/C popup" further down. Do NOT use `tools/car.sh popuptest`.
5. **Short drive** (you, 5 to 10 minutes). Before setting off, on the flattest ground you can
   find: Trail tab, **Set level here**. Then:
   - one pull from a stop to 60 km/h or more
   - a few firm stops in a straight line (this teaches the app which way is forward)
   - some steady driving; glance at the Drive tab's speed against the cluster
   - stop once nose-up on a slope (a driveway) and once with one side higher (a kerb):
     the Trail tab should show nose up and the high side, roughly right in size
6. **Collect** (Mac, 2 minutes): `tools/car.sh status` until the full dump says done, then
   `tools/car.sh pull`, `tools/car.sh stop`, `tools/car.sh report`, `tools/find_popup.sh <session>`.

If anything goes wrong: `tools/car.sh rollback` puts back the H6 Dash that was installed
before the session. Controls can be turned off on the Climate tab at any time.

## What the session answers
- Which climate calls the car really takes (the report's Controls table).
- Whether the speed is right: car speed against GPS, and whether the display-speed property
  (291504648) is the cluster's figure.
- Whether tilt is right now, and if not why: the drive log has raw sensor values, the
  report has tilt while stopped, `pull` saves the sensor list.
- Whether the torque split ever becomes available, and the drive mode states.
- How much of the car's log H6 Dash now makes (was 28%).
- Which window the AC pop-up is, which app makes it, and whether switching off the climate
  screen stops it.

## Next visit: check the 2026-12-17 build (e35afae)
- Install H6Dash.apk (already signed). Engine running, then drive.
- Vehicle tab: "Service due in 14 146 km" (or near it); themes listed; Engineer Mode opens.
- Theme: controls on, pick Sand, wait up to 45 s; head unit and cluster both change. Switch back to Orange.
- Drive tab: fuel card shows litres without the dongle; Gearbox row fills with EST. Compare with Car Scanner or the cluster if it shows one.
- ESP: Traction off, then All on (All off needs two taps). Check the dash ESP light matches.
- After the drive: `adb logcat -d | grep "vendor raw"` to get the gearbox / oil / torque bytes and confirm their scaling.
- Expert Mode: press the console's Expert key, Confirm the car's warning. Drive panel should say "Expert Mode on" and list the three presets as saved in the car. Tap a preset: drive mode, steering and ESP change, and the car's Expert Mode screen shows the same preset picked. ESP buttons only work while Expert Mode is on. "Edit presets in car" opens the car's screen.
- A/C popup: open H6 Dash, press a physical A/C button. The car's climate screen should NOT appear. Then go to the home screen and press it again: the car behaves as before. `adb logcat -s H6Dash | grep "popup guard"` shows on/off with the value it put back.

## Next visit: Cabin tab and projection switches (2026-12-17 build)
- Cabin tab (last tab): windows read Closed, tailgate "closed", doors locked/unlocked match the car. Sunroof/sunshade text: note what the car shows for closed, tilted, half and open (the read codes are a guess: 101/0 closed, 100 open, 102 vent).
- Controls on. Each window Open then Close: is the name right? The car's library calls 321 "driver" and 323 "rear left"; on this right-hand-drive car they may be swapped. If so, swap WIN_NAMES.
- Sunroof Tilt, Open, Stop, Close; sunshade Open, Close. Check the car's own anti-pinch still stops the glass on an obstacle (a soft object, gently).
- Open all (two taps), then Close all (two taps): four windows and the roof. Try once while driving slowly.
- Comfort: HUD off/on, height and brightness steps; phone charger; ambient and dynamic ambient. `adb logcat -s H6Dash | grep control:` shows each confirmed or not.
- Warning lights: with ignition on before starting, the cluster's bulb check may light several; the Cabin list and the header chip should follow. Note whether "Electric handbrake" lights whenever the handbrake is on (then it's a status light: set TELLTALE_LEVEL[8] to 0).
- Vehicle tab: Wireless CarPlay on, Android Auto on; switch the car off and on, then try a phone. Turn them back off if they don't work (needs the same restart).
- Temperatures (Cabin tab, Comfort card): the "Sources" line shows the car's sensor value, the engine ECU's (needs the dongle) and the standard property. Note each against the cluster's outside figure, parked and after 10 minutes of driving. The one that matches the cluster wins; tell Claude if it isn't "car".
- Inside temperature: not sent to the head unit, and the A/C module (0x763) doesn't answer the dongle. Options in the 2026-12-17 notes: a BLE thermometer, or an adapter that reaches the other CAN pins.

## Next visit: Test tab (last tab)
Every function in the head unit's library with live values and the car's own value names (285 rows; 150 can be sent).
Writes need Controls ON plus Test writes ON (off at every app start), a second tap within 5 s, and the car parked (windows/roof any time).
- First, with writes off: scroll every group and note values that look wrong or unnamed. "Showing: on this car" hides what the car reports as not fitted; check that list matches the car (no massage, no diff locks, no side steps).
- Then try harmless ones parked, reading the car's own Settings screen after each: dome lamp delay (17), follow-me-home (19), welcome lamp (18), HUD elements (133-136), tyre pressure unit (184), screen brightness (242-245), speed lock (49), unlock mode (48).
- Windows with the new values: 4 = 5 % up, 5 = 5 % down, 6 = one-third open (driver window first, hand clear).
- Sunroof 325 at 50: does it stop half open? The parked dump read 90 with the roof shut, so note what 325 reads when closed, tilted and open.
- Climate rows send the value directly (setHvacFunctionValue), not the button press the Climate tab uses: note which ones take.
- Head-unit switches: Torque display switch (def_torque_display_enable), Axle torque display; see if the launcher's torque widget changes.
- Send Claude the log lines tagged "control:" afterwards.
- The cluster shows head-unit settings, so use it to confirm Test tab writes: cluster brightness (243), tyre pressure/temperature units (184/185), day/night mode (241), and the lighting display items (37-42). Note which ones the cluster changes for.
- Outside temperature: the cluster's figure is the reference. No app on the head unit shows outside temperature, and the cluster's own outside value (function 1809) and every other cluster function (1790-1819) read empty in the dump. So the head unit only has its own copy (Cabin tab "Sources" line). Note the cluster figure next to each source, parked and after driving.

## Next visit: all signals, recording, automations
- Test tab now also lists every vendor signal the car publishes (~924, read-only), grouped. Use Mark values, do one thing on the car (lights, a door, a button), then Changed only: whatever moved is that thing's signal. Note what you find.
- Record a drive: Test tab, "Record all signals", with the OBD dongle connected, ~15 minutes mixed driving (pull away hard once, some reversing, 4x4 lock if there is one). Pull the file from Android/data/com.haval.h6dash/files/signals/ (tools/car.sh pull does it). This decodes the gearbox (DCT3/5/7), AWD coupling (HALDEX1), ABS and engine frames.
- Automations (Vehicle tab, "Automatic, once a drive"): turn on Remember drive mode, pick Sport, switch off, start again: does Sport come back? Same for Automatic heating (driver's seat only) with the temperature set above today's outside temperature.
- Check whether the head unit boots or only wakes at each start (adb logcat -b events | grep boot_progress, or the "auto service: watching the start (boot|screen on)" line). Either works; note which.

## Next visit: logbook, off-road tab, G-meter, start-up card (2026-12-17 build)
- Start-up card: start the engine with H6 Dash open (or open it within the first minutes while standing). "Ready to go" shows for 12 s; check fuel, outside temperature, service and tyres match the cluster. A tap closes it.
- Log tab: set the fuel price (R per litre). Drive somewhere and back with H6 Dash closed part of the way: both drives should still appear (the background service now keeps watching while the engine runs). Compare km with the trip meter. Tag one Business, press Export; tools/car.sh pull copies the CSV.
- Fill up once: a "Fill-ups" line should appear (a rise of 3 L or more while parked).
- Perf tab G-meter: brake firmly once from 60 km/h; the brake peak should read about 0.6-0.9 g. Turning needs GPS heading, so cornering values only show above 10 km/h.
- Off-road tab: Record track on a short loop; the arrow should point back to the start and the route draws in the box. Air-down: pick a preset and watch the four tyres; note how long the sensors take to update when parked.
- Tilt alarm: needs level set (Trail tab). On a known slope, check the amber warning appears 5° before the limit, and red with a beep at the limit. Try lowering the limits to test it on a gentle slope.
- Puncture watch learns from one cold reading per drive; after three drives over at least two days it starts comparing. Nothing to check yet except "Learning: n of 3".

## Next visit: wheel spin, actual gear, motion-sensor G-meter, fast recording (2026-12-17 evening build)
- tools/car.sh go installs it. Also pull the track from the drive home (tools/car.sh pull).
- Wheel positions: Off-road › Trail. Turn the wheel to full lock LEFT and creep forward: the two RIGHT-hand wheels turn faster. With the wheels pointing straight, lift nothing; just check no wheel shows SPIN while driving normally. If Trail ever marks the wrong corner, note which, and swap the abs1/abs2 or left/right order in Car.readDriveline.
- Gear: Drive tab speed dial shows D1…D7 while driving in D. Check against the cluster if it shows the gear.
- G-meter: Drive › Performance subtitle should say "head unit motion sensor". Brake firmly from 60 km/h: peak about 0.6–0.9 g. Steady 50 km/h cruise: close to 0.
- Fast recording: Data › Test bench › "Fast drivetrain recording", 10 minutes of mixed driving with a few hard pull-aways from a stop and one tight turn on gravel if possible. This decodes the AWD coupling (haldex1) and the airbag module's accelerometer (abm2).

## Learned on 2026-12-17 (late session)
- Steering wheel angle: vendor prop 0x2170389a, bytes 0-1 little-endian in 0.1°, byte 2 the side (0 left, 1 right), about 465° at lock. Shown on Off-road › Trail; read "straight" on the car.
- No gearbox temperature on this car: dct3 is shift/clutch data, dct7 is zeros, the TCU (7E1) answers NO DATA to 22 D126 / 6A0A / 6934, and the Aptiv "gearbox oil" getter is the RE300 hybrid's.
- 12 V battery from the car: function 225 charge %, 226 health %, 227 volts x 10 (12.3 V, 78 % on the car).
- Media volume = car-audio group 0 (0-39), through aptiv.support.car.AptivCarAudio VG_MEDIA. The car's volume popup is skipped while Settings.System def_audio_focused_hmi = 1 (H6 Dash sets it for 1.5 s and puts it back).
- HUD brightness is function 131 (1-9).
- Expert Mode: function 210 (1 on, 0 off) is what the car's own notice sends; 211 reads 6 in 4L, where the car refuses it. H6 Dash switches it on before a preset or ESP choice (driver's yes, no notice), never in 4L.
- Fuel used at idle: the tank level moves in whole litres, so trips now add up the engine's fuel flow (estimated from load and rpm, the car has no MAF) when the dongle is live.

## Next visit: the 2026-12-18 build
- Header: VOL − / + changes the knob volume with no car popup. The ⊞ button opens CarPlay, Bluetooth audio, Radio, Phone, the 360 view and HUD brightness.
- Vehicle › Settings: Preset 1-3 and ESP with Expert Mode off should switch it on, then apply ("car confirmed"). Expert mode On / Off buttons on the same row.
- Trips › Fuel: after a fill-up, once parked, it asks for litres and price. Check range against the cluster.
- Vehicle › Health: open it with the engine running and the dongle live; all 12 health rows should fill within a minute.
- Header chips: "Warming up · oil N°" after a cold start; "Battery N V" only below 12.0 V with the engine off.

## Next visit: road watch, trail log, hot-day air dump (2026-12-18 build)

Ambient light (2026-12-19, Comfort › Cabin): Ambient pill on/off; Brightness −/+ (1..10); seven colour swatches.
- Note whether on/off and brightness change the light, and whether the header says CAR CONFIRMED.
- Colours: this car reports one fixed colour, so a swatch will likely say NOT CONFIRMED and the light stay red. Say if any colour does change.

Decoded car messages in use (2026-12-18; check each against reality):
- Drive › Performance › PEDALS card: BRAKE bar fills when you press the brake; PEDAL % follows the accelerator (0 at rest, ~100 floored); TORQUE ≈Nm rises with throttle, near 0 idling (scale is an estimate: note the figure at full throttle).
- Handbrake: drive off with it on (slowly, > 8 km/h) -> red "Handbrake is on" in the header + one beep.
- Brakes: "Front brakes ≈ °C" on the Pedals card climbs with each stop and cools while driving. A long pass descent on the brakes should reach 300 -> red "Brakes hot" header warning. Too early/late? say so.
- Gravel/sand with a wheel spinning on full throttle: Trail tab DRIVELINE may show red "TRACTION CONTROL −xx% POWER".
- Road watch snapshot CSVs now have brake, pedal_pct, torque_nm, handbrake columns.
- Test bench: run one signal recording to catch the CCO_* body frames (0x217038d3..d7) for decoding.

Comfort › Auto climate (new, 2026-12-18; each has a switch, all default on):
- Arrive cool: start above 28 °C -> A/C on, 16 °C, fan 6 for 2 min, then your temp/fan back (log "climate auto:"). Change temp or fan during the 2 min: it must leave yours.
- Tunnels: GPS lost > 4 s above 30 km/h -> recirculate; fresh air 5 s after the fix returns. Try "Save this spot" and drive past it.
- Dust: gravel (Road watch rough) -> recirculate; fresh air after a minute of tar. Switch to fresh air yourself while it holds: it must leave it.
- Sunshade: sun over 50° and 28 °C+ -> sunshade closes once a drive, a minute after the start. Reopen: stays open.
- Restyle + animations: values glide, tabs slide, taps ripple, popups pop in. All data / Test bench / Logbook in one card with columns.

Tabs reorganised (2026-12-18), check each sits right:
- Trips › Trips: trip meters + latest drives only. Trips › Fuel: range | fuel costs (week, month, per km, L/100 bars) | fill-ups. Trips › Logbook: drives, totals, export.
- Vehicle › Service (new): service countdown, odometer, 12 V health, four tyres, puncture watch + "Tyres set".
- Vehicle › Settings: Automatic card full height (no service card). Vehicle › Health: "Read fault codes" button on the engine card (needs the dongle, parked).
- Off-road › Air down & track: TILT SENSOR card (Set level, Invert pitch/roll, Swap) instead of the puncture watch. Off-road › Trail: DAYLIGHT card instead of the puncture watch.
- Comfort › Cabin: no Outside/Inside rows (Climate has them). Data › All data: no tilt or fault-code buttons.
- Drive › Road watch / Off-road › Trail log: drive with the logcat running and note the "road: rms=… peak=…" lines on smooth tar, on gravel and over a known pothole or speed bump. The limits (RoadWatch: rough above 0.9, pothole 4.0, big jolt 9.0 m/s²) are first guesses from a sensor that followed the car's push poorly; tune them from those lines.
- Drive › Road watch, pothole memory: hit a known pothole once at 40+ km/h on a smooth road; drive the same way again: "Pothole ahead" should show about 250 m before, with a beep.
- Gravel: after 20 s of rough road in NORMAL/ECO/SPORT the header suggests OFFROAD (a tap switches); Off-road › Trail log's Way back to tar and Surface cards should then point to where the tar ended.
- Snapshot (Drive › Road watch): one firm stop from 60 km/h (over 0.55 g) should add a "Hard brake" line; tools/car.sh pull copies events/*.csv.
- Trail log run: Record track or pick OFFROAD: the run card fills (distance, climb, pitch/roll, wheel spin). Daylight shows sunset and time left.
- Air down & track: "Back: my path" makes the arrow follow the recorded route back instead of a straight line.
- Hot-day air dump: start the car above 30 °C outside with the sunroof closed and the car parked: it tilts, then closes after a minute (or at 30 km/h). Switch: Vehicle › Settings › Automatic.
- Health: "Short trips, last 7 days" row; five or more short drives and no 20-minute drive puts a line on the start-up card.
