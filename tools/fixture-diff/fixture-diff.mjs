#!/usr/bin/env node
// fixture-diff: makes behaviour changes reviewable. See docs/testing.md ("Reviewing behaviour
// changes") and `node tools/fixture-diff/fixture-diff.mjs --help`.

import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  FIXTURES, changedFiles, defaultBase, describe, readAtRev, readWorkingTree, repoRoot, resolveRev, unifiedDiffs, wholeFileDiff,
} from './git.mjs';
import { DEFAULT_MAX_PICTURES, PICTURE_STAGES, collectFixtures, html, markdownSummary } from './report.mjs';
import { renderableToSvg, renderables } from './scene-svg.mjs';

const HELP = `fixture-diff: before-and-after pictures of the conformance fixtures a change touches.

Usage:
  node tools/fixture-diff/fixture-diff.mjs [diff] [--base REV] [--head REV] [options]
      Every fixture under conformance/fixtures whose files differ between --base (default: the
      merge-base of HEAD and main) and --head (default: the working tree, untracked files included),
      as one self-contained HTML report: scene.json, layout.json and adapt.json drawn before and after
      (side by side, pixel overlay, onion skin), element by element changes, and every changed file's
      diff, grouped by family.
        --out FILE            the report (default build/fixture-diff/fixture-diff.html)
        --summary FILE        also write a Markdown summary (the pull request comment)
        --json FILE           also write the list of changed fixtures as JSON
        --run-url URL         link the summary to this CI run
        --head-label TEXT     name the head side TEXT in the report and summary (CI: the pull
                              request's head commit, not the merge commit it compares)
        --max-pictures N      draw at most N fixtures (default 5000, more than the corpus has); the
                              rest get diffs only, and the report and summary say how many
        --max-diff-lines N    keep at most N lines of each file's diff (default 800)
        --open                open the report in the browser

  node tools/fixture-diff/fixture-diff.mjs view FIXTURE|DIR... [--out FILE] [--open]
      The scene viewer: fixtures as they are in the working tree (a name such as
      flowchart-layout/chain-long, a family such as sequence-scene, or a path), drawn in light and
      dark with their element table.

  node tools/fixture-diff/fixture-diff.mjs view --source FILE|- [--width N] [--policy P] [--now MS] [--out FILE] [--open]
      Any Mermaid source, drawn by the Kotlin core as the conformance runner draws a fixture (the test
      measurer, neo-lite): runs ./gradlew :merfolk-core:sceneDump. --width plans for a viewport of that
      width (as adapt.json does; policy adaptive unless --policy asAuthored|transcript).

  node tools/fixture-diff/fixture-diff.mjs svg FILE [--dark] [--case N] [--out FILE]
      One scene.json, layout.json or adapt.json (case N, default 1) as a standalone SVG.
`;

function parseArgs(argv) {
  const opts = { _: [] };
  const flags = new Set(['open', 'dark', 'help', 'quiet']);
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '-h') opts.help = true;
    else if (a.startsWith('--')) {
      const eq = a.indexOf('=');
      const key = (eq > 0 ? a.slice(2, eq) : a.slice(2)).replace(/-([a-z])/g, (_, c) => c.toUpperCase());
      if (flags.has(key)) opts[key] = true;
      else if (eq > 0) opts[key] = a.slice(eq + 1);
      else if (i + 1 < argv.length) opts[key] = argv[++i];
      else throw new Error(`${a} needs a value`);
    } else opts._.push(a);
  }
  return opts;
}

function write(file, text) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
}

function openInBrowser(file) {
  const cmd = process.platform === 'darwin' ? 'open' : process.platform === 'win32' ? 'explorer' : 'xdg-open';
  spawnSync(cmd, [file], { stdio: 'ignore' });
}

function intOpt(v, fallback) {
  if (v === undefined) return fallback;
  const n = parseInt(v, 10);
  if (!Number.isFinite(n) || n < 0) throw new Error(`not a count: ${v}`);
  return n;
}

// ---- diff ---------------------------------------------------------------------------------------------

