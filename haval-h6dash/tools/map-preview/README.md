# Map previewer

Try H6 Dash's map style on the laptop before it goes to the car: the Western Cape in the app's own
colours (day and night) and fonts, with a simulated car driving dummy routes.

```
npm install                 # once: MapLibre GL JS, pmtiles, fontnik (all BSD)
python3 server.py           # then open http://127.0.0.1:8765
```

- **Map data:** `../../../mapdata/western-cape.pmtiles` (gitignored, 120 MB). To make it again:
  `pmtiles extract https://build.protomaps.com/<yyyymmdd>.pmtiles western-cape.pmtiles --bbox=17.75,-34.88,24.15,-30.95 --maxzoom=15`
  (Protomaps basemap, from OpenStreetMap: "© OpenStreetMap contributors" must stay on the map).
- **Style:** `style.js`. Plain MapLibre style spec, so the same style can go to MapLibre Native in the app.
- **Labels:** `glyphs/`, made from the app's Barlow fonts by `node build-glyphs.js`.
- **Dummy drives:** `routes.json` (city, Chapman's Peak, N1, Franschhoek Pass, Cederberg gravel), made by
  `node fetch-routes.js` with the public OSRM demo router (OpenStreetMap data).
- **Screenshots without a browser:** `node shot.js out.png [wait ms] [js to run first]`.

Controls: drive, play/pause, speed ×1–30, scrub along the drive, day/night, Home card or full tab,
north up or heading up, GPS at 1 Hz (one fix a second, like the car), zoom (auto follows speed).
Drag the map to look around; Re-centre follows the car again.
Potholes: dummy ones along the drives, as Road watch saves them (spot, direction, times hit), drawn as amber
dots (bigger when hit more often, ×3 at close zoom). The one coming up (Road watch's own test: within 250 m,
ahead, on this side of the road, same direction) turns red with a glow, with a chip on the map and the
header banner, as in the app. The Potholes button hides them.
