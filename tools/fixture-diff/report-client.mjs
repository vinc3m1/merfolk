// The fixture-diff report and scene viewer in the browser. report.mjs inlines this after scene-svg.mjs
// (imports and exports dropped), with the data in <script id="data">. Pictures are drawn on demand,
// when a fixture is opened, so a report of hundreds of fixtures opens at once.

import { diffRenderables, pairLabel, pairRenderables, renderables, renderableToSvg, unsupportedFor } from './scene-svg.mjs';

const DATA = JSON.parse(document.getElementById('data').textContent);
const SVG_NS = 'http://www.w3.org/2000/svg';
const PAD = 4;

function stored(key, fallback) {
  try {
    return localStorage.getItem('fixture-diff.' + key) ?? fallback;
  } catch {
    return fallback;
  }
}

function store(key, value) {
  try {
    localStorage.setItem('fixture-diff.' + key, value);
  } catch {
    // private mode: not remembered
  }
}

// `?scheme=dark&view=overlay&marks=off` in the URL wins over what this browser remembers.
const QUERY = new URLSearchParams(location.search);

const state = {
  scheme: QUERY.get('scheme') || stored('scheme', DATA.mode === 'view' ? 'both' : 'light'),
  view: QUERY.get('view') || stored('view', 'side'),
  marks: (QUERY.get('marks') || stored('marks', 'on')) === 'on',
  filter: '',
  expectedOnly: false,
};

/** Cards whose body has been built, so a setting change can rebuild them. */
const built = new Set();

function h(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'html') e.innerHTML = v;
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c == null || c === false) continue;
    e.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return e;
}

function schemes() {
  return state.scheme === 'both' ? ['light', 'dark'] : [state.scheme];
}

let svgCounter = 0;

function svgFor(r, scheme, marks) {
  svgCounter++;
  return renderableToSvg(r, { scheme, pad: PAD, marks: state.marks ? marks : [], guides: true, idPrefix: `s${svgCounter}_` });
}

/** An SVG string in a figure that toggles between fit-to-width and actual size on click; hovering names the element. */
function figure(caption, svg, status) {
  const pic = h('div', { class: 'pic', title: 'Click: actual size / fit' });
  pic.innerHTML = svg;
  pic.addEventListener('click', () => pic.classList.toggle('actual'));
  const hover = h('div', { class: 'hover' }, '\u00a0');
  pic.addEventListener('mousemove', (ev) => {
    const g = ev.target.closest && ev.target.closest('[data-element]');
    hover.textContent = g ? g.getAttribute('data-element') : '\u00a0';
  });
  return h('figure', { class: status ? `fig ${status}` : 'fig' }, h('figcaption', {}, caption), pic, hover);
}

function placeholder(caption, text) {
  return h('figure', { class: 'fig empty' }, h('figcaption', {}, caption), h('div', { class: 'pic none' }, text));
}

function marksFor(changes, side) {
  const out = [];
  for (const c of changes.elements) {
    const box = side === 'before' ? c.before : c.after;
    if (!box) continue;
    out.push({ box, kind: c.change === 'added' || c.change === 'removed' ? c.change : 'changed' });
  }
  return out;
}

// ---- Overlays ---------------------------------------------------------------------------------------

function loadImage(svg) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(new Blob([svg], { type: 'image/svg+xml;charset=utf-8' }));
    const img = new Image();
    img.onload = () => resolve({ img, url });
    img.onerror = () => reject(new Error('could not load the SVG as an image'));
    img.src = url;
  });
}

function sizeOf(r) {
  return { w: r.data.width + 2 * PAD, h: r.data.height + 2 * PAD };
}

