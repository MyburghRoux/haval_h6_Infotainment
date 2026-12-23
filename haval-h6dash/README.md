# H6 Dash: developer notes

The tour, features and install guide are in the **[main README](../README.md)**. This page is for
working on the app.

<img src="docs/screenshots/drive.png" alt="H6 Dash Drive page" width="100%">

## Build, sign, install

```bash
JAVA_HOME=<jdk17> ANDROID_HOME=<sdk> ./gradlew assembleRelease
zipalign -f -p 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
apksigner sign --key ../keys/platform.pk8 --cert ../keys/platform.x509.pem --out H6Dash.apk aligned.apk
adb -s <car-ip>:5555 install -r H6Dash.apk
adb -s <car-ip>:5555 shell am start -n com.haval.h6dash/.MainActivity --ei tab 18
```

The platform key files live in `../keys/` and are kept out of git. Bump `versionCode` and
`versionName` in both `app/build.gradle` and `AndroidManifest.xml`.

- `deploy.sh <car-ip> [--prebuilt]`: build (or use `H6Dash.apk`), install, launch, and check it
  installed as the system user (uid 1000).
- `tools/car.sh go`: a full car visit (find the unit, back up, install, record); see `CAR-VISIT.md`.
- `tools/release.sh`: publish `H6Dash.apk` as GitHub release `h6dash-<versionCode>` for the in-car
  updater. Run the tests first.

Launch options: `--ez demo true|false` (demo data), `--ei tab N` (open on a page).

## Tests

```bash
cd tools/render-test && mvn -o test -Dout.dir=/path/to/shots
```

151 tests, about 15 minutes; run one suite at a time (they share `target/`). `RenderTest` renders
every page as `demo-N`, `nocar-N`, `night-N`, `live-*` and `stress-*` PNGs; the screenshots in
`docs/screenshots/` come from `demo-N` and `night-N`. `WriteGuardTest` fails the build if anything
outside `Controls.java` writes to the car, a system setting or a shell.

## Pages

| Tab | Page | Section | | Tab | Page | Section |
|---|---|---|---|---|---|---|
| 18 | Home | Home | | 7 | Cabin | Comfort |
| 0 | Overview | Drive | | 17 | Auto climate | Comfort |
| 6 | Performance | Drive | | 19 | Sound | Comfort |
| 15 | Road watch | Drive | | 1 | Trips | Trips |
| 2 | Trail | Off-road | | 13 | Fuel | Trips |
| 8 | Air & track | Off-road | | 9 | Logbook | Trips |
| 14 | Trail log | Off-road | | 11, 12, 16 | Settings, Health, Service | Vehicle |
| 3 | Climate | Comfort | | 4, 5, 10 | Car, All data, Test | Vehicle |

## Code map

| Area | Files |
|---|---|
| Car link (read) | `CarBridge` (android.car), `AptivBridge` (vendor API), `CameraBridge`, `ThemeBridge`, `Car` (the snapshot all pages draw from), `Backoff` |
| Writes | `Controls` (the only allow-list), `PopupGuard` |
| Screen | `MainActivity`, `DashView` (header, rail, sections), `Draw`, `Pal`, `H6Dialog`, `*Page` |
| Background | `AutoService`, `Auto`, `ClimateAuto`, `ParkState`, `Logbook`, `TyreWatch`, `RoadWatch`, `TrailLog`, `TrackRecorder` |
| Extras | `Obd` / `Elm` (dongle, read-only), `CarSound` (the amplifier's tuning, sent through `Controls`), `SoundFx` (Android's effects), `PhoneShare`, `Updater`, `L` (logging gate), `DriveLog`, `SignalRecorder` |

More: [docs/TECHNICAL.md](docs/TECHNICAL.md) (where every value comes from), `RESEARCH.md`
(related projects), `concepts/` (the design concepts).
