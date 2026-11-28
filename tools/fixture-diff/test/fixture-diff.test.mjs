// Tests for tools/fixture-diff: `node --test tools/fixture-diff/test/fixture-diff.test.mjs`.

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { buildDiffData } from '../fixture-diff.mjs';
import { html, markdownSummary, stageSummary } from '../report.mjs';
import {
  SCENE_FORMAT, diffLayouts, diffScenes, layoutToSvg, pairLabel, pairRenderables, renderables, renderableToSvg, sceneToSvg, styleRuns, unsupportedIn,
} from '../scene-svg.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');

const PALETTES = {
  light: { background: '#ffffffff', lineColor: '#000000ff', mainBkg: '#eeeeee80', hidden: '#12345600' },
  dark: { background: '#000000ff', lineColor: '#ffffffff', mainBkg: '#222222ff', hidden: '#12345600' },
};

function el(id, x, y, w = 40, hgt = 20, label = id) {
  return {
    id, kind: 'node', bounds: { x, y, width: w, height: hgt }, hitShape: { type: 'roundedRect', box: { x, y, width: w, height: hgt }, cornerRadius: 0 },
    labelBounds: null, accessibilityLabel: label, accessibilityOrder: 0, parent: null, sourceRange: { start: 0, end: 1 },
  };
}

function rectGroup(id, x, y, fill = { token: 'mainBkg' }) {
  return { op: 'group', element: id, ops: [{ op: 'rect', x, y, width: 40, height: 20, cornerRadius: 4, fill, stroke: { color: { token: 'lineColor' }, width: 1, dash: [] } }] };
}

function scene(ops, elements, extra = {}) {
  return { width: 200, height: 100, palettes: PALETTES, ops, elements, report: { adaptations: [], measurerFallback: false }, ...extra };
}

