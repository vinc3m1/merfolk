// Collects one diagram family's sources from a Mermaid checkout (and, for flowcharts, optionally Pele's
// docs corpus), de-duplicated.
// Usage: node harvest.mjs --mermaid <mermaid checkout at mermaid@12.2.0> [--family <name>] [--pele <flowchart-docs.json>]
//                         --work <scratch dir> --out <harvest.json>
// --family is flowchart (the default), sequence, state, class, er, pie, gantt, mindmap, timeline, gitgraph,
// journey, quadrant or block (families.mjs).
// The output is [{name, text, origins: [..]}], in a stable order. See README.md.
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { FAMILIES, looksLike } from './families.mjs';

const args = process.argv.slice(2);
const opt = {};
for (let i = 0; i < args.length; i += 2) opt[args[i].replace(/^--/, '')] = args[i + 1];
if (!opt.mermaid || !opt.out || !opt.work) {
  console.error('usage: node harvest.mjs --mermaid <dir> [--family <name>] [--pele <flowchart-docs.json>] --work <scratch dir> --out <harvest.json>');
  process.exit(2);
}
const family = opt.family ?? 'flowchart';
if (!FAMILIES[family]) {
  console.error(`unknown family ${family}; one of ${Object.keys(FAMILIES).join(', ')}`);
  process.exit(2);
}
const root = path.resolve(opt.mermaid);
/** Sources above this many UTF-16 units are left out (the skipped 48k-edge parser test). */
const MAX_LENGTH = 20000;

// Mermaid 12.2.0's frontmatter rule (diagram-api/regexes.ts).
const FRONTMATTER = /^-{3}\s*[\n\r](.*?)[\n\r]-{3}\s*[\n\r]+/s;

/**
 * True when Mermaid's detectors would see a flowchart: the first word after frontmatter, directives and
 * comments. Kept as the flowchart corpus was harvested; the other families use Mermaid's detector order
 * (families.mjs), so a source another detector takes first (C4's, say) is not theirs.
 */
function looksLikeFlowchart(text) {
  let t = text.replace(/\r\n?/g, '\n').replace(FRONTMATTER, '');
  t = t.replace(/%{2}{\s*(?:(\w+)\s*:|(\w+))\s*(?:(\w+)|((?:(?!}%{2}).|\r?\n)*))?\s*(?:}%{2})?/gi, '');
  t = t.replace(/^\s*%%.*$/gm, '');
  return /^\s*(graph|flowchart)/.test(t);
}

/** Whether `text` is a source of the family being harvested. */
const looks = (text) => (family === 'flowchart' ? looksLikeFlowchart(text) : looksLike(text, family));

const slug = (s) => s.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
const pad = (n) => String(n).padStart(3, '0');
const rel = (f) => path.relative(root, f).split(path.sep).join('/');

function walk(dir, keep) {
  const out = [];
  const stack = [dir];
  while (stack.length) {
    const d = stack.pop();
    for (const e of fs.readdirSync(d, { withFileTypes: true })) {
      if (e.name === 'node_modules' || e.name.startsWith('.')) continue;
      const p = path.join(d, e.name);
      if (e.isDirectory()) stack.push(p);
      else if (keep(p)) out.push(p);
    }
  }
  return out.sort();
}

const found = []; // {name, text, origin}

// 1. End-to-end fixtures: every .mmd under e2e/. Their frontmatter is test metadata (description, tags)
//    and render config (layout, look, theme), so it is removed; the body is what is compared.
for (const f of walk(path.join(root, 'e2e'), (p) => p.endsWith('.mmd'))) {
  const raw = fs.readFileSync(f, 'utf8');
  if (!looks(raw)) continue;
  const m = FRONTMATTER.exec(raw);
  let text = m ? raw.slice(m[0].length) : raw;
  // A family whose e2e fixtures set what they test in the frontmatter's `config:` (sankey's
  // nodeAlignment, nodeColors, …) keeps that key and drops the test metadata around it.
  const config = m && FAMILIES[family].e2eConfig ? frontmatterConfig(m[1]) : null;
  if (config) text = '---\n' + config + '---\n' + text;
  const r = rel(f).replace(/^e2e\/(diagrams\/)?/, '').replace(/\.mmd$/, '');
  found.push({ name: 'e2e-' + slug(r), text, origin: { path: rel(f), frontmatterRemoved: !!m && !config, configKept: !!config, note: m ? describe(m[1]) : null } });
}

