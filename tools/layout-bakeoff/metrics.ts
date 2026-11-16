// Scores layout results. Bundled with esbuild, PELE aliased to <pele>/src (for routePath).
// Usage: node metrics.mjs <inputsDir> <resultsDir> <engine> <out.json>
import fs from 'node:fs';
import path from 'node:path';
import { routePath } from 'PELE/svg/edges.js';
import { flattenPath } from './common.js';

const [inDir, resDir, engine, outFile] = process.argv.slice(2);
type P = number[];

// d3.curveBasis, as Mermaid draws dagre edge points.
function basis(pts: P[], pieces = 8): P[] {
  if (pts.length < 3) return pts;
  const out: P[] = [pts[0]];
  let x0 = NaN, y0 = NaN, x1 = NaN, y1 = NaN, k = 0;
  let at: P = pts[0];
  const bez = (c1: P, c2: P, e: P) => {
    for (let i = 1; i <= pieces; i++) {
      const t = i / pieces, u = 1 - t;
      out.push([u * u * u * at[0] + 3 * u * u * t * c1[0] + 3 * u * t * t * c2[0] + t * t * t * e[0], u * u * u * at[1] + 3 * u * u * t * c1[1] + 3 * u * t * t * c2[1] + t * t * t * e[1]]);
    }
    at = e;
  };
  const point = (x: number, y: number) => {
    if (k === 0) { k = 1; } else if (k === 1) { k = 2; } else {
      if (k === 2) { k = 3; at = [(5 * x0 + x1) / 6, (5 * y0 + y1) / 6]; out.push(at); }
      bez([(2 * x0 + x1) / 3, (2 * y0 + y1) / 3], [(x0 + 2 * x1) / 3, (y0 + 2 * y1) / 3], [(x0 + 4 * x1 + x) / 6, (y0 + 4 * y1 + y) / 6]);
    }
    x0 = x1; x1 = x; y0 = y1; y1 = y;
  };
  for (const p of pts) point(p[0], p[1]);
  point(x1, y1);
  out.push([x1, y1]);
  return out;
}

const fin = (v: any) => typeof v === 'number' && Number.isFinite(v);
const len = (pts: P[]) => { let s = 0; for (let i = 1; i < pts.length; i++) s += Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]); return s; };

function segX(a: P, b: P, c: P, d: P): P | null {
  const r0 = b[0] - a[0], r1 = b[1] - a[1], s0 = d[0] - c[0], s1 = d[1] - c[1];
  const den = r0 * s1 - r1 * s0;
  if (Math.abs(den) < 1e-9) return null; // parallel or collinear: not a crossing
  const t = ((c[0] - a[0]) * s1 - (c[1] - a[1]) * s0) / den;
  const u = ((c[0] - a[0]) * r1 - (c[1] - a[1]) * r0) / den;
  const eps = 1e-6;
  if (t <= eps || t >= 1 - eps || u <= eps || u >= 1 - eps) return null;
  return [a[0] + t * r0, a[1] + t * r1];
}

// Geometric crossings between different edges. Crossings within FAN px of the box of a node the
// two edges share are ignored (fans at a shared node are not crossings), as Pele's own count does.
function crossings(paths: P[][], ends: number[][], boxes: number[][]): number {
  const FAN = 24;
  const segs: [number, P, P][] = [];
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  paths.forEach((p, e) => {
    for (let i = 1; i < p.length; i++) {
      segs.push([e, p[i - 1], p[i]]);
      for (const q of [p[i - 1], p[i]]) { minX = Math.min(minX, q[0]); maxX = Math.max(maxX, q[0]); minY = Math.min(minY, q[1]); maxY = Math.max(maxY, q[1]); }
    }
  });
  if (!segs.length) return 0;
  const cell = Math.max(20, Math.sqrt(((maxX - minX + 1) * (maxY - minY + 1)) / segs.length) * 1.5);
  const grid = new Map<number, number[]>();
  const W = Math.ceil((maxX - minX + 1) / cell) + 1;
  const key = (cx: number, cy: number) => cy * W + cx;
  segs.forEach(([, a, b], i) => {
    const x0 = Math.floor((Math.min(a[0], b[0]) - minX) / cell), x1 = Math.floor((Math.max(a[0], b[0]) - minX) / cell);
    const y0 = Math.floor((Math.min(a[1], b[1]) - minY) / cell), y1 = Math.floor((Math.max(a[1], b[1]) - minY) / cell);
    for (let x = x0; x <= x1; x++) for (let y = y0; y <= y1; y++) { const k = key(x, y); let l = grid.get(k); if (!l) grid.set(k, (l = [])); l.push(i); }
  });
  let n = 0;
  for (const [k, list] of grid) {
    for (let i = 0; i < list.length; i++) for (let j = i + 1; j < list.length; j++) {
      const A = segs[list[i]], B = segs[list[j]];
      if (A[0] === B[0]) continue;
      const x = segX(A[1], A[2], B[1], B[2]);
      if (!x) continue;
      if (key(Math.floor((x[0] - minX) / cell), Math.floor((x[1] - minY) / cell)) !== k) continue;
      const shared = ends[A[0]].filter((v) => ends[B[0]].includes(v));
      let near = false;
      for (const v of shared) {
        const [cx, cy, w, h] = boxes[v];
        if (Math.abs(x[0] - cx) <= w / 2 + FAN && Math.abs(x[1] - cy) <= h / 2 + FAN) near = true;
      }
      if (!near) n++;
    }
  }
  return n;
}

