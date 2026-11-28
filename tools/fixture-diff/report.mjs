// Builds fixture-diff's data (which fixtures changed, and how) and writes it out as the self-contained
// HTML report, a Markdown summary (the pull request comment) and JSON.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { diffRenderables, pairRenderables, renderables, unsupportedFor } from './scene-svg.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));

/** Stage files (conformance/README.md, "Stages") and the recorded Mermaid database: what the fixture expects. */
export const EXPECTED_FILES = new Set([
  'measure.json', 'diagnostics.json', 'model.json', 'layout.json', 'scene.json', 'sceneDiagnostics.json',
  'hits.json', 'stream.json', 'estimate.json', 'theme.json', 'adapt.json', 'mermaid-db.json',
]);
/**
 * How many fixtures get pictures by default. Pictures are drawn in the browser only when a fixture is
 * opened, so the bound is on the page's size, not its speed; it is far above the corpus's drawable
 * fixtures (about 400), so a change to a shared theme token is drawn everywhere.
 */
export const DEFAULT_MAX_PICTURES = 5000;

/** The stages fixture-diff draws. */
export const PICTURE_STAGES = ['scene', 'layout', 'adapt'];

export function fileRole(file) {
  if (EXPECTED_FILES.has(file)) return 'expected';
  if (file === 'fixture.json') return 'meta';
  return 'input';
}

