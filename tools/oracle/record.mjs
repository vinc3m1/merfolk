// Prints Mermaid 12.2.0's record for each .mmd file as one JSON line: {file, verdict, diagramType, error, db}.
// Usage: node record.mjs --modules <dir> [--max-edges n] [--svg <outdir>] file.mmd...
import fs from 'node:fs';
import path from 'node:path';
import { setup, record, renderSvg } from './oracle.mjs';

const args = process.argv.slice(2);
let modules = process.env.MERFOLK_ORACLE_MODULES;
let svgDir = null;
let maxEdges = 500;
const files = [];
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--modules') modules = args[++i];
  else if (args[i] === '--svg') svgDir = args[++i];
  else if (args[i] === '--max-edges') maxEdges = Number(args[++i]);
  else files.push(args[i]);
}
if (!modules || files.length === 0) {
  console.error('usage: node record.mjs --modules <dir with node_modules> [--max-edges n] [--svg <outdir>] file.mmd...');
  process.exit(2);
}
await setup(modules);
if (svgDir) fs.mkdirSync(svgDir, { recursive: true });
for (const [i, file] of files.entries()) {
  const source = fs.readFileSync(file, 'utf8');
  const result = await record(source, { maxEdges });
  if (svgDir && result.verdict === 'accept') {
    try {
      const svg = await renderSvg(source, 'oracle' + i);
      // A fixture's source.mmd is named after its directory.
      const base = path.basename(file, '.mmd');
      const name = base === 'source' ? path.basename(path.dirname(path.resolve(file))) : base;
      fs.writeFileSync(path.join(svgDir, name + '.svg'), svg);
    } catch (e) {
      result.svgError = String(e?.message ?? e).split('\n')[0];
    }
  }
  process.stdout.write(JSON.stringify({ file, ...result }) + '\n');
}
