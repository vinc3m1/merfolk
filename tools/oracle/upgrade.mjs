// The worklist for moving merfolk to another Mermaid version, made in a scratch directory: nothing in
// the repo changes. README.md, "Upgrading Mermaid", explains it.
//
//   node upgrade.mjs --to <version> --mermaid <clone> --work <scratch dir>
//                    [--modules <dir>] [--pele-corpus <flowchart-docs.json>] [--families a,b] [--check] [--keep]
//   node upgrade.mjs --check-manifest [--clone <upstream>=<dir> ...]
//
// --to: re-harvests every family's sources from the Mermaid clone at `mermaid@<version>` (a git
// worktree under --work, unless the clone is checked out there already), installs mermaid@<version>
// with tools/oracle/package.json's jsdom under --work (or uses --modules), writes the corpus from
// them into a copy of conformance/fixtures under --work (write-corpus.mjs, which keeps the pending
// markers), re-records the hand-written fixtures that have a Mermaid verdict, and prints, per family:
// the fixtures added and removed, the verdicts, Mermaid errors, databases and sources that changed,
// and the upstream paths provenance.json says the family's folders port, with `git diff --stat
// mermaid@<old>..mermaid@<new> -- <paths>` run in the clone. Then the other libraries the new Mermaid
// brings in another version of, and the lines that still name the old version. The same as JSON in
// <work>/upgrade-report.json. With --check it exits 1 when anything changed (an upgrade to the pinned
// version must report nothing). --pele-corpus is Pele's tests/corpus/flowchart-docs.json, which the
// flowchart corpus was harvested with (its sources are in the fixtures' alsoFrom).
//
// --check-manifest: every core folder is in provenance.json and every folder there exists in both
// cores, every family of families.mjs has its folder, and package.json and package-lock.json pin the
// versions provenance.json names. Each --clone <upstream>=<dir> (a git clone of that upstream; a
// blob-less clone is enough) also checks that every path listed for it exists at the pinned ref.
//
// Needs Node 24 and git; npm when it installs Mermaid. Network: only npm's install (and git's lazy
// fetches in a blob-less clone).
import { execFileSync, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '../..');
const MANIFEST = JSON.parse(fs.readFileSync(path.join(HERE, 'provenance.json'), 'utf8'));
const CORES = {
  kotlin: path.join(ROOT, 'kotlin/merfolk-core/src/main/kotlin/com/makeramen/merfolk/core'),
  swift: path.join(ROOT, 'swift/Sources/MerfolkCore'),
};
const EXT = { kotlin: '.kt', swift: '.swift' };
const USAGE = `usage: node upgrade.mjs --to <version> --mermaid <clone> --work <scratch dir> [--modules <dir>] [--pele-corpus <file>] [--families a,b] [--check] [--keep]
       node upgrade.mjs --check-manifest [--clone <upstream>=<dir> ...]`;

// Projecting a deeply nested database (a fixture's 2,500-deep JSON) overflows Node's default stack in
// families.mjs's plain(), as verify.mjs would: run again with the stack tools/ci/oracle-verify.sh gives.
if (!process.execArgv.some((a) => a.startsWith('--stack-size'))) {
  const r = spawnSync(process.execPath, ['--stack-size=3900', ...process.execArgv, fileURLToPath(import.meta.url), ...process.argv.slice(2)], { stdio: 'inherit' });
  process.exit(r.status ?? 1);
}

const opt = { clone: [] };
{
  const args = process.argv.slice(2);
  for (let i = 0; i < args.length; i++) {
    const a = args[i];
    if (a === '--check' || a === '--keep' || a === '--check-manifest') opt[a.slice(2)] = true;
    else if (a === '--clone') opt.clone.push(args[++i]);
    else if (['--to', '--mermaid', '--work', '--modules', '--pele-corpus', '--families'].includes(a) && i + 1 < args.length) opt[a.slice(2)] = args[++i];
    else fail(`unknown or incomplete argument ${a}\n${USAGE}`);
  }
}

