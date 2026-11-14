// Regenerates the bundled radar census (`app/src/main/assets/radars-es.tsv`).
//
// The census is OSM's `highway=speed_camera` nodes for the Spain bbox. The query is
// the same one RadarStore runs in background, so this file is exactly what the app
// downloads on launch — the app ships the data so a ride never needs Overpass.
//
// Usage:
//   curl -s -A "KoveNav/1.0 (radar census for KoveNav)" \
//        -H "Content-Type: application/x-www-form-urlencoded" \
//        --data-urlencode "data=[out:json][timeout:120];node[\"highway\"=\"speed_camera\"](36.0,-9.5,43.8,3.6);out;node[\"enforcement\"=\"max_speed\"](36.0,-9.5,43.8,3.6);out;" \
//        https://overpass-api.de/api/interpreter > dump.json
//   node tools/gen-radars.mjs dump.json app/src/main/assets/radars-es.tsv
//
// Overpass needs a User-Agent (it answers 406 without one). `node(w)` must NOT be
// used: it restricts to nodes that are members of a way, and speed cameras are
// stand-alone nodes, so the query would return 0 (that is the bug that made this app
// believe OSM has no radars in Spain).
//
// Columns: id | lat | lon | limit km/h | bearing deg | label
// (limit and bearing are blank when OSM does not tag them; label is note/description,
// the DGT style text Spanish mappers use: "F120 A-66 Km 13.4 DIR Gijon CL").

import { readFileSync, writeFileSync } from "fs";

const [inFile, outFile] = process.argv.slice(2);
if (!inFile || !outFile) {
  console.error("usage: node tools/gen-radars.mjs dump.json out.tsv");
  process.exit(1);
}

const dump = JSON.parse(readFileSync(inFile, "utf8"));
const base = dump.osm3s?.timestamp_osm_base ?? "";

const limitOf = (t) => {
  // `maxspeed` is the limit; `ref` is the limit on the urban cameras mapped as
  // `ref` only ("SEM MADI Valladolid … ref 51").
  const raw = (t.maxspeed ?? t.ref ?? "").toString();
  const n = parseInt(raw.replace(/[^\d]/g, ""), 10);
  return Number.isFinite(n) && n > 19 && n < 200 ? n : "";
};

const bearingOf = (t) => {
  const d = parseInt((t.direction ?? "").toString(), 10);
  return Number.isFinite(d) && d >= 0 && d < 360 ? d : "";
};

const labelOf = (t) =>
  (t.note ?? t.description ?? t.name ?? "")
    .replace(/\s+/g, " ")
    .replace(/\t/g, " ")
    .trim()
    .slice(0, 70);

const rows = dump.elements
  .filter((e) => e.type === "node" && e.lat != null && e.lon != null)
  .map((e) => {
    const t = e.tags ?? {};
    const isEnforcement = t.enforcement === "max_speed";
    const camType = t["camera:type"] ?? "";
    // `camera:direction` is a cardinal (`north`), `direction` is degrees.
    const cardinal = { n: 0, ne: 45, e: 90, se: 135, s: 180, sw: 225, w: 270, nw: 315 }[
      String(t["camera:direction"] ?? "").toLowerCase()
    ];
    return {
      id: e.id,
      lat: e.lat,
      lon: e.lon,
      limit: limitOf(t),
      bearing: bearingOf(t) === "" && cardinal != null ? cardinal : bearingOf(t),
      label: labelOf(t),
      fixed: camType === "fixed" || isEnforcement,
    };
  })
  .sort((a, b) => a.lat - b.lat || a.lon - b.lon);

const header = `# KoveNav radar census · OSM ${base} · ${rows.length} radares · ODbL (openstreetmap.org)`;
const body = rows.map((r) => [r.id, r.lat, r.lon, r.limit, r.bearing, r.label].join("\t"));
writeFileSync(outFile, [header, ...body].join("\n") + "\n");

const withLimit = rows.filter((r) => r.limit !== "").length;
const withBearing = rows.filter((r) => r.bearing !== "").length;
const withLabel = rows.filter((r) => r.label !== "").length;
console.log(
  `${rows.length} radares · límite ${withLimit} · rumbo ${withBearing} · etiqueta ${withLabel} · ` +
    `bbox lat ${rows[0].lat}..${rows[rows.length - 1].lat} · ${outFile}`,
);