test('every op kind is drawn as the renderers draw it', () => {
  const s = scene([
    rectGroup('node:A', 10, 10),
    { op: 'group', element: 'edge:A->B#0', ops: [
      { op: 'path', commands: [{ cmd: 'M', x: 0, y: 0 }, { cmd: 'L', x: 10, y: 0 }, { cmd: 'C', x1: 1, y1: 2, x2: 3, y2: 4, x: 5, y: 6 }, { cmd: 'Z' }], fill: null,
        stroke: { color: { token: 'lineColor' }, width: 2, dash: [3, 2] } },
      { op: 'path', commands: [{ cmd: 'M', x: 0, y: 0 }, { cmd: 'L', x: 50, y: 0 }], fill: null,
        stroke: { color: { token: 'lineColor' }, width: 4, dash: [], gradient: { x1: 0, y1: 0, x2: 50, y2: 0, from: { literal: '#ff0000ff' }, to: { literal: '#0000ff80' } } } },
      { op: 'ellipse', centerX: 5, centerY: 6, radiusX: 3, radiusY: 2, fill: { literal: '#00ff00ff' }, stroke: null },
      { op: 'rect', x: 0, y: 0, width: 1, height: 1, cornerRadius: 0, fill: { token: 'hidden' }, stroke: null },
      { op: 'rect', x: 0, y: 0, width: 1, height: 1, cornerRadius: 0, fill: { token: 'noSuchToken' }, stroke: { color: { token: 'lineColor' }, width: 0, dash: [] } },
    ] },
    { op: 'group', element: 'node:T', ops: [
      { op: 'text', text: 'Bold and <code>  ', size: 14, weight: 400, color: { token: 'lineColor' }, box: { x: 0, y: 0, width: 100, height: 17.5 },
        lines: [{ start: 0, end: 17, x: 10, baseline: 14, width: 90 }],
        spans: [{ start: 0, end: 4, weight: 700, italic: false, role: 'body' }, { start: 9, end: 15, weight: 400, italic: true, role: 'monospace' }] },
      { op: 'text', text: 'שלום עולם', size: 12, weight: 400, color: { token: 'lineColor' }, box: { x: 0, y: 0, width: 50, height: 15 },
        lines: [{ start: 0, end: 9, x: 0, baseline: 12, width: 50, rtl: true }], direction: 'rtl' },
      { op: 'text', text: 'Supercalifragilistic', size: 10, weight: 400, color: { token: 'lineColor' }, box: { x: 0, y: 0, width: 40, height: 25 },
        lines: [{ start: 0, end: 10, x: 0, baseline: 10, width: 40, hyphen: true }, { start: 10, end: 20, x: 0, baseline: 22.5, width: 40 }],
        rotation: { degrees: -90, x: 20, y: 12.5 } },
    ] },
  ], [el('node:A', 10, 10)]);
  const svg = sceneToSvg(s, { idPrefix: 't' });
  assert.match(svg, /^<svg xmlns="http:\/\/www.w3.org\/2000\/svg" viewBox="0 0 200 100"/);
  assert.match(svg, /<rect x="0" y="0" width="200" height="100" fill="#ffffff"\/>/, 'background');
  assert.match(svg, /<rect x="10" y="10" width="40" height="20" rx="4" ry="4" fill="#eeeeee" fill-opacity="0.502" stroke="#000000" stroke-width="1"\/>/);
  assert.match(svg, /<path d="M0 0L10 0C1 2 3 4 5 6Z" fill="none" stroke="#000000" stroke-width="2" stroke-dasharray="3 2"\/>/);
  assert.match(svg, /<linearGradient id="tg0" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="50" y2="0"><stop offset="0" stop-color="#ff0000" stop-opacity="1"\/><stop offset="1" stop-color="#0000ff" stop-opacity="0.502"\/>/);
  assert.match(svg, /stroke="url\(#tg0\)" stroke-width="4"/);
  assert.match(svg, /<ellipse cx="5" cy="6" rx="3" ry="2" fill="#00ff00" stroke="none"\/>/);
  assert.equal((svg.match(/<rect x="0" y="0" width="1"/g) || []).length, 0, 'alpha 0, a missing token and a zero-width stroke draw nothing');
  // Spans: bold, then plain, then italic monospace; trailing spaces dropped; the line fills its measured width.
  assert.match(svg, /<text x="55" y="14" text-anchor="middle" font-size="14" font-weight="400" fill="#000000" textLength="90" lengthAdjust="spacingAndGlyphs" xml:space="preserve"><tspan font-weight="700">Bold<\/tspan> and <tspan font-style="italic" font-family="[^"]+">&lt;code&gt;<\/tspan><\/text>/);
  assert.match(svg, /direction="rtl" unicode-bidi="embed"/);
  assert.match(svg, /<g transform="rotate\(-90 20 12.5\)"><text[^>]*>Supercalif-<\/text><text[^>]*>ragilistic<\/text><\/g>/);
  assert.match(sceneToSvg(s, { scheme: 'dark' }), /fill="#000000"\/>/, 'dark palette');
  assert.ok(!svg.includes('#ff00ff'), 'nothing unsupported');

  // This scene uses every op kind, path command and drawn field SCENE_FORMAT lists, so a new entry
  // there needs a case here, and the assertions above, before the corpus may use it.
  assert.deepEqual(unsupportedIn(s), []);
  const used = {};
  const note = (where, obj) => { if (obj) for (const k of Object.keys(obj)) (used[where] ??= new Set()).add(k); };
  const walk = (ops) => {
    for (const op of ops) {
      note(op.op, op);
      if (op.ops) walk(op.ops);
      for (const c of [op.fill, op.color, op.stroke && op.stroke.color, op.stroke && op.stroke.gradient && op.stroke.gradient.from]) note('color', c);
      note('stroke', op.stroke);
      note('gradient', op.stroke && op.stroke.gradient);
      for (const c of op.commands || []) note(c.cmd, c);
      for (const l of op.lines || []) note('line', l);
      for (const sp of op.spans || []) note('span', sp);
      note('rotation', op.rotation);
    }
  };
  walk(s.ops);
  for (const where of [...SCENE_FORMAT.ops, ...SCENE_FORMAT.commands, 'stroke', 'gradient', 'color', 'line', 'span', 'rotation']) {
    assert.deepEqual([...(used[where] || [])].sort(), [...SCENE_FORMAT.keys[where]].sort(), `${where}: every field the writer knows is in this test`);
  }
});