if (opt['check-manifest']) process.exit(checkManifest());
if (!opt.to || !opt.mermaid || !opt.work) fail(USAGE);
await upgrade();

function fail(message) {
  console.error(`upgrade: ${message}`);
  process.exit(2);
}

/** A ref of an upstream at a version: its `ref` with {version} filled in. */
function refOf(upstream, version) {
  return MANIFEST.upstreams[upstream].ref.replaceAll('{version}', version);
}

function git(dir, ...args) {
  return execFileSync('git', ['-C', dir, ...args], { encoding: 'utf8', maxBuffer: 1 << 28 });
}

function gitOk(dir, ...args) {
  return spawnSync('git', ['-C', dir, ...args], { stdio: 'ignore' }).status === 0;
}

// --- The manifest's own checks ---------------------------------------------------------------------

/** Every folder under `dir` (relative, with / separators) that holds a file with extension `ext`. */
function sourceFolders(dir, ext) {
  const out = new Set();
  const stack = [''];
  while (stack.length) {
    const rel = stack.pop();
    for (const e of fs.readdirSync(path.join(dir, rel), { withFileTypes: true })) {
      const r = rel ? `${rel}/${e.name}` : e.name;
      if (e.isDirectory()) stack.push(r);
      else if (e.name.endsWith(ext)) out.add(rel);
    }
  }
  return [...out].sort();
}

function checkManifest() {
  const problems = [];
  const folders = MANIFEST.folders;
  for (const lang of ['kotlin', 'swift']) {
    const listed = folders.map((f) => f[lang]);
    for (const f of listed) {
      if (!fs.existsSync(path.join(CORES[lang], f))) problems.push(`provenance.json lists ${lang} folder ${f}, which does not exist`);
    }
    // A folder is covered by its own entry, or by its parent's when the parent lists it
    // under "includes" (layout's pele); any other subfolder, a family's among them, needs its own.
    const covered = new Set(listed);
    for (const f of folders) for (const sub of f.includes?.[lang] ?? []) covered.add(`${f[lang]}/${sub}`);
    for (const f of folders) {
      for (const sub of f.includes?.[lang] ?? []) {
        if (!fs.existsSync(path.join(CORES[lang], f[lang], sub))) problems.push(`provenance.json includes ${lang} folder ${f[lang]}/${sub}, which does not exist`);
      }
    }
    for (const f of sourceFolders(CORES[lang], EXT[lang])) {
      if (!covered.has(f)) {
        problems.push(`${lang} folder ${f || '(the core root)'} holds source files but provenance.json has no folder for it`);
      }
    }
  }
  const families = new Set(folders.filter((f) => f.family).map((f) => f.family));
  const oracleFamilies = Object.keys(readFamilies());
  for (const f of oracleFamilies) if (!families.has(f)) problems.push(`families.mjs has ${f}, but provenance.json has no folder with "family": "${f}"`);
  for (const f of families) if (!oracleFamilies.includes(f)) problems.push(`provenance.json has a folder for family ${f}, which families.mjs does not have`);
  for (const f of folders) {
    for (const u of Object.keys(f.ports ?? {})) if (!MANIFEST.upstreams[u]) problems.push(`folder ${f.kotlin} ports ${u}, which is not under upstreams`);
  }

  // The install the oracle runs on must be the versions the manifest names.
  const pkg = JSON.parse(fs.readFileSync(path.join(HERE, 'package.json'), 'utf8'));
  const lock = JSON.parse(fs.readFileSync(path.join(HERE, 'package-lock.json'), 'utf8')).packages ?? {};
  const pinned = MANIFEST.upstreams.mermaid.version;
  if (pkg.dependencies?.mermaid !== pinned) problems.push(`package.json pins mermaid ${pkg.dependencies?.mermaid}, provenance.json ${pinned}`);
  for (const [npm, version] of npmPins()) {
    const got = lock[`node_modules/${npm}`]?.version;
    if (got !== version) problems.push(`package-lock.json has ${npm} ${got ?? '(none)'}, provenance.json ${version}`);
  }

  let checkedPaths = 0;
  for (const spec of opt.clone) {
    const eq = spec.indexOf('=');
    if (eq < 0) fail(`--clone takes <upstream>=<dir>, not ${spec}`);
    const name = spec.slice(0, eq);
    const dir = path.resolve(spec.slice(eq + 1));
    const up = MANIFEST.upstreams[name];
    if (!up) fail(`--clone ${name}: not an upstream in provenance.json`);
    const ref = refOf(name, up.version);
    if (!gitOk(dir, 'rev-parse', '--verify', '-q', `${ref}^{commit}`)) {
      problems.push(`${dir} has no ${ref} (git -C ${dir} fetch --tags)`);
      continue;
    }
    if (up.commit && !git(dir, 'rev-parse', `${ref}^{commit}`).startsWith(up.commit)) {
      problems.push(`${name}: ${ref} is ${git(dir, 'rev-parse', '--short', `${ref}^{commit}`).trim()}, provenance.json says ${up.commit}`);
    }
    for (const f of folders) {
      for (const p of f.ports?.[name] ?? []) {
        checkedPaths++;
        if (!gitOk(dir, 'cat-file', '-e', `${ref}:${p.replace(/\/$/, '')}`)) problems.push(`${name} ${ref} has no ${p} (folder ${f.kotlin})`);
      }
    }
  }
  for (const p of problems) console.error(`provenance: ${p}`);
  console.error(
    `provenance: ${folders.length} folders, ${Object.keys(MANIFEST.upstreams).length} upstreams` +
      (opt.clone.length ? `, ${checkedPaths} paths checked in ${opt.clone.length} clone(s)` : '') +
      `, ${problems.length} problem(s)`,
  );
  return problems.length ? 1 : 0;
}

