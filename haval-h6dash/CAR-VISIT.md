# Next car visit (about 20 minutes)

Everything on the Mac side is one script, `tools/car.sh`. It installs H6 Dash and reads; it
changes no setting on the car. Sessions are saved in `../car-logs/` (kept out of git, since the
logs hold GPS positions).

## To do next visit
- [ ] **Full head unit dump**: `/system`, `/vendor`, `/product` as tar files, plus partitions,
      mounts and properties (`tools/car.sh fulldump`, started by `go`). Several GB over the
      hotspot, so it runs in the background through the whole visit; check
      `../recon/dump-<date>/full/progress.txt` says `done` before leaving the car.
      Local only, not in git (GWM's code).
- [ ] Install the update (speed fix, log fixes, climate controls, drive log).
- [ ] Test every climate control (step 3).
- [ ] Catch the AC pop-up (step 4) and find what makes it.
- [ ] Short drive to check speed against GPS and the cluster (step 5).
- [ ] Tilt: was wrong at a standstill on the first drive (old maths assumed the sensor
      lines up with the screen). New maths is mounting-proof; check it (step 5).

## Before leaving
- `tools/car.sh check`: the APK is signed with the platform key, the last test run passed,
  and no code changed after the APK was built.

## At the car
1. **Connect** (you): engine running, phone hotspot on, Mac and head unit both on it. If the
   head unit was switched off since last time, turn root ADB back on in Engineering Mode.
2. **Install and record** (Mac, 1 minute): `tools/car.sh go` finds the unit, backs up the
   installed H6 Dash, installs the new one, launches it, starts recording the car's log, and
   starts copying every GWM/Aptiv app off the unit in the background (to `../recon/dump-<date>/`,
   kept out of git), plus the full head unit dump, so later research doesn't need the car.
3. **Climate controls** (you, 5 minutes). Climate tab, tap **Controls OFF** to turn them on.
   Tap each, wait for the line above the buttons (green = the car confirmed, amber = sent but
   no change, red = not sent), and note whether the car's own AC pop-up appears:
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
4. **AC pop-up** (Mac + you, 1 minute): `tools/car.sh popup`, then within 10 seconds press a
   physical AC button (fan up). Run it once more and turn the temperature knob.
   If the pop-up turns out to be the car's climate screen (`com.gwmv3.vehicle/.screen.hvac.HvacActivity`),
   and only once you say yes: `tools/car.sh popuptest yes` switches that one screen off, captures
   again while you press the AC button, then switches it back on and checks. This is the trick
   a Coffee OS project (bobaoapae/haval-app-tool-multimidia) found: physical buttons still
   work, the pop-up just fails to open. If it works, H6 Dash can do it only while it's open.
5. **Short drive** (you, 5 to 10 minutes). Before setting off, on the flattest ground you can
   find: Trail tab, **Set level here**. Then one pull from a stop to 60 km/h or more, a few
   firm stops in a straight line (this teaches the app which way is forward), and some
   steady driving. Stop once nose-up on a slope (a driveway) and once with one side higher
   (a kerb): the Trail tab should show nose up and the high side, roughly right in size. Glance at the Drive tab's speed against the cluster, and the Perf tab.
   The app records a line a second on the head unit for checking afterwards.
6. **Collect** (Mac, 2 minutes): `tools/car.sh pull`, `tools/car.sh stop`,
   `tools/car.sh report`, then `tools/find_popup.sh` on the copied system apps.

If anything goes wrong: `tools/car.sh rollback` puts back the H6 Dash that was installed
before the session. Controls can be turned off on the Climate tab at any time.

## What the session answers
- Which climate calls the car really takes (the report's Controls table).
- Whether the speed is right: car speed against GPS over the drive, and whether the
  display-speed property (291504648) is the cluster's figure.
- Whether the torque split ever becomes available, and the drive mode states.
- How much of the car's log H6 Dash now makes (was 28%).
- Which window the AC pop-up is, and which car app makes it (popup captures plus the
  decompiled system UI and launcher).