test('an op, path command or field the writer does not know is reported and framed, not dropped silently', () => {
  const s = scene([{ op: 'group', element: 'node:A', ops: [
    { op: 'polygon', x: 10, y: 10, width: 30, height: 20, points: [] },
    { op: 'path', commands: [{ cmd: 'M', x: 0, y: 0 }, { cmd: 'Q', x1: 1, y1: 1, x: 2, y: 2 }], fill: null,
      stroke: { color: { token: 'lineColor' }, width: 1, dash: [], cap: 'round' } },
    { op: 'text', text: 'a', size: 10, weight: 400, color: { token: 'lineColor', alpha: 0.5 }, box: { x: 0, y: 0, width: 6, height: 12 },
      lines: [{ start: 0, end: 1, x: 0, baseline: 10, width: 6, indent: 2 }] },
  ] }], [], { clip: { x: 0, y: 0 } });
  assert.deepEqual(unsupportedIn(s), ['color.alpha', 'line.indent', 'op polygon', 'path command Q', 'scene.clip', 'stroke.cap']);
  const svg = sceneToSvg(s);
  assert.match(svg, /<rect x="10" y="10" width="30" height="20" fill="none" stroke="#ff00ff"[^>]*><title>op polygon: not drawn by fixture-diff<\/title><\/rect>/);
  assert.match(svg, /<g data-element="fixture-diff:unsupported"><title>[^<]*<\/title><rect x="0" y="0" width="200" height="100" fill="none" stroke="#ff00ff"/);
  assert.match(svg, />not drawn: color.alpha, line.indent, op polygon, path command Q, scene.clip, stroke.cap<\/text>/);
  const before = scene([], []);
  assert.equal(stageSummary('scene', before, s), 'scene: 1 redrawn; not drawn by fixture-diff: color.alpha, line.indent, op polygon, path command Q, scene.clip, stroke.cap');
});

test('adapt cases pair by viewport, not by position', () => {
  const sc = (w) => scene([rectGroup('node:A', 10, 10)], [el('node:A', 10, 10)], { width: w });
  const c = (widthClass, policy, w, extra = {}) => ({ widthClass, minTextSize: 11, streaming: false, policy, prior: null, reading: [], report: {}, scene: sc(w), ...extra });
  const before = [c('w360', 'adaptive', 300), c('w600', 'adaptive', 500), c('w360', 'asAuthored', 400), c('w1000', 'adaptive', 900)];

  // One case inserted at the front: only that case is reported, and the rest pair with themselves.
  const inserted = [c('w480', 'adaptive', 450), ...before];
  assert.equal(stageSummary('adapt', before, inserted), 'adapt: 4 → 5 cases; case 1 added');
  const pairs = pairRenderables(renderables('adapt', before), renderables('adapt', inserted));
  assert.deepEqual(pairs.map(({ a, b }) => [a && a.index, b && b.index]), [[null, 1], [1, 2], [2, 3], [3, 4], [4, 5]]);
  assert.equal(pairLabel(pairs[0].a, pairs[0].b), 'case 1: w480, adaptive, added');
  assert.equal(pairLabel(pairs[1].a, pairs[1].b), 'case 2: w360, adaptive (case 1 before)');

  // One removed from the middle, one changed: the removed one stays where it stood.
  const removed = [before[0], before[2], { ...before[3], scene: sc(950) }];
  assert.equal(stageSummary('adapt', before, removed), 'adapt: 4 → 3 cases; case 2 removed; case 3 (was 4) size 900×100 → 950×100');
  assert.deepEqual(pairRenderables(renderables('adapt', before), renderables('adapt', removed)).map(({ a, b }) => [a && a.index, b && b.index]), [[1, 1], [2, null], [3, 2], [4, 3]]);

  // Reordered: nothing changed. Duplicate keys pair in order.
  assert.equal(stageSummary('adapt', before, [before[3], before[1], before[0], before[2]]), 'adapt: cases reordered');
  const twins = [c('w360', 'adaptive', 300), c('w360', 'adaptive', 310)];
  assert.equal(stageSummary('adapt', twins, [twins[0], c('w360', 'adaptive', 320)]), 'adapt: case 2 size 310×100 → 320×100');
  // A different prior is a different case.
  assert.equal(stageSummary('adapt', [c('w360', 'adaptive', 300)], [c('w360', 'adaptive', 300, { prior: { width: 1 } })]), 'adapt: case 1 added; case 1 removed');
});

