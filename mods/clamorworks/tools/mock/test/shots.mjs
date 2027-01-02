// Headless check of the built page. Needs puppeteer-core and three (same version as build.py) in a folder outside the repo:
//   mkdir /tmp/cwmock && cd /tmp/cwmock && npm i three@0.185.0 puppeteer-core
//   NODE_DIR=/tmp/cwmock node tools/mock/test/shots.mjs <outdir> [phone|desk|both] [works,nether,belts,attack,trains,drones,models,page] [dark]
// three.js comes from that folder by request interception, so no CDN access is needed.
import { createRequire } from 'node:module'; import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const root = process.env.NODE_DIR ?? '/tmp/cwmock', req = createRequire(root + '/'), puppeteer = (await import(req.resolve('puppeteer-core'))).default;
const here = path.dirname(fileURLToPath(import.meta.url)), html = fs.readFileSync(path.join(here, '../dist/clamorworks-mocks.html'), 'utf8');
const [out = '/tmp/cwmock/out', size = 'both', what = 'works,nether,belts,attack,trains,drones,models,page', dark] = process.argv.slice(2); fs.mkdirSync(out, { recursive: true });
const browser = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
let bad = 0;
for (const [name, vp] of [['phone', { width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true }], ['desk', { width: 1280, height: 800, deviceScaleFactor: 1 }]].filter(v => size === 'both' || v[0] === size)) {
  const page = await browser.newPage(); await page.setViewport(vp); if (dark) await page.emulateMediaFeatures([{ name: 'prefers-color-scheme', value: 'dark' }]);
  page.on('console', m => { if (['error', 'warn'].includes(m.type()) && !/GPU stall/.test(m.text())) { bad++; console.log(name, m.type(), m.text().slice(0, 1500)); } }); page.on('pageerror', e => { bad++; console.log(name, 'pageerror', e.stack ?? e); });
  await page.setRequestInterception(true);
  page.on('request', r => { const u = r.url(); if (u.startsWith('http://localhost')) return r.respond({ contentType: 'text/html', body: u.endsWith('.ico') ? '' : html }); const m = /three@[\d.]+\/(.*)$/.exec(u); if (m) return r.respond({ contentType: 'text/javascript', headers: { 'access-control-allow-origin': '*' }, body: fs.readFileSync(path.join(root, 'node_modules/three', m[1])) }); if (u.startsWith('data:')) return r.continue(); console.log('blocked', u); r.abort(); });
  // software rendering is slow: don't let the page thin the crowd out
  await page.evaluateOnNewDocument(() => { window.__steady = true; }); await page.goto('http://localhost:9/', { waitUntil: 'load' }); await page.waitForFunction(() => window.__ready || window.__errors?.length, { timeout: 90000 }).catch(() => console.log('not ready'));
  const errs = await page.evaluate(() => window.__errors); if (errs?.length) { bad++; console.log(errs); }
  for (const s of what.split(',')) {
    if (s === 'page') { await page.evaluate(() => scrollTo(0, 0)); await new Promise(r => setTimeout(r, 500)); await page.screenshot({ path: `${out}/${name}-page.png`, fullPage: true }); console.log(name, 'scroll width', await page.evaluate(() => [document.documentElement.scrollWidth, innerWidth])); continue; }
    const [id, view, model] = s.split('@'), t0 = Date.now(); // close-up: belts@yaw/pitch/zoom/x/z   a model: models@yaw/pitch/zoom@skarn_ram:walk:2
    await page.evaluate((i, m) => { if (m && __pick) { const [id, a, g] = m.split(':'); Object.assign(__pick, { id, anim: a || null, grade: +(g ?? 0) }); } document.querySelector(`.stop[data-id=${i}]`).click(); }, id, model);
    if (view) await page.evaluate((v, full) => { const [yaw, pitch, zoom, tx, tz] = v.split('/').map(Number), w = __cam.want; Object.assign(w, { yaw, pitch, zoom }); if (tx !== undefined && !isNaN(tx)) { w.tx = tx; w.tz = tz; w.ty = .4; } }, view); const made = Date.now() - t0; await new Promise(r => setTimeout(r, +(process.env.WAIT ?? 4000)));
    const info = await page.evaluate(() => { const p = __perf, w = __scene.world, a = { frames: p.frames, cpu: +(p.cpu / p.frames).toFixed(1), verts: w.verts, bones: w.nBones, items: w.nItems }; p.frames = p.cpu = 0; return a; });
    const el = await page.$(view ? '#stage' : 'main > section'); const file = s.replace(/[@/:]/g, '_'); await el.screenshot({ path: `${out}/${name}-${file}.png` }); console.log(name, s, 'built in', made, 'ms', JSON.stringify(info));
  }
  await page.close();
}
await browser.close(); console.log(bad ? `${bad} problems` : 'no console errors');
