# Tests

Robolectric 4.14 tests that run the real app code at 1920x720 (mdpi) off the car.

| Test | What it checks |
|---|---|
| CameraTest | the Camera tab with two cameras present: list, open, switch, close and leave the tab |
| DecodeTest | the number decoders (setpoint in both channels, recirculation, airflow, vendor gear codes, fuel, tyres, barometer, gears, GPS NMEA, value rendering) and the speed unit check against GPS (8 agreeing seconds, kept across restarts, stale or slow GPS ignored) |
| TempTableTest | the set-temperature table built from the car's own converter: inverted correctly, and refused when it disagrees with 18 °C = step 4, runs backwards or is missing |
| WriteGuardTest | scans the app source: the three vendor setters appear only in AptivBridge, only Controls calls them, and there is no other setter, settings write or shell command anywhere; every method looked up by name is a read or one of those setters (was ReadOnlyTest) |
| ControlsTest | climate controls end to end on the fake car: off by default, allow-list refuses drive mode and out-of-range values, each tile sends the right call, a car that ignores a call is reported, swapped sides follow, demo mode sends nothing; features the car says aren't fitted (this H6: seat ventilation, wheel heat) are hidden and never sent; renders live-climate-controls.png and live-climate-controls-h6.png |
| DriveLogTest | the drive log writes a line a second with raw and scaled speed (409 raw = 23 km/h), the display-speed property and climate, has no position columns, and keeps at most 20 files |
| TiltTest | pitch and roll come out right for the screen layout, the car layout with no level set, a screen leaning back 25°, and an awkward mounting (70° turned, 25° leaning, 8° tipped) where forward is learned from a simulated drive with noise, hills and cornering; random pushes never set forward; level comes from the driving average |
| BackoffTest | a value the car keeps not having is left alone for a minute after 10 misses (the first drive's log errors), while crashed calls don't count |
| RenderTest | draws every tab (all eight) with demo data and with no car, into `renders/` |
| InteractionTest | taps every tab, button and list row, checks the wordmark opens the car's home screen, opens the assign dialogs, pauses, resumes and recreates; fails on any logged UI or poll error |
| LiveTest | a fake car service with Android 9's exact-type `getProperty(Class, id, area)` check plus fake Aptiv functions: checks every value reaches the screen (60 km/h, 20/21 °C, 45% front torque…), a value change shows on the next tick, reads stay around 25 a second, the service dropping out is handled, All data fills in when the service comes up after the page was opened, the drive mode can be named only while parked and the name shows on the Vehicle tab, only the Set level button zeroes the incline (gauge taps don't), the vendor gear call wins over the standard one, values the car marks unavailable are hidden, and a vendor service that stops answering for 15 s is reconnected; draws `live-*.png` and `live-tilt.png` |
| GuardTest | a crash on a background thread (a car read, the report writer) is logged and stays in that thread instead of closing the app; a crash on the screen thread still goes to Android's normal handler |
| TripTest | trip meters: distance from speed then odometer, drive time, fuel drops (refills and wobble ignored), economy only after 20 km and 2 L, This drive starting again with the ignition or after 30 minutes away, This tank on a fill-up while parked, Trip A only by hand, and all three kept across a restart |
| ThemeTest | night look: waits 3 s before going dark and 20 s before going light, a flicker restarts the wait, a lost flag keeps the look; black background with warnings still amber; every tab rendered at night (night-*.png) and view tabs rebuilt when the look changes; the clock tap opens Automatic / Day / Night, parked only |
| ObdTest | OBD backup with a fake ELM327: only set-up, mode 01 and the two fault-code reads (03 stored, 07 pending) can be sent (fault-code clearing and the rest refused); fault-code answers read on CAN (one or several modules, multi-frame) and older protocols, named in plain words; codes read once per tap, parked only, and shown on All data (live-obd-codes.png); engine load, throttle, airflow and fuel rate on the Perf tab (live-obd-perf.png), with the engine's own fuel rate winning over the airflow estimate; a stop part-way through a round leaves the dongle off; answers read with or without headers, several modules, NO DATA, SEARCHING; supported-PID lists respected; boost against the outside pressure; ignition off, unplugged and plugged back in; in the app, the dongle fills only what the car leaves empty (car oil 97 beats dongle 100) and All data says what it gives (live-obd*.png) |
| SprintTest | Perf tab: 0–60, 0–100 and 80–120 timed from 4 Hz speed readings (interpolated, checked against known curves), the running clock, runs dropped on a lift, a 3 s stall at a cruise, after 30 s, on a 2 s gap or a glitch, best and last kept across restarts; in the app, a simulated launch lands on the tab (live-perf.png, live-perf-timing.png), peaks follow, Reset best times is parked-only and asks first, Reset peaks works, demo numbers don't touch the real ones |
| PerfTest | software draw time per tab (about 4 to 9 ms a frame here; the car uses its GPU) |
| InsetsTest | if the car keeps its 80 px top bar and 100 px left rail, the dashboard and the All data views fit beside them; draws `insets-*.png` with the bars shaded red |
| StressTest | garbage from the car (Infinity, negatives, 0xFF, wrong types, empty arrays): every screen shows "—" instead of nonsense; draws `stress-*.png` |

The fake car service lives in `src/test/java/android/car` and `src/test/java/aptiv/support/car`. It is off for the other tests, so they still see "no car".

Setup, once:
- Put `android-all-28.jar` (Robolectric's `org.robolectric:android-all:9-robolectric-4913185-2`) here.
- Build the androidx.test stubs: `javac -cp android-all-28.jar -d cls $(find axstub-src -name '*.java') && jar cf axstub.jar -C cls .`
- The first `mvn test` needs internet to fetch Robolectric; after that `mvn -o test` works offline.

Run: `mvn test`. Output folder: `mvn test -Dout.dir=/some/folder`.
