// Mermaid's side of docs/differences-from-mermaid.md: each source in cases/ rendered by
// mermaid@12.2.0 (the oracle's pinned build) in headless Chromium, default config, at device scale
// factor 2, cropped to the diagram with a 16-pixel white margin. See README.md here.
//
// Usage: node mermaid.mjs --modules <dir> --playwright <dir> --out <dir> [--svg <dir>] [case ...]
//   --modules     a directory whose node_modules has mermaid 12.2.0 (tools/oracle's install)
//   --playwright  a directory whose node_modules has playwright (this folder's package.json)
//   --out         where <case>-mermaid.png is written
//   --svg         also write the SVG Mermaid drew, <case>-mermaid.svg, there (to look at; not committed)
//   case          case names (cases/<case>.mmd); all of them when none is given
//
// Nothing is fetched from the network: every request is answered here. The one image a case asks
// for (https://example.com/logo.png) is a plain square made by pngSquare(), so Mermaid's image shape
// has something to draw. The clock is fixed at 2026-12-09 12:00 in Los Angeles, so a Gantt chart's
// today line is where it was when the pictures were made.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
let modules;
let playwrightDir;
let out;
let svgOut;
const names = [];
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--modules') modules = args[++i];
  else if (args[i] === '--playwright') playwrightDir = args[++i];
  else if (args[i] === '--out') out = args[++i];
  else if (args[i] === '--svg') svgOut = args[++i];
  else names.push(args[i]);
}
if (!modules || !playwrightDir || !out) {
  console.error('usage: node mermaid.mjs --modules <dir> --playwright <dir> --out <dir> [case ...]');
  process.exit(2);
}

const mermaidJs = path.join(path.resolve(modules), 'node_modules', 'mermaid', 'dist', 'mermaid.min.js');
const mermaidVersion = JSON.parse(
  fs.readFileSync(path.join(path.resolve(modules), 'node_modules', 'mermaid', 'package.json'), 'utf8'),
).version;
if (mermaidVersion !== '12.2.0') {
  console.error(`expected mermaid 12.2.0 in ${modules}, found ${mermaidVersion}`);
  process.exit(2);
}
const { chromium } = createRequire(path.join(path.resolve(playwrightDir), 'package.json'))('playwright');

const casesDir = path.join(here, 'cases');
const all = fs.readdirSync(casesDir).filter((f) => f.endsWith('.mmd')).map((f) => f.slice(0, -4)).sort();
const chosen = names.length === 0 ? all : names;
for (const name of chosen) {
  if (!all.includes(name)) {
    console.error(`no case ${name} in ${casesDir}`);
    process.exit(2);
  }
}
fs.mkdirSync(out, { recursive: true });

/** A w x h PNG of one colour, as the image a case links to. */
function pngSquare(w, h, [r, g, b]) {
  const row = Buffer.alloc(1 + w * 3);
  for (let x = 0; x < w; x++) row.set([r, g, b], 1 + x * 3);
  const raw = Buffer.concat(Array.from({ length: h }, () => row));
  const chunk = (type, data) => {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(zlib.crc32(body));
    return Buffer.concat([len, body, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr.set([8, 2, 0, 0, 0], 8);
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}
const logo = pngSquare(120, 120, [0x2e, 0x86, 0xde]);

// The page the diagrams are drawn in: white, with a 16-pixel margin around the diagram.
const page0 = `<!doctype html><html><head><meta charset="utf-8"><style>
html, body { margin: 0; background: #fff; }
#c { display: inline-block; padding: 16px; background: #fff; line-height: 0; }
</style></head><body><div id="c"></div></body></html>`;

const browser = await chromium.launch();
try {
  for (const name of chosen) {
    const source = fs.readFileSync(path.join(casesDir, `${name}.mmd`), 'utf8');
    const context = await browser.newContext({
      viewport: { width: 1600, height: 1200 },
      deviceScaleFactor: 2,
      timezoneId: 'America/Los_Angeles',
      locale: 'en-US',
      colorScheme: 'light',
    });
    await context.route('**/*', (route) => {
      const url = route.request().url();
      if (url === 'https://example.com/logo.png') return route.fulfill({ status: 200, contentType: 'image/png', body: logo });
      if (url === 'https://merfolk.invalid/') return route.fulfill({ status: 200, contentType: 'text/html', body: page0 });
      return route.abort();
    });
    const page = await context.newPage();
    await page.clock.setFixedTime(new Date('2026-12-09T12:00:00-08:00'));
    await page.goto('https://merfolk.invalid/');
    await page.addScriptTag({ path: mermaidJs });
    const result = await page.evaluate(async (text) => {
      const mermaid = globalThis.mermaid;
      mermaid.initialize({ startOnLoad: false });
      const holder = document.getElementById('c');
      let error = null;
      try {
        const { svg } = await mermaid.render('diagram', text);
        holder.innerHTML = svg;
      } catch (e) {
        // Mermaid leaves the error diagram it drew in its temporary element, d<id>: show that, as
        // a page that renders the source shows it.
        error = String(e && e.message ? e.message : e);
        const drawn = document.querySelector('#ddiagram svg');
        if (drawn) holder.appendChild(drawn);
      }
      const svg = holder.querySelector('svg');
      if (!svg) return { error: error ?? 'nothing drawn' };
      // Draw at the view box's own size (Mermaid's useMaxWidth scales it to the page otherwise).
      // Mermaid's error picture is drawn 480 wide: its view box is over 2,000 units across.
      const vb = svg.viewBox.baseVal;
      if (vb && vb.width > 0) {
        const scale = error ? Math.min(1, 480 / vb.width) : 1;
        svg.setAttribute('width', String(vb.width * scale));
        svg.setAttribute('height', String(vb.height * scale));
        svg.style.maxWidth = 'none';
      } else if (svg.style.maxWidth) {
        // No view box (an info diagram): as wide as its max-width, as a page's block shows it, and
        // the height the browser gives an SVG with none (this inline-block would shrink it to 300).
        svg.setAttribute('width', String(parseFloat(svg.style.maxWidth)));
      }
      await document.fonts.ready;
      return { error, svg: svg.outerHTML };
    }, source);
    if (result.error === 'nothing drawn') throw new Error(`${name}: Mermaid drew nothing`);
    if (svgOut) {
      fs.mkdirSync(svgOut, { recursive: true });
      fs.writeFileSync(path.join(svgOut, `${name}-mermaid.svg`), result.svg);
    }
    await page.locator('#c').screenshot({ path: path.join(out, `${name}-mermaid.png`) });
    console.log(`${name}-mermaid.png${result.error ? ` (Mermaid's error: ${result.error.split('\n')[0]})` : ''}`);
    await context.close();
  }
} finally {
  await browser.close();
}

