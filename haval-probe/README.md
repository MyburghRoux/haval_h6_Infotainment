# haval-probe — Step 1 (read-only vehicle probe)

A tiny, dependency-free Android app that runs **on the head unit** and reads
vehicle data four ways, reporting exactly what works. It writes nothing and
changes nothing — it's the safe first real test of the Tier-0 path from
[`../HACKS.md`](../HACKS.md).

```
./deploy.sh 192.168.40.193     # build → platform-sign → install → launch → logcat
```

See **[DEPLOY.md](DEPLOY.md)** for the full procedure and how to read the output,
and **[keys/README.md](keys/README.md)** for the platform signing key.

## What it reads
- **A** `SystemProperties` — VIN, build fingerprint, `aptiv.*` identity (always works)
- **B** `Settings.System` — the decoded `def_vehicle_*` / `android.car.*` keys
- **C** `CarPropertyManager` — lists configs, reads recon IDs incl. HVAC `358614274` (areas 49/68)
- **D** `AptivConfigurationManager` — the `getConfig*` provisioning getters

## Design notes
- **No AndroidX / no deps** and **all car APIs via reflection** — so it builds on
  any toolchain and resolves classes on-device (API 28 / arm64), instead of
  needing the head unit's framework jars at compile time.
- `sharedUserId="android.uid.system"` + platform test-key signing (done in
  `deploy.sh` with `apksigner`) is what grants the system identity. The report's
  `uid=` line tells you whether that worked.
- Fully defensive: every section is try/caught, so a denial in C/D still leaves
  A/B output intact.

## Not included
`gradlew` (run `gradle wrapper` once or open in Android Studio) and the signing
keys (git-ignored — see `keys/README.md`).
