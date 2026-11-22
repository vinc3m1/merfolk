// Records one source's database projection in a fresh process, for a family whose Mermaid database
// keeps state across diagrams or reads the clock (families.mjs, `isolated`: gantt). Run by oracle.mjs
// with TZ=UTC; reads the source on stdin and prints the full projection as JSON.
// Usage: node isolated.mjs <modules dir> <maxEdges> < source.mmd
import fs from 'node:fs';
import { GANTT_NOW, familyOfType } from './families.mjs';

// Mermaid's gantt code and dayjs read the clock with `new Date()` and `Date.now()`: both give
// GANTT_NOW here. Every other use of Date is the real one.
const RealDate = Date;
class FixedDate extends RealDate {
  constructor(...args) {
    if (args.length === 0) super(GANTT_NOW);
    else super(...args);
  }
  static now() {
    return GANTT_NOW;
  }
}
globalThis.Date = FixedDate;

const { setup, project } = await import('./oracle.mjs');
const [modules, maxEdgesText] = process.argv.slice(2);
const source = fs.readFileSync(0, 'utf8');
const mermaid = await setup(modules);
const maxEdges = Number(maxEdgesText);
mermaid.initialize({ startOnLoad: false, maxEdges });
const { diagramType } = await mermaid.parse(source);
const family = familyOfType(diagramType);
const db = await project(source, maxEdges, family, diagramType);
process.stdout.write(JSON.stringify(db));
