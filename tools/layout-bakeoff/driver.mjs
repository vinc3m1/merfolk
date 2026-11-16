// Runs every engine over every input, twice in separate processes (runs A and B), with timeouts.
// Usage: node driver.mjs <bakeoff root> [engine ...]
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

const root = process.argv[2];
const only = process.argv.slice(3);
const H = path.join(root, 'harness'), BUILD = path.join(root, 'build'), OUT = path.join(root, 'out');
const T = path.join(H, 'rust/target/release');
const engines = {
  pele: (o, r, f) => ['node', [path.join(BUILD, 'run_pele_3a2f075.mjs'), o, r, ...f]],
  pele36: (o, r, f) => ['node', [path.join(BUILD, 'run_pele_36e584d.mjs'), o, r, ...f]],
  pelers: (o, r, f) => [path.join(T, 'pelers'), [o, r, ...f]],
  dugong: (o, r, f) => [path.join(T, 'dugong'), [o, r, ...f]],
  elkjs: (o, r, f) => ['node', [path.join(H, 'run_elk.mjs'), path.join(root, 'src/elkjs'), o, r, ...f]],
};
const log = [];
function exec(engine, outDir, reps, files, timeoutMs) {
  const [cmd, args] = engines[engine](outDir, String(reps), files);
  const t0 = Date.now();
  const r = spawnSync(cmd, args, { timeout: timeoutMs, maxBuffer: 1 << 26, encoding: 'utf8' });
  const entry = { engine, outDir, files: files.length, ms: Date.now() - t0, status: r.status, signal: r.signal, stderr: (r.stderr || '').slice(-400) };
  log.push(entry);
  return entry;
}
const syn = fs.readdirSync(path.join(OUT, 'inputs/syn')).map((f) => path.join(OUT, 'inputs/syn', f));
const real = fs.readdirSync(path.join(OUT, 'inputs/real')).sort().map((f) => path.join(OUT, 'inputs/real', f));
for (const engine of only.length ? only : Object.keys(engines)) {
  for (const run of ['A', 'B']) {
    const dir = (set) => path.join(OUT, 'res', engine, run, set);
    // Synthetic: one process per input; 7 timed reps (fewer past a 20 s budget); 180 s timeout.
    for (const f of syn) {
      const e = exec(engine, dir('syn'), run === 'A' ? 7 : 0, [f], 180000);
      if (e.signal) fs.writeFileSync(path.join(dir('syn'), path.basename(f)), JSON.stringify({ engine, name: path.basename(f, '.json'), ok: false, error: 'timeout (180 s, killed)', ms: [] }));
    }
    // Real fixtures: one batch process, then per-file retries for anything the batch did not write.
    exec(engine, dir('real'), run === 'A' ? 5 : 0, real, 900000);
    for (const f of real) {
      if (fs.existsSync(path.join(dir('real'), path.basename(f)))) continue;
      const e = exec(engine, dir('real'), run === 'A' ? 5 : 0, [f], 30000);
      if (e.signal || !fs.existsSync(path.join(dir('real'), path.basename(f))))
        fs.writeFileSync(path.join(dir('real'), path.basename(f)), JSON.stringify({ engine, name: path.basename(f, '.json'), ok: false, error: e.signal ? 'timeout (30 s, killed)' : 'process died: ' + e.stderr.slice(-200), ms: [] }));
    }
    console.log(engine, run, 'done');
  }
}
fs.writeFileSync(path.join(OUT, `driver-log-${only.join('_') || 'all'}.json`), JSON.stringify(log, null, 1));
