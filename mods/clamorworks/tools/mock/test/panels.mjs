// Screenshots of the in-game panels only, enlarged. Same setup as shots.mjs: NODE_DIR=/tmp/cwmock node panels.mjs <outdir> [width]
import { createRequire } from 'node:module'; import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const root = process.env.NODE_DIR ?? '/tmp/cwmock', req = createRequire(root + '/'), puppeteer = (await import(req.resolve('puppeteer-core'))).default;
const html = fs.readFileSync(path.join(path.dirname(fileURLToPath(import.meta.url)), '../dist/clamorworks-mocks.html'), 'utf8'); const [out = '/tmp/cwmock/out', width = '390'] = process.argv.slice(2);
const browser = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox', '--disable-gpu'] }), page = await browser.newPage(); await page.setViewport({ width: +width, height: 900, deviceScaleFactor: 2 });
await page.setRequestInterception(true); page.on('request', r => r.url().startsWith('http://localhost') ? r.respond({ contentType: 'text/html', body: html }) : r.url().startsWith('data:') ? r.continue() : r.abort());
await page.goto('http://localhost:9/', { waitUntil: 'domcontentloaded' }); await new Promise(r => setTimeout(r, 1500));
for (const id of ['s-hand', 's-plan', 's-map', 's-team', 's-set', 's-fab', 's-loom', 's-book', 's-react', 's-train', 's-tower', 's-wish', 's-din', 's-stamp', 's-hud']) { const e = await page.$('#' + id); await e.scrollIntoView(); await new Promise(r => setTimeout(r, 900)); await e.screenshot({ path: `${out}/panel-${id}-${width}.png` }); }
console.log('status text without three.js:', await page.$eval('#status', e => e.textContent)); await browser.close();
