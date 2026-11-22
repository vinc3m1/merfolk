// Inputs for Pele's wrapComponents (src/layout/components.ts), which class diagrams use to move
// disconnected parts into rows: unions of two to six bake-off inputs side by side, each one part,
// with a `wrap` width (from a tenth of the parts' total width to more than all of it) and Pele's
// class options (`apart`), half of them with edge labels. For differential tests of the Pele ports.
// Deterministic (mulberry32, seeded by the index).
// Usage: node components.mjs <outdir> <count> <input dir>... [--max-nodes N]
import fs from 'node:fs';
import path from 'node:path';

function mulberry32(a) {
  return function () {
    a |= 0; a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const args = process.argv.slice(2);
const mi = args.indexOf('--max-nodes');
const maxNodes = mi >= 0 ? Number(args[mi + 1]) : 80;
const [out, countArg, ...dirs] = mi >= 0 ? args.filter((_, i) => i !== mi && i !== mi + 1) : args;
fs.mkdirSync(out, { recursive: true });

const pool = [];
for (const dir of dirs) {
  for (const f of fs.readdirSync(dir).sort()) {
    if (!f.endsWith('.json')) continue;
    const g = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (g.nodes.length > maxNodes || g.nodes.length === 0) continue;
    pool.push(g);
  }
}
const DIRS = ['TB', 'BT', 'LR', 'RL'];
for (let k = 0; k < Number(countArg); k++) {
  const rnd = mulberry32(k + 1);
  const parts = 2 + Math.floor(rnd() * 5);
  const nodes = [];
  const edges = [];
  let total = 0;
  for (let p = 0; p < parts; p++) {
    const g = pool[Math.floor(rnd() * pool.length)];
    const base = nodes.length;
    for (const n of g.nodes) {
      nodes.push({ ...n, parent: n.parent >= 0 ? n.parent + base : -1 });
      total += n.w;
    }
    for (const e of g.edges) {
      const [s, d] = e;
      edges.push(rnd() < 0.3 ? [s + base, d + base, Math.round(30 + rnd() * 90), Math.round(18 + rnd() * 22)] : [s + base, d + base]);
    }
    // A lone node now and then: a part of its own.
    if (rnd() < 0.3) nodes.push({ w: Math.round(40 + rnd() * 120), h: Math.round(30 + rnd() * 80), parent: -1, group: false });
  }
  const width = Math.round(total * (0.1 + rnd() * 1.2));
  const name = 'comp_' + String(k).padStart(4, '0');
  const g = { name, dir: DIRS[Math.floor(rnd() * 4)], nodes, edges, apart: rnd() < 0.7, wrap: [width, Math.round(10 + rnd() * 50)] };
  fs.writeFileSync(path.join(out, name + '.json'), JSON.stringify(g));
}
console.log(`components: ${countArg} inputs written to ${out} from ${pool.length} graphs`);
