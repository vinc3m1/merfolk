// SVG for merfolk's conformance JSON: `scene.json` ops, `layout.json` geometry, and the per-element
// differences between two scenes or layouts. No dependencies and no Node APIs: the same file runs in
// Node (the CLI) and is inlined into the HTML report, where it renders in the browser.
//
// The drawing follows the platform renderers (kotlin/merfolk-android SceneRenderer.kt and
// swift/Sources/MerfolkUIKit's SceneRenderer), op for op:
// - ops in order, groups flattened; fill before stroke; a null paint, a colour with alpha 0 and a
//   stroke of width 0 are not drawn; a missing token is transparent;
// - strokes with SVG's defaults (miter joins, limit 4, butt caps), dashes from the path start (SVG
//   repeats an odd list as the renderers do); a gradient stroke as a userSpaceOnUse linearGradient;
// - rects with circular corners, ellipses, paths with M/L/C/Z under the non-zero rule;
// - text line by line at the measured baselines, never re-wrapped: each line's visible run (trailing
//   whitespace dropped) with a hyphen when it ends inside a broken word, styled by the op's spans
//   (the later span wins, as TextSpan.styleRuns), in the line's direction, turned by `rotation`;
// - anything else (an op, command or field outside SCENE_FORMAT): a magenta dashed frame round the
//   picture naming what was left out, and a magenta box where an unknown op says it is.
//
// Text is the one approximation: the fixtures were measured with the test measurer
// (TestTextMeasurer, 0.6 em a character), not a real font. Each line is drawn with `textLength` set to
// its measured width, so every line covers exactly the box the core gave it whatever font the browser
// picks; glyph shapes are the browser's.

const BODY_FONT = '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif';
const MONO_FONT = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';

/**
 * The scene format this writer knows: every op kind, path command and field of `scene.json` it draws
 * or knowingly leaves out (element metadata, the report, the sticky bands' repeat copies, a text op's
 * box and paragraph direction, which the lines already carry). unsupportedIn reports anything else,
 * the report says so, and the picture gets a magenta frame; the corpus test fails when a fixture
 * holds anything outside these lists, so a new op, command or field cannot slip into the pictures
 * unseen.
 */
export const SCENE_FORMAT = {
  ops: ['group', 'rect', 'path', 'ellipse', 'text'],
  commands: ['M', 'L', 'C', 'Z'],
  keys: {
    scene: ['width', 'height', 'palettes', 'ops', 'elements', 'report', 'accessibility', 'stickyHeader', 'stickyColumn'],
    palettes: ['light', 'dark'],
    stickyHeader: ['top', 'bottom', 'ops'],
    stickyColumn: ['left', 'right', 'ops', 'corner'],
    group: ['op', 'element', 'ops'],
    rect: ['op', 'x', 'y', 'width', 'height', 'cornerRadius', 'fill', 'stroke'],
    path: ['op', 'commands', 'fill', 'stroke'],
    ellipse: ['op', 'centerX', 'centerY', 'radiusX', 'radiusY', 'fill', 'stroke'],
    text: ['op', 'text', 'size', 'weight', 'color', 'box', 'lines', 'spans', 'direction', 'rotation'],
    M: ['cmd', 'x', 'y'],
    L: ['cmd', 'x', 'y'],
    C: ['cmd', 'x1', 'y1', 'x2', 'y2', 'x', 'y'],
    Z: ['cmd'],
    stroke: ['color', 'width', 'dash', 'gradient'],
    gradient: ['x1', 'y1', 'x2', 'y2', 'from', 'to'],
    color: ['token', 'literal'],
    line: ['start', 'end', 'x', 'baseline', 'width', 'rtl', 'hyphen'],
    span: ['start', 'end', 'weight', 'italic', 'role'],
    rotation: ['degrees', 'x', 'y'],
  },
};

const KNOWN_KEYS = Object.fromEntries(Object.entries(SCENE_FORMAT.keys).map(([k, v]) => [k, new Set(v)]));

/**
 * What in `scene` this writer does not know (SCENE_FORMAT), as sorted, de-duplicated strings such as
 * "op polygon", "path command Q", "stroke.cap". Empty for every scene in the corpus.
 */
