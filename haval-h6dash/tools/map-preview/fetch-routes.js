// Dummy drives for the map previewer: real Western Cape roads, so the simulated GPS stays on them.
// Asks the public OSRM demo router once for each and saves routes.json (geometry and the speed the
// router expects on each piece). Only these fixed demo points are sent.
//   node fetch-routes.js
const fs = require('fs');
const path = require('path');

const DRIVES = [
  { name: 'City: Cape Town to Camps Bay', pts: [[18.4232, -33.9206], [18.3830, -33.9150], [18.3772, -33.9500]] },
  { name: "Chapman's Peak Drive", pts: [[18.3560, -34.0420], [18.3820, -34.1010]] },
  { name: 'N1: Century City to Paarl', pts: [[18.5100, -33.8900], [18.9660, -33.7340]] },
  { name: 'Franschhoek Pass', pts: [[19.1200, -33.9110], [19.2950, -33.9900]] },
  { name: 'Cederberg gravel: Clanwilliam to Algeria', pts: [[18.8850, -32.1790], [19.0560, -32.3720]] },
];

(async () => {
  const out = [];
  for (const d of DRIVES) {
    const coords = d.pts.map(p => p.join(',')).join(';');
    const url = `https://router.project-osrm.org/route/v1/driving/${coords}?overview=full&geometries=geojson&annotations=speed`;
    const res = await fetch(url, { headers: { 'User-Agent': 'map-preview-dev' } });
    const j = await res.json();
    if (j.code !== 'Ok') throw new Error(d.name + ': ' + j.code);
    const r = j.routes[0];
    const speeds = r.legs.flatMap(l => l.annotation.speed);   // m/s, one per piece between points
    out.push({ name: d.name, km: +(r.distance / 1000).toFixed(1), coords: r.geometry.coordinates, speeds });
    console.log(d.name, (r.distance / 1000).toFixed(1) + ' km', r.geometry.coordinates.length + ' points');
    await new Promise(ok => setTimeout(ok, 1100));   // the demo server asks for at most one request a second
  }
  fs.writeFileSync(path.join(__dirname, 'routes.json'), JSON.stringify(out));
})();
