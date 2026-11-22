// Runs Pele's compoundLayout on graph JSON files. Bundled with esbuild, PELE aliased to <pele>/src.
// Usage: node run_pele.mjs <outdir> <reps> <input.json>...
// Optional input fields, used by variants.mjs (the bake-off inputs have none of them): an edge
// [s, d, labelW, labelH, minlen]; a node's `dir`; the graph's `style`, "tracks" or "straight".
// Used by components.mjs: the graph's `apart` (Pele's class diagram option) and `wrap`,
// [width, gap], which runs wrapComponents after the layout; `wrapped` is its [width, height] or null.
import fs from 'node:fs';
import path from 'node:path';
import { cnode, compoundLayout, type CEdge, type CNode } from 'PELE/layout/compound.js';
import { wrapComponents } from 'PELE/layout/components.js';
import { routePath } from 'PELE/svg/edges.js';
import { flattenPath, opts, PAD } from './common.js';

const [outDir, repsArg, ...inputs] = process.argv.slice(2);
const reps = Number(repsArg);
fs.mkdirSync(outDir, { recursive: true });

function build(g: any): { nodes: CNode[]; edges: CEdge[] } {
  const sideways = g.dir === 'LR' || g.dir === 'RL';
  const nodes = g.nodes.map((n: any, i: number) => {
    const c = cnode(n.w, n.h, n.parent);
    c.seq = i;
    if (n.dir !== undefined) c.dir = n.dir;
    if (n.group) {
      c.isGroup = true;
      c.padX = PAD; c.padTop = PAD; c.padBottom = PAD;
      c.span = Infinity;
    } else {
      c.span = Math.max(0, (sideways ? n.h : n.w) - 24);
    }
    return c;
  });
  const edges = g.edges.map(([s, d, lw, lh, ml]: number[]) => ({ src: s, dst: d, minlen: ml ?? 1, labelW: lw ?? 0, labelH: lh ?? 0, route: [], labelX: 0, labelY: 0 }));
  return { nodes, edges };
}

for (const file of inputs) {
  const g = JSON.parse(fs.readFileSync(file, 'utf8'));
  const res: any = { engine: 'pele', name: g.name, ok: false, ms: [] };
  const style = { ...(g.style === 'tracks' ? { tracks: true } : g.style === 'straight' ? { straight: true } : {}), ...(g.apart ? { apart: true } : {}) };
  const curve = g.style === 'tracks' ? 'step' : g.style === 'straight' ? 'linear' : undefined;
  try {
    let first: any;
    let spent = 0;
    for (let r = 0; r < reps + 1; r++) {
      const { nodes, edges } = build(g);
      const t0 = process.hrtime.bigint();
      const out = compoundLayout(nodes, edges, g.dir, { ...opts, headRoom: 7, ...style });
      if (g.wrap) {
        const wrapped = wrapComponents(nodes, edges, g.wrap[0], g.wrap[1]);
        res.wrapped = wrapped ? [wrapped.width, wrapped.height] : null;
      }
      const ms = Number(process.hrtime.bigint() - t0) / 1e6;
      if (r === 0) first = { nodes, edges, out };
      else res.ms.push(ms);
      spent += ms;
      if (spent > 20000 && r >= 1) break;
    }
    const { nodes, edges, out } = first;
    res.width = out.width;
    res.height = out.height;
    res.nodes = nodes.map((c: CNode) => [c.x, c.y, c.w, c.h]);
    res.edges = edges.map((e: CEdge) => {
      const pts: number[][] = [];
      for (let k = 0; k < e.route.length; k += 3) pts.push([e.route[k], e.route[k + 1]]);
      let drawn: number[][] = pts;
      try { drawn = flattenPath(routePath(e.route, curve, 0, 0).d); } catch { /* keep raw */ }
      return { pts, drawn, route: e.route, labelX: e.labelX, labelY: e.labelY };
    });
    res.ok = true;
  } catch (e: any) {
    res.error = String(e?.stack ?? e).slice(0, 400);
  }
  fs.writeFileSync(path.join(outDir, g.name + '.json'), JSON.stringify(res));
}
