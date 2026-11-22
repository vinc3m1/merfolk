// Collects flowchart sources from a Mermaid checkout (and optionally Pele's docs corpus), de-duplicated.
// Usage: node harvest.mjs --mermaid <mermaid checkout at mermaid@12.2.0> [--pele <flowchart-docs.json>]
//                         --work <scratch dir> --out <harvest.json>
// The output is [{name, text, origins: [..]}], in a stable order. See README.md.
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const args = process.argv.slice(2);
const opt = {};
for (let i = 0; i < args.length; i += 2) opt[args[i].replace(/^--/, '')] = args[i + 1];
if (!opt.mermaid || !opt.out || !opt.work) {
  console.error('usage: node harvest.mjs --mermaid <dir> [--pele <flowchart-docs.json>] --work <scratch dir> --out <harvest.json>');
  process.exit(2);
}
const root = path.resolve(opt.mermaid);
/** Sources above this many UTF-16 units are left out (the skipped 48k-edge parser test). */
const MAX_LENGTH = 20000;

// Mermaid 12.2.0's frontmatter rule (diagram-api/regexes.ts).
const FRONTMATTER = /^-{3}\s*[\n\r](.*?)[\n\r]-{3}\s*[\n\r]+/s;

/** True when Mermaid's detectors would see a flowchart: the first word after frontmatter, directives and comments. */
function looksLikeFlowchart(text) {
  let t = text.replace(/\r\n?/g, '\n').replace(FRONTMATTER, '');
  t = t.replace(/%{2}{\s*(?:(\w+)\s*:|(\w+))\s*(?:(\w+)|((?:(?!}%{2}).|\r?\n)*))?\s*(?:}%{2})?/gi, '');
  t = t.replace(/^\s*%%.*$/gm, '');
  return /^\s*(graph|flowchart)/.test(t);
}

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
  if (!looksLikeFlowchart(raw)) continue;
  const m = FRONTMATTER.exec(raw);
  const text = m ? raw.slice(m[0].length) : raw;
  const r = rel(f).replace(/^e2e\/(diagrams\/)?/, '').replace(/\.mmd$/, '');
  found.push({ name: 'e2e-' + slug(r), text, origin: { path: rel(f), frontmatterRemoved: !!m, note: m ? describe(m[1]) : null } });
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
    if (!looksLikeFlowchart(m[2])) continue;
    found.push({ name: base + '-' + pad(n), text: m[2], origin: { path: rel(f), block: n } });
  }
}

// 3. Demo and platform pages: <pre class="mermaid"> blocks, decoded as a browser's innerHTML read would be.
const htmlFiles = [...walk(path.join(root, 'demos'), (p) => p.endsWith('.html')), ...walk(path.join(root, 'e2e/platform'), (p) => p.endsWith('.html'))];
for (const f of htmlFiles) {
  const html = fs.readFileSync(f, 'utf8');
  const re = /<pre\b[^>]*class\s*=\s*["'][^"']*\bmermaid\b[^"']*["'][^>]*>([\s\S]*?)<\/pre>/gi;
  let m;
  let n = 0;
  const base = (rel(f).startsWith('demos/') ? 'demo-' : 'platform-') + slug(path.basename(f, '.html'));
  while ((m = re.exec(html))) {
    n++;
    const text = dedent(decodeHtml(m[1])).trim() + '\n';
    if (!looksLikeFlowchart(text)) continue;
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

// 4. Parser unit tests: run each parser/*.spec.js with stubs that record every string given to
//    flow.parser.parse. Imports are replaced; describe/it run at once; expect(fn) calls fn.
const specDir = path.join(root, 'packages/mermaid/src/diagrams/flowchart/parser');
const workDir = path.resolve(opt.work, 'specs');
fs.mkdirSync(workDir, { recursive: true });
for (const f of walk(specDir, (p) => p.endsWith('.spec.js'))) {
  const recorded = await recordSpec(f);
  const base = 'spec-' + slug(path.basename(f, '.spec.js'));
  recorded.forEach((text, i) => {
    if (looksLikeFlowchart(text)) found.push({ name: base + '-' + pad(i + 1), text, origin: { path: rel(f), call: i + 1 } });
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
  const modules = {
    flow: anything,
    named: { FlowDB: anything, setConfig: () => {}, cleanupComments: (s) => s, log: anything, vi: anything },
  };
  let src = fs.readFileSync(file, 'utf8');
  src = src.replace(/^import\s+(\w+)\s+from\s+['"][^'"]+['"];?/gm, 'const $1 = globalThis.__oracle.flow;');
  src = src.replace(/^import\s+\{([^}]*)\}\s+from\s+['"][^'"]+['"];?/gm, (_, names) => `const {${names.replace(/\s+as\s+/g, ': ')}} = globalThis.__oracle.named;`);
  const out = path.join(workDir, path.basename(file) + '.mjs');
  fs.writeFileSync(out, src);
  const queue = [];
  const hooks = [[]];
  globalThis.__oracle = modules;
  const run = (fn, argList = []) => queue.push({ fn, argList, before: hooks.flat() });
  const it = (name, fn) => run(fn);
  it.skip = it;
  it.only = it;
  it.todo = () => {};
  it.each = (table) => (name, fn) => table.forEach((row) => run(fn, Array.isArray(row) ? row : [row]));
  const describe = (name, fn) => {
    hooks.push([]);
    fn();
    hooks.pop();
  };
  describe.skip = describe;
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
  await import(pathToFileURL(out).href);
  for (const t of queue) {
    try {
      for (const b of t.before) await b();
      await t.fn(...t.argList);
    } catch {
      // A test whose assertions need real results may stop early; its parse calls so far are kept.
    }
  }
  return recorded;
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
      if (prop === 'parse') return (s) => (onParse(s), proxy);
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

// 5. Pele's docs corpus (MIT), if given: one source per array entry.
if (opt.pele) {
  JSON.parse(fs.readFileSync(opt.pele, 'utf8')).forEach((text, i) => {
    if (looksLikeFlowchart(text)) found.push({ name: 'pele-docs-' + pad(i + 1), text, origin: { path: 'pele:tests/corpus/flowchart-docs.json', entry: i + 1 } });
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
  `harvest: ${found.length} flowchart sources (e2e ${count('e2e-')}, docs ${count('docs-')}, demos ${count('demo-')}, ` +
    `platform ${count('platform-')}, specs ${count('spec-')}, pele ${count('pele-')}), ${tooLong} too long, ${out.length} distinct`,
);