test('style runs: the later span wins, and a surrogate pair stays whole', () => {
  const runs = styleRuns('abcdef', 400, [{ start: 0, end: 4, weight: 700 }, { start: 2, end: 6, italic: true, weight: 400 }]);
  assert.deepEqual(runs.map((r) => [r.start, r.end, r.weight, r.italic]), [[0, 2, 700, false], [2, 6, 400, true]]);
  const pair = styleRuns('a😀b', 400, [{ start: 0, end: 2, weight: 700 }]);
  assert.deepEqual(pair.map((r) => [r.start, r.end, r.weight]), [[0, 3, 700], [3, 4, 400]]);
});

test('element changes between two scenes', () => {
  const before = scene([rectGroup('node:A', 10, 10), rectGroup('node:B', 60, 10), rectGroup('node:C', 110, 10), rectGroup('node:D', 0, 50)],
    [el('node:A', 10, 10), el('node:B', 60, 10), el('node:C', 110, 10), el('node:D', 0, 50), el('node:E', 0, 80, 40, 20, 'E')]);
  const afterPalettes = { light: { ...PALETTES.light, lineColor: '#111111ff' }, dark: PALETTES.dark };
  const after = scene([rectGroup('node:A', 15, 10), rectGroup('node:B', 60, 10, { literal: '#ff0000ff' }), rectGroup('node:D', 0, 50), rectGroup('node:F', 0, 0)],
    [el('node:A', 15, 10), el('node:B', 60, 10), el('node:D', 0, 50, 50, 20), el('node:E', 0, 80, 40, 20, 'E2'), el('node:F', 0, 0)], { palettes: afterPalettes, width: 220 });
  const d = diffScenes(before, after);
  const byId = Object.fromEntries(d.elements.map((e) => [e.id, e]));
  assert.equal(byId['node:A'].change, 'moved');
  assert.equal(byId['node:A'].detail, 'by (5, 0)');
  assert.equal(byId['node:B'].change, 'redrawn');
  assert.equal(byId['node:C'].change, 'removed');
  assert.equal(byId['node:D'].change, 'resized');
  assert.equal(byId['node:E'].change, 'relabelled');
  assert.equal(byId['node:F'].change, 'added');
  assert.deepEqual(d.size, { before: { width: 200, height: 100 }, after: { width: 220, height: 100 } });
  assert.deepEqual(d.palette, [{ scheme: 'light', token: 'lineColor', before: '#000000ff', after: '#111111ff' }]);
  assert.equal(diffScenes(before, before).elements.length, 0);
});

