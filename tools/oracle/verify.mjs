// Re-records Mermaid 12.2.0 for every corpus fixture that has a "mermaid" verdict and checks that the
// verdict, and mermaid-db.json where there is one, are still what Mermaid gives. Exits 1 on any difference.
// Usage: node verify.mjs --modules <dir> --corpus <conformance dir>
import fs from 'node:fs';
import path from 'node:path';
import { setup, record, canonicalJson, compactProjection } from './oracle.mjs';

const args = process.argv.slice(2);
const opt = {};
for (let i = 0; i < args.length; i += 2) opt[args[i].replace(/^--/, '')] = args[i + 1];
if (!opt.modules || !opt.corpus) {
  console.error('usage: node verify.mjs --modules <dir> --corpus <conformance dir>');
  process.exit(2);
}
await setup(opt.modules);
const root = path.join(path.resolve(opt.corpus), 'fixtures');
const dirs = [];
const stack = [root];
while (stack.length) {
  const d = stack.pop();
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    if (e.isDirectory()) stack.push(path.join(d, e.name));
    else if (e.name === 'fixture.json') dirs.push(d);
  }
}
dirs.sort();
let checked = 0;
const problems = [];
for (const dir of dirs) {
  const meta = JSON.parse(fs.readFileSync(path.join(dir, 'fixture.json'), 'utf8'));
  if (!meta.mermaid) continue;
  const name = path.relative(root, dir);
  const source = fs.readFileSync(path.join(dir, 'source.mmd'), 'utf8');
  const result = await record(source, { maxEdges: meta.limits?.maxEdges ?? 500 });
  checked++;
  if (result.verdict !== meta.mermaid) problems.push(`${name}: fixture.json says ${meta.mermaid}, Mermaid gives ${result.verdict}`);
  const dbFile = path.join(dir, 'mermaid-db.json');
  if (fs.existsSync(dbFile)) {
    const expected = result.db ? canonicalJson(compactProjection(result.db)) : null;
    if (expected !== fs.readFileSync(dbFile, 'utf8')) problems.push(`${name}: mermaid-db.json differs from Mermaid's database`);
  }
}
for (const p of problems) console.error(p);
console.error(`verify: ${checked} fixtures with a Mermaid verdict, ${problems.length} differences`);
process.exit(problems.length ? 1 : 0);
