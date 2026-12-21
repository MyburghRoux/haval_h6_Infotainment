// H6 Dash's map style, day and night, in the app's own palette (Pal.java) and fonts (Barlow).
// The same style JSON is meant to go to the car with MapLibre Native, so keep it plain style spec.
// Data: Protomaps basemap v4 layers (earth, water, landuse, landcover, roads, buildings, boundaries,
// places, pois), from OpenStreetMap: the "© OpenStreetMap" credit must stay on the map.

export const PAL = {
  day: {
    water: '#C9D3D6', waterLine: '#AEBBC0', waterText: '#56646B',
    land: '#F1EADB',                 // Pal.INSET
    park: '#DCE5CF', nature: '#E3E6D2', scrub: '#E9E5D2', farm: '#EEE6D3', sand: '#F3E8C9',
    urban: '#EAE2D1',                // Pal.CARD2
    industrial: '#E6DCCB', building: '#E2D9C6', buildingEdge: '#D3CAB7',
    roadCase: '#D3C7B0', road: '#FFFFFF', minor: '#FBF7EE',
    highway: '#F2C9CE', highwayCase: '#B00E26',   // Pal.GLOW and the paint's red
    major: '#FFFFFF', majorCase: '#BFB29A',
    track: '#B26A00',                // Pal.WARN: gravel and 4x4 tracks
    rail: '#B9B09C', boundary: '#857D6C',
    text: '#141416', textDim: '#4E535A', halo: '#F1EADB',
    fuel: '#B00E26', trail: '#B00E26',
    pothole: '#B26A00', potholeAhead: '#C43D1C',   // Pal.WARN, and Pal.RED for the one coming up
  },
  night: {
    water: '#0B1013', waterLine: '#141B1F', waterText: '#80868C',
    land: '#0F0F11',
    park: '#101712', nature: '#101411', scrub: '#121310', farm: '#121211', sand: '#16150F',
    urban: '#131315',
    industrial: '#141416', building: '#18191C', buildingEdge: '#222327',   // Pal.BODY1
    roadCase: '#050506', road: '#3A3A40', minor: '#34343A',
    highway: '#6E1A26', highwayCase: '#2A0A10',   // Pal.AMB_LO
    major: '#55555D', majorCase: '#050506',
    track: '#E0952F',
    rail: '#2E3034', boundary: '#62666C',
    text: '#D9D2C3', textDim: '#9EA3A9', halo: '#0F0F11',
    fuel: '#C81F33', trail: '#E85A66',
    pothole: '#E0952F', potholeAhead: '#E8502F',
  },
};

const name = ['coalesce', ['get', 'name:en'], ['get', 'name']];
const zw = (pairs) => ['interpolate', ['exponential', 1.6], ['zoom'], ...pairs];
const kind = (k) => ['==', ['get', 'kind'], k];
const detail = (d) => ['==', ['get', 'kind_detail'], d];
const isTrack = detail('track');   // gravel farm roads and 4x4 tracks; footpaths and sidewalks are not
const isFoot = ['all', kind('path'), ['!', isTrack]];