test('element changes between two layouts', () => {
  const node = (id, cx) => ({ id, centerX: cx, centerY: 20, width: 40, height: 20 });
  const a = { width: 100, height: 50, nodes: [node('node:A', 20), node('node:B', 70)], clusters: [], edges: [{ id: 'edge:A->B#0', points: [{ x: 40, y: 20 }, { x: 50, y: 20 }], axes: [1, 1], sides: [1, 3], loop: null, loopSideways: false, label: null }] };
  const b = { ...a, nodes: [node('node:A', 25), node('node:B', 70)], edges: [{ ...a.edges[0], points: [{ x: 45, y: 20 }, { x: 47, y: 25 }, { x: 50, y: 20 }] }] };
  const d = diffLayouts(a, b);
  assert.deepEqual(d.elements.map((e) => [e.id, e.change]), [['node:A', 'moved'], ['edge:A->B#0', 'rerouted']]);
  assert.match(layoutToSvg(b), /<path d="M45 20L47 25L50 20"/);
});

test('every scene, layout and adapt file in the corpus draws', () => {
  const fixtures = path.join(ROOT, 'conformance/fixtures');
  let drawn = 0;
  const walk = (dir) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) walk(p);
      else if (/^(scene|layout|adapt)\.json$/.test(e.name)) {
        const stage = e.name.replace('.json', '');
        for (const r of renderables(stage, JSON.parse(fs.readFileSync(p, 'utf8')))) {
          // Every op kind, path command and field is one the writer knows (SCENE_FORMAT): a change to
          // the scene format fails here until scene-svg.mjs draws it.
          if (r.kind === 'scene') assert.deepEqual(unsupportedIn(r.data), [], `${p}: ${r.label}`);
          for (const scheme of ['light', 'dark']) {
            const svg = renderableToSvg(r, { scheme });
            assert.ok(svg.startsWith('<svg ') && svg.endsWith('</svg>'), p);
            assert.equal((svg.match(/<g[ >]/g) || []).length, (svg.match(/<\/g>/g) || []).length, `${p}: groups balanced`);
            assert.ok(!/NaN|undefined/.test(svg), `${p}: no NaN or undefined`);
          }
          drawn++;
        }
      }
    }
  };
  walk(fixtures);
  assert.ok(drawn > 500, `drew ${drawn}`);
});

function sh(cwd, ...args) {
  const r = spawnSync('git', ['-c', 'user.name=fixture-diff test', '-c', 'user.email=test@example.invalid', '-c', 'commit.gpgsign=false', ...args], { cwd, encoding: 'utf8' });
  assert.equal(r.status, 0, r.stderr);
  return r.stdout;
}

function put(root, rel, value) {
  const p = path.join(root, rel);
  fs.mkdirSync(path.dirname(p), { recursive: true });
  fs.writeFileSync(p, typeof value === 'string' ? value : JSON.stringify(value, null, 2) + '\n');
}

