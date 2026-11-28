// Brand export: writes the logo, logotype, banners and Play Store graphics as SVG (text converted to paths),
// then PNGs if a headless Chromium/Brave is listening for CDP on 127.0.0.1:9333.
// Usage: OPENTYPE_JS=/path/to/node_modules/opentype.js node assets/brand/kit/export.mjs
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const opentype = require(process.env.OPENTYPE_JS || 'opentype.js');
const KIT = path.dirname(fileURLToPath(import.meta.url));
const ASSETS = path.resolve(KIT, '../..');

// load the drawing code (plain browser/Node scripts)
for (const f of ['logotype.js', 'clover.js']) vm.runInThisContext(fs.readFileSync(path.join(KIT, f), 'utf8'), { filename: f });
const K = vm.runInThisContext('({logotype, logotypeWidth, cloverTicket, SW})');

const IND = '#22246A', LAV = '#C3C8FF';
const font = opentype.loadSync(path.join(KIT, 'fonts/BarlowCondensed-SemiBold.ttf'));

// "STP" suffix as a path, in logotype units (same metrics as the <text> in logotype.js)
const SFX_X0 = K.logotypeWidth() + K.SW / 2 + 14, SFX_Y = -K.SW / 2 + 36, SFX_SIZE = 52, SFX_LS = 3;
function suffixPath(fill) {
  let x = SFX_X0, d = '';
  for (const ch of 'STP') {
    const g = font.charToGlyph(ch);
    d += g.getPath(x, SFX_Y, SFX_SIZE).toPathData(2);
    x += g.advanceWidth * SFX_SIZE / font.unitsPerEm + SFX_LS;
  }
  return `<path d="${d}" fill="${fill}"/>`;
}
// logotype "yotsuba" + STP, x-height top at (x,y), x-height xh px
function logotype(x, y, xh, c) {
  return K.logotype(x, y, xh, c).replace(/<\/g>$/, suffixPath(c) + '</g>');
}
// ink width of logotype + suffix, in logotype units (left stroke edge to right edge of "P"), used for centring
const logotypeUnits = () => {
  const ink = new opentype.Path(); ink.extend(font.getPath('STP', 0, 0, SFX_SIZE, { letterSpacing: SFX_LS / SFX_SIZE }));
  return K.SW / 2 + SFX_X0 + ink.getBoundingBox().x2;
};

// the mark: notched rounded square (four lobes = four leaves, notches = ticket) with the pitch cut out.
// One path, even-odd, so the pitch is a real hole. 100-unit box centred on the origin.
function markPath() {
  const d = K.cloverTicket('#000', { r: 36, n: 16 }).match(/<path d="([^"]+)"/)[1];
  const s = 30, r = s * .26, h = s / 2;
  const pitch = `M${-h + r} ${-h}H${h - r}A${r} ${r} 0 0 1 ${h} ${-h + r}V${h - r}A${r} ${r} 0 0 1 ${h - r} ${h}H${-h + r}A${r} ${r} 0 0 1 ${-h} ${h - r}V${-h + r}A${r} ${r} 0 0 1 ${-h + r} ${-h}Z`;
  return d + pitch;
}
const mark = (cx, cy, size, c) => `<g transform="translate(${cx} ${cy}) scale(${size / 100})"><path d="${markPath()}" fill="${c}" fill-rule="evenodd"/></g>`;

const svg = (w, h, body) => `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${body}</svg>\n`;
// banner: only the logotype, 72% of the width (62% on the strip), centred; x-height band on the vertical centre
function banner(w, h, bg, fg, share = .72) {
  const xh = w * share / logotypeUnits() * 100, lw = logotypeUnits() * xh / 100;
  return svg(w, h, `<rect width="${w}" height="${h}" fill="${bg}"/>${logotype((w - lw) / 2, h / 2 - xh * (100 + K.SW) / 200, xh, fg)}`);
}
// logotype on transparent, tight box with a margin of one stroke
function logotypeFile(c) {
  const xh = 100, m = K.SW, w = logotypeUnits() * xh / 100 + 2 * m;
  return svg(Math.ceil(w), 100 + 66 + 58 + 2 * m, logotype(m, 66 + m, xh, c));
}