export function unsupportedIn(scene) {
  const found = new Set();
  const keys = (where, obj) => {
    if (obj == null || typeof obj !== 'object' || Array.isArray(obj)) return;
    for (const k of Object.keys(obj)) if (!KNOWN_KEYS[where].has(k)) found.add(`${where}.${k}`);
  };
  const color = (c) => keys('color', c);
  const ops = (list) => {
    for (const op of list || []) {
      if (op == null || typeof op !== 'object') continue;
      if (!KNOWN_KEYS[op.op] || !SCENE_FORMAT.ops.includes(op.op)) {
        found.add(`op ${op.op}`);
        continue;
      }
      keys(op.op, op);
      if (op.op === 'group') ops(op.ops);
      color(op.fill);
      color(op.color);
      if (op.stroke) {
        keys('stroke', op.stroke);
        color(op.stroke.color);
        if (op.stroke.gradient) {
          keys('gradient', op.stroke.gradient);
          color(op.stroke.gradient.from);
          color(op.stroke.gradient.to);
        }
      }
      for (const c of op.commands || []) {
        if (SCENE_FORMAT.commands.includes(c.cmd)) keys(c.cmd, c);
        else found.add(`path command ${c.cmd}`);
      }
      for (const l of op.lines || []) keys('line', l);
      for (const sp of op.spans || []) keys('span', sp);
      keys('rotation', op.rotation);
    }
  };
  if (scene == null || typeof scene !== 'object') return [];
  keys('scene', scene);
  keys('palettes', scene.palettes);
  ops(scene.ops);
  if (scene.stickyHeader) {
    keys('stickyHeader', scene.stickyHeader);
    ops(scene.stickyHeader.ops);
  }
  if (scene.stickyColumn) {
    keys('stickyColumn', scene.stickyColumn);
    ops(scene.stickyColumn.ops);
    ops(scene.stickyColumn.corner);
  }
  return [...found].sort();
}

const UNSUPPORTED_COLOR = '#ff00ff';

/** `#rrggbbaa` (the conformance form) as `{rgb: "#rrggbb", alpha: 0..1}`, or null when not drawn. */
export function parseColor(hex) {
  if (typeof hex !== 'string') return null;
  const m = /^#([0-9a-fA-F]{6})([0-9a-fA-F]{2})?$/.exec(hex);
  if (!m) return null;
  const a = m[2] === undefined ? 255 : parseInt(m[2], 16);
  if (a === 0) return null;
  return { rgb: '#' + m[1].toLowerCase(), alpha: a / 255 };
}

/** A scene colour (`{token}`, `{literal}` or null) against a palette, as parseColor gives it. */
export function resolveColor(ref, palette) {
  if (ref == null) return null;
  if (typeof ref.literal === 'string') return parseColor(ref.literal);
  if (typeof ref.token === 'string') return parseColor(palette ? palette[ref.token] : undefined);
  return null;
}