export function h6Style(theme, tilesUrl, glyphsUrl = location.origin + '/glyphs/{fontstack}/{range}.pbf') {
  const c = PAL[theme] || PAL.day;
  const fill = (id, filter, color, minzoom = 0, extra = {}) => ({
    id, type: 'fill', source: 'wc', 'source-layer': extra.layer || 'landuse', minzoom, filter,
    paint: { 'fill-color': color, ...(extra.paint || {}) },
  });
  const road = (id, filter, caseColor, color, widths, minzoom = 0, dash) => [
    {
      id: id + '-case', type: 'line', source: 'wc', 'source-layer': 'roads', minzoom, filter,
      layout: { 'line-cap': 'round', 'line-join': 'round' },
      paint: { 'line-color': caseColor, 'line-width': zw(widths.map((w, i) => (i % 2 ? w + 2.5 : w))) },
    },
    {
      id, type: 'line', source: 'wc', 'source-layer': 'roads', minzoom, filter,
      layout: { 'line-cap': dash ? 'butt' : 'round', 'line-join': 'round' },
      paint: { 'line-color': color, 'line-width': zw(widths), ...(dash ? { 'line-dasharray': dash } : {}) },
    },
  ];
  return {
    version: 8,
    name: 'H6 Dash ' + theme,
    glyphs: glyphsUrl,
    sources: {
      wc: { type: 'vector', url: tilesUrl, attribution: '© OpenStreetMap contributors' },
      trail: { type: 'geojson', data: { type: 'FeatureCollection', features: [] } },
      // Road watch's saved potholes: points with hits (times jolted) and ahead (1 = the one being warned about)
      potholes: { type: 'geojson', data: { type: 'FeatureCollection', features: [] } },
    },
    layers: [
      { id: 'water-bg', type: 'background', paint: { 'background-color': c.water } },
      { id: 'earth', type: 'fill', source: 'wc', 'source-layer': 'earth', paint: { 'fill-color': c.land } },
      // ground cover first, then what people made
      fill('landcover-scrub', ['in', ['get', 'kind'], ['literal', ['scrub', 'grassland', 'barren']]], c.scrub, 0, { layer: 'landcover' }),
      fill('landcover-forest', kind('forest'), c.nature, 0, { layer: 'landcover' }),
      fill('landcover-farm', kind('farmland'), c.farm, 0, { layer: 'landcover' }),
      fill('landuse-farm', ['in', ['get', 'kind'], ['literal', ['farmland', 'orchard', 'vineyard', 'farmyard']]], c.farm, 9),
      fill('landuse-urban', ['in', ['get', 'kind'], ['literal', ['residential', 'neighbourhood', 'commercial', 'retail']]], c.urban, 9),
      fill('landuse-industrial', ['in', ['get', 'kind'], ['literal', ['industrial', 'railway', 'aerodrome', 'military']]], c.industrial, 9),
      fill('landuse-nature', ['in', ['get', 'kind'], ['literal', ['national_park', 'nature_reserve', 'protected_area', 'forest', 'wood']]], c.nature, 0),
      fill('landuse-park', ['in', ['get', 'kind'], ['literal', ['park', 'garden', 'golf_course', 'cemetery', 'pitch', 'playground']]], c.park, 10),
      fill('landuse-sand', ['in', ['get', 'kind'], ['literal', ['beach', 'sand']]], c.sand, 10),
      { id: 'water', type: 'fill', source: 'wc', 'source-layer': 'water', filter: ['==', ['geometry-type'], 'Polygon'], paint: { 'fill-color': c.water } },
      { id: 'water-line', type: 'line', source: 'wc', 'source-layer': 'water', minzoom: 10, filter: ['==', ['geometry-type'], 'LineString'],
        paint: { 'line-color': c.waterLine, 'line-width': zw([10, 0.6, 16, 3]) } },
      { id: 'buildings', type: 'fill', source: 'wc', 'source-layer': 'buildings', minzoom: 14,
        paint: { 'fill-color': c.building, 'fill-outline-color': c.buildingEdge } },
      { id: 'boundary', type: 'line', source: 'wc', 'source-layer': 'boundaries', filter: ['<=', ['to-number', ['get', 'kind_detail'], 99], 4],
        paint: { 'line-color': c.boundary, 'line-width': 1.2, 'line-dasharray': [4, 3] } },
      { id: 'rail', type: 'line', source: 'wc', 'source-layer': 'roads', minzoom: 11, filter: kind('rail'),
        paint: { 'line-color': c.rail, 'line-width': zw([11, 0.8, 16, 2.5]), 'line-dasharray': [3, 2] } },
      // roads, least important underneath; gravel and 4x4 tracks dashed in amber
      { id: 'road-path', type: 'line', source: 'wc', 'source-layer': 'roads', minzoom: 16, filter: isFoot,
        paint: { 'line-color': c.roadCase, 'line-width': 1, 'line-dasharray': [2, 2] } },
      ...road('road-track', isTrack, c.land, c.track, [11, 0.6, 14, 1.6, 18, 5], 11, [2.5, 1.5]),
      ...road('road-minor', ['all', kind('minor_road'), ['!', isTrack]], c.roadCase, c.minor, [12, 0.5, 14, 2.5, 18, 16], 12),
      ...road('road-major', kind('major_road'), c.majorCase, c.major, [7, 0.6, 10, 1.6, 14, 5, 18, 26], 7),
      ...road('road-highway', kind('highway'), c.highwayCase, c.highway, [5, 0.8, 10, 2.4, 14, 7, 18, 32], 5),
      // the drive so far (the trail H6 Dash records)
      { id: 'trail', type: 'line', source: 'trail', layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: { 'line-color': c.trail, 'line-width': zw([8, 2.5, 14, 5, 18, 9]), 'line-opacity': 0.85 } },
      // potholes: amber dots, bigger for ones hit more often; the one coming up is red with a glow
      { id: 'pothole-glow', type: 'circle', source: 'potholes', filter: ['==', ['get', 'ahead'], 1],
        paint: { 'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 12, 16, 26], 'circle-color': c.potholeAhead, 'circle-opacity': 0.22 } },
      { id: 'pothole', type: 'circle', source: 'potholes', minzoom: 10,
        paint: { 'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, ['case', ['==', ['get', 'ahead'], 1], 5, 2.5], 16,
                   ['case', ['==', ['get', 'ahead'], 1], 12, ['min', 11, ['+', 6, ['get', 'hits']]]]],
                 'circle-color': ['case', ['==', ['get', 'ahead'], 1], c.potholeAhead, c.pothole],
                 'circle-stroke-color': c.halo, 'circle-stroke-width': ['interpolate', ['linear'], ['zoom'], 10, 1, 16, 2.5] } },
      { id: 'pothole-hits', type: 'symbol', source: 'potholes', minzoom: 15, filter: ['>', ['get', 'hits'], 1],
        layout: { 'text-field': ['concat', '×', ['to-string', ['get', 'hits']]], 'text-font': ['BarlowCondensed-SemiBold'], 'text-size': 15,
                  'text-offset': [0, 1.25], 'text-anchor': 'top', 'text-allow-overlap': true },
        paint: { 'text-color': c.pothole, 'text-halo-color': c.halo, 'text-halo-width': 2 } },
      // labels
      { id: 'water-name', type: 'symbol', source: 'wc', 'source-layer': 'water', minzoom: 9,
        filter: ['all', ['==', ['geometry-type'], 'Polygon'], ['has', 'name']],
        layout: { 'text-field': name, 'text-font': ['Barlow-Medium'], 'text-size': 15, 'text-letter-spacing': 0.06 },
        paint: { 'text-color': c.waterText, 'text-halo-color': c.water, 'text-halo-width': 1.2 } },
      { id: 'road-name', type: 'symbol', source: 'wc', 'source-layer': 'roads', minzoom: 13,
        filter: ['all', ['has', 'name'], ['in', ['get', 'kind'], ['literal', ['highway', 'major_road', 'minor_road', 'path']]]],
        layout: { 'symbol-placement': 'line', 'text-field': name, 'text-font': ['Barlow-Medium'],
          'text-size': ['interpolate', ['linear'], ['zoom'], 13, 14, 17, 17], 'text-max-angle': 30, 'symbol-spacing': 320 },
        paint: { 'text-color': c.textDim, 'text-halo-color': c.halo, 'text-halo-width': 2 } },
      { id: 'road-ref', type: 'symbol', source: 'wc', 'source-layer': 'roads', minzoom: 8,
        filter: ['all', ['has', 'ref'], ['in', ['get', 'kind'], ['literal', ['highway', 'major_road']]]],
        layout: { 'symbol-placement': 'line', 'text-field': ['get', 'ref'], 'text-font': ['BarlowCondensed-SemiBold'],
          'text-size': 15, 'text-rotation-alignment': 'viewport', 'symbol-spacing': 500 },
        paint: { 'text-color': c.text, 'text-halo-color': c.highway, 'text-halo-width': 3 } },
      { id: 'fuel', type: 'circle', source: 'wc', 'source-layer': 'pois', minzoom: 12, filter: kind('fuel'),
        paint: { 'circle-radius': 6, 'circle-color': c.fuel, 'circle-stroke-color': c.halo, 'circle-stroke-width': 2 } },
      { id: 'fuel-name', type: 'symbol', source: 'wc', 'source-layer': 'pois', minzoom: 14, filter: kind('fuel'),
        layout: { 'text-field': name, 'text-font': ['Barlow-Medium'], 'text-size': 14, 'text-offset': [0, 1.1], 'text-anchor': 'top' },
        paint: { 'text-color': c.fuel, 'text-halo-color': c.halo, 'text-halo-width': 2 } },
      { id: 'place-suburb', type: 'symbol', source: 'wc', 'source-layer': 'places', minzoom: 12,
        filter: ['in', ['get', 'kind'], ['literal', ['neighbourhood', 'macrohood']]],
        layout: { 'text-field': ['upcase', name], 'text-font': ['Barlow-Medium'], 'text-size': 13, 'text-letter-spacing': 0.14 },
        paint: { 'text-color': c.textDim, 'text-halo-color': c.halo, 'text-halo-width': 2 } },
      { id: 'place-town', type: 'symbol', source: 'wc', 'source-layer': 'places',
        filter: ['all', kind('locality'), ['!=', ['get', 'kind_detail'], 'city']],
        layout: { 'text-field': name, 'text-font': ['Barlow-SemiBold'],
          'text-size': ['interpolate', ['linear'], ['zoom'], 8, 14, 13, 19], 'symbol-sort-key': ['get', 'min_zoom'] },
        paint: { 'text-color': c.text, 'text-halo-color': c.halo, 'text-halo-width': 2 } },
      { id: 'place-city', type: 'symbol', source: 'wc', 'source-layer': 'places',
        filter: ['all', kind('locality'), detail('city')],
        layout: { 'text-field': ['upcase', name], 'text-font': ['Barlow-SemiBold'], 'text-letter-spacing': 0.12,
          'text-size': ['interpolate', ['linear'], ['zoom'], 6, 15, 12, 24] },
        paint: { 'text-color': c.text, 'text-halo-color': c.halo, 'text-halo-width': 2.5 } },
    ],
  };
}
