# Car visit checklist (about 25 minutes)

The Mac side is one script, `tools/car.sh`; Claude runs it, you do the car side. It installs
H6 Dash and reads. The one exception is `popuptest`, which changes a setting on the car and
only runs after you say yes. Sessions go to `../car-logs/` and dumps to `../recon/dump-<date>/`,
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
4. **AC pop-up** (Mac + you, 2 minutes). `tools/car.sh popup`: on "press an AC button" press
   fan up on the dash. Once more with the temperature knob. The report lists the windows that
   appeared. If the pop-up is the car's climate screen (`com.gwmv3.vehicle/.screen.hvac.HvacActivity`)
   **and you say yes**: `tools/car.sh popuptest yes` switches that one screen off, captures
   again while you press the AC button, switches it back on, checks, and opens it once to
   prove it's back. Ctrl-C or an error also puts it back; `tools/car.sh popuptest restore`
   does it by hand. (Idea from bobaoapae/haval-app-tool-multimidia, a Coffee OS project:
   physical buttons still work, the pop-up just fails to open.)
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
- Automations (Vehicle tab, "Automatic, once a drive"): turn on Remember drive mode, pick Sport, switch off, start again: does Sport come back? Same for Automatic heating with the temperature set above today's outside temperature.
- Check whether the head unit boots or only wakes at each start (adb logcat -b events | grep boot_progress, or the "auto service: watching the start (boot|screen on)" line). Either works; note which.
