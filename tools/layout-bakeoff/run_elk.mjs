// elkjs (layered, INCLUDE_CHILDREN) runner. Usage: node run_elk.mjs <elkjs dir> <outdir> <reps> <input.json>...
// Conversion: groups are compound nodes with 20 px padding; all edges sit at the root and
// coordinates are absolute (elk.json.shapeCoords/edgeCoords = ROOT). Edges may end on a group.
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';

const [elkDir, outDir, repsArg, ...inputs] = process.argv.slice(2);
const require = createRequire(path.resolve(elkDir, 'package.json'));
const ELK = require('elkjs/lib/elk.bundled.js');
const elk = new ELK();
const reps = Number(repsArg);
fs.mkdirSync(outDir, { recursive: true });
const DIRS = { TB: 'DOWN', BT: 'UP', LR: 'RIGHT', RL: 'LEFT' };

function build(g) {
  const items = g.nodes.map((n, i) => {
    const o = { id: 'n' + i, width: n.w, height: n.h };
    if (n.group) { o.children = []; o.layoutOptions = { 'elk.padding': '[top=20,left=20,bottom=20,right=20]' }; }
    return o;
  });
  const root = {
    id: 'root',
    layoutOptions: {
      'elk.algorithm': 'layered',
      'elk.direction': DIRS[g.dir] ?? 'DOWN',
      'elk.hierarchyHandling': 'INCLUDE_CHILDREN',
      'elk.spacing.nodeNode': '50',
      'elk.layered.spacing.nodeNodeBetweenLayers': '50',
      'elk.json.shapeCoords': 'ROOT',
      'elk.json.edgeCoords': 'ROOT',
    },
    children: [],
    edges: g.edges.map(([s, d], k) => ({ id: 'e' + k, sources: ['n' + s], targets: ['n' + d] })),
  };
  g.nodes.forEach((n, i) => (n.parent >= 0 ? items[n.parent].children : root.children).push(items[i]));
  return { root, items };
}

for (const file of inputs) {
  const g = JSON.parse(fs.readFileSync(file, 'utf8'));
  const res = { engine: 'elkjs', name: g.name, ok: false, ms: [] };
  try {
    let first;
    let spent = 0;
    for (let r = 0; r < reps + 1; r++) {
      const b = build(g);
      const t0 = process.hrtime.bigint();
      const out = await elk.layout(b.root);
      const ms = Number(process.hrtime.bigint() - t0) / 1e6;
      if (r === 0) first = { out, items: b.items };
      else res.ms.push(ms);
      spent += ms;
      if (spent > 20000 && r >= 1) break;
    }
    const { out, items } = first;
    const byId = new Map();
    const walk = (n) => { byId.set(n.id, n); for (const c of n.children ?? []) walk(c); };
    walk(out);
    res.width = out.width;
    res.height = out.height;
    res.nodes = g.nodes.map((_, i) => { const n = byId.get('n' + i); return [n.x + n.width / 2, n.y + n.height / 2, n.width, n.height]; });
    const edges = new Map();
    const walkE = (n) => { for (const e of n.edges ?? []) edges.set(e.id, e); for (const c of n.children ?? []) walkE(c); };
    walkE(out);
    res.edges = g.edges.map((_, k) => {
      const e = edges.get('e' + k);
      const pts = [];
      for (const s of e?.sections ?? []) {
        pts.push([s.startPoint.x, s.startPoint.y]);
        for (const p of s.bendPoints ?? []) pts.push([p.x, p.y]);
        pts.push([s.endPoint.x, s.endPoint.y]);
      }
      return { pts };
    });
    res.ok = true;
  } catch (e) {
    res.error = String(e?.stack ?? e).slice(0, 400);
  }
  fs.writeFileSync(path.join(outDir, g.name + '.json'), JSON.stringify(res));
}
