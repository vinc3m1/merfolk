// Records what Mermaid (the version pinned in provenance.json, 12.2.0) does with a source: mermaid.parse's verdict and, for a diagram type the
// oracle knows (families.mjs: flowchart, sequence, state, class, ER, mindmap, timeline), a projection of its database.
// See README.md for the JSON shapes.
//
// mermaid and jsdom are not installed here: pass the directory that holds their node_modules
// (the scratch install described in README.md).
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { FAMILIES, familyOfType } from './families.mjs';

/** The pinned upstream versions and what each core folder ports (README.md, "Provenance"). */
export const PROVENANCE = JSON.parse(fs.readFileSync(new URL('./provenance.json', import.meta.url), 'utf8'));

/** The Mermaid version merfolk follows: provenance.json's, the one place it is pinned. */
export const PINNED_MERMAID_VERSION = PROVENANCE.upstreams.mermaid.version;

/**
 * The Mermaid version the oracle records and setup() insists on: the pinned one, or, while upgrade.mjs
 * records a candidate version in a scratch directory, MERFOLK_ORACLE_MERMAID_VERSION (which the
 * process records for gantt sources inherit).
 */
export const MERMAID_VERSION = process.env.MERFOLK_ORACLE_MERMAID_VERSION || PINNED_MERMAID_VERSION;

let mermaid = null;
let modules = null;

/** Loads jsdom and mermaid from `<modulesDir>/node_modules` and installs a jsdom window. */
export async function setup(modulesDir) {
  if (mermaid) return mermaid;
  modules = path.resolve(modulesDir);
  const require = createRequire(path.join(path.resolve(modulesDir), 'package.json'));
  const { JSDOM } = require('jsdom');
  const dom = new JSDOM('<!doctype html><html><body></body></html>', { pretendToBeVisual: true });
  // DOMPurify and the renderers need a window; Node 21+ already has navigator.
  for (const key of ['window', 'document', 'DOMParser', 'Element', 'HTMLElement', 'SVGElement', 'Node', 'MutationObserver', 'CSSStyleSheet', 'Option']) {
    if (!(key in globalThis) || key === 'window' || key === 'document') {
      Object.defineProperty(globalThis, key, { value: key === 'window' ? dom.window : dom.window[key], configurable: true, writable: true });
    }
  }
  // jsdom has no layout. For the optional SVG only: text is 8 units per character and 16 high, so a
  // render shows structure, not Mermaid's real sizes. Parsing never calls these.
  const box = function () {
    const text = this.textContent ?? '';
    return { x: 0, y: 0, width: 8 * text.length, height: 16 };
  };
  // Browsers have CSS.supports, which the sequence diagram's box colours use; jsdom has not, and
  // Mermaid's fallback (`style.color` equal to the text as written) turns away `Aqua`, which jsdom
  // writes back as `aqua`. So the oracle answers as a browser would: whether jsdom's CSS parser reads
  // the value for the property.
  if (!dom.window.CSS) {
    dom.window.CSS = {
      supports: (property, value) => {
        const style = new dom.window.Option().style;
        style.setProperty(property, value);
        return style.getPropertyValue(property) !== '';
      },
    };
  }
  dom.window.SVGElement.prototype.getBBox = box;
  dom.window.SVGElement.prototype.getComputedTextLength = function () {
    return 8 * (this.textContent ?? '').length;
  };
  dom.window.HTMLElement.prototype.getBoundingClientRect = function () {
    const b = box.call(this);
    return { ...b, top: 0, left: 0, right: b.width, bottom: b.height };
  };
  const pkg = require('mermaid/package.json');
  if (pkg.version !== MERMAID_VERSION) throw new Error(`mermaid ${pkg.version} is installed; the oracle needs ${MERMAID_VERSION}`);
  const entry = path.join(path.dirname(require.resolve('mermaid/package.json')), 'dist', 'mermaid.core.mjs');
  mermaid = (await import(pathToFileURL(entry).href)).default;
  return mermaid;
}

let parserModule = null;

/**
 * Mermaid's Langium parser package (`@mermaid-js/parser`, the one Mermaid itself imports), for a
 * family whose database drops what the grammar read (info): `parse(type, text)` gives the tree.
 */
export async function parserPackage() {
  if (parserModule) return parserModule;
  const mermaidDir = path.dirname(createRequire(path.join(modules, 'package.json')).resolve('mermaid/package.json'));
  for (const base of [path.join(mermaidDir, 'node_modules'), path.join(modules, 'node_modules')]) {
    const dir = path.join(base, '@mermaid-js', 'parser');
    if (!fs.existsSync(path.join(dir, 'package.json'))) continue;
    const pkg = JSON.parse(fs.readFileSync(path.join(dir, 'package.json'), 'utf8'));
    parserModule = await import(pathToFileURL(path.join(dir, pkg.exports['.'].import)).href);
    return parserModule;
  }
  throw new Error('@mermaid-js/parser is not installed beside mermaid');
}

