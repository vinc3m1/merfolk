// Geometry diff between two result dirs (same inputs): node boxes and edge routes/points.
// Where both results also carry `drawn` (the flattened curve) and label positions, those are
// compared too and reported apart. Pass --strict to exit 1 unless everything is identical.
// Usage: node compare.mjs <dirA> <dirB> [label] [--strict]
import fs from 'node:fs';
import path from 'node:path';

const args = process.argv.slice(2);
const strict = args.includes('--strict');
const [A, B, label = ''] = args.filter((a) => a !== '--strict');
const flat = (r) => {
  const v = [r.width, r.height];
  // components.mjs inputs: wrapComponents' result, [width, height] or null.
  if ('wrapped' in r) v.push(...(r.wrapped === null ? [0, -1, -1] : [1, ...r.wrapped]));
  for (const b of r.nodes) v.push(...b);
  for (const e of r.edges) { const src = e.route ?? e.pts.flat(); v.push(src.length, ...src); }
  return v;
};
const flatDrawn = (r) => {
  const v = [];
  for (const e of r.edges) { const d = e.drawn.flat(); v.push(d.length, ...d); }
  return v;
};
const flatLabels = (r) => r.edges.flatMap((e) => [e.labelX, e.labelY]);
const maxDiff = (va, vb) => {
  if (va.length !== vb.length) return Infinity;
  let d = 0;
  for (let i = 0; i < va.length; i++) {
    const x = va[i], y = vb[i];
    const diff = x === y || (x === null && y === null) ? 0 : Math.abs(x - y);
    if (!(diff <= d)) d = Number.isNaN(diff) ? Infinity : Math.max(d, diff);
  }
  return d;
};
let n = 0, same = 0, le001 = 0, le05 = 0, shape = 0, okMismatch = 0, failedBoth = 0;
let drawnCompared = 0, drawnSame = 0, labelsCompared = 0, labelsSame = 0;
const worst = [];
for (const f of fs.readdirSync(A).sort()) {
  const pb = path.join(B, f);
  if (!fs.existsSync(pb)) continue;
  const a = JSON.parse(fs.readFileSync(path.join(A, f)));
  const b = JSON.parse(fs.readFileSync(pb));
  n++;
  if (a.ok !== b.ok) { okMismatch++; worst.push([f, 'ok mismatch']); continue; }
  if (!a.ok) { same++; failedBoth++; continue; }
  const va = flat(a), vb = flat(b);
  if (va.length !== vb.length) { shape++; worst.push([f, 'different route lengths']); continue; }
  const d = maxDiff(va, vb);
  if (d === 0) same++;
  if (d <= 0.01) le001++;
  if (d <= 0.5) le05++;
  if (d > 0.01) worst.push([f, d.toFixed(3)]);
  if (a.edges.every((e) => e.drawn) && b.edges.every((e) => e.drawn)) {
    drawnCompared++;
    if (maxDiff(flatDrawn(a), flatDrawn(b)) === 0) drawnSame++;
    else worst.push([f, 'drawn differs']);
  }
  if (a.edges.every((e) => 'labelX' in e) && b.edges.every((e) => 'labelX' in e)) {
    labelsCompared++;
    if (maxDiff(flatLabels(a), flatLabels(b)) === 0) labelsSame++;
    else worst.push([f, 'labels differ']);
  }
}
console.log(JSON.stringify({ label, compared: n, identical: same, within001: le001, within05: le05, structureDiffers: shape, okMismatch, failedBoth, drawnCompared, drawnSame, labelsCompared, labelsSame, examples: worst.slice(0, 12) }));
if (strict && (same !== n || failedBoth > 0 || drawnSame !== drawnCompared || labelsSame !== labelsCompared)) process.exit(1);