// Does segment a-b enter the open rectangle (box shrunk by m on each side)?
function segHitsBox(a: P, b: P, box: number[], m: number): boolean {
  const [cx, cy, w, h] = box;
  const x0 = cx - w / 2 + m, x1 = cx + w / 2 - m, y0 = cy - h / 2 + m, y1 = cy + h / 2 - m;
  if (x0 >= x1 || y0 >= y1) return false;
  let t0 = 0, t1 = 1;
  const dx = b[0] - a[0], dy = b[1] - a[1];
  const clip = (p: number, q: number) => {
    if (Math.abs(p) < 1e-12) return q >= 0;
    const r = q / p;
    if (p < 0) { if (r > t1) return false; if (r > t0) t0 = r; } else { if (r < t0) return false; if (r < t1) t1 = r; }
    return true;
  };
  return clip(-dx, a[0] - x0) && clip(dx, x1 - a[0]) && clip(-dy, a[1] - y0) && clip(dy, y1 - a[1]) && t1 - t0 > 1e-9;
}

function onBorder(p: P, box: number[], tol = 2): boolean {
  const [cx, cy, w, h] = box;
  const dx = Math.abs(p[0] - cx), dy = Math.abs(p[1] - cy);
  return (Math.abs(dx - w / 2) <= tol && dy <= h / 2 + tol) || (Math.abs(dy - h / 2) <= tol && dx <= w / 2 + tol);
}

const median = (a: number[]) => { if (!a.length) return NaN; const s = [...a].sort((x, y) => x - y); const m = s.length >> 1; return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2; };