/** Mermaid's parse runs on entity-encoded text; this turns `ﬂ°°35¶ß` and `ﬂ°amp¶ß` back into `#35;` and `#amp;`. */
export function unencodeEntities(text) {
  if (typeof text !== 'string') return text;
  return text.replace(/ﬂ°°(\+?\d+)¶ß/g, '#$1;').replace(/ﬂ°(\w+)¶ß/g, '#$1;');
}

const str = (v) => (v === undefined || v === null ? null : unencodeEntities(String(v)));
const strList = (v) => (Array.isArray(v) ? v.map((s) => unencodeEntities(String(s))) : []);
const num = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : null);
// A value as FlowDB holds it, for fields that keep whatever edge data gave (js-yaml's JSON schema):
// a string, a boolean, a finite number (JSON writes it as JavaScript's String() does), or a list or
// map as it is; a number JSON cannot hold (1e999 is Infinity) as String() gives it.
const raw = (v) =>
  v === undefined || v === null
    ? null
    : typeof v === 'string'
      ? unencodeEntities(v)
      : typeof v === 'number' && !Number.isFinite(v)
        ? String(v)
        : v;

/** The stable projection of a FlowDB (README.md, "mermaid-db.json"). */
export function projectFlowDb(db, diagramType) {
  const vertices = [];
  for (const v of db.getVertices().values()) {
    vertices.push({
      assetHeight: num(v.assetHeight),
      assetWidth: num(v.assetWidth),
      classes: strList(v.classes),
      constraint: str(v.constraint),
      dir: str(v.dir),
      form: str(v.form),
      haveCallback: v.haveCallback === true,
      icon: str(v.icon),
      id: unencodeEntities(v.id),
      img: str(v.img),
      label: str(v.text),
      labelType: str(v.labelType),
      link: str(v.link),
      linkTarget: str(v.linkTarget),
      pos: str(v.pos),
      shape: str(v.type),
      styles: strList(v.styles),
      tooltip: str(db.getTooltip(v.id)),
    });
  }
  const edges = db.getEdges().map((e) => ({
    animate: raw(e.animate),
    animation: raw(e.animation),
    classes: strList(e.classes),
    end: unencodeEntities(e.end),
    id: str(e.id),
    interpolate: raw(e.interpolate),
    isUserDefinedId: e.isUserDefinedId === true,
    label: str(e.text),
    labelType: str(e.labelType),
    length: num(e.length),
    start: unencodeEntities(e.start),
    stroke: str(e.stroke),
    style: strList(e.style),
    type: str(e.type),
  }));
  const subgraphs = db.getSubGraphs().map((s) => ({
    classes: strList(s.classes),
    dir: str(s.dir),
    id: unencodeEntities(s.id),
    labelType: str(s.labelType),
    nodes: strList(s.nodes),
    title: str(s.title),
  }));
  const classDefs = [];
  for (const c of db.getClasses().values()) {
    classDefs.push({ id: unencodeEntities(c.id), styles: strList(c.styles), textStyles: strList(c.textStyles) });
  }
  return {
    accDescr: str(db.getAccDescription?.() || null),
    accTitle: str(db.getAccTitle?.() || null),
    classDefs,
    diagramType,
    direction: str(db.getDirection()),
    edgeDefaults: {
      interpolate: str(db.getEdges().defaultInterpolate),
      style: strList(db.getEdges().defaultStyle),
    },
    edges,
    subgraphs,
    title: str(db.getDiagramTitle?.() || null),
    vertices,
  };
}

/**
 * Mermaid's verdict on `source` and, for an accepted diagram of a family the oracle knows, its
 * database projection (`family` names it; null for other diagram types, which have no projection).
 */
const instrumented = new Set();

export async function record(source, { maxEdges = 500 } = {}) {
  mermaid.initialize({ startOnLoad: false, maxEdges });
  let diagramType;
  try {
    ({ diagramType } = await mermaid.parse(source));
  } catch (e) {
    return { verdict: 'reject', diagramType: null, family: null, error: firstLine(e), db: null };
  }
  let db = null;
  const family = familyOfType(diagramType);
  if (family && FAMILIES[family].isolated) {
    db = recordIsolated(source, maxEdges);
  } else if (family) {
    db = await project(source, maxEdges, family, diagramType);
  }
  // A family whose drawing the oracle records as well (sankey): rendered under jsdom, then read back.
  const drawn = family ? FAMILIES[family].drawn : null;
  if (drawn) {
    try {
      db.drawn = drawn(await renderSvg(source, 'oracle-drawn'));
    } catch (e) {
      db.drawn = { error: firstLine(e) };
    }
  }
  return { verdict: 'accept', diagramType, family, error: null, db };
}

