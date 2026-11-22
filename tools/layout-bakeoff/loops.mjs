// Variants of the bake-off inputs with self-loops, which the bake-off leaves out. For the
// differential test of the Pele ports: Pele's layout gives a self-loop no route (its SVG step
// draws it with `loopPath`), so these check that the rest of the layout, and the runners' output
// for an empty route, still match. Deterministic (mulberry32, seeded by the input's name).
// Usage: node loops.mjs <outdir> <input dir>... [--max-nodes N]
// Writes one file per input: <name>__loop, with a loop on about 15% of the leaves (a third of them
// labelled), spread through the edge list, and the default, `tracks` or `straight` style.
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
const hash = (s) => { let h = 2166136261; for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619); return h >>> 0; };

const args = process.argv.slice(2);
const mi = args.indexOf('--max-nodes');
const maxNodes = mi >= 0 ? Number(args[mi + 1]) : 600;
const [out, ...dirs] = mi >= 0 ? args.filter((_, i) => i !== mi && i !== mi + 1) : args;
fs.mkdirSync(out, { recursive: true });

const STYLES = [undefined, 'tracks', 'straight'];
let written = 0;
let loops = 0;
for (const dir of dirs) {
  for (const f of fs.readdirSync(dir).sort()) {
    if (!f.endsWith('.json')) continue;
    const g = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (g.nodes.length > maxNodes) continue;
    const rnd = mulberry32(hash(g.name + '__loop'));
    const edges = g.edges.slice();
    g.nodes.forEach((n, i) => {
      if (n.group || rnd() >= 0.15) return;
      const e = rnd() < 0.33 ? [i, i, Math.round(30 + rnd() * 90), Math.round(18 + rnd() * 22)] : [i, i];
      edges.splice(Math.floor(rnd() * (edges.length + 1)), 0, e);
      loops++;
    });
    const style = STYLES[Math.floor(rnd() * 3)];
    const name = g.name + '__loop';
    fs.writeFileSync(path.join(out, name + '.json'), JSON.stringify({ ...g, edges, name, ...(style ? { style } : {}) }));
    written++;
  }
}
console.log(JSON.stringify({ written, loops, maxNodes }));