export function buildDiffData(root, opts = {}) {
  const base = opts.base ? { rev: opts.base, sha: resolveRev(root, opts.base) } : defaultBase(root);
  const head = opts.head ? { rev: opts.head, sha: resolveRev(root, opts.head) } : null;
  const changes = changedFiles(root, base.sha, head && head.sha);
  // Each changed fixture's fixture.json and source.mmd too, for status and context, even when unchanged.
  const wanted = new Set(changes.map((c) => c.path));
  for (const c of changes) {
    const dir = c.path.slice(0, c.path.lastIndexOf('/'));
    wanted.add(`${dir}/fixture.json`);
    wanted.add(`${dir}/source.mmd`);
  }
  const paths = [...wanted];
  const before = readAtRev(root, base.sha, paths);
  const after = head ? readAtRev(root, head.sha, paths) : readWorkingTree(root, paths);
  const diffs = unifiedDiffs(root, base.sha, head && head.sha);
  for (const c of changes) {
    if (!diffs.has(c.path)) diffs.set(c.path, wholeFileDiff(before.get(c.path) ?? null, after.get(c.path) ?? null) ?? '');
  }
  const fixtures = collectFixtures({
    changes, before, after, diffs,
    maxDiffLines: intOpt(opts.maxDiffLines, 800),
    maxPictures: intOpt(opts.maxPictures, DEFAULT_MAX_PICTURES),
    fixturesDir: FIXTURES,
  });
  const label = (side) => (side ? `${side.rev} (${describe(root, side.sha)})` : 'working tree');
  const headSide = head
    ? { rev: head.rev, sha: head.sha, short: head.sha.slice(0, 10), label: label(head) }
    : { rev: null, sha: null, short: 'working tree', label: 'working tree' };
  if (opts.headLabel) {
    // A commit the reviewer can find (CI compares the pull request's throwaway merge commit).
    const named = String(opts.headLabel);
    headSide.short = /^[0-9a-f]{40}$/i.test(named) ? named.slice(0, 10) : named;
    headSide.label = head ? `${named} (compared as ${head.rev}, ${head.sha.slice(0, 10)})` : named;
  }
  return {
    mode: 'diff',
    base: { rev: base.rev, sha: base.sha, short: base.sha.slice(0, 10), label: label(base) },
    head: headSide,
    fixtures,
  };
}

function runDiff(root, opts) {
  const data = buildDiffData(root, opts);
  const out = path.resolve(opts.out || path.join(root, 'build/fixture-diff/fixture-diff.html'));
  write(out, html(data));
  if (opts.summary) write(path.resolve(opts.summary), markdownSummary(data, { runUrl: opts.runUrl }));
  if (opts.json) {
    const list = data.fixtures.map((f) => ({ name: f.name, family: f.family, status: f.status, expectedChanged: f.expectedChanged, files: f.files.map((x) => x.file), summary: f.summary }));
    write(path.resolve(opts.json), JSON.stringify({ base: data.base, head: data.head, fixtures: list }, null, 2) + '\n');
  }
  const pictured = data.fixtures.filter((f) => f.pictures.length).length;
  const omitted = data.fixtures.filter((f) => f.picturesOmitted).length;
  if (!opts.quiet) {
    console.log(`fixture-diff: ${data.base.short} -> ${data.head.short}: ${data.fixtures.length} fixtures changed (${pictured} drawn${omitted ? `, ${omitted} without pictures: --max-pictures` : ''})`);
    for (const f of data.fixtures.slice(0, 40)) console.log(`  ${f.name}: ${f.summary.join('; ')}`);
    if (data.fixtures.length > 40) console.log(`  ... and ${data.fixtures.length - 40} more`);
    console.log(`report: ${out} (${(fs.statSync(out).size / 1024).toFixed(0)} KB)`);
  }
  if (opts.open) openInBrowser(out);
  return data;
}

// ---- view ---------------------------------------------------------------------------------------------

/** Fixture directories for a view argument: a fixture, a directory of fixtures, a name or a family. */
function fixtureDirs(root, arg) {
  const fixturesRoot = path.join(root, FIXTURES);
  let dir = path.resolve(arg);
  if (!fs.existsSync(dir)) dir = path.join(fixturesRoot, arg);
  if (!fs.existsSync(dir)) throw new Error(`no fixture or directory: ${arg}`);
  if (fs.statSync(dir).isFile()) dir = path.dirname(dir);
  const out = [];
  const walk = (d) => {
    if (fs.existsSync(path.join(d, 'fixture.json'))) out.push(d);
    for (const e of fs.readdirSync(d, { withFileTypes: true })) if (e.isDirectory()) walk(path.join(d, e.name));
  };
  walk(dir);
  return out.sort();
}

