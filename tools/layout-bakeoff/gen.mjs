// Synthetic inputs, rebuilt from docs/research/2026-11-01-layout-engines.md §2.3.
// Usage: node gen.mjs <outdir>
// Graph JSON: { name, kind, dir, nodes:[{id,w,h,parent,group}], edges:[[s,d],...] }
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

// Random DAG: L = round(sqrt N) levels, nodes 80-160 x 40, 1.3N edges,
// 97% forward 1-3 levels, 3% back edges. No self loops, no duplicate pairs.
function dag(N, seed = 42) {
  const rnd = mulberry32(seed);
  const L = Math.round(Math.sqrt(N));
  const level = [];
  const byLevel = Array.from({ length: L }, () => []);
  const nodes = [];
  for (let i = 0; i < N; i++) {
    const lv = Math.floor((i * L) / N);
    level.push(lv);
    byLevel[lv].push(i);
    nodes.push({ id: 'n' + i, w: 80 + Math.floor(rnd() * 81), h: 40, parent: -1, group: false });
  }
  const M = Math.round(1.3 * N);
  const seen = new Set();
  const edges = [];
  let guard = 0;
  while (edges.length < M && guard++ < M * 50) {
    const u = Math.floor(rnd() * N);
    const back = rnd() < 0.03;
    const d = 1 + Math.floor(rnd() * 3);
    const tl = back ? level[u] - d : level[u] + d;
    if (tl < 0 || tl >= L) continue;
    const pool = byLevel[tl];
    const v = pool[Math.floor(rnd() * pool.length)];
    if (v === u) continue;
    const k = u + ',' + v;
    if (seen.has(k)) continue;
    seen.add(k);
    edges.push([u, v]);
  }
  return { nodes, edges, level, rnd };
}

function withClusters(name, base, assign, K) {
  const { nodes, edges } = base;
  const leaves = nodes.length;
  const all = nodes.map((n) => ({ ...n }));
  for (let k = 0; k < K; k++) all.push({ id: 'c' + k, w: 0, h: 0, parent: -1, group: true });
  for (let i = 0; i < leaves; i++) all[i].parent = leaves + assign[i];
  const intra = edges.filter(([u, v]) => assign[u] === assign[v]).length;
  return { name, kind: 'compound', dir: 'TB', nodes: all, edges, intra };
}

const out = process.argv[2];
fs.mkdirSync(out, { recursive: true });
// Optional second argument: another seed, for a sensitivity check (compound graphs only, names get _s<seed>).
const SEED = Number(process.argv[3] ?? 42);
const sfx = SEED === 42 ? '' : '_s' + SEED;
const write = (g) => { g.name += sfx; fs.writeFileSync(path.join(out, g.name + '.json'), JSON.stringify(g)); };

if (SEED === 42) for (const N of [50, 500, 5000]) {
  const g = dag(N);
  write({ name: 'dag' + N, kind: 'dag', dir: 'TB', nodes: g.nodes, edges: g.edges });
}

const K = 25;
const base = dag(500, SEED);
// c500: random membership.
{
  const rnd = mulberry32(4242 + SEED - 42);
  const assign = base.nodes.map(() => Math.floor(rnd() * K));
  write(withClusters('c500', base, assign, K));
}
// c500b: clusters banded by level: nodes sorted by (level, index), cut into 25 runs of 20.
{
  const order = base.nodes.map((_, i) => i).sort((a, b) => base.level[a] - base.level[b] || a - b);
  const assign = new Array(500);
  order.forEach((i, r) => (assign[i] = Math.floor((r * K) / 500)));
  write(withClusters('c500b', base, assign, K));
}
// c500c: BFS-grown clusters: 25 random seeds grow round-robin over the undirected graph,
// one node per turn, taken next to a random member of the frontier; leftovers (unreached) go to a random cluster.
{
  const rnd = mulberry32(4343 + SEED - 42);
  const N = 500;
  const adj = Array.from({ length: N }, () => []);
  for (const [u, v] of base.edges) { adj[u].push(v); adj[v].push(u); }
  const assign = new Array(N).fill(-1);
  const queues = [];
  for (let k = 0; k < K; k++) {
    let s;
    do s = Math.floor(rnd() * N); while (assign[s] !== -1);
    assign[s] = k;
    queues.push([s]);
  }
  let left = N - K;
  while (left > 0) {
    let grew = false;
    for (let k = 0; k < K && left > 0; k++) {
      const q = queues[k];
      while (q.length) {
        const qi = Math.floor(rnd() * q.length);
        const u = q[qi];
        const free = adj[u].filter((v) => assign[v] === -1);
        if (!free.length) { q.splice(qi, 1); continue; }
        const v = free[Math.floor(rnd() * free.length)];
        assign[v] = k; q.push(v); left--; grew = true;
        break;
      }
    }
    if (!grew) {
      for (let i = 0; i < N; i++) if (assign[i] === -1) { assign[i] = Math.floor(rnd() * K); left--; }
    }
  }
  write(withClusters('c500c', base, assign, K));
}
for (const f of fs.readdirSync(out)) {
  const g = JSON.parse(fs.readFileSync(path.join(out, f)));
  console.log(f, 'nodes', g.nodes.length, 'edges', g.edges.length, 'intra', g.intra ?? '-');
}