/** The family's projection of `source`'s database, in this process. */
export async function project(source, maxEdges, family, diagramType) {
  mermaid.initialize({ startOnLoad: false, maxEdges });
  let diagram = await mermaid.mermaidAPI.getDiagramFromText(source);
  // A family whose database keeps what it parsed out of reach (the quadrant chart's builder) records
  // its database's calls instead: the first time, instrument it and parse again.
  const instrument = FAMILIES[family].instrument;
  if (instrument && !instrumented.has(family)) {
    instrument(diagram.db, diagram);
    instrumented.add(family);
    mermaid.initialize({ startOnLoad: false, maxEdges });
    diagram = await mermaid.mermaidAPI.getDiagramFromText(source);
  }
  return FAMILIES[family].project(diagram.db, diagramType);
}

/**
 * The projection of a family whose database keeps state across diagrams or reads the clock (gantt):
 * recorded by isolated.mjs in a fresh Node process, with TZ=UTC and the clock fixed.
 */
function recordIsolated(source, maxEdges) {
  const child = path.join(path.dirname(fileURLToPath(import.meta.url)), 'isolated.mjs');
  const out = execFileSync(process.execPath, [child, modules, String(maxEdges)], {
    input: source,
    env: { ...process.env, TZ: 'UTC' },
    maxBuffer: 64 * 1024 * 1024,
  });
  return JSON.parse(out.toString('utf8'));
}

/** Renders `source` to an SVG string, for looking at only (never stored in the repo). */
export async function renderSvg(source, id, timeoutMs = 10000) {
  mermaid.initialize({ startOnLoad: false, deterministicIds: true });
  // mermaidAPI.render, not mermaid.render: the latter queues, so one render that never settles under
  // jsdom would block every later parse and render.
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`render did not finish in ${timeoutMs} ms`)), timeoutMs);
  });
  try {
    const { svg } = await Promise.race([mermaid.mermaidAPI.render(id, source), timeout]);
    return svg;
  } finally {
    clearTimeout(timer);
  }
}

function firstLine(e) {
  const text = String(e?.message ?? e);
  return text.split('\n')[0].slice(0, 200);
}

/** The projection with default values left out (`mermaid-db.json`), for any family: by its `diagramType`. */
export function compactProjection(db) {
  const family = familyOfType(db.diagramType);
  if (!family) throw new Error(`no projection for diagram type ${db.diagramType}`);
  return FAMILIES[family].compact(db);
}

/**
 * The flowchart projection with default values left out (README.md): vertices keep id, label, labelType
 * and shape; edges keep id, start, end, type, stroke, length, label and labelType; subgraphs keep id,
 * title, labelType, nodes and dir; anything else appears only when it is not null, false or empty.
 */
export function compactFlowProjection(db) {
  const keep = {
    vertex: ['id', 'label', 'labelType', 'shape'],
    edge: ['id', 'start', 'end', 'type', 'stroke', 'length', 'label', 'labelType'],
    subgraph: ['id', 'title', 'labelType', 'nodes', 'dir'],
  };
  const strip = (obj, always) => {
    const out = {};
    for (const [k, v] of Object.entries(obj)) {
      const empty = v === null || v === false || (Array.isArray(v) && v.length === 0);
      if (always.includes(k) || !empty) out[k] = v;
    }
    return out;
  };
  const out = {
    classDefs: db.classDefs,
    diagramType: db.diagramType,
    direction: db.direction,
    edges: db.edges.map((e) => strip(e, keep.edge)),
    subgraphs: db.subgraphs.map((s) => strip(s, keep.subgraph)),
    vertices: db.vertices.map((v) => strip(v, keep.vertex)),
  };
  for (const k of ['accTitle', 'accDescr', 'title']) if (db[k] !== null) out[k] = db[k];
  if (db.edgeDefaults.interpolate !== null || db.edgeDefaults.style.length) out.edgeDefaults = db.edgeDefaults;
  return out;
}

/** JSON with keys sorted by UTF-16 code units, two-space indent and a final newline (conformance/README.md). */
export function canonicalJson(value) {
  const sort = (v) => {
    if (Array.isArray(v)) return v.map(sort);
    if (v && typeof v === 'object') {
      const out = {};
      for (const k of Object.keys(v).sort()) out[k] = sort(v[k]);
      return out;
    }
    return v;
  };
  return JSON.stringify(sort(value), null, 2) + '\n';
}