test('a report from a scratch repository: modified, added, removed and input-only fixtures', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'fixture-diff-'));
  try {
    sh(root, 'init', '-q', '-b', 'main');
    const meta = { description: 'x', licence: 'MIT', provenance: 'test', stages: ['scene'] };
    put(root, 'conformance/fixtures/fam-a/one/fixture.json', meta);
    put(root, 'conformance/fixtures/fam-a/one/source.mmd', 'flowchart TD\n  A\n');
    put(root, 'conformance/fixtures/fam-a/one/scene.json', scene([rectGroup('node:A', 10, 10)], [el('node:A', 10, 10)]));
    put(root, 'conformance/fixtures/fam-a/gone/fixture.json', meta);
    put(root, 'conformance/fixtures/fam-a/gone/scene.json', scene([], []));
    put(root, 'conformance/fixtures/fam-b/input/fixture.json', { ...meta, stages: ['model'] });
    put(root, 'conformance/fixtures/fam-b/input/source.mmd', 'pie\n');
    put(root, 'conformance/fixtures/fam-b/input/model.json', { model: null });
    put(root, 'conformance/README.md', 'not a fixture\n');
    sh(root, 'add', '-A');
    sh(root, 'commit', '-q', '-m', 'base');

    put(root, 'conformance/fixtures/fam-a/one/scene.json', scene([rectGroup('node:A', 30, 10)], [el('node:A', 30, 10)]));
    fs.rmSync(path.join(root, 'conformance/fixtures/fam-a/gone'), { recursive: true });
    put(root, 'conformance/fixtures/fam-b/input/source.mmd', 'pie title x\n');
    put(root, 'conformance/fixtures/fam-c/new/fixture.json', meta); // untracked
    put(root, 'conformance/fixtures/fam-c/new/scene.json', scene([], []));
    put(root, 'conformance/README.md', 'still not a fixture\n');

    const data = buildDiffData(root, {});
    assert.equal(data.base.rev, 'merge-base(HEAD, main)');
    assert.equal(data.head.label, 'working tree');
    const byName = Object.fromEntries(data.fixtures.map((f) => [f.name, f]));
    assert.deepEqual(Object.keys(byName), ['fam-a/gone', 'fam-a/one', 'fam-b/input', 'fam-c/new']);
    assert.equal(byName['fam-a/one'].status, 'modified');
    assert.deepEqual(byName['fam-a/one'].summary, ['scene: 1 moved']);
    assert.match(byName['fam-a/one'].files[0].diff, /^@@ /);
    assert.equal(byName['fam-a/gone'].status, 'removed');
    assert.equal(byName['fam-c/new'].status, 'added');
    assert.match(byName['fam-c/new'].files.find((f) => f.file === 'scene.json').diff, /^@@ -0,0 \+1,\d+ @@\n\+\{/);
    assert.equal(byName['fam-b/input'].expectedChanged, false);
    assert.deepEqual(byName['fam-b/input'].summary, ['inputs only']);

    // Two committed revisions give the same fixtures.
    sh(root, 'add', '-A');
    sh(root, 'commit', '-q', '-m', 'change');
    const committed = buildDiffData(root, { base: 'HEAD~1', head: 'HEAD' });
    assert.deepEqual(committed.fixtures.map((f) => [f.name, f.status, f.summary]), data.fixtures.map((f) => [f.name, f.status, f.summary]));

    const md = markdownSummary(committed, { runUrl: 'https://example.invalid/run/1' });
    assert.match(md, /^<!-- merfolk-fixture-diff -->\n### Conformance fixtures changed: 3 with new expected output, 1 with inputs only \(3 families\)/);
    assert.match(md, /`fam-a\/one`: scene: 1 moved/);
    assert.match(md, /\[this run\]\(https:\/\/example.invalid\/run\/1\)/);

    const page = html(committed);
    const json = /<script type="application\/json" id="data">([\s\S]*?)<\/script>/.exec(page)[1];
    assert.equal(JSON.parse(json).fixtures.length, 4);
    assert.ok(!/<\/script/i.test(json));
    assert.ok(!/^\s*(import|export) /m.test(page), 'the inlined module has no imports or exports left');

    // A picture limit below the changed fixtures: the rest are named, not dropped quietly.
    assert.doesNotMatch(md, /without pictures/);
    const capped = buildDiffData(root, { base: 'HEAD~1', head: 'HEAD', maxPictures: '1' });
    assert.deepEqual(capped.fixtures.filter((f) => f.picturesOmitted).map((f) => f.name), ['fam-a/one', 'fam-c/new']);
    assert.match(markdownSummary(capped), /\*\*2 fixtures shown without pictures\*\* \(the report's `--max-pictures` limit\)/);

    const labelled = buildDiffData(root, { base: 'HEAD~1', head: 'HEAD', headLabel: 'a'.repeat(40) });
    assert.equal(labelled.head.short, 'aaaaaaaaaa');
    assert.match(markdownSummary(labelled), /→ head `aaaaaaaaaa`/);

    const none = buildDiffData(root, { base: 'HEAD', head: 'HEAD' });
    assert.match(markdownSummary(none), /no expected output changed/);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