// The `config:` key of an e2e fixture's YAML frontmatter with its indented lines, or null.
function frontmatterConfig(yaml) {
  const lines = yaml.split(/\r?\n/);
  const i = lines.findIndex((l) => /^config:\s*$/.test(l));
  if (i < 0) return null;
  let j = i + 1;
  while (j < lines.length && (/^\s+\S/.test(lines[j]) || lines[j].trim() === '')) j++;
  return lines.slice(i, j).join('\n').replace(/\s+$/, '') + '\n';
}

// The first sentence of an e2e fixture's YAML `description:` (a folded block), or null.
function describe(yaml) {
  const lines = yaml.split(/\r?\n/);
  const i = lines.findIndex((l) => /^description:/.test(l));
  if (i < 0) return null;
  let text = lines[i].replace(/^description:\s*[>|]?-?\s*/, '');
  for (let j = i + 1; j < lines.length && /^\s+\S/.test(lines[j]); j++) text += ' ' + lines[j].trim();
  text = text.trim().replace(/\s+/g, ' ');
  const end = text.search(/\.(\s|$)/);
  return end > 0 ? text.slice(0, end + 1) : text || null;
}

// 2. Documentation: ```mermaid, ```mermaid-example and ```mermaid-nocode blocks in packages/mermaid/src/docs.
for (const f of walk(path.join(root, 'packages/mermaid/src/docs'), (p) => p.endsWith('.md'))) {
  const md = fs.readFileSync(f, 'utf8');
  const re = /^```(mermaid(?:-example|-nocode)?)[ \t]*\n([\s\S]*?)^```[ \t]*$/gm;
  let m;
  let n = 0;
  const base = 'docs-' + slug(rel(f).replace(/^packages\/mermaid\/src\/docs\//, '').replace(/\.md$/, ''));
  while ((m = re.exec(md))) {
    n++;
    if (!looks(m[2])) continue;
    found.push({ name: base + '-' + pad(n), text: m[2], origin: { path: rel(f), block: n } });
  }
}

// 3. Demo and platform pages: <pre class="mermaid"> blocks, decoded as a browser's innerHTML read would be.
//    A block ends at `</pre` followed by optional white space and `>`, as a browser's tokenizer reads the
//    end tag: Prettier splits a long line's closing tag as `</pre` and, on the next line, `>`.
const htmlFiles = [...walk(path.join(root, 'demos'), (p) => p.endsWith('.html')), ...walk(path.join(root, 'e2e/platform'), (p) => p.endsWith('.html'))];
for (const f of htmlFiles) {
  const html = fs.readFileSync(f, 'utf8');
  const re = /<pre\b[^>]*class\s*=\s*["'][^"']*\bmermaid\b[^"']*["'][^>]*>([\s\S]*?)<\/pre[\t\n\f\r ]*>/gi;
  let m;
  let n = 0;
  const base = (rel(f).startsWith('demos/') ? 'demo-' : 'platform-') + slug(path.basename(f, '.html'));
  while ((m = re.exec(html))) {
    n++;
    const text = dedent(decodeHtml(m[1])).trim() + '\n';
    if (!looks(text)) continue;
    found.push({ name: base + '-' + pad(n), text, origin: { path: rel(f), block: n } });
  }
}

function decodeHtml(s) {
  return s
    .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/&#(\d+);/g, (_, d) => String.fromCodePoint(Number(d)))
    .replace(/&amp;/g, '&');
}

function dedent(s) {
  const lines = s.replace(/^\n+/, '').split('\n');
  let min = Infinity;
  for (const l of lines) if (l.trim()) min = Math.min(min, l.match(/^[ \t]*/)[0].length);
  return lines.map((l) => l.slice(Number.isFinite(min) ? min : 0)).join('\n');
}

// 4. Parser unit tests: run each spec of the family (flowchart: parser/*.spec.js; the others: every
//    *.spec.js and *.spec.ts in the family's folder) with stubs that record every string given to a
//    `parse` or `fromText` call. Imports are replaced; describe/it run at once; expect(fn) calls fn.
const workDir = path.resolve(opt.work, 'specs-' + family);
fs.mkdirSync(workDir, { recursive: true });
const specFiles = [];
for (const dir of FAMILIES[family].specs) {
  // A file named on its own (the Langium parser's tests, `*.test.ts`) is taken as it is.
  if (fs.statSync(path.join(root, dir)).isFile()) specFiles.push(path.join(root, dir));
  else specFiles.push(...walk(path.join(root, dir), (p) => p.endsWith('.spec.js') || (family !== 'flowchart' && p.endsWith('.spec.ts'))));
}
// A family's other test files (the Langium grammar's own tests in the parser package), after its specs.
const testFiles = (FAMILIES[family].tests ?? []).map((f) => path.join(root, f));
for (const f of [...specFiles.sort(), ...testFiles]) {
  const recorded = await recordSpec(f);
  // A family's `tests` files are named `test-…` (pie); its `specs`, files named on their own too, `spec-…`.
  const base = (testFiles.includes(f) ? 'test-' : 'spec-') + slug(path.basename(f).replace(/\.(spec|test)\.[jt]s$/, ''));
  recorded.forEach((text, i) => {
    if (looks(text)) found.push({ name: base + '-' + pad(i + 1), text, origin: { path: rel(f), call: i + 1 } });
  });
}

async function recordSpec(file) {
  const recorded = [];
  const seen = new Set();
  const anything = makeAnything((s) => {
    if (typeof s === 'string' && !seen.has(s)) {
      seen.add(s);
      recorded.push(s);
    }
  });
  // Named imports: the test globals for vitest's names, a few real helpers, anything for the rest.
  const fixed = { setConfig: () => {}, setSiteConfig: () => {}, cleanupComments: (s) => s, convert };
  // Named imports that are parse calls themselves (the parser package's `pieParse`): they record too.
  for (const name of FAMILIES[family].recordCalls ?? []) fixed[name] = (s) => (anything.parse(s), anything);
  // Named helpers that prepare a text the way the diagram's own parser does before Mermaid's grammar
  // sees it (sankey's `prepareTextForParsing`): they give the text back, so the source is recorded as
  // written and mermaid.parse prepares it itself.
  for (const name of FAMILIES[family].passThrough ?? []) fixed[name] = (s) => s;
  const testNames = ['describe', 'it', 'test', 'expect', 'beforeEach', 'afterEach', 'beforeAll', 'afterAll'];
  // The Langium parser's tests parse with helpers named `<diagram>Parse` (`gitGraphParse`): each
  // records its text as a `parse` call does.
  const record = (s) => (typeof s === 'string' && !seen.has(s) && (seen.add(s), recorded.push(s)), anything);
  const named = new Proxy(
    {},
    {
      get: (_, key) =>
        testNames.includes(key) ? globalThis[key] : key in fixed ? fixed[key] : typeof key === 'string' && /^[a-z]\w*Parse$/.test(key) ? record : anything,
    },
  );
  // The gantt database spec drives ganttDb's calls directly: each run of calls up to getTasks() is
  // written back as the source that would make them (ganttRecorder).
  const flow = family === 'gantt' && path.basename(file) === 'ganttDb.spec.ts' ? ganttRecorder(anything, (s) => {
    if (!seen.has(s)) {
      seen.add(s);
      recorded.push(s);
    }
  }) : anything;
  const modules = { flow, named, fs, path };
  let src = fs.readFileSync(file, 'utf8');
  src = src.replace(/^import\s+type\s+[^;]*;?$/gm, '');
  // Node's own fs and path stay real (the sankey spec reads its energy.csv next to it, from `__dirname`).
  src = src.replace(/^import\s+\*\s+as\s+(\w+)\s+from\s+['"](?:node:)?(fs|path)['"];?/gm, 'const $1 = globalThis.__oracle.$2;');
  src = src.replace(/^import\s+(\w+)\s*,\s*\{([^}]*)\}\s+from\s+['"][^'"]+['"];?/gm, (_, def, names) =>
    `const ${def} = globalThis.__oracle.flow; const {${names.replace(/\s+as\s+/g, ': ')}} = globalThis.__oracle.named;`);
  src = src.replace(/^import\s+(\w+)\s+from\s+['"][^'"]+['"];?/gm, 'const $1 = globalThis.__oracle.flow;');
  src = src.replace(/^import\s+\*\s+as\s+(\w+)\s+from\s+['"][^'"]+['"];?/gm, 'const $1 = globalThis.__oracle.flow;');
  src = src.replace(/^import\s+\{([^}]*)\}\s+from\s+['"][^'"]+['"];?/gm, (_, names) =>
    `const {${names.replace(/\btype\s+\w+\s*,?/g, '').replace(/\s+as\s+/g, ': ')}} = globalThis.__oracle.named;`);
  src = src.replace(/^import\s+['"][^'"]+['"];?/gm, '');
  // TypeScript specs: Node strips the types of a .mts file.
  const out = path.join(workDir, path.basename(file) + (file.endsWith('.ts') ? '.mts' : '.mjs'));
  fs.writeFileSync(out, src);
  const queue = [];
  const hooks = [[]];
  globalThis.__oracle = modules;
  globalThis.__dirname = path.dirname(file);
  const run =(fn, argList = []) => queue.push({ fn, argList, before: hooks.flat() });
  const it = (name, fn) => run(fn);
  it.skip = it;
  it.only = it;
  it.todo = () => {};
  it.skipIf = () => it;
  it.runIf = () => it;
  it.each = (table) => (name, fn) => table.forEach((row) => run(fn, Array.isArray(row) ? row : [row]));
  const describe = (name, fn) => {
    hooks.push([]);
    fn();
    hooks.pop();
  };
  describe.skip = describe;
  describe.skipIf = () => describe;
  describe.runIf = () => describe;
  describe.only = describe;
  describe.each = (table) => (name, fn) => table.forEach((row) => describe(name, () => fn(...(Array.isArray(row) ? row : [row]))));
  Object.assign(globalThis, {
    describe,
    it,
    test: it,
    beforeEach: (fn) => hooks[hooks.length - 1].push(fn),
    afterEach: () => {},
    beforeAll: (fn) => fn(),
    afterAll: () => {},
    expect: makeExpect(),
  });
  // Browser classes a family's spec touches as it loads (`domGlobals`: the event modeling spec reads
  // `SVGElement.prototype`), as bare classes for its harvest only, so every other family's specs load
  // and stop as they always have.
  const added = [];
  for (const name of FAMILIES[family].domGlobals ?? []) {
    if (globalThis[name] === undefined) {
      globalThis[name] = class {};
      added.push(name);
    }
  }
  try {
    await import(pathToFileURL(out).href);
  } catch (e) {
    // A spec that needs a DOM at load time (renderer specs) stops there; what it queued still runs.
    console.error(`harvest: ${rel(file)} stopped loading: ${String(e?.message ?? e).split('\n')[0]}`);
  }
  for (const t of queue) {
    try {
      for (const b of t.before) await b();
      await t.fn(...t.argList);
    } catch {
      // A test whose assertions need real results may stop early; its parse calls so far are kept.
    }
  }
  for (const name of added) delete globalThis[name];
  return recorded;
}

/** Mermaid's tests/util.ts `convert`: a jest-style table template as a list of objects. */
function convert(template, ...params) {
  const header = template[0].trim().split('|').map((s) => s.trim());
  const out = [];
  for (let i = 0; i < params.length; i += header.length) {
    const chunk = params.slice(i, i + header.length);
    out.push(Object.fromEntries(chunk.map((v, k) => [header[k], v])));
  }
  return out;
}

/**
 * A stand-in for ganttDb that writes each test's calls back as gantt source lines (`setDateFormat(f)`
 * is `dateFormat f`, `addTask(d, data)` is `d :data`, …) and hands the source to `onSource` when the
 * test asks for the tasks; `clear()` starts again. Anything else is `anything`.
 */
function ganttRecorder(anything, onSource) {
  let lines = [];
  const line = (text) => (lines.push(text), anything);
  const calls = {
    clear: () => ((lines = []), anything),
    setDateFormat: (t) => line('dateFormat ' + t),
    setAxisFormat: (t) => line('axisFormat ' + t),
    setTickInterval: (t) => line('tickInterval ' + t),
    setTodayMarker: (t) => line('todayMarker ' + t),
    enableInclusiveEndDates: () => line('inclusiveEndDates'),
    setExcludes: (t) => line('excludes ' + t),
    setIncludes: (t) => line('includes ' + t),
    setWeekday: (t) => line('weekday ' + t),
    setWeekend: (t) => line('weekend ' + t),
    setDiagramTitle: (t) => line('title ' + t),
    setAccTitle: (t) => line('accTitle: ' + t),
    setAccDescription: (t) => line('accDescr: ' + t),
    addSection: (t) => line('section ' + t),
    addTask: (d, data) => line(d + ' :' + data),
    setLink: (ids, url) => line(`click ${ids} href "${url}"`),
    setClickEvent: (ids, fn, args) => line(`click ${ids} call ${fn}(${args ?? ''})`),
    getTasks: () => {
      if (lines.length) onSource('gantt\n' + lines.map((l) => '  ' + l).join('\n') + '\n');
      return anything;
    },
  };
  return new Proxy(function () {}, {
    get: (_, prop) => (prop === 'then' ? undefined : typeof prop === 'string' && prop in calls ? calls[prop] : anything),
    apply: () => anything,
    construct: () => anything,
  });
}

/** A value that tolerates any use: every property and call gives itself back; `parse(text)` records text. */
function makeAnything(onParse) {
  const target = function () {};
  let proxy;
  const handler = {
    get(_, prop) {
      if (prop === 'then') return undefined;
      if (prop === Symbol.iterator) return function* () {};
      if (prop === Symbol.toPrimitive) return () => '';
      if (prop === 'parse' || prop === 'fromText') return (s) => (onParse(s), proxy);
      return proxy;
    },
    set: () => true,
    apply: () => proxy,
    construct: () => proxy,
    has: () => false,
  };
  proxy = new Proxy(target, handler);
  return proxy;
}

/** expect(x): any matcher call runs x when it is a function (so toThrow cases still parse). */
function makeExpect() {
  const matcher = (subject) => {
    const target = function () {};
    let proxy;
    proxy = new Proxy(target, {
      get: (_, prop) => (prop === 'then' ? undefined : proxy),
      apply: () => {
        if (typeof subject === 'function') {
          try {
            subject();
          } catch {
            // expected to throw, or needs real results
          }
        }
        return proxy;
      },
    });
    return proxy;
  };
  const expect = (subject) => matcher(subject);
  return new Proxy(expect, { get: (t, prop) => (prop in t ? t[prop] : () => matcher(undefined)) });
}

// 5. Pele's docs corpus (MIT), if given: one source per array entry (flowcharts only).
if (opt.pele && family === 'flowchart') {
  JSON.parse(fs.readFileSync(opt.pele, 'utf8')).forEach((text, i) => {
    if (looks(text)) found.push({ name: 'pele-docs-' + pad(i + 1), text, origin: { path: 'pele:tests/corpus/flowchart-docs.json', entry: i + 1 } });
  });
}

// De-duplicate: the same text (line endings and trailing white space at the end ignored) is one source,
// named after its first origin in the order above.
const byKey = new Map();
let tooLong = 0;
for (const s of found) {
  const text = s.text.replace(/\s+$/, '') + '\n';
  if (text.length > MAX_LENGTH) {
    tooLong++;
    continue;
  }
  const key = text.replace(/\r\n?/g, '\n');
  const prev = byKey.get(key);
  if (prev) prev.origins.push(s.origin);
  else byKey.set(key, { name: s.name.slice(0, 90).replace(/-+$/, ''), text, origins: [s.origin] });
}
const names = new Set();
const out = [];
for (const s of byKey.values()) {
  let name = s.name;
  for (let k = 2; names.has(name); k++) name = s.name + '-' + k;
  names.add(name);
  out.push({ ...s, name });
}
fs.writeFileSync(opt.out, JSON.stringify(out, null, 1) + '\n');
const count = (p) => found.filter((s) => s.name.startsWith(p)).length;
console.error(
  `harvest: ${found.length} ${family} sources (e2e ${count('e2e-')}, docs ${count('docs-')}, demos ${count('demo-')}, ` +
    `platform ${count('platform-')}, specs ${count('spec-')}, pele ${count('pele-')}), ${tooLong} too long, ${out.length} distinct`,
);
