// Turns Mermaid flowchart sources into engine-neutral graph JSON, using Pele's own parser.
// Bundled with esbuild, with PELE aliased to <pele>/src.
// Usage: node extract.js <outdir> <merman fixtures/flowchart dir> <pele flowchart-docs.json>
import fs from 'node:fs';
import path from 'node:path';
import { preprocess, encodeEntities } from 'PELE/preprocess.js';
import { detectDiagram } from 'PELE/detect.js';
import { flowchart } from 'PELE/diagrams/flowchart/index.js';
import { buildFlowGraph } from 'PELE/diagrams/flowchart/graph.js';
import { direction } from 'PELE/layout/compound.js';

const [outDir, mermanDir, peleDocs] = process.argv.slice(2);
fs.mkdirSync(outDir, { recursive: true });

// Fixed, engine-independent node size from the label text: ~7.5 px per character, 220 px max,
// wrapping onto extra 24 px lines past that.
function sizeOf(label: string | undefined): [number, number] {
  const text = (label ?? '').replace(/<[^>]*>/g, ' ').replace(/[`*_]/g, '').replace(/\s+/g, ' ').trim();
  const raw = 7.5 * text.length + 30;
  if (raw <= 220) return [Math.max(60, Math.round(raw)), 40];
  const lines = Math.ceil((7.5 * text.length) / 190);
  return [220, 16 + 24 * lines];
}

const sources: { name: string; src: string; text: string }[] = [];
for (const f of fs.readdirSync(mermanDir).sort()) {
  if (!f.endsWith('.mmd')) continue;
  const tag = f.startsWith('upstream_') ? 'mermaid-upstream' : 'merman-local';
  sources.push({ name: 'mm_' + f.replace(/\.mmd$/, ''), src: tag, text: fs.readFileSync(path.join(mermanDir, f), 'utf8') });
}
JSON.parse(fs.readFileSync(peleDocs, 'utf8')).forEach((t: string, i: number) => sources.push({ name: 'pele_docs_' + String(i).padStart(3, '0'), src: 'pele-docs', text: t }));

const stats = { total: sources.length, parsed: 0, notFlow: 0, failed: 0, empty: 0, written: 0, withGroups: 0 };
const failures: string[] = [];
for (const s of sources) {
  let graph;
  let dir;
  try {
    const pre = preprocess(s.text);
    const found = detectDiagram(pre.text);
    if (!found || found.type !== 'flowchart') { stats.notFlow++; continue; }
    const db: any = flowchart.parse(encodeEntities(pre.text) + '\n', pre.config, pre.title, pre.lineOffset, { maxEdges: 5000 });
    graph = buildFlowGraph(db);
    dir = direction(db.direction === 'TD' ? 'TB' : db.direction);
    stats.parsed++;
  } catch (e: any) {
    stats.failed++;
    failures.push(s.name + ': ' + String(e?.message ?? e).slice(0, 100));
    continue;
  }
  const index = new Map<string, number>();
  graph.nodes.forEach((n: any, i: number) => index.set(n.id, i));
  const hasKids = new Set<number>();
  for (const n of graph.nodes) if (n.parentId !== undefined && index.has(n.parentId)) hasKids.add(index.get(n.parentId)!);
  const nodes = graph.nodes.map((n: any, i: number) => {
    const group = n.isGroup && hasKids.has(i);
    const [w, h] = group ? [0, 0] : sizeOf(n.label ?? n.id);
    const p = n.parentId !== undefined ? (index.get(n.parentId) ?? -1) : -1;
    return { id: n.id, w, h, parent: p, group };
  });
  // A parent must be a group.
  for (const n of nodes) if (n.parent >= 0 && !nodes[n.parent].group) n.parent = -1;
  let selfLoops = 0;
  let groupEnds = 0;
  const edges: [number, number][] = [];
  for (const e of graph.edges) {
    const a = index.get(e.start);
    const b = index.get(e.end);
    if (a === undefined || b === undefined) continue;
    if (a === b) { selfLoops++; continue; }
    if (nodes[a].group || nodes[b].group) groupEnds++;
    edges.push([a, b]);
  }
  if (nodes.length === 0) { stats.empty++; continue; }
  const groups = nodes.filter((n: any) => n.group).length;
  if (groups > 0) stats.withGroups++;
  fs.writeFileSync(
    path.join(outDir, s.name + '.json'),
    JSON.stringify({ name: s.name, kind: 'real', src: s.src, dir, nodes, edges, groups, selfLoops, groupEnds })
  );
  stats.written++;
}
console.log(JSON.stringify(stats));
fs.writeFileSync(path.join(outDir, '..', 'extract-failures.txt'), failures.join('\n') + '\n');
