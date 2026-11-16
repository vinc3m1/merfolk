// Spot checks. Usage: node probe.mjs <out dir>
import fs from 'node:fs';
import path from 'node:path';
const out = process.argv[2];
const J = (p) => JSON.parse(fs.readFileSync(path.join(out, p), 'utf8'));
for (const r of J('metrics/pele_real.json')) if (r.foreignEdges || r.edgesThroughNodes) console.log('pele violation:', r.name, 'n', r.n, 'm', r.m, 'groups', r.groups, 'foreign', r.foreignEdges, 'thru', r.edgesThroughNodes);
const d = J('metrics/dugong_real.json');
console.log('dugong foreign fixtures:', d.filter((r) => r.foreignEdges).length, d.filter((r) => r.foreignEdges).slice(0, 6).map((r) => r.name + '(' + r.foreignEdges + ')').join(' '));
for (const e of ['pele', 'dugong', 'elkjs']) {
  const r = J(`res/${e}/A/syn/dag5000.json`);
  let direct = 0;
  for (const x of r.edges) { const p = x.pts; if (p.length === 2 && Math.abs(p[1][0] - p[0][0]) > 1 && Math.abs(p[1][1] - p[0][1]) > 250) direct++; }
  console.log(e, 'dag5000: non-vertical 2-point edges spanning >250 px:', direct, 'of', r.edges.length, '; runs ms', r.ms.map((x) => x.toFixed(0)).join(','));
}
const src = J('inputs/real/' + 'x'.slice(1) + (fs.readdirSync(path.join(out, 'inputs/real'))[0]));
const bySrc = {};
for (const f of fs.readdirSync(path.join(out, 'inputs/real'))) { const g = J('inputs/real/' + f); const k = g.src + (g.groups > 0 ? ' +sub' : ''); bySrc[k] = (bySrc[k] || 0) + 1; }
console.log(bySrc, src ? '' : '');
