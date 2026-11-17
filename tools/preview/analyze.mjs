// Scratch: analyse a photo/screenshot of the phone screen without "seeing" it.
// The characters are lightness; the numbers below are geometry (bands, blue/red ink).
import { createCanvas, loadImage } from "@napi-rs/canvas";
import fs from "fs";

const files = process.argv.slice(2);
for (const f of files) {
  const buf = fs.readFileSync(f);
  const img = await loadImage(buf);
  const W = img.width, H = img.height;
  console.log(`\n=== ${f.split("\\").pop()} ${W}x${H}`);
  const cv = createCanvas(W, H);
  const ctx = cv.getContext("2d");
  ctx.drawImage(img, 0, 0);
  const d = ctx.getImageData(0, 0, W, H).data;
  const idx = (x, y) => (y * W + x) * 4;
  const r = (x, y) => d[idx(x, y)], g = (x, y) => d[idx(x, y) + 1], b = (x, y) => d[idx(x, y) + 2];

  // --- 1) lightness map (structure, not detail) -------------------------------
  const cell = 20;
  const ramp = " .:-=+*#%@";
  for (let y = 0; y < H; y += cell) {
    let line = "";
    for (let x = 0; x < W; x += cell) {
      let s = 0, n = 0;
      for (let dy = 0; dy < cell; dy += 4) {
        for (let dx = 0; dx < cell; dx += 4) {
          const px = x + dx, py = y + dy;
          if (px >= W || py >= H) continue;
          s += (r(px, py) + g(px, py) + b(px, py)) / 3;
          n++;
        }
      }
      line += ramp[Math.min(9, Math.floor((s / Math.max(1, n)) / 25.6))];
    }
    console.log(`y=${String(y).padStart(4)}|${line}|`);
  }

  // --- 2) colour masks -------------------------------------------------------
  const isLight = (x, y) => r(x, y) > 205 && g(x, y) > 205 && b(x, y) > 205;
  const isBlue = (x, y) => b(x, y) > 150 && b(x, y) - r(x, y) > 60 && b(x, y) - g(x, y) > 30;
  const isRed = (x, y) => r(x, y) > 150 && r(x, y) - b(x, y) > 50 && r(x, y) - g(x, y) > 40;
  const isDark = (x, y) => (r(x, y) + g(x, y) + b(x, y)) / 3 < 90;

  const bands = [];
  let start = null;
  for (let y = 0; y < H; y++) {
    let light = 0, blue = 0, red = 0, dark = 0;
    for (let x = 0; x < W; x++) {
      if (isLight(x, y)) light++;
      if (isBlue(x, y)) blue++;
      if (isRed(x, y)) red++;
      if (isDark(x, y)) dark++;
    }
    const on = light > W * 0.08 || blue > 4 || red > 4;
    if (on && start === null) start = y;
    if (!on && start !== null) { bands.push([start, y - 1, start, y - 1]); start = null; }
  }
  if (start !== null) bands.push([start, H - 1, start, H - 1]);

  // For every band: x extent of light (the card), and boxes of blue/red ink.
  console.log(`\n-- bands (y0,y1 : x extent of light ink | blue boxes | red boxes)`);
  for (const [y0, y1] of bands) {
    if (y1 - y0 < 8) continue;
    let minX = W, maxX = -1;
    for (let y = y0; y <= y1; y++) for (let x = 0; x < W; x++) if (isLight(x, y)) { if (x < minX) minX = x; if (x > maxX) maxX = x; }
    // blue ink runs (x ranges) inside this band
    const runs = [];
    let inside = false, s0 = 0;
    for (let x = 0; x < W; x++) {
      let hit = false;
      for (let y = y0; y <= y1; y++) if (isBlue(x, y) || isRed(x, y)) { hit = true; break; }
      if (hit && !inside) { inside = true; s0 = x; }
      if (!hit && inside) { runs.push([s0, x - 1]); inside = false; }
    }
    if (inside) runs.push([s0, W - 1]);
    console.log(`y ${y0}-${y1} (h=${y1 - y0 + 1})  card x ${minX}..${maxX} (w=${maxX - minX + 1})  runs=${runs.length}`);
    for (const [a, b2] of runs) console.log(`     run x ${a}..${b2} (w=${b2 - a + 1})`);
  }
}