const out = {
  'brand/logo/mark.svg': svg(100, 100, mark(50, 50, 100, IND)),
  'brand/logo/mark-light.svg': svg(100, 100, mark(50, 50, 100, LAV)),
  'brand/logo/icon.svg': svg(108, 108, `<rect width="108" height="108" rx="24" fill="${IND}"/>${mark(54, 54, 62, LAV)}`),
  'brand/logo/logotype.svg': logotypeFile(IND),
  'brand/logo/logotype-light.svg': logotypeFile(LAV),
  'banners/github-social-dark-1280x640.svg': banner(1280, 640, IND, LAV),
  'banners/readme-1600x400.svg': banner(1600, 400, LAV, IND, .62),
  'play-store/feature-1024x500.svg': banner(1024, 500, IND, LAV),
  // Play applies its own mask: full-bleed square, mark inside the central 66%
  'play-store/icon-512.svg': svg(512, 512, `<rect width="512" height="512" fill="${IND}"/>${mark(256, 256, 300, LAV)}`),
};
for (const [rel, body] of Object.entries(out)) {
  const p = path.join(ASSETS, rel);
  fs.mkdirSync(path.dirname(p), { recursive: true });
  fs.writeFileSync(p, body);
  console.log('svg', rel);
}

// PNGs: rendered by headless Chromium/Brave over CDP (skipped when none is running)
const png = { 'brand/logo/mark.svg': 1024, 'brand/logo/mark-light.svg': 1024, 'brand/logo/icon.svg': 512 };
let ver;
try { ver = await (await fetch('http://127.0.0.1:9333/json/version')).json(); } catch { console.log('no CDP on :9333, PNGs skipped'); process.exit(0); }
const ws = new WebSocket(ver.webSocketDebuggerUrl); let id = 0; const pend = {};
const send = (m, p = {}, s) => new Promise(r => { const i = ++id; pend[i] = r; ws.send(JSON.stringify({ id: i, method: m, params: p, sessionId: s })); });
ws.onmessage = e => { const d = JSON.parse(e.data); if (pend[d.id]) { pend[d.id](d.result); delete pend[d.id]; } };
await new Promise(r => ws.onopen = r);
const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
for (const rel of Object.keys(out)) {
  const body = out[rel], [, w, h] = body.match(/width="(\d+(?:\.\d+)?)" height="(\d+(?:\.\d+)?)"/).map(Number);
  const target = png[rel] || w, scale = target / w, W = Math.round(w * scale), H = Math.round(h * scale);
  const html = `<!DOCTYPE html><html><head><style>html,body{margin:0;overflow:hidden;background:transparent}svg{display:block}</style></head><body>${body.replace(/width="[^"]+" height="[^"]+"/, `width="${W}" height="${H}"`)}</body></html>`;
  await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: false }, sessionId);
  await send('Emulation.setDefaultBackgroundColorOverride', { color: { r: 0, g: 0, b: 0, a: 0 } }, sessionId);
  await send('Page.navigate', { url: 'data:text/html;base64,' + Buffer.from(html).toString('base64') }, sessionId);
  await new Promise(r => setTimeout(r, 300));
  const { data } = await send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: 0, width: W, height: H, scale: 1 } }, sessionId);
  const p = path.join(ASSETS, rel.replace(/\.svg$/, rel in png ? `-${target}.png` : '.png'));
  fs.writeFileSync(p, Buffer.from(data, 'base64'));
  console.log('png', path.relative(ASSETS, p), `${W}x${H}`);
}
await send('Target.closeTarget', { targetId });
process.exit(0);
