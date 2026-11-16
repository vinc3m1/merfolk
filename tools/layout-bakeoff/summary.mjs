// Aggregates metrics/*.json. Usage: node summary.mjs <metrics dir>
import fs from 'node:fs';
import path from 'node:path';
const dir = process.argv[2];
const E = ['pele', 'pelers', 'dugong', 'elkjs'];
const load = (e, s) => JSON.parse(fs.readFileSync(path.join(dir, `${e}_${s}.json`)));
const med = (a) => { const s = a.filter(Number.isFinite).sort((x, y) => x - y); if (!s.length) return NaN; const m = s.length >> 1; return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2; };
const pct = (a, p) => { const s = a.filter(Number.isFinite).sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.floor(p * s.length))]; };
const f = (x, d = 0) => (x === undefined || x === null || Number.isNaN(x) ? '-' : Number(x).toFixed(d));

console.log('## Synthetic');
console.log('engine | input | ok | ms | crossings(drawn) | crossings(points) | length(drawn) | length(points) | foreignEdges | edgesThroughNodes | outsideParent | siblingOverlap | badEnds | WxH');
for (const name of ['dag50', 'dag500', 'dag5000', 'c500', 'c500b', 'c500c'])
  for (const e of E) {
    const r = load(e, 'syn').find((x) => x.name === name);
    console.log([e, name, r.ok ? 'ok' : 'FAIL ' + (r.error || '').slice(0, 60), f(r.ms, 2), r.crossings, r.crossingsRaw, f(r.length), f(r.lengthRaw), r.foreignEdges, r.edgesThroughNodes ?? 'n/a', r.outsideParent, r.siblingOverlap, r.badEnds, r.ok ? `${f(r.width)}x${f(r.height)}` : ''].join(' | '));
  }

const real = Object.fromEntries(E.map((e) => [e, new Map(load(e, 'real').map((r) => [r.name, r]))]));
for (const [label, pick] of [['all 1,270 flowcharts', () => true], ['with subgraphs', (r) => r.groups > 0], ['with subgraphs, mermaid-upstream only', (r) => r.groups > 0 && r.src === 'mermaid-upstream'], ['with subgraphs and >=10 edges', (r) => r.groups > 0 && r.m >= 10]]) {
  const names = [...real.dugong.values()].filter(pick).map((r) => r.name);
  console.log(`\n## Real: ${label} (n=${names.length}; nodes median ${med(names.map((n) => real.dugong.get(n).n))}, max ${Math.max(...names.map((n) => real.dugong.get(n).n))}; edges median ${med(names.map((n) => real.dugong.get(n).m))}, max ${Math.max(...names.map((n) => real.dugong.get(n).m))})`);
  console.log('engine | fail | nonFinite | outsideParent (fixtures) | siblingOverlap (fixtures) | badEnds (edges) | fixtures w/ foreign-cluster edge | foreign edges | fixtures w/ edge through node | median crossings | mean crossings | sum length | ms median | ms p90 | ms max');
  for (const e of E) {
    const rows = names.map((n) => real[e].get(n));
    const ok = rows.filter((r) => r.ok && !r.nonFinite);
    const sum = (k) => ok.reduce((s, r) => s + (r[k] || 0), 0);
    const cnt = (k) => ok.filter((r) => r[k] > 0).length;
    console.log([e, rows.filter((r) => !r.ok).length, rows.filter((r) => r.nonFinite).length, cnt('outsideParent'), cnt('siblingOverlap'), sum('badEnds'), cnt('foreignEdges'), sum('foreignEdges'), cnt('edgesThroughNodes'), f(med(ok.map((r) => r.crossings)), 1), f(sum('crossings') / ok.length, 2), f(sum('length')), f(med(rows.map((r) => r.ms)), 3), f(pct(rows.map((r) => r.ms), 0.9), 3), f(Math.max(...rows.map((r) => r.ms)), 2)].join(' | '));
  }
  // Pairwise vs dugong and vs elkjs (fixtures where both succeed).
  for (const ref of ['dugong', 'elkjs']) for (const e of ['pele', 'elkjs', 'dugong']) {
    if (e === ref) continue;
    const pairs = names.map((n) => [real[e].get(n), real[ref].get(n)]).filter(([a, b]) => a.ok && b.ok && !a.nonFinite && !b.nonFinite);
    const more = pairs.filter(([a, b]) => a.crossings > b.crossings).length, fewer = pairs.filter(([a, b]) => a.crossings < b.crossings).length;
    const lr = pairs.map(([a, b]) => (b.length > 0 ? a.length / b.length : NaN));
    const lrRaw = pairs.map(([a, b]) => (b.lengthRaw > 0 ? a.lengthRaw / b.lengthRaw : NaN));
    const sl = pairs.reduce((s, [a]) => s + a.length, 0) / pairs.reduce((s, [, b]) => s + b.length, 0);
    const sx = pairs.reduce((s, [a]) => s + a.crossings, 0) / Math.max(1, pairs.reduce((s, [, b]) => s + b.crossings, 0));
    const area = pairs.map(([a, b]) => (a.width * a.height) / (b.width * b.height));
    console.log(`${e} vs ${ref}: pairs ${pairs.length}; more crossings in ${more}, fewer in ${fewer}; pooled crossings ratio ${f(sx, 2)}; length ratio median ${f(med(lr), 2)} (points ${f(med(lrRaw), 2)}), p90 ${f(pct(lr, 0.9), 2)}, pooled ${f(sl, 2)}; area ratio median ${f(med(area), 2)}`);
  }
}