/** [npm package, pinned version] for every upstream and behaviour library installed from npm. */
function npmPins() {
  const pins = [];
  for (const up of Object.values(MANIFEST.upstreams)) if (up.npm) pins.push([up.npm, up.version]);
  for (const [npm, version] of Object.entries(MANIFEST.behaviour?.npm ?? {})) pins.push([npm, version]);
  return pins;
}

/** families.mjs's FAMILIES keys, without loading mermaid: the family names in their order. */
function readFamilies() {
  const text = fs.readFileSync(path.join(HERE, 'families.mjs'), 'utf8');
  const start = text.indexOf('export const FAMILIES = {');
  if (start < 0) fail('families.mjs has no `export const FAMILIES = {`');
  const names = {};
  for (const m of text.slice(start).matchAll(/^ {2}([a-z0-9]+): \{/gm)) names[m[1]] = true;
  return names;
}

// --- The upgrade's worklist ------------------------------------------------------------------------

async function upgrade() {
  const from = MANIFEST.upstreams.mermaid.version;
  const to = opt.to;
  const fromRef = refOf('mermaid', from);
  const toRef = refOf('mermaid', to);
  const clone = path.resolve(opt.mermaid);
  const work = path.resolve(opt.work);
  if (work === ROOT || work.startsWith(ROOT + path.sep)) fail('--work must be outside the repo');
  fs.mkdirSync(work, { recursive: true });
  for (const ref of [fromRef, toRef]) {
    if (!gitOk(clone, 'rev-parse', '--verify', '-q', `${ref}^{commit}`)) fail(`${clone} has no ${ref}; run git -C ${clone} fetch --tags`);
  }

  // The sources: the clone itself when it is checked out at the new tag, else a worktree of it.
  const toCommit = git(clone, 'rev-parse', `${toRef}^{commit}`).trim();
  let source = clone;
  let worktree = null;
  if (git(clone, 'rev-parse', 'HEAD').trim() !== toCommit || git(clone, 'status', '--porcelain').trim() !== '') {
    worktree = path.join(work, `mermaid-${to}`);
    if (!fs.existsSync(worktree)) git(clone, 'worktree', 'add', '--detach', '--quiet', worktree, toRef);
    source = worktree;
  }
  log(`Mermaid ${from} -> ${to}: sources from ${source}`);

  // mermaid@<to> and jsdom, outside the repo.
  const modules = opt.modules ? path.resolve(opt.modules) : install(work, from, to);
  const installed = (name) => {
    try {
      return JSON.parse(fs.readFileSync(path.join(modules, 'node_modules', name, 'package.json'), 'utf8')).version;
    } catch {
      return null;
    }
  };
  if (installed('mermaid') !== to) fail(`${modules} has mermaid ${installed('mermaid')}, not ${to}`);

  // The oracle records as `to` from here on, in this process and the ones it starts.
  process.env.MERFOLK_ORACLE_MERMAID_VERSION = to;
  const oracle = await import('./oracle.mjs');

  const allFamilies = Object.keys(readFamilies());
  const families = opt.families ? opt.families.split(',').map((f) => f.trim()).filter(Boolean) : allFamilies;
  for (const f of families) if (!allFamilies.includes(f)) fail(`unknown family ${f}; one of ${allFamilies.join(', ')}`);

  // 1. Harvest each family at `to` and write its corpus into a copy of the fixtures.
  const fixtures = path.join(ROOT, 'conformance/fixtures');
  const corpus = path.join(work, 'corpus');
  fs.rmSync(corpus, { recursive: true, force: true });
  fs.mkdirSync(path.join(corpus, 'fixtures'), { recursive: true });
  const harvests = path.join(work, 'harvest');
  fs.mkdirSync(harvests, { recursive: true });
  const env = { ...process.env, MERFOLK_ORACLE_MERMAID_VERSION: to };
  for (const family of families) {
    const folder = `mermaid-${family}`;
    if (fs.existsSync(path.join(fixtures, folder))) fs.cpSync(path.join(fixtures, folder), path.join(corpus, 'fixtures', folder), { recursive: true });
    const out = path.join(harvests, `${family}.json`);
    const harvestArgs = ['harvest.mjs', '--mermaid', source, '--family', family, '--work', path.join(harvests, 'work'), '--out', out];
    if (family === 'flowchart' && opt['pele-corpus']) harvestArgs.push('--pele', path.resolve(opt['pele-corpus']));
    run(process.execPath, harvestArgs, env, `harvest ${family}`);
    run(process.execPath, ['--stack-size=3900', 'write-corpus.mjs', '--modules', modules, '--harvest', out, '--corpus', corpus, '--family', family], env, `write-corpus ${family}`);
  }

  // 2. Compare the harvested corpus with the repo's.
  const report = { from, to, families: {}, handWritten: {}, upstream: {}, libraries: [], oldVersionLines: null };
  const entry = (family) => (report.families[family] ??= { checked: 0, added: [], removed: [], verdict: [], error: [], db: [], source: [], metadata: [], upstream: null });
  for (const family of families) {
    const e = entry(family);
    const before = path.join(fixtures, `mermaid-${family}`);
    const after = path.join(corpus, 'fixtures', `mermaid-${family}`);
    const names = (d) => (fs.existsSync(d) ? fs.readdirSync(d).filter((n) => fs.statSync(path.join(d, n)).isDirectory()) : []);
    const old = new Set(names(before));
    const now = new Set(names(after));
    e.checked = now.size;
    for (const n of now) if (!old.has(n)) e.added.push(n);
    for (const n of old) if (!now.has(n)) e.removed.push(n);
    for (const n of [...now].filter((x) => old.has(x)).sort()) {
      const a = readFixture(path.join(before, n));
      const b = readFixture(path.join(after, n));
      if (a.meta.mermaid !== b.meta.mermaid) e.verdict.push(`${n}: ${a.meta.mermaid} -> ${b.meta.mermaid}`);
      else if ((a.meta.mermaidError ?? null) !== (b.meta.mermaidError ?? null)) e.error.push(n);
      if (a.db !== b.db) e.db.push(n);
      if (a.source !== b.source) e.source.push(n);
      // The description and provenance name the version: compare them as if the old one said `to`.
      const strip = (m) => {
        const { mermaid, mermaidError, ...rest } = m;
        return JSON.stringify(rest).replaceAll(`mermaid@${from} `, `mermaid@${to} `).replaceAll(`Mermaid ${from} `, `Mermaid ${to} `);
      };
      if (strip(a.meta) !== strip(b.meta)) e.metadata.push(n);
    }
    e.added.sort();
    e.removed.sort();
  }

  // 3. The other fixtures with a Mermaid verdict (hand-written), re-recorded as verify.mjs does.
  await oracle.setup(modules);
  const familySet = new Set(families);
  for (const dir of fixtureDirs(fixtures)) {
    const name = path.relative(fixtures, dir).split(path.sep).join('/');
    if (name.startsWith('mermaid-')) continue;
    const { meta, db, source } = readFixture(dir);
    if (!meta.mermaid) continue;
    const family = familyOfFixture(name, allFamilies) ?? 'shared';
    if (family !== 'shared' && !familySet.has(family)) continue;
    const result = await oracle.record(source, { maxEdges: meta.limits?.maxEdges ?? 500 });
    const h = (report.handWritten[family] ??= { checked: 0, verdict: [], db: [] });
    h.checked++;
    if (result.verdict !== meta.mermaid) h.verdict.push(`${name}: ${meta.mermaid} -> ${result.verdict}`);
    if (db !== null) {
      const expected = result.db ? oracle.canonicalJson(oracle.compactProjection(result.db)) : null;
      if (expected !== db) h.db.push(name);
    }
  }

  // 4. Upstream changes, per folder, from the manifest.
  const sameCommit = git(clone, 'rev-parse', `${fromRef}^{commit}`).trim() === toCommit;
  for (const f of MANIFEST.folders) {
    const paths = f.ports?.mermaid ?? [];
    if (!paths.length || (f.family && !familySet.has(f.family))) continue;
    const command = `git -C ${clone} diff ${fromRef}..${toRef} -- ${paths.join(' ')}`;
    const files = sameCommit ? [] : git(clone, 'diff', '--name-only', `${fromRef}..${toRef}`, '--', ...paths).split('\n').filter(Boolean);
    const u = { kotlin: f.kotlin, swift: f.swift, command, files };
    if (f.family) entry(f.family).upstream = u;
    else report.upstream[f.kotlin] = u;
  }

  // 5. Libraries the new Mermaid brings in another version of.
  for (const [npm, pinnedVersion] of npmPins()) {
    if (npm === 'mermaid' || npm === 'jsdom') continue;
    const now = installed(npm);
    if (now === pinnedVersion) continue;
    const upstream = Object.entries(MANIFEST.upstreams).find(([, u]) => u.npm === npm);
    const lib = { npm, pinned: pinnedVersion, now };
    if (upstream) {
      const [name, u] = upstream;
      lib.folders = MANIFEST.folders.filter((f) => f.ports?.[name]?.length).map((f) => ({ kotlin: f.kotlin, swift: f.swift, paths: f.ports[name] }));
      lib.command = now ? `git -C <${name} clone> diff ${refOf(name, pinnedVersion)}..${refOf(name, now)} -- <paths>` : null;
      lib.repo = u.repo;
    }
    report.libraries.push(lib);
  }

  // 6. The lines that name the old version, which an upgrade rewords (fixtures are rewritten by
  // write-corpus.mjs; dated research and decision records keep the version they were written for).
  if (from !== to) {
    const grep = spawnSync('git', ['-C', ROOT, 'grep', '-n', '-F', from, '--', '.', ':!conformance/fixtures', ':!docs/research', ':!docs/archive', ':!docs/decisions', ':!CHANGELOG.md'], { encoding: 'utf8', maxBuffer: 1 << 28 });
    const lines = grep.stdout.split('\n').filter(Boolean);
    report.oldVersionLines = { count: lines.length, files: new Set(lines.map((l) => l.split(':')[0])).size, command: `git grep -n -F ${from} -- . ':!conformance/fixtures' ':!docs/research' ':!docs/archive' ':!docs/decisions' ':!CHANGELOG.md'` };
  }

  fs.writeFileSync(path.join(work, 'upgrade-report.json'), JSON.stringify(report, null, 2) + '\n');
  const changes = print(report, work);
  if (worktree && !opt.keep) {
    git(clone, 'worktree', 'remove', '--force', worktree);
  }
  process.exit(opt.check && changes ? 1 : 0);
}

function log(message) {
  console.error(`upgrade: ${message}`);
}

function run(cmd, args, env, what, cwd = HERE) {
  const r = spawnSync(cmd, args, { cwd, env, encoding: 'utf8', maxBuffer: 1 << 28 });
  const tail = (r.stderr ?? '').trim().split('\n').slice(-1)[0];
  if (r.status !== 0) {
    console.error(r.stdout, r.stderr);
    fail(`${what} failed (exit ${r.status})`);
  }
  log(`${what}: ${tail}`);
}

/** Installs mermaid@<to> and the oracle's jsdom into <work>/modules-<to>; the lockfile's install when `to` is the pinned version. */
function install(work, from, to) {
  const dir = path.join(work, `modules-${to}`);
  const done = path.join(dir, 'node_modules', 'mermaid', 'package.json');
  if (fs.existsSync(done) && JSON.parse(fs.readFileSync(done, 'utf8')).version === to) return dir;
  fs.mkdirSync(dir, { recursive: true });
  const pkg = JSON.parse(fs.readFileSync(path.join(HERE, 'package.json'), 'utf8'));
  pkg.dependencies.mermaid = to;
  fs.writeFileSync(path.join(dir, 'package.json'), JSON.stringify(pkg, null, 2) + '\n');
  const npmArgs = ['--ignore-scripts', '--no-audit', '--no-fund'];
  if (to === from) {
    fs.copyFileSync(path.join(HERE, 'package-lock.json'), path.join(dir, 'package-lock.json'));
    run('npm', ['ci', ...npmArgs], process.env, `npm ci (mermaid ${to}, the lockfile's install)`, dir);
  } else {
    fs.rmSync(path.join(dir, 'package-lock.json'), { force: true });
    run('npm', ['install', ...npmArgs], process.env, `npm install mermaid@${to}`, dir);
  }
  return dir;
}

function readFixture(dir) {
  const read = (f) => (fs.existsSync(path.join(dir, f)) ? fs.readFileSync(path.join(dir, f), 'utf8') : null);
  return { meta: JSON.parse(read('fixture.json') ?? '{}'), db: read('mermaid-db.json'), source: read('source.mmd') ?? '' };
}

function fixtureDirs(root) {
  const dirs = [];
  const stack = [root];
  while (stack.length) {
    const d = stack.pop();
    for (const e of fs.readdirSync(d, { withFileTypes: true })) {
      if (e.isDirectory()) stack.push(path.join(d, e.name));
      else if (e.name === 'fixture.json') dirs.push(d);
    }
  }
  return dirs.sort();
}

/** The runners' rule (Fixtures.familyOf): mermaid-<family>, class-diagram, <family>-<anything>. */
function familyOfFixture(name, families) {
  const top = name.split('/')[0];
  const family = top.startsWith('mermaid-') ? top.slice('mermaid-'.length) : top === 'class-diagram' ? 'class' : top.split('-')[0];
  return families.includes(family) ? family : null;
}

/** Prints the worklist; returns the number of changes. */
function print(report, work) {
  const out = [];
  let changes = 0;
  const list = (label, items) => {
    if (!items.length) return;
    changes += items.length;
    const shown = items.slice(0, 12).join(', ');
    out.push(`  ${label} (${items.length}): ${shown}${items.length > 12 ? ', …' : ''}`);
  };
  out.push(`Mermaid ${report.from} -> ${report.to}`);
  for (const [family, e] of Object.entries(report.families)) {
    const h = report.handWritten[family];
    const total = e.added.length + e.removed.length + e.verdict.length + e.error.length + e.db.length + e.source.length + e.metadata.length + (h ? h.verdict.length + h.db.length : 0);
    const upstreamFiles = e.upstream?.files.length ?? 0;
    const checked = `${e.checked} harvested and ${h?.checked ?? 0} hand-written fixtures`;
    out.push(`\n${family}: ${total ? `${total} corpus change(s)` : 'no corpus changes'} (${checked}), ${upstreamFiles} upstream file(s) changed`);
    list('added', e.added);
    list('removed', e.removed);
    list('verdict changed', e.verdict);
    list('Mermaid error changed', e.error);
    list('mermaid-db.json changed', e.db);
    list('source changed', e.source);
    list('description, provenance or alsoFrom changed', e.metadata);
    if (h) {
      list(`hand-written, verdict changed (of ${h.checked})`, h.verdict);
      list(`hand-written, mermaid-db.json changed (of ${h.checked})`, h.db);
    }
    if (e.upstream?.files.length) {
      out.push(`  ports (${e.upstream.kotlin}, ${e.upstream.swift}): ${e.upstream.command}`);
      for (const f of e.upstream.files.slice(0, 20)) out.push(`    ${f}`);
      if (e.upstream.files.length > 20) out.push(`    … ${e.upstream.files.length - 20} more`);
    }
  }
  const shared = report.handWritten.shared;
  out.push(`\nshared code and shared fixtures${shared ? ` (${shared.checked} hand-written fixtures)` : ''}:`);
  if (shared) {
    list(`hand-written, verdict changed (of ${shared.checked})`, shared.verdict);
    list(`hand-written, mermaid-db.json changed (of ${shared.checked})`, shared.db);
  }
  for (const u of Object.values(report.upstream)) {
    if (!u.files.length) {
      out.push(`  ${u.kotlin} (${u.swift}): no upstream file changed`);
      continue;
    }
    out.push(`  ${u.kotlin} (${u.swift}): ${u.files.length} upstream file(s) changed: ${u.command}`);
    for (const f of u.files.slice(0, 20)) out.push(`    ${f}`);
    if (u.files.length > 20) out.push(`    … ${u.files.length - 20} more`);
  }
  out.push(`\nlibraries:`);
  if (!report.libraries.length) out.push('  every pinned library is the version the new Mermaid installs');
  for (const lib of report.libraries) {
    changes++;
    out.push(`  ${lib.npm}: pinned ${lib.pinned}, mermaid@${report.to} installs ${lib.now ?? 'none'}${lib.command ? `: ${lib.command}` : ''}`);
    for (const f of lib.folders ?? []) out.push(`    ${f.kotlin} (${f.swift}): ${f.paths.join(' ')}`);
  }
  if (report.oldVersionLines) {
    out.push(`\n${report.oldVersionLines.count} lines in ${report.oldVersionLines.files} files name ${report.from}: ${report.oldVersionLines.command}`);
  }
  out.push(`\n${changes ? `${changes} change(s)` : 'no changes'}; the full report is ${path.join(work, 'upgrade-report.json')}, the harvested corpus ${path.join(work, 'corpus')}.`);
  if (changes) {
    out.push('To adopt: set the version in tools/oracle/provenance.json and package.json (npm install for the lockfile), copy the harvested mermaid-* folders over conformance/fixtures/, run both regenerators and verify.mjs, regenerate MermaidTables with tables.mjs, and port the upstream changes folder by folder.');
  }
  console.log(out.join('\n'));
  return changes;
}