const rows: any[] = [];
for (const f of fs.readdirSync(resDir).sort()) {
  if (!f.endsWith('.json')) continue;
  const r = JSON.parse(fs.readFileSync(path.join(resDir, f), 'utf8'));
  const g = JSON.parse(fs.readFileSync(path.join(inDir, f), 'utf8'));
  const row: any = { name: g.name, kind: g.kind, src: g.src ?? 'synthetic', n: g.nodes.length, m: g.edges.length, groups: g.nodes.filter((n: any) => n.group).length, ok: !!r.ok, error: r.error, ms: median(r.ms ?? []) };
  rows.push(row);
  if (!r.ok) continue;
  const boxes: number[][] = r.nodes;
  let nonFinite = 0;
  for (const b of boxes) for (const v of b) if (!fin(v)) nonFinite++;
  for (const e of r.edges) for (const p of e.pts) for (const v of p) if (!fin(v)) nonFinite++;
  if (!fin(r.width) || !fin(r.height)) nonFinite++;
  row.nonFinite = nonFinite;
  row.width = r.width; row.height = r.height;
  if (nonFinite) continue;
  const N = g.nodes.length;
  const anc: Set<number>[] = g.nodes.map((_: any, i: number) => { const s = new Set<number>([i]); for (let p = g.nodes[i].parent, h = 0; p >= 0 && h < 1000; p = g.nodes[p].parent, h++) s.add(p); return s; });
  // Children inside parents.
  let outside = 0;
  for (let i = 0; i < N; i++) {
    const p = g.nodes[i].parent;
    if (p < 0) continue;
    const [cx, cy, w, h] = boxes[i], [px, py, pw, ph] = boxes[p];
    if (cx - w / 2 < px - pw / 2 - 1 || cx + w / 2 > px + pw / 2 + 1 || cy - h / 2 < py - ph / 2 - 1 || cy + h / 2 > py + ph / 2 + 1) outside++;
  }
  row.outsideParent = outside;
  // Sibling overlap (sweep over x).
  const byParent = new Map<number, number[]>();
  for (let i = 0; i < N; i++) { const p = g.nodes[i].parent; let l = byParent.get(p); if (!l) byParent.set(p, (l = [])); l.push(i); }
  let overlaps = 0;
  for (const list of byParent.values()) {
    const s = [...list].sort((a, b) => boxes[a][0] - boxes[a][2] / 2 - (boxes[b][0] - boxes[b][2] / 2));
    for (let i = 0; i < s.length; i++) {
      const A = boxes[s[i]];
      for (let j = i + 1; j < s.length; j++) {
        const B = boxes[s[j]];
        if (B[0] - B[2] / 2 >= A[0] + A[2] / 2 - 1) break;
        if (Math.abs(A[1] - B[1]) < (A[3] + B[3]) / 2 - 1) overlaps++;
      }
    }
  }
  row.siblingOverlap = overlaps;
  // Drawn geometry.
  const drawn: P[][] = r.edges.map((e: any) => {
    if (e.route) { try { return flattenPath(routePath(e.route, undefined, 0, 0).d); } catch { return e.pts; } }
    if (engine === 'dugong') return basis(e.pts);
    return e.pts;
  });
  const raw: P[][] = r.edges.map((e: any) => e.pts);
  const ends = g.edges.map(([s, d]: number[]) => [s, d]);
  row.emptyRoutes = raw.filter((p) => p.length < 2).length;
  row.crossings = crossings(drawn, ends, boxes);
  row.crossingsRaw = crossings(raw, ends, boxes);
  row.length = drawn.reduce((s, p) => s + len(p), 0);
  row.lengthRaw = raw.reduce((s, p) => s + len(p), 0);
  // Endpoints on borders, leaf-to-leaf edges only; either orientation accepted.
  let badEnds = 0, flipped = 0;
  g.edges.forEach(([s, d]: number[], k: number) => {
    if (g.nodes[s].group || g.nodes[d].group) return;
    const p = raw[k];
    if (p.length < 2) { badEnds++; return; }
    const a = p[0], b = p[p.length - 1];
    if (onBorder(a, boxes[s]) && onBorder(b, boxes[d])) return;
    if (onBorder(b, boxes[s]) && onBorder(a, boxes[d])) { flipped++; return; }
    badEnds++;
  });
  row.badEnds = badEnds; row.flippedEdges = flipped;
  // Edges through a cluster that is neither end nor an ancestor of an end (2 px inside the box).
  const groupIds = g.nodes.map((n: any, i: number) => (n.group ? i : -1)).filter((i: number) => i >= 0);
  let foreignEdges = 0, foreignPairs = 0;
  g.edges.forEach(([s, d]: number[], k: number) => {
    let hit = 0;
    for (const c of groupIds) {
      if (anc[s].has(c) || anc[d].has(c)) continue;
      const p = drawn[k];
      for (let i = 1; i < p.length; i++) if (segHitsBox(p[i - 1], p[i], boxes[c], 2)) { hit++; break; }
    }
    if (hit) { foreignEdges++; foreignPairs += hit; }
  });
  row.foreignEdges = foreignEdges; row.foreignPairs = foreignPairs;
  // Edges through a leaf node that is not one of its ends (4 px inside the box), drawn geometry.
  let throughNodes = 0;
  const leaves = g.nodes.map((n: any, i: number) => (n.group ? -1 : i)).filter((i: number) => i >= 0);
  if (N <= 1000) {
    g.edges.forEach(([s, d]: number[], k: number) => {
      const p = drawn[k];
      for (const v of leaves) {
        if (v === s || v === d) continue;
        let hit = false;
        for (let i = 1; i < p.length && !hit; i++) if (segHitsBox(p[i - 1], p[i], boxes[v], 4)) hit = true;
        if (hit) { throughNodes++; break; }
      }
    });
    row.edgesThroughNodes = throughNodes;
  }
}
fs.writeFileSync(outFile, JSON.stringify(rows));
console.log(engine, rows.length, 'rows,', rows.filter((r) => !r.ok).length, 'failed');
