// Variants of the bake-off inputs that use what they leave out: edge labels, edge lengths,
// per-group directions, and the `tracks` and `straight` styles. For differential tests of the
// Pele ports, not for quality: the labels are random boxes. Deterministic (mulberry32, seeded by
// the input's name). Self-loops stay out, as in the bake-off.
// Usage: node variants.mjs <outdir> <input dir>... [--max-nodes N]
// Writes up to five files per input: <name>__lab, __len, __dir, __trk and __str.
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

const DIRS = ['TB', 'BT', 'LR', 'RL'];
let written = 0;
for (const dir of dirs) {
  for (const f of fs.readdirSync(dir).sort()) {
    if (!f.endsWith('.json')) continue;
    const g = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (g.nodes.length > maxNodes) continue;
    const rnd = mulberry32(hash(g.name));
    const label = () => [Math.round(30 + rnd() * 90), Math.round(18 + rnd() * 22)];
    const labelled = (share) => g.edges.map(([s, d]) => (rnd() < share ? [s, d, ...label()] : [s, d]));
    const write = (suffix, v) => {
      fs.writeFileSync(path.join(out, g.name + '__' + suffix + '.json'), JSON.stringify({ ...g, ...v, name: g.name + '__' + suffix }));
      written++;
    };
    // Labels on about half the edges.
    write('lab', { edges: labelled(0.5) });
    // Longer edges (minlen 2 or 3) on a fifth, a few labels.
    write('len', { edges: g.edges.map(([s, d]) => (rnd() < 0.2 ? [s, d, ...(rnd() < 0.3 ? label() : [0, 0]), 2 + Math.floor(rnd() * 2)] : [s, d])) });
    // A random direction on each group, or none; labels on a third; a random root direction.
    write('dir', {
      dir: DIRS[Math.floor(rnd() * 4)],
      nodes: g.nodes.map((n) => (n.group && rnd() < 0.7 ? { ...n, dir: DIRS[Math.floor(rnd() * 4)] } : n)),
      edges: labelled(0.33),
    });
    // Orthogonal tracks (curve: step), with labels on a third.
    write('trk', { style: 'tracks', edges: labelled(0.33) });
    // Straight lines (curve: linear), with labels on a third.
    write('str', { style: 'straight', edges: labelled(0.33) });
  }
}
console.log(JSON.stringify({ written, maxNodes }));
