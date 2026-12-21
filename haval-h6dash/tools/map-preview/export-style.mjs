// Writes the map style for the app (day and night) and copies the glyphs into its assets:
// app/src/main/assets/map/. The app puts the map file's place in for {TILES}.
//   node export-style.mjs
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
globalThis.location = { origin: '' };   // style.js reads it for the previewer's default glyphs URL
const here = path.dirname(fileURLToPath(import.meta.url));
// style.js is a browser module; this folder's package.json isn't "type": "module", so load it as one by hand
const src = fs.readFileSync(path.join(here, 'style.js'), 'utf8');
const { h6Style } = await import('data:text/javascript,' + encodeURIComponent(src));
const out = path.join(here, '..', '..', 'app', 'src', 'main', 'assets', 'map');
fs.mkdirSync(out, { recursive: true });
for (const theme of ['day', 'night']) {
  const s = h6Style(theme, '{TILES}', 'asset://map/glyphs/{fontstack}/{range}.pbf');
  fs.writeFileSync(path.join(out, `style-${theme}.json`), JSON.stringify(s));
}
fs.cpSync(path.join(here, 'glyphs'), path.join(out, 'glyphs'), { recursive: true });
console.log('map style and glyphs ->', out);
