// How deep do an engine's edges (raw route points, densified) go into foreign clusters?
// Usage: node depth.mjs <input.json> <result.json>
import fs from 'node:fs';
const g = JSON.parse(fs.readFileSync(process.argv[2]));
const r = JSON.parse(fs.readFileSync(process.argv[3]));
const anc = g.nodes.map((_, i) => { const s = new Set([i]); for (let p = g.nodes[i].parent; p >= 0; p = g.nodes[p].parent) s.add(p); return s; });
g.edges.forEach(([s, d], k) => {
  const pts = r.edges[k].drawn ?? r.edges[k].pts;
  g.nodes.forEach((n, c) => {
    if (!n.group || anc[s].has(c) || anc[d].has(c)) return;
    const [cx, cy, w, h] = r.nodes[c];
    let deep = 0;
    for (let i = 1; i < pts.length; i++) for (let t = 0; t <= 20; t++) {
      const x = pts[i - 1][0] + ((pts[i][0] - pts[i - 1][0]) * t) / 20, y = pts[i - 1][1] + ((pts[i][1] - pts[i - 1][1]) * t) / 20;
      const dep = Math.min(w / 2 - Math.abs(x - cx), h / 2 - Math.abs(y - cy));
      if (dep > deep) deep = dep;
    }
    if (deep > 2) console.log(`edge ${k} (${g.nodes[s].id}->${g.nodes[d].id}) enters cluster ${n.id} by ${deep.toFixed(1)} px; route points ${pts.length}`);
  });
});