/** The background colour of a renderable as [r, g, b]. */
function backgroundRgb(r, scheme) {
  let hex = '#ffffff';
  if (r.kind === 'scene') {
    const p = r.data.palettes && r.data.palettes[scheme];
    if (p && /^#[0-9a-f]{6}/i.test(p.background || '')) hex = p.background;
  } else if (scheme === 'dark') {
    hex = '#0b1020';
  }
  return [parseInt(hex.slice(1, 3), 16), parseInt(hex.slice(3, 5), 16), parseInt(hex.slice(5, 7), 16)];
}

/**
 * The pixel overlay: both pictures drawn into one frame (top-left aligned). Unchanged pixels are the
 * after picture, faded; changed pixels are red where only the before picture had ink, green where only
 * the after one has, amber where both have different ink.
 */
async function pixelOverlay(a, b, scheme) {
  const out = h('div', { class: 'overlay' });
  const sa = sizeOf(a);
  const sb = sizeOf(b);
  const w = Math.max(sa.w, sb.w);
  const hgt = Math.max(sa.h, sb.h);
  const scale = Math.max(0.25, Math.min(2, 2400 / w, 2400 / hgt));
  const cw = Math.max(1, Math.round(w * scale));
  const ch = Math.max(1, Math.round(hgt * scale));
  const bg = backgroundRgb(b, scheme);
  const draw = async (r) => {
    const canvas = document.createElement('canvas');
    canvas.width = cw;
    canvas.height = ch;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    ctx.fillStyle = `rgb(${bg.join(',')})`;
    ctx.fillRect(0, 0, cw, ch);
    const { img, url } = await loadImage(renderableToSvg(r, { scheme, pad: PAD }));
    const s = sizeOf(r);
    ctx.drawImage(img, 0, 0, s.w * scale, s.h * scale);
    URL.revokeObjectURL(url);
    return ctx.getImageData(0, 0, cw, ch);
  };
  const [da, db] = await Promise.all([draw(a), draw(b)]);
  const result = new ImageData(cw, ch);
  const pa = da.data;
  const pb = db.data;
  const po = result.data;
  let changed = 0;
  let slight = 0;
  const ink = (p, i) => Math.abs(p[i] - bg[0]) + Math.abs(p[i + 1] - bg[1]) + Math.abs(p[i + 2] - bg[2]) > 48;
  for (let i = 0; i < po.length; i += 4) {
    const d = Math.abs(pa[i] - pb[i]) + Math.abs(pa[i + 1] - pb[i + 1]) + Math.abs(pa[i + 2] - pb[i + 2]);
    // Both pictures come from the same writer in the same browser, so equal scenes give equal pixels:
    // any difference is a change. Over 36 (summed over the channels) it is one the eye sees; below it
    // (a colour nudged by a step or two) it is counted apart and drawn amber too, so it is not missed.
    if (d > 0) {
      if (d > 36) changed++;
      else slight++;
      const ia = ink(pa, i);
      const ib = ink(pb, i);
      const c = d <= 36 ? [217, 119, 6] : ia && !ib ? [220, 38, 38] : !ia && ib ? [22, 163, 74] : [217, 119, 6];
      po[i] = c[0];
      po[i + 1] = c[1];
      po[i + 2] = c[2];
    } else {
      // Faded towards the background, so the changes stand out.
      po[i] = Math.round(bg[0] * 0.7 + pb[i] * 0.3);
      po[i + 1] = Math.round(bg[1] * 0.7 + pb[i + 1] * 0.3);
      po[i + 2] = Math.round(bg[2] * 0.7 + pb[i + 2] * 0.3);
    }
    po[i + 3] = 255;
  }
  const canvas = document.createElement('canvas');
  canvas.width = cw;
  canvas.height = ch;
  canvas.getContext('2d').putImageData(result, 0, 0);
  canvas.style.width = `${w}px`;
  const pct = (n) => {
    const v = (100 * n) / (cw * ch);
    return v < 0.01 && n ? '<0.01' : v.toFixed(2);
  };
  const count = changed === 0 && slight === 0
    ? ' No pixel differs.'
    : ` ${changed.toLocaleString()} pixels differ visibly (${pct(changed)}%), ${slight.toLocaleString()} slightly (${pct(slight)}%, amber).`;
  out.append(
    h('div', { class: 'legend' },
      h('span', { class: 'key removed' }, 'only before'), h('span', { class: 'key added' }, 'only after'),
      h('span', { class: 'key changed' }, 'both, different'),
      h('span', { class: slight && !changed ? 'error' : 'muted' }, count)),
    h('div', { class: 'pic' }, canvas),
  );
  return out;
}

function onionSkin(a, b, scheme) {
  const sa = sizeOf(a);
  const sb = sizeOf(b);
  const before = h('div', { class: 'layer' });
  before.innerHTML = renderableToSvg(a, { scheme, pad: PAD });
  const after = h('div', { class: 'layer top' });
  after.innerHTML = renderableToSvg(b, { scheme, pad: PAD });
  after.style.opacity = '0.5';
  const stack = h('div', { class: 'stack' }, before, after);
  stack.style.width = `${Math.max(sa.w, sb.w)}px`;
  stack.style.height = `${Math.max(sa.h, sb.h)}px`;
  const slider = h('input', { type: 'range', min: '0', max: '100', value: '50', 'aria-label': 'After opacity' });
  slider.addEventListener('input', () => {
    after.style.opacity = String(slider.value / 100);
  });
  return h('div', { class: 'overlay' }, h('label', { class: 'legend' }, 'before ', slider, ' after'), h('div', { class: 'pic' }, stack));
}

// ---- One picture pair -------------------------------------------------------------------------------

/** A warning that the pictures leave something out (SCENE_FORMAT in scene-svg.mjs), or null. */
function unsupportedNote(a, b) {
  const unknown = [...new Set([...unsupportedFor(a), ...unsupportedFor(b)])].sort();
  if (!unknown.length) return null;
  return h('p', { class: 'error' }, `Unsupported ops: fixture-diff's SVG writer does not draw ${unknown.join(', ')}. The pictures leave it out (magenta frame), so they can look the same while the scene changed; read the JSON diff, and teach scene-svg.mjs the new op.`);
}

function changeTable(changes) {
  const rows = changes.elements;
  const extra = [];
  if (changes.size) extra.push(`scene size ${changes.size.before.width}×${changes.size.before.height} → ${changes.size.after.width}×${changes.size.after.height}`);
  if (changes.palette.length) extra.push(`palette: ${changes.palette.map((p) => `${p.scheme} ${p.token} ${p.before ?? '∅'} → ${p.after ?? '∅'}`).join(', ')}`);
  if (changes.loose) extra.push('ops outside any element group changed');
  if (!rows.length && !extra.length) return h('p', { class: 'muted' }, 'No element moved, changed size or was redrawn; see the JSON diff.');
  const table = h('table', { class: 'changes' },
    h('thead', {}, h('tr', {}, h('th', {}, 'Element'), h('th', {}, 'Kind'), h('th', {}, 'Change'), h('th', {}, 'Detail'))),
    h('tbody', {}, rows.map((r) => h('tr', { class: r.change }, h('td', {}, h('code', {}, r.id)), h('td', {}, r.kind), h('td', {}, h('span', { class: `chip ${r.change}` }, r.change)), h('td', {}, r.detail)))),
  );
  const body = h('div', {}, extra.map((t) => h('p', { class: 'muted' }, t)), rows.length ? table : null);
  if (rows.length > 10) return h('details', { class: 'changes-box' }, h('summary', {}, `${rows.length} elements changed`), body);
  return body;
}

/**
 * The schemes to draw a pair in: the chosen ones, or light and dark both when the palette changed
 * only in a scheme not chosen (a dark-only token change is invisible in the light pictures).
 */
function pairSchemes(changes) {
  const shown = schemes();
  if (!changes || !changes.palette.length) return { list: shown, note: null };
  const affected = [...new Set(changes.palette.map((p) => p.scheme))];
  if (affected.some((s) => shown.includes(s))) return { list: shown, note: null };
  return { list: ['light', 'dark'], note: `Shown in light and dark: the palette changed in ${affected.join(' and ')} only.` };
}

function pair(label, a, b) {
  const box = h('div', { class: 'pair' });
  const changes = a && b && a.kind === b.kind ? diffRenderables(a, b) : null;
  const head = h('div', { class: 'pair-head' }, h('h4', {}, label));
  const drawIn = pairSchemes(changes);
  box.append(head);
  if (drawIn.note) box.append(h('p', { class: 'muted' }, drawIn.note));
  const unknown = unsupportedNote(a, b);
  if (unknown) box.append(unknown);
  if (changes) box.append(changeTable(changes));
  const area = h('div', { class: 'area' });
  const modes = a && b && a.kind === b.kind ? ['side', 'overlay', 'onion'] : ['side'];
  const names = { side: 'Side by side', overlay: 'Pixel overlay', onion: 'Onion skin' };
  let mode = modes.includes(state.view) ? state.view : 'side';
  const tabs = h('div', { class: 'tabs', role: 'tablist' });
  const show = async () => {
    for (const t of tabs.children) t.setAttribute('aria-selected', String(t.dataset.mode === mode));
    area.replaceChildren();
    for (const scheme of drawIn.list) {
      const row = h('div', { class: `row ${scheme}` });
      area.append(row);
      if (mode === 'side') {
        row.append(
          a ? figure(`before · ${scheme}`, svgFor(a, scheme, changes ? marksFor(changes, 'before') : []), 'before') : placeholder(`before · ${scheme}`, 'not there'),
          b ? figure(`after · ${scheme}`, svgFor(b, scheme, changes ? marksFor(changes, 'after') : []), 'after') : placeholder(`after · ${scheme}`, 'not there'),
        );
      } else if (mode === 'onion') {
        row.append(onionSkin(a, b, scheme));
      } else {
        row.append(h('p', { class: 'muted' }, 'Comparing pixels…'));
        try {
          row.replaceChildren(await pixelOverlay(a, b, scheme));
        } catch (e) {
          row.replaceChildren(h('p', { class: 'error' }, String(e)));
        }
      }
    }
  };
  if (modes.length > 1) {
    for (const m of modes) {
      tabs.append(h('button', { role: 'tab', 'data-mode': m, onclick: () => { mode = m; store('view', m); show(); } }, names[m]));
    }
    head.append(tabs);
  }
  box.append(area);
  show();
  return box;
}

// ---- Diff mode --------------------------------------------------------------------------------------

function diffPre(text) {
  const pre = h('pre', { class: 'diff' });
  for (const line of text.split('\n')) {
    if (line === '') continue;
    const cls = line.startsWith('@@') ? 'hunk' : line.startsWith('+') ? 'add' : line.startsWith('-') ? 'del' : line.startsWith('\\') ? 'note' : 'ctx';
    pre.append(h('span', { class: cls }, line), '\n');
  }
  return pre;
}

function fileBlock(f) {
  const d = h('details', { class: 'file' },
    h('summary', {}, h('code', {}, f.file), ' ', h('span', { class: `chip ${f.role}` }, f.role),
      f.status !== 'M' ? h('span', { class: 'chip' }, f.status === 'A' ? 'added' : 'deleted') : null,
      h('span', { class: 'add' }, ` +${f.add}`), h('span', { class: 'del' }, ` −${f.del}`)));
  d.addEventListener('toggle', () => {
    if (!d.open || d.dataset.built) return;
    d.dataset.built = '1';
    d.append(diffPre(f.diff || '(no textual difference)\n'));
    if (f.truncated) d.append(h('p', { class: 'muted' }, `… ${f.truncated} more lines; run fixture-diff locally or git diff for all of it.`));
  });
  return d;
}

function buildDiffBody(fx, body) {
  body.replaceChildren();
  for (const p of fx.pictures) {
    const ra = renderables(p.stage, p.before);
    const rb = renderables(p.stage, p.after);
    for (const { a, b } of pairRenderables(ra, rb)) {
      const name = pairLabel(a, b);
      body.append(pair(`${p.stage}.json${name !== p.stage ? ' · ' + name : ''}`, a, b));
    }
  }
  if (fx.picturesOmitted) body.append(h('p', { class: 'muted' }, 'Pictures left out: the report reached its picture limit (--max-pictures). The JSON diffs are below.'));
  if (fx.source != null) {
    body.append(h('details', { class: 'file' }, h('summary', {}, h('code', {}, 'source.mmd'), ' ', h('span', { class: 'chip input' }, 'source')), h('pre', { class: 'source' }, fx.source)));
  }
  body.append(h('div', { class: 'files' }, fx.files.map(fileBlock)));
}

function card(fx, open, builder) {
  const body = h('div', { class: 'card-body' });
  const statusChip = fx.status && fx.status !== 'modified' ? h('span', { class: `chip ${fx.status === 'added' ? 'added' : 'removed'}` }, fx.status) : null;
  const d = h('details', { class: 'card', id: `fx-${fx.name}`, 'data-name': fx.name },
    h('summary', {}, statusChip, h('code', { class: 'name' }, fx.name), ' ',
      h('span', { class: 'summary' }, (fx.summary || []).join(' · '))),
    body);
  const build = () => {
    builder(fx, body);
    built.add({ fx, body, builder, d });
  };
  d.addEventListener('toggle', () => {
    if (d.open && !d.dataset.built) {
      d.dataset.built = '1';
      build();
    }
  });
  if (open) d.open = true;
  return d;
}

function rebuildOpen() {
  for (const b of built) {
    if (b.d.open) b.builder(b.fx, b.body);
    else {
      delete b.d.dataset.built;
      built.delete(b);
    }
  }
}

function toolbar(extra) {
  const scheme = h('select', { 'aria-label': 'Colour scheme', onchange: (e) => { state.scheme = e.target.value; store('scheme', state.scheme); rebuildOpen(); } },
    ['light', 'dark', 'both'].map((s) => h('option', { value: s, selected: state.scheme === s }, s === 'both' ? 'Light and dark' : s[0].toUpperCase() + s.slice(1))));
  const marks = h('label', {}, h('input', { type: 'checkbox', checked: state.marks, onchange: (e) => { state.marks = e.target.checked; store('marks', state.marks ? 'on' : 'off'); rebuildOpen(); } }), ' Mark changed elements');
  return h('div', { class: 'toolbar' }, h('label', {}, 'Scheme ', scheme), DATA.mode === 'diff' ? marks : null, extra);
}

function renderDiff(app) {
  const fixtures = DATA.fixtures;
  const families = new Map();
  for (const f of fixtures) {
    if (!families.has(f.family)) families.set(f.family, []);
    families.get(f.family).push(f);
  }
  const expected = fixtures.filter((f) => f.expectedChanged).length;
  const omitted = fixtures.filter((f) => f.picturesOmitted).length;
  app.append(
    h('header', {},
      h('h1', {}, 'Conformance fixture diff'),
      h('p', { class: 'muted' }, 'Base ', h('code', {}, DATA.base.label), ' → head ', h('code', {}, DATA.head.label)),
      h('p', {}, fixtures.length === 0
        ? 'No conformance fixture changed.'
        : `${expected} fixture${expected === 1 ? '' : 's'} with new expected output${fixtures.length > expected ? `, ${fixtures.length - expected} with inputs only` : ''}, in ${families.size} famil${families.size === 1 ? 'y' : 'ies'}.`),
      omitted ? h('p', { class: 'error' }, `${omitted} fixture${omitted === 1 ? '' : 's'} shown without pictures (--max-pictures): JSON diffs only.`) : null),
  );
  if (fixtures.length === 0) return;
  const filter = h('input', { type: 'search', placeholder: 'Filter fixtures', 'aria-label': 'Filter fixtures' });
  const sections = [];
  const apply = () => {
    const q = filter.value.trim().toLowerCase();
    for (const s of sections) {
      let shown = 0;
      for (const c of s.cards) {
        const ok = (!q || c.fx.name.toLowerCase().includes(q)) && (!state.expectedOnly || c.fx.expectedChanged);
        c.el.hidden = !ok;
        if (ok) shown++;
      }
      s.el.hidden = shown === 0;
    }
  };
  filter.addEventListener('input', apply);
  const expectedOnly = h('label', {}, h('input', { type: 'checkbox', onchange: (e) => { state.expectedOnly = e.target.checked; apply(); } }), ' Expected output only');
  const expandAll = h('button', { onclick: () => document.querySelectorAll('details.card:not([hidden])').forEach((d) => { d.open = true; }) }, 'Open all');
  const collapseAll = h('button', { onclick: () => document.querySelectorAll('details.card').forEach((d) => { d.open = false; }) }, 'Close all');
  app.append(toolbar([filter, expectedOnly, expandAll, collapseAll]));
  app.append(h('nav', { class: 'families' }, [...families.entries()].map(([name, list]) => h('a', { href: `#fam-${name}` }, `${name} (${list.length})`))));
  const openAll = fixtures.length <= 12;
  for (const [name, list] of families) {
    const cards = list.map((fx) => ({ fx, el: card(fx, openAll, buildDiffBody) }));
    const el = h('section', { class: 'family', id: `fam-${name}` }, h('h2', {}, name, h('span', { class: 'muted' }, ` ${list.length}`)), cards.map((c) => c.el));
    sections.push({ el, cards });
    app.append(el);
  }
}

// ---- View mode --------------------------------------------------------------------------------------

function elementTable(r, holder) {
  const rows = r.kind === 'scene'
    ? (r.data.elements || []).map((e) => ({ id: e.id, kind: e.kind, label: e.accessibilityLabel, box: e.bounds }))
    : [...(r.data.nodes || []).map((n) => ({ id: n.id, kind: 'node', label: '', box: { x: n.centerX - n.width / 2, y: n.centerY - n.height / 2, width: n.width, height: n.height } })),
      ...(r.data.clusters || []).map((c) => ({ id: c.id, kind: 'cluster', label: '', box: c.box }))];
  if (!rows.length) return null;
  const highlight = (box) => {
    for (const svg of holder.querySelectorAll('svg')) {
      svg.querySelectorAll('.hl').forEach((n) => n.remove());
      if (!box) continue;
      const rect = document.createElementNS(SVG_NS, 'rect');
      rect.setAttribute('class', 'hl');
      rect.setAttribute('x', box.x - 2);
      rect.setAttribute('y', box.y - 2);
      rect.setAttribute('width', box.width + 4);
      rect.setAttribute('height', box.height + 4);
      svg.append(rect);
    }
  };
  const fmt = (b) => (b ? `${b.x}, ${b.y} · ${b.width}×${b.height}` : '');
  return h('details', { class: 'changes-box' }, h('summary', {}, `${rows.length} elements (hover a row to find it)`),
    h('table', { class: 'changes' },
      h('thead', {}, h('tr', {}, h('th', {}, 'Element'), h('th', {}, 'Kind'), h('th', {}, 'Label'), h('th', {}, 'Bounds'))),
      h('tbody', {}, rows.map((row) => h('tr', { onmouseenter: () => highlight(row.box), onmouseleave: () => highlight(null) },
        h('td', {}, h('code', {}, row.id)), h('td', {}, row.kind), h('td', {}, row.label), h('td', {}, fmt(row.box)))))));
}

function buildViewBody(item, body) {
  body.replaceChildren();
  if (item.error) body.append(h('p', { class: 'error' }, item.error));
  for (const d of item.diagnostics || []) {
    body.append(h('p', { class: `diag ${d.severity}` }, `${d.code} ${d.severity}: ${d.message} (line ${d.range.startLine}, column ${d.range.startColumn})`));
  }
  for (const p of item.pictures) {
    for (const r of renderables(p.stage, p.data)) {
      const holder = h('div', { class: 'row' });
      for (const scheme of schemes()) holder.append(figure(`${p.stage === r.label ? p.stage : p.stage + ' · ' + r.label} · ${scheme}`, svgFor(r, scheme, []), null));
      body.append(h('div', { class: 'pair' }, h('div', { class: 'pair-head' }, h('h4', {}, `${p.stage}.json${r.label !== p.stage ? ' · ' + r.label : ''}`), h('span', { class: 'muted' }, `${r.data.width} × ${r.data.height} pt`)), unsupportedNote(r, null), holder, elementTable(r, holder)));
    }
  }
  if (!item.pictures.length && !item.error) body.append(h('p', { class: 'muted' }, 'This fixture has no scene, layout or adapt stage to draw.'));
  if (item.source != null) body.append(h('details', { class: 'file', open: true }, h('summary', {}, h('code', {}, 'source.mmd')), h('pre', { class: 'source' }, item.source)));
}

function renderView(app) {
  app.append(h('header', {}, h('h1', {}, 'Scene viewer'), h('p', { class: 'muted' }, DATA.title), DATA.note ? h('p', { class: 'muted' }, DATA.note) : null));
  app.append(toolbar([]));
  const open = DATA.items.length <= 12;
  for (const item of DATA.items) app.append(card({ ...item, summary: item.summary || [] }, open, buildViewBody));
}

const app = document.getElementById('app');
app.replaceChildren();
if (DATA.mode === 'diff') renderDiff(app);
else renderView(app);
if (location.hash) {
  const target = document.getElementById(decodeURIComponent(location.hash.slice(1)));
  if (target && target.tagName === 'DETAILS') target.open = true;
  if (target) target.scrollIntoView();
}
