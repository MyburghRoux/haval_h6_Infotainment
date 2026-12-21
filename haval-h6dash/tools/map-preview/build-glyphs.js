// Turns H6 Dash's own Barlow fonts into the glyph files the map engine draws labels with
// (glyphs/<font>/<start>-<end>.pbf). Latin, Latin extended and punctuation are enough for the
// Western Cape (Afrikaans and English names).
//   node build-glyphs.js
const fs = require('fs');
const path = require('path');
const fontnik = require('fontnik');

const FONTS = path.join(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'fonts');
const OUT = path.join(__dirname, 'glyphs');
const STACKS = {
  'Barlow-Medium': 'Barlow-Medium.ttf',
  'Barlow-SemiBold': 'Barlow-SemiBold.ttf',
  'BarlowCondensed-SemiBold': 'BarlowCondensed-SemiBold.ttf',
};
const LAST = 8447;   // up to the end of General Punctuation (· – ’ …)

(async () => {
  for (const [name, file] of Object.entries(STACKS)) {
    const font = fs.readFileSync(path.join(FONTS, file));
    const dir = path.join(OUT, name);
    fs.mkdirSync(dir, { recursive: true });
    for (let start = 0; start <= LAST; start += 256) {
      const end = start + 255;
      const pbf = await new Promise((ok, fail) =>
        fontnik.range({ font, start, end }, (err, data) => (err ? fail(err) : ok(data))));
      fs.writeFileSync(path.join(dir, `${start}-${end}.pbf`), pbf);
    }
    console.log('glyphs:', name);
  }
})();