function parseJson(text) {
  if (text == null) return null;
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function countLines(diff) {
  let add = 0;
  let del = 0;
  for (const line of diff.split('\n')) {
    if (line.startsWith('+')) add++;
    else if (line.startsWith('-')) del++;
  }
  return { add, del };
}

function truncateDiff(diff, maxLines) {
  const lines = diff.split('\n');
  if (lines.length <= maxLines) return { text: diff, truncated: 0 };
  return { text: lines.slice(0, maxLines).join('\n') + '\n', truncated: lines.length - maxLines };
}

const ROLE_ORDER = { expected: 0, input: 1, meta: 2 };

/** "2 moved, 1 added" for a list of element changes. */
export function countChanges(elements) {
  const counts = new Map();
  for (const e of elements) counts.set(e.change, (counts.get(e.change) || 0) + 1);
  return [...counts.entries()].map(([k, n]) => `${n} ${k}`).join(', ');
}

/** One line on what changed in one picture stage of a fixture. */
export function stageSummary(stage, before, after) {
  if (before == null && after == null) return '';
  if (before == null) return `${stage}: new`;
  if (after == null) return `${stage}: removed`;
  const ra = renderables(stage, before);
  const rb = renderables(stage, after);
  const parts = [];
  if (ra.length !== rb.length) parts.push(`${ra.length} → ${rb.length} cases`);
  const many = ra.length > 1 || rb.length > 1;
  let reordered = false;
  for (const { a, b } of pairRenderables(ra, rb)) {
    if (a && b && a.index !== b.index) reordered = true;
    if (!a) { parts.push(`case ${b.index} added`); continue; }
    if (!b) { parts.push(`case ${a.index} removed`); continue; }
    const name = many ? (a.index === b.index ? `case ${b.index} ` : `case ${b.index} (was ${a.index}) `) : '';
    if (a.kind !== b.kind) { parts.push(`${name}drawn as ${b.kind}, was ${a.kind}`); continue; }
    const d = diffRenderables(a, b);
    const bits = [];
    if (d.size) bits.push(`size ${d.size.before.width}×${d.size.before.height} → ${d.size.after.width}×${d.size.after.height}`);
    const c = countChanges(d.elements);
    if (c) bits.push(c);
    if (d.palette.length) bits.push(`${d.palette.length} palette colour${d.palette.length === 1 ? '' : 's'}`);
    if (d.loose) bits.push('ungrouped ops');
    if (bits.length) parts.push(name + bits.join(', '));
  }
  const unknown = [...new Set([...ra, ...rb].flatMap(unsupportedFor))].sort();
  if (unknown.length) parts.push(`not drawn by fixture-diff: ${unknown.join(', ')}`);
  if (parts.length === 0 && reordered && ra.length === rb.length) parts.push('cases reordered');
  if (parts.length === 0) parts.push(JSON.stringify(before) === JSON.stringify(after) ? 'unchanged' : 'other fields');
  return `${stage}: ${parts.join('; ')}`;
}

/**
 * Groups changed files into fixtures. `changes`: [{path, status}] under conformance/fixtures;
 * `readBefore`/`readAfter`: Map path -> text; `diffs`: Map path -> unified hunks.
 * Returns fixtures sorted by name, each `{name, family, status, files, pictures, summary, source}`.
 */
export function collectFixtures({ changes, before, after, diffs, maxDiffLines = 800, maxPictures = DEFAULT_MAX_PICTURES, fixturesDir = 'conformance/fixtures' }) {
  const byFixture = new Map();
  for (const c of changes) {
    const rel = c.path.slice(fixturesDir.length + 1);
    const slash = rel.lastIndexOf('/');
    if (slash < 0) continue; // a file directly in fixtures/: not a fixture's
    const name = rel.slice(0, slash);
    const file = rel.slice(slash + 1);
    if (!byFixture.has(name)) byFixture.set(name, []);
    byFixture.get(name).push({ ...c, file });
  }
  const fixtures = [];
  let pictured = 0;
  for (const name of [...byFixture.keys()].sort()) {
    const entries = byFixture.get(name);
    const dirPath = `${fixturesDir}/${name}`;
    const meta = entries.find((e) => e.file === 'fixture.json');
    // A directory is a fixture only when it holds a fixture.json on one side or the other.
    const isFixture = meta || before.has(`${dirPath}/fixture.json`) || after.has(`${dirPath}/fixture.json`);
    if (!isFixture) continue;
    const status = meta && meta.status === 'A' ? 'added' : meta && meta.status === 'D' ? 'removed' : 'modified';
    const files = entries.map((e) => {
      const raw = diffs.get(e.path) ?? '';
      const { text, truncated } = truncateDiff(raw, maxDiffLines);
      return { file: e.file, role: fileRole(e.file), status: e.status, diff: text, truncated, ...countLines(raw) };
    });
    files.sort((a, b) => ROLE_ORDER[a.role] - ROLE_ORDER[b.role] || (a.file < b.file ? -1 : 1));
    const pictures = [];
    const summary = [];
    for (const stage of PICTURE_STAGES) {
      const e = entries.find((x) => x.file === `${stage}.json`);
      if (!e) continue;
      const b = parseJson(before.get(e.path));
      const a = parseJson(after.get(e.path));
      summary.push(stageSummary(stage, b, a));
      if (pictured < maxPictures) pictures.push({ stage, before: b, after: a });
    }
    if (pictures.length) pictured++;
    for (const f of files) {
      if (f.role === 'expected' && !PICTURE_STAGES.includes(f.file.replace(/\.json$/, ''))) summary.push(`${f.file.replace(/\.json$/, '')}: +${f.add} −${f.del}`);
    }
    if (!files.some((f) => f.role === 'expected')) summary.push('inputs only');
    const sourcePath = `${dirPath}/source.mmd`;
    fixtures.push({
      name,
      family: name.split('/')[0],
      status,
      expectedChanged: files.some((f) => f.role === 'expected'),
      files,
      pictures,
      picturesOmitted: pictures.length === 0 && entries.some((e) => PICTURE_STAGES.includes(e.file.replace(/\.json$/, ''))),
      summary: summary.filter(Boolean),
      source: after.get(sourcePath) ?? before.get(sourcePath) ?? null,
    });
  }
  return fixtures;
}

function familyCounts(fixtures) {
  const fam = new Map();
  for (const f of fixtures) {
    if (!fam.has(f.family)) fam.set(f.family, { fixtures: 0, stages: new Map() });
    const e = fam.get(f.family);
    e.fixtures++;
    for (const file of f.files) {
      if (file.role !== 'expected') continue;
      const s = file.file.replace(/\.json$/, '');
      e.stages.set(s, (e.stages.get(s) || 0) + 1);
    }
  }
  return fam;
}

const COMMENT_MARKER = '<!-- merfolk-fixture-diff -->';

/** The pull request comment: what changed, by family, and where the pictures are. */
export function markdownSummary(data, { runUrl, maxListed = 150 } = {}) {
  const fixtures = data.fixtures;
  const lines = [COMMENT_MARKER];
  const where = runUrl ? `the **fixture-diff-report** artifact of [this run](${runUrl})` : 'the fixture-diff report';
  const expected = fixtures.filter((f) => f.expectedChanged);
  if (fixtures.length === 0) {
    lines.push('### Conformance fixtures: no expected output changed', '');
    lines.push(`Base \`${data.base.short}\` → head \`${data.head.short}\`.`);
    return lines.join('\n') + '\n';
  }
  const fam = familyCounts(fixtures);
  lines.push(`### Conformance fixtures changed: ${expected.length} with new expected output${fixtures.length > expected.length ? `, ${fixtures.length - expected.length} with inputs only` : ''} (${fam.size} famil${fam.size === 1 ? 'y' : 'ies'})`, '');
  lines.push(`Base \`${data.base.short}\` → head \`${data.head.short}\`. Before-and-after pictures, overlays and JSON diffs: ${where} (download, unzip, open \`fixture-diff.html\`).`, '');
  const omitted = fixtures.filter((f) => f.picturesOmitted).length;
  if (omitted) lines.push(`**${omitted} fixture${omitted === 1 ? '' : 's'} shown without pictures** (the report's \`--max-pictures\` limit): only their JSON diffs are in the report.`, '');
  lines.push('| Family | Fixtures | Expected files changed |', '|---|---:|---|');
  for (const [name, e] of [...fam.entries()].sort()) {
    const stages = [...e.stages.entries()].map(([s, n]) => `${s} ${n}`).join(', ') || 'inputs only';
    lines.push(`| \`${name}\` | ${e.fixtures} | ${stages} |`);
  }
  lines.push('', `<details><summary>Every fixture (${fixtures.length})</summary>`, '');
  for (const f of fixtures.slice(0, maxListed)) {
    const tag = f.status === 'modified' ? '' : ` (${f.status})`;
    lines.push(`- \`${f.name}\`${tag}: ${f.summary.join('; ').replace(/\|/g, '\\|') || 'changed'}`);
  }
  if (fixtures.length > maxListed) lines.push(`- … and ${fixtures.length - maxListed} more in the report`);
  lines.push('', '</details>');
  return lines.join('\n') + '\n';
}

function readAsset(name) {
  return fs.readFileSync(path.join(HERE, name), 'utf8');
}

/** The browser code: the SVG writer and the report's client, as one module script with imports and exports dropped. */
function clientScript() {
  const svg = readAsset('scene-svg.mjs').replace(/^export /gm, '');
  const client = readAsset('report-client.mjs').replace(/^import .*$/gm, '').replace(/^export /gm, '');
  return `${svg}\n${client}`;
}

/** JSON for a `<script type="application/json">`: nothing in it can close the element. */
function embedJson(value) {
  return JSON.stringify(value)
    .replace(/</g, "\\u003c");
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
}

/** The self-contained HTML page for `data` (mode `diff` or `view`). */
export function html(data) {
  const title = data.mode === 'diff' ? `Fixture diff: ${data.base.short} → ${data.head.short}` : `Scene viewer: ${data.title}`;
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<style>
${readAsset('report.css')}
</style>
</head>
<body>
<div id="app"><p class="loading">Loading…</p></div>
<script type="application/json" id="data">${embedJson(data)}</script>
<script type="module">
${clientScript()}
</script>
</body>
</html>
`;
}