function readJson(file) {
  try {
    return JSON.parse(fs.readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

function fixtureItem(root, dir) {
  const name = path.relative(path.join(root, FIXTURES), dir).split(path.sep).join('/');
  const pictures = [];
  for (const stage of PICTURE_STAGES) {
    const data = readJson(path.join(dir, `${stage}.json`));
    if (data != null) pictures.push({ stage, data });
  }
  const meta = readJson(path.join(dir, 'fixture.json')) || {};
  const source = fs.existsSync(path.join(dir, 'source.mmd')) ? fs.readFileSync(path.join(dir, 'source.mmd'), 'utf8') : null;
  return { name, summary: [meta.description || ''], pictures, source };
}

const MAX_VIEW = 300;

function viewFixtures(root, opts) {
  const dirs = [];
  for (const a of opts._) dirs.push(...fixtureDirs(root, a));
  if (dirs.length === 0) throw new Error('no fixtures found');
  const items = dirs.slice(0, MAX_VIEW).map((d) => fixtureItem(root, d));
  const note = dirs.length > MAX_VIEW ? `Showing the first ${MAX_VIEW} of ${dirs.length} fixtures.` : null;
  return { mode: 'view', title: `${opts._.join(', ')}: ${Math.min(dirs.length, MAX_VIEW)} fixture${dirs.length === 1 ? '' : 's'} in the working tree`, note, items };
}

function viewSource(root, opts) {
  const work = path.join(root, 'build/fixture-diff');
  fs.mkdirSync(work, { recursive: true });
  let sourceFile;
  let source;
  if (opts.source === '-') {
    source = fs.readFileSync(0, 'utf8');
    sourceFile = path.join(work, 'stdin.mmd');
    fs.writeFileSync(sourceFile, source);
  } else {
    sourceFile = path.resolve(opts.source);
    source = fs.readFileSync(sourceFile, 'utf8');
  }
  const dumpFile = path.join(work, 'scene-dump.json');
  fs.rmSync(dumpFile, { force: true });
  const gradlew = path.join(root, 'kotlin', process.platform === 'win32' ? 'gradlew.bat' : 'gradlew');
  const args = ['-q', '--console=plain', ':merfolk-core:sceneDump', `-Pscene.source=${sourceFile}`, `-Pscene.out=${dumpFile}`];
  if (opts.width !== undefined) args.push(`-Pscene.width=${Number(opts.width)}`);
  if (opts.policy !== undefined) args.push(`-Pscene.policy=${opts.policy}`);
  if (opts.now !== undefined) args.push(`-Pscene.now=${parseInt(opts.now, 10)}`);
  if (!opts.quiet) console.log('running the Kotlin core (./gradlew :merfolk-core:sceneDump)...');
  const r = spawnSync(gradlew, args, { cwd: path.join(root, 'kotlin'), stdio: ['ignore', 'inherit', 'inherit'] });
  if (r.status !== 0 || !fs.existsSync(dumpFile)) throw new Error('sceneDump failed');
  const dump = JSON.parse(fs.readFileSync(dumpFile, 'utf8'));
  const pictures = [];
  if (dump.scene) pictures.push({ stage: 'scene', data: dump.scene });
  if (dump.layout) pictures.push({ stage: 'layout', data: dump.layout });
  const diagnostics = [...(dump.diagnostics.lenient || []), ...(dump.sceneDiagnostics || [])];
  const strictErrors = (dump.diagnostics.strict || []).filter((d) => d.severity === 'error').length;
  const width = opts.width !== undefined ? `width ${opts.width}, ${opts.policy || 'adaptive'}` : 'unbounded, as authored';
  return {
    mode: 'view',
    title: `${opts.source === '-' ? 'standard input' : path.basename(sourceFile)} drawn by the Kotlin core (${width})`,
    note: `Lenient model, test measurer, neo-lite. Strict mode: ${strictErrors ? `${strictErrors} error${strictErrors === 1 ? '' : 's'} (Mermaid would likely reject it)` : 'accepts'}.`,
    items: [{ name: opts.source === '-' ? 'stdin' : path.basename(sourceFile), summary: [], pictures, diagnostics, error: dump.error, source }],
  };
}

function runView(root, opts) {
  const data = opts.source !== undefined ? viewSource(root, opts) : viewFixtures(root, opts);
  const out = path.resolve(opts.out || path.join(root, 'build/fixture-diff/view.html'));
  write(out, html(data));
  if (!opts.quiet) console.log(`viewer: ${out}`);
  if (opts.open) openInBrowser(out);
}

// ---- svg ----------------------------------------------------------------------------------------------

function runSvg(opts) {
  const file = opts._[0];
  if (!file) throw new Error('svg needs a scene.json, layout.json or adapt.json');
  const stage = path.basename(file).replace(/\.json$/, '');
  const json = JSON.parse(fs.readFileSync(file, 'utf8'));
  const list = renderables(PICTURE_STAGES.includes(stage) ? stage : json.ops ? 'scene' : 'layout', json);
  const index = intOpt(opts.case, 1) - 1;
  if (!list[index]) throw new Error(`nothing to draw in ${file}`);
  const svg = renderableToSvg(list[index], { scheme: opts.dark ? 'dark' : 'light' }) + '\n';
  if (opts.out) write(path.resolve(opts.out), svg);
  else process.stdout.write(svg);
}

function main(argv) {
  const opts = parseArgs(argv);
  if (opts.help) {
    process.stdout.write(HELP);
    return;
  }
  const command = ['diff', 'view', 'svg'].includes(opts._[0]) ? opts._.shift() : 'diff';
  if (command === 'svg') return runSvg(opts);
  const root = repoRoot(process.cwd());
  if (command === 'view') return runView(root, opts);
  if (opts._.length) throw new Error(`unexpected argument: ${opts._[0]} (see --help)`);
  return runDiff(root, opts);
}

const invokedDirectly = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (invokedDirectly) {
  try {
    main(process.argv.slice(2));
  } catch (e) {
    console.error(`fixture-diff: ${e.message}`);
    process.exit(1);
  }
}
