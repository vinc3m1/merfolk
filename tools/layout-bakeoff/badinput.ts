// The same malformed inputs as rust/src/bin/badinput.rs, against Pele (TS).
import { cnode, compoundLayout, type CEdge, type CNode } from 'PELE/layout/compound.js';

const e = (s: number, d: number): CEdge => ({ src: s, dst: d, minlen: 1, labelW: 0, labelH: 0, route: [], labelX: 0, labelY: 0 });
const leaf = (w: number, h: number): CNode => { const c = cnode(w, h); c.span = 20; return c; };
const group = (parent: number): CNode => { const c = cnode(0, 0, parent); c.isGroup = true; c.padX = c.padTop = c.padBottom = 20; c.span = Infinity; return c; };
const chain = (n: number) => Array.from({ length: n - 1 }, (_, i) => e(i, i + 1));
const base = (w: number) => { const n = Array.from({ length: 6 }, () => leaf(100, 40)); n[2].w = w; return n; };
const cases: [string, CNode[], CEdge[]][] = [];
cases.push(['nan_width', base(NaN), chain(6)]);
cases.push(['inf_width', base(Infinity), chain(6)]);
cases.push(['neg_width', base(-500), chain(6)]);
{ const n = Array.from({ length: 40 }, (_, i) => leaf(i % 3 === 0 ? NaN : 80 + i, 40)); n[0].h = NaN; const ed = chain(40); for (let i = 0; i < 30; i++) ed.push(e(i, (i * 7 + 3) % 40)); cases.push(['many_nan_sizes', n, ed]); }
cases.push(['edge_out_of_range', base(100), [e(0, 1), e(1, 99)]]);
{ const c = [group(1), group(0), leaf(80, 40), leaf(80, 40)]; c[2].parent = 0; c[3].parent = 1; cases.push(['parent_cycle', c, [e(2, 3)]]); }
{ const n = base(100); n[3].parent = 1; cases.push(['parent_not_group', n, chain(6)]); }
{ const n = base(100); n.push(group(-1)); cases.push(['empty_group_with_edges', n, [e(0, 6), e(6, 1)]]); }
{ const c = [group(-1), leaf(80, 40), leaf(80, 40)]; c[1].parent = 0; c[2].parent = 0; cases.push(['edge_group_to_own_child', c, [e(0, 1), e(2, 0)]]); }
cases.push(['zero_sizes', Array.from({ length: 6 }, () => leaf(0, 0)), chain(6)]);
cases.push(['self_loop', base(100), [e(0, 0), e(0, 1)]]);
cases.push(['parallel_300', base(100), Array.from({ length: 300 }, () => e(0, 1))]);
{ const d = [group(-1)]; for (let i = 1; i < 200; i++) d.push(group(i - 1)); d.push(leaf(80, 40)); d[200].parent = 199; d.push(leaf(80, 40)); cases.push(['nest_200_deep', d, [e(200, 201)]]); }
cases.push(['no_nodes', [], []]);
{ const n = base(1e300); n[1].h = 1e300; cases.push(['huge_sizes', n, chain(6)]); }

const only = process.argv[2];
for (const [name, nodes, edges] of cases) {
  if (only && name !== only) continue;
  const t0 = performance.now();
  try {
    compoundLayout(nodes, edges, 'TB', { nodeSep: 50, edgeSep: 16, rankSep: 50, portSep: 20, headRoom: 7 });
    const bad = nodes.filter((c) => ![c.x, c.y, c.w, c.h].every(Number.isFinite)).length + edges.filter((x) => x.route.some((v) => !Number.isFinite(v))).length;
    console.log(`${name}\tok\tnonfinite=${bad}\t${(performance.now() - t0).toFixed(1)}ms`);
  } catch (err: any) {
    console.log(`${name}\tTHROW\t${String(err?.message ?? err).slice(0, 120)}`);
  }
}
