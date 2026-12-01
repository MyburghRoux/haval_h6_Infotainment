# haval-monitor — native vehicle reader

A dependency-free native Android app that runs **on the head unit** and reads
**real** vehicle data straight from `CarPropertyManager` — no simulation, no
WebView. It's the grown-up version of `../haval-probe`: instead of a one-shot
dump it's a live, tabbed dashboard.

```
./deploy.sh 172.20.10.4     # build → platform-sign → clean install → launch → logcat
```

## Tabs
- **LIVE** — curated telemetry (speed, RPM, coolant, oil & outside temp, fuel,
  range, odometer, gear, ignition, parking brake, HVAC temp/fan…), polled every
  ~0.8 s. Only shows a card for a property that actually exists on this bus.
- **ALL PROPS** — every property on the vehicle bus (~984), each with its live
  value, AOSP name (where known) or raw `0x…` id, type and area ids. Searchable
  by name / id / type. **REFRESH** re-reads all values.
- **INFO** — identity (VIN, software, part #, build) and best-effort
  diagnostics via `CarDiagnosticManager`.

## Design
- **No AndroidX / no deps.** Plain `android.widget` views + reflection into
  `android.car` (same connect/read path the Step-1 probe verified on the car),
  so it builds on any toolchain and resolves car classes on-device.
- `sharedUserId="android.uid.system"` + platform test-key signing (in
  `deploy.sh`) is what grants the read permissions — Step 1 proved `uid=1000`
  and zero `SecurityException`, so a plain platform-signed app can read the bus
  without the priv-app/verity fork.
- **Read-only.** Nothing is written; verity untouched.

## Signing
Reuses `../haval-probe/keys/` automatically (same AOSP platform test-key). The
keys are git-ignored.

## Notes
- The curated LIVE ids are the standard AOSP `VehiclePropertyIds`; vendor
  (`SOME/IP`) props that aren't in the AOSP map still appear under ALL PROPS
  with their raw id — use that tab to discover and label them.
- ALL PROPS reads on open and on REFRESH (not continuously) to stay gentle on
  CarService; LIVE polls only its handful of cards.
