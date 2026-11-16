// Geometry diff between two result dirs (same inputs): node boxes and edge routes/points.
// Usage: node compare.mjs <dirA> <dirB> [label]
import fs from 'node:fs';
import path from 'node:path';

const [A, B, label = ''] = process.argv.slice(2);
const flat = (r) => {
  const v = [r.width, r.height];
  for (const b of r.nodes) v.push(...b);
  for (const e of r.edges) { const src = e.route ?? e.pts.flat(); v.push(src.length, ...src); }
  return v;
};
let n = 0, same = 0, le001 = 0, le05 = 0, shape = 0, okMismatch = 0;
const worst = [];
for (const f of fs.readdirSync(A).sort()) {
  const pb = path.join(B, f);
  if (!fs.existsSync(pb)) continue;
  const a = JSON.parse(fs.readFileSync(path.join(A, f)));
  const b = JSON.parse(fs.readFileSync(pb));
  n++;
  if (a.ok !== b.ok) { okMismatch++; worst.push([f, 'ok mismatch']); continue; }
  if (!a.ok) { same++; continue; }
  const va = flat(a), vb = flat(b);
  if (va.length !== vb.length) { shape++; worst.push([f, 'different route lengths']); continue; }
  let d = 0;
  for (let i = 0; i < va.length; i++) {
    const x = va[i], y = vb[i];
    const diff = x === y || (x === null && y === null) ? 0 : Math.abs(x - y);
    if (!(diff <= d)) d = Number.isNaN(diff) ? Infinity : Math.max(d, diff);
  }
  if (d === 0) same++;
  if (d <= 0.01) le001++;
  if (d <= 0.5) le05++;
  if (d > 0.01) worst.push([f, d.toFixed(3)]);
}
console.log(JSON.stringify({ label, compared: n, identical: same, within001: le001, within05: le05, structureDiffers: shape, okMismatch, examples: worst.slice(0, 12) }));