export function escapeXml(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

/** Text content for XML: escaped, and with characters XML 1.0 cannot hold (controls, lone surrogates) as U+FFFD. */
function xmlText(s) {
  let out = '';
  for (let i = 0; i < s.length; i++) {
    const c = s.charCodeAt(i);
    if (c >= 0xd800 && c <= 0xdbff && i + 1 < s.length) {
      const d = s.charCodeAt(i + 1);
      if (d >= 0xdc00 && d <= 0xdfff) {
        out += s[i] + s[i + 1];
        i++;
        continue;
      }
    }
    if ((c < 0x20 && c !== 0x09) || (c >= 0xd800 && c <= 0xdfff) || c === 0xfffe || c === 0xffff) {
      out += '\ufffd';
      continue;
    }
    out += escapeXml(s[i]);
  }
  return out;
}

/** A coordinate as at most three decimals, the corpus's own precision. */
export function num(x) {
  if (typeof x !== 'number' || !Number.isFinite(x)) return '0';
  const r = Math.round(x * 1000) / 1000;
  return Object.is(r, -0) ? '0' : String(r);
}

function paintAttrs(kind, color) {
  if (color == null) return `${kind}="none"`;
  let s = `${kind}="${color.rgb}"`;
  if (color.alpha < 1) s += ` ${kind}-opacity="${num(color.alpha)}"`;
  return s;
}

function pathData(commands) {
  let d = '';
  for (const c of commands || []) {
    switch (c.cmd) {
      case 'M': d += `M${num(c.x)} ${num(c.y)}`; break;
      case 'L': d += `L${num(c.x)} ${num(c.y)}`; break;
      case 'C': d += `C${num(c.x1)} ${num(c.y1)} ${num(c.x2)} ${num(c.y2)} ${num(c.x)} ${num(c.y)}`; break;
      case 'Z': d += 'Z'; break;
      default: break; // unsupportedIn reports it, and sceneToSvg frames the picture
    }
  }
  return d;
}

/** The style that owns each UTF-16 unit of `text`: TextSpan.styleRuns, as runs `{start, end, weight, italic, mono}`. */
export function styleRuns(text, weight, spans) {
  const n = text.length;
  if (n === 0) return [];
  const base = { weight, italic: false, mono: false };
  if (!spans || spans.length === 0) return [{ start: 0, end: n, ...base }];
  const owner = new Int32Array(n).fill(-1);
  // Later spans win: apply them last first, each unit set once.
  for (let k = spans.length - 1; k >= 0; k--) {
    const s = Math.max(0, Math.min(n, spans[k].start | 0));
    const e = Math.max(0, Math.min(n, spans[k].end | 0));
    for (let i = s; i < e; i++) if (owner[i] < 0) owner[i] = k;
  }
  for (let i = 1; i < n; i++) {
    const c = text.charCodeAt(i);
    const p = text.charCodeAt(i - 1);
    if (c >= 0xdc00 && c <= 0xdfff && p >= 0xd800 && p <= 0xdbff) owner[i] = owner[i - 1];
  }
  const style = (o) => (o < 0 ? base : {
    weight: spans[o].weight ?? 400,
    italic: !!spans[o].italic,
    mono: spans[o].role === 'monospace',
  });
  const runs = [];
  let start = 0;
  let cur = style(owner[0]);
  for (let i = 1; i <= n; i++) {
    const next = i < n ? style(owner[i]) : null;
    if (next === null || next.weight !== cur.weight || next.italic !== cur.italic || next.mono !== cur.mono) {
      runs.push({ start, end: i, ...cur });
      start = i;
      if (next) cur = next;
    }
  }
  return runs;
}

// Java's Character.isWhitespace: the space, line and paragraph separators but the no-break ones, and
// tab, line feed, vertical tab, form feed, carriage return and U+001C to U+001F.
const WHITESPACE = /[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]/;

/** The end of a line's visible run: trailing whitespace is not drawn (StaticLayoutTextMeasurer.visibleEnd). */
export function visibleEnd(text, start, end) {
  let e = end;
  while (e > start && WHITESPACE.test(text[e - 1])) e--;
  return e;
}

function textOp(op, palette, out) {
  const color = resolveColor(op.color, palette);
  if (color == null) return;
  const text = op.text || '';
  const runs = styleRuns(text, op.weight ?? 400, op.spans);
  const r = op.rotation;
  if (r) out.push(`<g transform="rotate(${num(r.degrees)} ${num(r.x)} ${num(r.y)})">`);
  for (const line of op.lines || []) {
    const start = Math.max(0, Math.min(text.length, line.start));
    const end = visibleEnd(text, start, Math.max(start, Math.min(text.length, line.end)));
    if (end <= start) continue;
    let inner = '';
    for (const run of runs) {
      const s = Math.max(run.start, start);
      const e = Math.min(run.end, end);
      if (s >= e) continue;
      let attrs = '';
      if (run.weight !== (op.weight ?? 400)) attrs += ` font-weight="${run.weight}"`;
      if (run.italic) attrs += ' font-style="italic"';
      if (run.mono) attrs += ` font-family="${escapeXml(MONO_FONT)}"`;
      const piece = xmlText(text.slice(s, e));
      inner += attrs ? `<tspan${attrs}>${piece}</tspan>` : piece;
    }
    if (line.hyphen) inner += '-';
    const dir = line.rtl ? ' direction="rtl" unicode-bidi="embed"' : '';
    // Centred on the measured run, stretched or squeezed to its measured width (see the header).
    const width = line.width > 0 ? ` textLength="${num(line.width)}" lengthAdjust="spacingAndGlyphs"` : '';
    out.push(
      `<text x="${num(line.x + line.width / 2)}" y="${num(line.baseline)}" text-anchor="middle" font-size="${num(op.size)}"` +
        ` font-weight="${op.weight ?? 400}" ${paintAttrs('fill', color)}${dir}${width} xml:space="preserve">${inner}</text>`,
    );
  }
  if (r) out.push('</g>');
}

function strokeAttrs(stroke, palette, ctx) {
  if (stroke == null || !(stroke.width > 0)) return 'stroke="none"';
  let paint;
  const g = stroke.gradient;
  if (g) {
    const from = resolveColor(g.from, palette);
    const to = resolveColor(g.to, palette);
    const id = `${ctx.prefix}g${ctx.gradients.length}`;
    const stop = (offset, c) =>
      `<stop offset="${offset}" stop-color="${c ? c.rgb : '#000000'}" stop-opacity="${c ? num(c.alpha) : 0}"/>`;
    ctx.gradients.push(
      `<linearGradient id="${id}" gradientUnits="userSpaceOnUse" x1="${num(g.x1)}" y1="${num(g.y1)}" x2="${num(g.x2)}" y2="${num(g.y2)}">` +
        stop(0, from) + stop(1, to) + '</linearGradient>',
    );
    paint = `stroke="url(#${id})"`;
  } else {
    const c = resolveColor(stroke.color, palette);
    if (c == null) return 'stroke="none"';
    paint = paintAttrs('stroke', c);
  }
  let s = `${paint} stroke-width="${num(stroke.width)}"`;
  if (stroke.dash && stroke.dash.length > 0) s += ` stroke-dasharray="${stroke.dash.map(num).join(' ')}"`;
  return s;
}

function shapeOp(op, palette, ctx, out) {
  const fill = resolveColor(op.fill, palette);
  const stroke = strokeAttrs(op.stroke, palette, ctx);
  if (fill == null && stroke === 'stroke="none"') return;
  const paint = `${paintAttrs('fill', fill)} ${stroke}`;
  switch (op.op) {
    case 'path':
      out.push(`<path d="${pathData(op.commands)}" ${paint}/>`);
      break;
    case 'rect': {
      const r = op.cornerRadius > 0 ? ` rx="${num(op.cornerRadius)}" ry="${num(op.cornerRadius)}"` : '';
      out.push(`<rect x="${num(op.x)}" y="${num(op.y)}" width="${num(Math.max(0, op.width))}" height="${num(Math.max(0, op.height))}"${r} ${paint}/>`);
      break;
    }
    case 'ellipse':
      out.push(`<ellipse cx="${num(op.centerX)}" cy="${num(op.centerY)}" rx="${num(Math.max(0, op.radiusX))}" ry="${num(Math.max(0, op.radiusY))}" ${paint}/>`);
      break;
    default:
      break;
  }
}

/** An op kind this writer does not know: a magenta dashed box where it says it is, named on hover. */
function unknownOp(op, out) {
  const n = (v) => typeof v === 'number' && Number.isFinite(v);
  const box = n(op.x) && n(op.y) && n(op.width) && n(op.height) ? op
    : op.box && n(op.box.x) && n(op.box.y) && n(op.box.width) && n(op.box.height) ? op.box : null;
  if (!box) return;
  out.push(
    `<rect x="${num(box.x)}" y="${num(box.y)}" width="${num(Math.max(0, box.width))}" height="${num(Math.max(0, box.height))}" fill="none"` +
      ` stroke="${UNSUPPORTED_COLOR}" stroke-width="1.5" stroke-dasharray="3 2" vector-effect="non-scaling-stroke"><title>${xmlText(`op ${op.op}: not drawn by fixture-diff`)}</title></rect>`,
  );
}

function drawOps(ops, palette, ctx, out) {
  for (const op of ops || []) {
    if (op.op === 'group') {
      out.push(`<g data-element="${escapeXml(op.element)}">`);
      drawOps(op.ops, palette, ctx, out);
      out.push('</g>');
    } else if (op.op === 'text') {
      textOp(op, palette, out);
    } else if (SCENE_FORMAT.ops.includes(op.op)) {
      shapeOp(op, palette, ctx, out);
    } else {
      unknownOp(op, out);
    }
  }
}

function svgOpen(width, height, pad, extra) {
  const w = Math.max(1, width) + 2 * pad;
  const h = Math.max(1, height) + 2 * pad;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${num(-pad)} ${num(-pad)} ${num(w)} ${num(h)}" width="${num(w)}" height="${num(h)}"${extra || ''}>`;
}

/** Highlight boxes over the scene (an element's bounds), drawn last. `marks`: [{box, kind}] with kind added|removed|changed. */
function marksSvg(marks, out) {
  const colors = { added: '#16a34a', removed: '#dc2626', changed: '#d97706' };
  for (const m of marks || []) {
    const b = m.box;
    if (!b) continue;
    out.push(
      `<rect x="${num(b.x - 2)}" y="${num(b.y - 2)}" width="${num(b.width + 4)}" height="${num(b.height + 4)}" fill="none"` +
        ` stroke="${colors[m.kind] || colors.changed}" stroke-width="1.5" stroke-dasharray="4 2" vector-effect="non-scaling-stroke"/>`,
    );
  }
}

/**
 * `scene.json` as an SVG document string.
 * Options: `scheme` ('light' | 'dark'), `background` (fill the scene's box with the `background`
 * token, default true), `guides` (outline the sticky header and column bands), `marks` (highlight
 * boxes), `pad` (points around the scene, default 0), `idPrefix` (for gradient ids when several SVGs
 * share a page).
 */
export function sceneToSvg(scene, options = {}) {
  const scheme = options.scheme === 'dark' ? 'dark' : 'light';
  const palette = (scene.palettes && scene.palettes[scheme]) || {};
  const pad = options.pad ?? 0;
  const ctx = { prefix: options.idPrefix || 'mf', gradients: [] };
  const body = [];
  if (options.background !== false) {
    const bg = parseColor(palette.background);
    if (bg) body.push(`<rect x="0" y="0" width="${num(scene.width)}" height="${num(scene.height)}" ${paintAttrs('fill', bg)}/>`);
  }
  drawOps(scene.ops, palette, ctx, body);
  if (options.guides) {
    const guide = 'fill="none" stroke="#7c3aed" stroke-width="1" stroke-dasharray="2 3" vector-effect="non-scaling-stroke"';
    const sh = scene.stickyHeader;
    if (sh) body.push(`<rect x="0" y="${num(sh.top)}" width="${num(scene.width)}" height="${num(sh.bottom - sh.top)}" ${guide}/>`);
    const sc = scene.stickyColumn;
    if (sc) body.push(`<rect x="${num(sc.left)}" y="0" width="${num(sc.right - sc.left)}" height="${num(scene.height)}" ${guide}/>`);
  }
  marksSvg(options.marks, body);
  const unknown = unsupportedIn(scene);
  if (unknown.length) {
    // Something in this scene is not drawn: say so on the picture, not only in the change table.
    const note = `not drawn: ${unknown.join(', ')}`;
    body.push(
      `<g data-element="fixture-diff:unsupported"><title>${xmlText(`fixture-diff's SVG writer does not know ${unknown.join(', ')}; the picture leaves it out.`)}</title>` +
        `<rect x="0" y="0" width="${num(Math.max(1, scene.width))}" height="${num(Math.max(1, scene.height))}" fill="none" stroke="${UNSUPPORTED_COLOR}"` +
        ` stroke-width="2" stroke-dasharray="6 3" vector-effect="non-scaling-stroke"/>` +
        `<text x="3" y="11" font-size="10" fill="${UNSUPPORTED_COLOR}">${xmlText(note)}</text></g>`,
    );
  }
  const defs = ctx.gradients.length ? `<defs>${ctx.gradients.join('')}</defs>` : '';
  return svgOpen(scene.width, scene.height, pad, ` font-family="${escapeXml(BODY_FONT)}"`) + defs + body.join('') + '</svg>';
}

const LAYOUT_COLORS = {
  light: { bg: '#ffffff', node: '#2563eb', nodeFill: '#eff6ff', cluster: '#64748b', clusterFill: '#f8fafc', edge: '#334155', label: '#d97706', text: '#0f172a' },
  dark: { bg: '#0b1020', node: '#60a5fa', nodeFill: '#172554', cluster: '#94a3b8', clusterFill: '#111827', edge: '#cbd5e1', label: '#fbbf24', text: '#e2e8f0' },
};

function shortId(id) {
  const s = String(id).replace(/^(node|edge|cluster):/, '');
  return s.length > 24 ? s.slice(0, 23) + '…' : s;
}

/**
 * `layout.json` (a flowchart's positioned layout) as an SVG schematic: node shapes' boxes, cluster
 * boxes and title centres, edge routes (a self-loop's cubic) with the end marked, label patches, ids.
 * Options: `scheme`, `marks`, `pad`, `ids` (draw element ids, default true).
 */
export function layoutToSvg(layout, options = {}) {
  const c = LAYOUT_COLORS[options.scheme === 'dark' ? 'dark' : 'light'];
  const pad = options.pad ?? 0;
  const body = [`<rect x="0" y="0" width="${num(layout.width)}" height="${num(layout.height)}" fill="${c.bg}"/>`];
  for (const cl of layout.clusters || []) {
    const b = cl.box;
    body.push(`<rect x="${num(b.x)}" y="${num(b.y)}" width="${num(b.width)}" height="${num(b.height)}" fill="${c.clusterFill}" stroke="${c.cluster}" stroke-width="1" stroke-dasharray="5 3"/>`);
    body.push(`<circle cx="${num(cl.titleX)}" cy="${num(cl.titleY)}" r="2" fill="${c.cluster}"/>`);
    if (options.ids !== false) {
      body.push(`<text x="${num(b.x + 3)}" y="${num(b.y + 9)}" font-size="8" fill="${c.cluster}">${xmlText(shortId(cl.id))} ${escapeXml(cl.direction || '')}</text>`);
    }
  }
  for (const e of layout.edges || []) {
    const p = e.points || [];
    if (p.length === 0) continue;
    let d;
    if (e.loop !== null && e.loop !== undefined && p.length === 4) {
      d = `M${num(p[0].x)} ${num(p[0].y)}C${num(p[1].x)} ${num(p[1].y)} ${num(p[2].x)} ${num(p[2].y)} ${num(p[3].x)} ${num(p[3].y)}`;
    } else {
      d = p.map((q, i) => `${i === 0 ? 'M' : 'L'}${num(q.x)} ${num(q.y)}`).join('');
    }
    body.push(`<path d="${d}" fill="none" stroke="${c.edge}" stroke-width="1.25"/>`);
    const last = p[p.length - 1];
    body.push(`<circle cx="${num(last.x)}" cy="${num(last.y)}" r="2.5" fill="${c.edge}"/>`);
    for (const q of p.slice(1, -1)) body.push(`<circle cx="${num(q.x)}" cy="${num(q.y)}" r="1" fill="${c.edge}"/>`);
    const l = e.label;
    if (l) body.push(`<rect x="${num(l.x)}" y="${num(l.y)}" width="${num(l.width)}" height="${num(l.height)}" fill="none" stroke="${c.label}" stroke-width="1" stroke-dasharray="2 2"/>`);
  }
  for (const n of layout.nodes || []) {
    const x = n.centerX - n.width / 2;
    const y = n.centerY - n.height / 2;
    body.push(`<rect x="${num(x)}" y="${num(y)}" width="${num(n.width)}" height="${num(n.height)}" fill="${c.nodeFill}" stroke="${c.node}" stroke-width="1.25"/>`);
    if (options.ids !== false) {
      body.push(`<text x="${num(n.centerX)}" y="${num(n.centerY + 3)}" text-anchor="middle" font-size="9" fill="${c.text}">${xmlText(shortId(n.id))}</text>`);
    }
  }
  marksSvg(options.marks, body);
  return svgOpen(layout.width, layout.height, pad, ` font-family="${escapeXml(BODY_FONT)}"`) + body.join('') + '</svg>';
}

// ---- What changed between two scenes or layouts, element by element --------------------------------

function sameBox(a, b) {
  return !!a && !!b && a.x === b.x && a.y === b.y && a.width === b.width && a.height === b.height;
}

/** Every group's ops by element id (an element may own several groups), as one JSON string each. */
function opsByElement(scene) {
  const map = new Map();
  const loose = [];
  for (const op of scene.ops || []) {
    if (op.op === 'group') map.set(op.element, (map.get(op.element) || '') + JSON.stringify(op.ops));
    else loose.push(op);
  }
  return { map, loose: JSON.stringify(loose) };
}

function paletteChanges(a, b) {
  const out = [];
  for (const scheme of ['light', 'dark']) {
    const pa = (a.palettes && a.palettes[scheme]) || {};
    const pb = (b.palettes && b.palettes[scheme]) || {};
    for (const k of new Set([...Object.keys(pa), ...Object.keys(pb)])) {
      if (pa[k] !== pb[k]) out.push({ scheme, token: k, before: pa[k] ?? null, after: pb[k] ?? null });
    }
  }
  return out;
}

/**
 * The element-level difference between two `scene.json`s: `{size, elements: [{id, kind, change,
 * detail, before, after}], palette, loose}`. `change` is added, removed, moved (same size, new place),
 * resized, redrawn (same bounds, different ops) or relabelled / meta (table fields only).
 * Either side may be null (fixture or stage added or removed).
 */
export function diffScenes(a, b) {
  const result = { size: null, elements: [], palette: [], loose: false };
  if (!a || !b) return result;
  if (a.width !== b.width || a.height !== b.height) {
    result.size = { before: { width: a.width, height: a.height }, after: { width: b.width, height: b.height } };
  }
  const ea = new Map((a.elements || []).map((e) => [e.id, e]));
  const eb = new Map((b.elements || []).map((e) => [e.id, e]));
  const oa = opsByElement(a);
  const ob = opsByElement(b);
  const ids = [...new Set([...ea.keys(), ...eb.keys(), ...oa.map.keys(), ...ob.map.keys()])];
  for (const id of ids) {
    const x = ea.get(id);
    const y = eb.get(id);
    const kind = (y || x || {}).kind || 'element';
    if (!x && !y) {
      if (oa.map.get(id) !== ob.map.get(id)) result.elements.push({ id, kind, change: 'redrawn', detail: 'ops', before: null, after: null });
      continue;
    }
    if (!x) { result.elements.push({ id, kind, change: 'added', detail: '', before: null, after: y.bounds }); continue; }
    if (!y) { result.elements.push({ id, kind, change: 'removed', detail: '', before: x.bounds, after: null }); continue; }
    const bx = x.bounds;
    const by = y.bounds;
    if (!sameBox(bx, by)) {
      const moved = bx.width === by.width && bx.height === by.height;
      const dx = by.x - bx.x;
      const dy = by.y - bx.y;
      const detail = moved
        ? `by (${num(dx)}, ${num(dy)})`
        : `${num(bx.width)}×${num(bx.height)} → ${num(by.width)}×${num(by.height)}`;
      result.elements.push({ id, kind, change: moved ? 'moved' : 'resized', detail, before: bx, after: by });
      continue;
    }
    if (oa.map.get(id) !== ob.map.get(id)) {
      result.elements.push({ id, kind, change: 'redrawn', detail: 'same bounds, different ops', before: bx, after: by });
      continue;
    }
    if (x.accessibilityLabel !== y.accessibilityLabel) {
      result.elements.push({ id, kind, change: 'relabelled', detail: `“${x.accessibilityLabel}” → “${y.accessibilityLabel}”`, before: bx, after: by });
      continue;
    }
    if (JSON.stringify(x) !== JSON.stringify(y)) {
      const keys = Object.keys({ ...x, ...y }).filter((k) => JSON.stringify(x[k]) !== JSON.stringify(y[k]));
      result.elements.push({ id, kind, change: 'meta', detail: keys.join(', '), before: bx, after: by });
    }
  }
  result.palette = paletteChanges(a, b);
  result.loose = oa.loose !== ob.loose;
  return result;
}

function layoutBoxes(layout) {
  const map = new Map();
  for (const n of layout.nodes || []) {
    map.set(n.id, { kind: 'node', box: { x: n.centerX - n.width / 2, y: n.centerY - n.height / 2, width: n.width, height: n.height }, raw: n });
  }
  for (const c of layout.clusters || []) map.set(c.id, { kind: 'cluster', box: c.box, raw: c });
  for (const e of layout.edges || []) {
    const p = e.points || [];
    let box = null;
    if (p.length) {
      const xs = p.map((q) => q.x);
      const ys = p.map((q) => q.y);
      const x = Math.min(...xs);
      const y = Math.min(...ys);
      box = { x, y, width: Math.max(...xs) - x, height: Math.max(...ys) - y };
    }
    map.set(e.id, { kind: 'edge', box, raw: e });
  }
  return map;
}

/** As diffScenes, for two `layout.json`s: nodes and clusters by box, edges by route. */
export function diffLayouts(a, b) {
  const result = { size: null, elements: [], palette: [], loose: false };
  if (!a || !b) return result;
  if (a.width !== b.width || a.height !== b.height) {
    result.size = { before: { width: a.width, height: a.height }, after: { width: b.width, height: b.height } };
  }
  const la = layoutBoxes(a);
  const lb = layoutBoxes(b);
  for (const id of new Set([...la.keys(), ...lb.keys()])) {
    const x = la.get(id);
    const y = lb.get(id);
    if (!x) { result.elements.push({ id, kind: y.kind, change: 'added', detail: '', before: null, after: y.box }); continue; }
    if (!y) { result.elements.push({ id, kind: x.kind, change: 'removed', detail: '', before: x.box, after: null }); continue; }
    if (JSON.stringify(x.raw) === JSON.stringify(y.raw)) continue;
    if (x.kind === 'edge') {
      result.elements.push({ id, kind: 'edge', change: 'rerouted', detail: `${(x.raw.points || []).length} → ${(y.raw.points || []).length} points`, before: x.box, after: y.box });
    } else if (!sameBox(x.box, y.box)) {
      const moved = x.box.width === y.box.width && x.box.height === y.box.height;
      result.elements.push({
        id, kind: x.kind, change: moved ? 'moved' : 'resized',
        detail: moved ? `by (${num(y.box.x - x.box.x)}, ${num(y.box.y - x.box.y)})` : `${num(x.box.width)}×${num(x.box.height)} → ${num(y.box.width)}×${num(y.box.height)}`,
        before: x.box, after: y.box,
      });
    } else {
      const keys = Object.keys({ ...x.raw, ...y.raw }).filter((k) => JSON.stringify(x.raw[k]) !== JSON.stringify(y.raw[k]));
      result.elements.push({ id, kind: x.kind, change: 'meta', detail: keys.join(', '), before: x.box, after: y.box });
    }
  }
  return result;
}

/**
 * The pictures a stage file holds: `[{label, kind: 'scene'|'layout', data, key, index}]` (adapt.json: one
 * per viewport case, `index` its 1-based place in the file). `key` names what the picture is of, so
 * pairRenderables can match a before picture with its after picture when cases are added, removed or
 * reordered: an adapt case's widthClass, minTextSize, streaming, policy and prior, with a running count
 * for cases that share them.
 */
export function renderables(stage, json) {
  if (json == null) return [];
  if (stage === 'scene') return [{ label: 'scene', kind: 'scene', data: json, key: 'scene', index: 1 }];
  if (stage === 'layout') return [{ label: 'layout', kind: 'layout', data: json, key: 'layout', index: 1 }];
  if (stage === 'adapt' && Array.isArray(json)) {
    const seen = new Map();
    return json.map((c, i) => {
      const width = c.widthClass || '?';
      const label = `case ${i + 1}: ${width}${c.policy ? ', ' + c.policy : ''}${c.streaming ? ', streaming' : ''}${c.prior ? ', prior' : ''}`;
      const base = JSON.stringify([c.widthClass ?? null, c.minTextSize ?? null, !!c.streaming, c.policy ?? null, c.prior ?? null]);
      const n = (seen.get(base) || 0) + 1;
      seen.set(base, n);
      const key = `${base}#${n}`;
      if (c.scene) return { label, kind: 'scene', data: c.scene, key, index: i + 1 };
      if (c.layout) return { label, kind: 'layout', data: c.layout, key, index: i + 1 };
      return null;
    }).filter(Boolean);
  }
  return [];
}

/**
 * Before and after pictures matched by `key`, not by position: `[{a, b}]` with `a` or `b` null for a
 * case only one side has. In the after side's order, each before-only case placed where it stood.
 */
export function pairRenderables(ra, rb) {
  const byKey = new Map(ra.map((r, i) => [r.key, i]));
  const afterKeys = new Set(rb.map((r) => r.key));
  const used = new Set();
  const pairs = [];
  let next = 0; // the next before picture not yet placed
  const flushBefore = (upTo) => {
    for (; next < upTo; next++) {
      if (used.has(next) || afterKeys.has(ra[next].key)) continue; // matched, now or later
      used.add(next);
      pairs.push({ a: ra[next], b: null });
    }
  };
  for (const b of rb) {
    const i = byKey.get(b.key);
    if (i === undefined) { pairs.push({ a: null, b }); continue; }
    flushBefore(i);
    used.add(i);
    pairs.push({ a: ra[i], b });
  }
  flushBefore(ra.length);
  return pairs;
}

/** A pair's heading: the after side's label, saying where the before case stood when that differs. */
export function pairLabel(a, b) {
  const r = b || a;
  if (r.label === r.kind && r.key === r.kind) return r.label;
  let label = r.label;
  if (a && b && a.index !== b.index) label += ` (case ${a.index} before)`;
  if (!a) label += ', added';
  if (!b) label += ', removed';
  return label;
}

/** What a renderable holds that the writer does not draw (unsupportedIn; a layout schematic has nothing). */
export function unsupportedFor(r) {
  return r && r.kind === 'scene' ? unsupportedIn(r.data) : [];
}

/** One renderable as SVG. */
export function renderableToSvg(r, options) {
  return r.kind === 'scene' ? sceneToSvg(r.data, options) : layoutToSvg(r.data, options);
}

/** The element difference of two renderables of the same kind. */
export function diffRenderables(a, b) {
  const kind = (a || b).kind;
  return kind === 'scene' ? diffScenes(a && a.data, b && b.data) : diffLayouts(a && a.data, b && b.data);
}
