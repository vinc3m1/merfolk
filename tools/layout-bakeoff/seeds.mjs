// Crossing ratios vs elkjs over seeds. Usage: node seeds.mjs <metrics dir>
import fs from 'node:fs';
import path from 'node:path';
const dir = process.argv[2];
const L = (e, s) => new Map(JSON.parse(fs.readFileSync(path.join(dir, `${e}_${s}.json`))).map((r) => [r.name, r]));
const all = Object.fromEntries(['pele', 'pelers', 'dugong', 'elkjs'].map((e) => [e, new Map([...L(e, 'syn'), ...L(e, 'seeds')])]));
for (const fam of ['c500', 'c500b', 'c500c']) {
  const names = [...all.elkjs.keys()].filter((n) => n === fam || n.startsWith(fam + '_s'));
  const line = names.map((n) => {
    const x = all.elkjs.get(n).crossings;
    const r = (e) => { const v = all[e].get(n); return v.ok ? (v.crossings / x).toFixed(2) + (v.foreignEdges ? `/f${v.foreignEdges}` : '') : 'Err'; };
    return `${n}: pele ${r('pele')} pele-rs ${r('pelers')} dugong ${r('dugong')} (elk ${x}; len pele/elk ${(all.pele.get(n).length / all.elkjs.get(n).length).toFixed(2)})`;
  });
  console.log(line.join('\n'));
}
