// Writes harvested sources into conformance/fixtures/mermaid-<family>/ with Mermaid 12.2.0's verdict
// and database projection. Keeps pendingIn, pendingReason and mermaidException of fixtures already there;
// a new fixture of a family merfolk does not parse yet is marked pending in both languages with the
// reason `unsupported-family` (the regenerators then keep the markers in step).
// Usage: node write-corpus.mjs --modules <dir> --harvest <harvest.json> --corpus <conformance dir> [--family <name>]
import fs from 'node:fs';
import path from 'node:path';
import { setup, record, canonicalJson, compactProjection, MERMAID_VERSION } from './oracle.mjs';
import { FAMILIES } from './families.mjs';

const args = process.argv.slice(2);
const opt = {};
for (let i = 0; i < args.length; i += 2) opt[args[i].replace(/^--/, '')] = args[i + 1];
if (!opt.modules || !opt.harvest || !opt.corpus) {
  console.error('usage: node write-corpus.mjs --modules <dir> --harvest <harvest.json> --corpus <conformance dir> [--family <name>]');
  process.exit(2);
}
const family = opt.family ?? 'flowchart';
if (!FAMILIES[family]) {
  console.error(`unknown family ${family}; one of ${Object.keys(FAMILIES).join(', ')}`);
  process.exit(2);
}
// The families merfolk does not parse yet: their new fixtures start pending in both languages.
const STUB_FAMILIES = ['sequence', 'state', 'class', 'er', 'pie', 'gantt', 'journey', 'quadrant', 'sankey', 'architecture', 'packet', 'kanban', 'requirement', 'c4', 'eventmodeling'];
await setup(opt.modules);
const FAMILY = 'mermaid-' + family;
const NOUN = {
  flowchart: 'Flowchart',
  sequence: 'Sequence diagram',
  state: 'State diagram',
  class: 'Class diagram',
  er: 'ER diagram',
  pie: 'Pie chart',
  gantt: 'Gantt chart',
  mindmap: 'Mindmap',
  timeline: 'Timeline',
  gitgraph: 'Git graph',
  journey: 'User journey',
  quadrant: 'Quadrant chart',
  xychart: 'XY chart',
  radar: 'Radar chart',
  sankey: 'Sankey diagram',
  block: 'Block diagram',
  architecture: 'Architecture diagram',
  packet: 'Packet diagram',
  kanban: 'Kanban board',
  requirement: 'Requirement diagram',
  c4: 'C4 diagram',
  info: 'Info diagram',
  ishikawa: 'Ishikawa diagram',
  eventmodeling: 'Event modeling diagram',
  treemap: 'Treemap',
}[family];
const familyDir = path.join(path.resolve(opt.corpus), 'fixtures', FAMILY);
fs.mkdirSync(familyDir, { recursive: true });

const KEPT = ['pendingIn', 'pendingReason', 'mermaidException'];
const harvest = JSON.parse(fs.readFileSync(opt.harvest, 'utf8'));
const written = new Set();
const stats = { accept: 0, reject: 0, skippedOtherType: 0 };
for (const s of harvest) {
  const result = await record(s.text);
  if (result.verdict === 'accept' && result.family !== family) {
    stats.skippedOtherType++;
    continue;
  }
  stats[result.verdict]++;
  const dir = path.join(familyDir, s.name);
  fs.mkdirSync(dir, { recursive: true });
  const old = readJson(path.join(dir, 'fixture.json'));
  const [first, ...rest] = s.origins.map(originText);
  const meta = {
    description: s.origins[0].note ?? `${NOUN} ${originKind(s.origins[0])}, as Mermaid ${MERMAID_VERSION} parses it.`,
    licence: 'MIT',
    mermaid: result.verdict,
    provenance: first,
    stages: ['mermaidDb'],
  };
  if (rest.length) meta.alsoFrom = rest;
  if (result.error) meta.mermaidError = result.error;
  for (const k of KEPT) if (old && old[k] !== undefined) meta[k] = old[k];
  if (!old && STUB_FAMILIES.includes(family)) {
    meta.pendingIn = ['kotlin', 'swift'];
    meta.pendingReason = { kotlin: 'unsupported-family', swift: 'unsupported-family' };
  }
  fs.writeFileSync(path.join(dir, 'fixture.json'), canonicalJson(meta));
  fs.writeFileSync(path.join(dir, 'source.mmd'), s.text);
  const dbFile = path.join(dir, 'mermaid-db.json');
  if (result.db) fs.writeFileSync(dbFile, canonicalJson(compactProjection(result.db)));
  else fs.rmSync(dbFile, { force: true });
  written.add(s.name);
}
// Fixtures no longer harvested are removed.
let removed = 0;
for (const name of fs.readdirSync(familyDir)) {
  if (!written.has(name) && fs.statSync(path.join(familyDir, name)).isDirectory()) {
    fs.rmSync(path.join(familyDir, name), { recursive: true });
    removed++;
  }
}
console.error(`write-corpus: ${written.size} ${family} fixtures (${stats.accept} accepted, ${stats.reject} rejected), ${stats.skippedOtherType} of other types skipped, ${removed} removed`);

function readJson(file) {
  try {
    return JSON.parse(fs.readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

function originKind(o) {
  if (o.path.startsWith('e2e/')) return 'end-to-end test';
  if (o.path.startsWith('packages/mermaid/src/docs/')) return 'documentation example';
  if (o.path.startsWith('demos/')) return 'demo page example';
  if (o.path.includes('/parser/')) return 'parser unit test input';
  return 'example';
}

function originText(o) {
  if (o.path.startsWith('pele:')) return `obsidianmd/pele@3a2f075 ${o.path.slice(5)} entry ${o.entry}`;
  let t = `mermaid-js/mermaid@${MERMAID_VERSION} ${o.path}`;
  if (o.block) t += ` block ${o.block}`;
  if (o.call) t += ` parse call ${o.call}`;
  if (o.frontmatterRemoved) t += ' (frontmatter removed)';
  if (o.configKept) t += " (frontmatter's config kept, its test metadata removed)";
  return t;
}

