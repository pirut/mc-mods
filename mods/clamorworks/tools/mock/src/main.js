// The page: camera, scene switcher, model list, and one draw loop that sleeps when nothing is on view.
const $ = id => document.getElementById(id), make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
const errors = window.__errors = [];

// ---- in-game screens first: they need no 3D
{
  // as large as there is room for: whole device pixels where that wastes little, else drawn finer and brought down smoothly
  const fit = (cv, max) => { const g = cv.gui, room = Math.min(cv.closest('figure').clientWidth - (/^s-h(ud|ands)$/.test(cv.id) ? 28 : 0), max * g.w), d = devicePixelRatio || 1, k = room * d / g.w, whole = Math.max(1, Math.floor(k)), odd = k / whole > (d > 1 ? 1.12 : 1.3), css = (odd ? k : whole) / d; g.size(g.w, g.h, odd ? Math.ceil(k) + 1 : whole); cv.style.imageRendering = odd ? 'auto' : 'pixelated'; cv.style.width = g.w * css + 'px'; cv.style.height = g.h * css + 'px'; };
  const wideOf = id => $(id).closest('figure').clientWidth, input = $('seek'), ui = { zoom: f => { $('loom-in').onclick = () => f(1); $('loom-out').onclick = () => f(-1); }, search: f => input.addEventListener('input', () => f(input.value)), clear: () => { input.value = ''; }, type: () => input.focus() };
  const look = $('look'), book = { search: f => look.addEventListener('input', () => f(look.value)), clear: (s = '') => { look.value = s; }, type: () => look.focus(), scroll: f => { $('book-up').onclick = () => f(-1); $('book-down').onclick = () => f(1); }, board: t => { ui.board(t); $('s-loom').scrollIntoView({ block: 'center', behavior: calm ? 'auto' : 'smooth' }); } };
  const list = [[$('s-fab'), fabricatorScreen($('s-fab'))], [$('s-book'), handbookScreen($('s-book'), () => { const w = wideOf('s-book'); return w > 700 ? 340 : w > 560 ? 260 : 196; }, book)], [$('s-loom'), loomScreen($('s-loom'), () => { const w = wideOf('s-loom'); return w > 1030 ? 480 : w > 700 ? 340 : w > 600 ? 300 : 176; }, ui)], [$('s-train'), trainScreen($('s-train'))],
    [$('s-tower'), towerScreen($('s-tower'))], [$('s-wish'), requestScreen($('s-wish'))], [$('s-react'), reactorScreen($('s-react'))], [$('s-din'), dinScreen($('s-din'))], [$('s-stamp'), stampScreen($('s-stamp'), $('stamp-c'), $('stamp-x'))], [$('s-hud'), hudScreen($('s-hud'), $('din')), 3]];
  const pockets = { iron_ingot: 96, copper_ingot: 64, coal: 40, cog: 6, steel_ingot: 24, oak_planks: 32, stone: 48, redstone: 24, glass: 12, resin: 10, gold_ingot: 6 }, hands = new Hands(pockets), turnable = (id, up, down) => f => { $(up).onclick = () => f(-1); $(down).onclick = () => f(1); };
  for (const [i, n] of [['motor', 1], ['cog', 8], ['stone_belt', 8], ['relay', 2]]) hands.make(i, n); if (!hands.queue.length) hands.make('cog', 4);
  const page = handbookScreen($('s-hand'), () => { const w = wideOf('s-hand'); return w > 560 ? 260 : 196; }, { search: () => {}, clear: () => {}, type: () => {}, scroll: turnable('hand', 'hand-up', 'hand-down'), board: t => book.board(t) }, hands, 'motor'); $('hand-more').onclick = () => { for (const k in pockets) hands.stock.set(k, (hands.stock.get(k) ?? 0) + pockets[k]); };
  let openBook = () => {}; const plan = $('plan-look'), planner = { search: f => plan.addEventListener('input', () => f(plan.value)), clear: () => { plan.value = ''; }, type: () => plan.focus(), scroll: turnable('plan', 'plan-up', 'plan-down'), more: f => { $('plan-less').onclick = () => f(-1); $('plan-more').onclick = () => f(1); }, board: t => book.board(t), page: id => { openBook(id === 'power' ? null : id); $('s-book').scrollIntoView({ block: 'center', behavior: calm ? 'auto' : 'smooth' }); } }; book.open = f => { openBook = f; };
  list.unshift([$('s-hand'), dt => { hands.tick(dt); page(dt); }], [$('s-hands'), handsHud($('s-hands'), hands)], [$('s-plan'), plannerScreen($('s-plan'), () => { const w = wideOf('s-plan'); return w > 560 ? 290 : 216; }, planner)], [$('s-map'), mapScreen($('s-map'), () => { const w = wideOf('s-map'); return w > 560 ? 440 : 240; })], [$('s-team'), teamScreen($('s-team'))], [$('s-set'), settingsScreen($('s-set'), () => { const w = wideOf('s-set'); return w > 560 ? 320 : 250; }, { scroll: turnable('set', 'set-up', 'set-down') })]);
  // drawn when they come near, so that the 3D above is ready sooner
  const seen = new Set(), ready = new Set(), io = new IntersectionObserver(es => es.forEach(e => e.isIntersecting ? seen.add(e.target) : seen.delete(e.target)), { rootMargin: '500px' });
  let last = 0; const draw = t => { requestAnimationFrame(draw); if (document.hidden || t - last < 48) return; const dt = Math.min(.1, (t - last) / 1000); last = t; for (const [c, f, k = 2.4] of list) if (seen.has(c)) { if (!ready.has(c)) { ready.add(c); f(0); fit(c, k); } f(calm ? 0 : dt); } };
  const fitAll = () => { for (const [c, , k = 2.4] of list) fit(c, k); ready.clear(); }; fitAll(); list.forEach(([c]) => io.observe(c)); addEventListener('resize', fitAll); requestAnimationFrame(draw);
  $('to').append(...[...document.querySelectorAll('.screens figure')].map(f => make('button', { type: 'button', textContent: f.querySelector('h3').textContent, onclick: () => f.scrollIntoView({ block: 'start', behavior: calm ? 'auto' : 'smooth' }) })));
}

// ---- stage
const SCENES = [
  { id: 'works', name: 'Works', make: worksScene, text: 'Drills, kilns, fabricators, and a research desk that eats the punch cards. A lit window means it is working. Now and then somebody switches a pole off, and the desk stops.' },
  { id: 'nether', name: 'Nether', make: netherScene, text: 'Here it pays to be loud: an Echo Chamber works faster the more noise there is, and the Din Dynamo makes power of it. Now and then the Deep Drill rests, and both slow down. The Howler drinks the same noise and shouts it back at the Cinder Skarn.' },
  { id: 'belts', name: 'Belts', make: beltsScene, text: 'Stone, iron and diamond belts, each twice as fast as the last. Two lanes, a side feed, a divider, a tunnel, a hump and four arms.' },
  { id: 'attack', name: 'Attack', make: attackScene, text: 'The works were too loud, and over three hundred Skarn come at once. Spires throw shards from the nests, flame turrets hold the wall, long guns shell the field.' },
  { id: 'trains', name: 'Trains', make: trainsScene, text: 'The inner ring is plain rail: 18 blocks a second. The outer one is High-Speed Rail: 40. Skarn live between the lines: they jump at the cars and hang on, and the Gun Wagons shoot them while the train runs. Ride along to see it.' },
  { id: 'drones', name: 'Drones', make: dronesScene, text: 'Tags on chests say what each is for. Carriers keep them stocked, builders put up a hut from its plan and take it down again. It is handy and it is not free: every block flown costs power.' },
  { id: 'models', name: 'Models', make: () => viewerScene(pick), text: 'Every model in the mod. Pick one below.' },
];
const pick = { id: DATA.models.colossus ? 'colossus' : Object.keys(DATA.models)[0], grade: 0, anim: null }; if (!DATA.models[pick.id]) pick.id = Object.keys(DATA.models)[0];
let scene = null, sceneId = null, camera = null, paused = calm, onScreen = true, dirty = 2; const stage = $('stage'), gl = $('gl'), cam = { yaw: 0, pitch: 0, zoom: 1, tx: 0, ty: 0, tz: 0, want: {} };
const wake = () => { dirty = 2; };

function setView(v, keep) {
  if (!v.fit) return; const a = (gl.clientWidth || 1) / (gl.clientHeight || 1), o = a < 1.15 && v.tall ? { ...v, ...v.tall } : v, f = fitBox(o.fit, o.yaw, o.pitch, a); scene.view.now = o.fit; scene.view.d = f.d;
  const t = { yaw: o.yaw, pitch: o.pitch, zoom: 1, tx: f.T[0], ty: f.T[1], tz: f.T[2] }; if (keep) { t.yaw = cam.want.yaw; t.pitch = cam.want.pitch; } cam.want = t; Object.assign(cam, t); wake();
}
function show(id, keep = false) {
  const def = SCENES.find(s => s.id === id); if (scene) scene.world.dispose(); scene = def.make(); sceneId = id; setView(scene.view, keep); $('caption').textContent = def.text; $('viewer').hidden = id !== 'models'; tellAbout(null); counted = -60; slowed = 0; tries = 0; hintText(); $('labels').replaceChildren(); makeTags(); ride = null; spot = 0; walking(null); drawRides();
  for (const b of $('stops').children) { const on = b.dataset.id === id; b.setAttribute('aria-selected', on); b.tabIndex = on ? 0 : -1; }
  if (id === 'models') drawViewer(); $('facts').replaceChildren(...(scene.facts?.() ?? []).map(([n, s]) => make('p', {}, make('b', { textContent: n }), s))); window.__scene = scene;
}
/** Places to look from, and trains to go along with. Dragging turns the view as ever; moving it aside gets off. */
let ride = null, spot = 0, foot = null;
function drawRides() { const list = [...(scene.rides ?? []), ...(scene.walk ? [{ name: 'Walk around', walk: true }] : [])]; $('rides').replaceChildren(...list.map((r, k) => { const b = make('button', { type: 'button', textContent: r.name, onclick: () => { spot = k; if (r.walk) { ride = null; walking(foot ? null : new Walker(scene)); if (!foot) spot = 0; drawRides(); wake(); return; } walking(null); if (r.at) { ride = r; const w = cam.want, d = gl.clientWidth < gl.clientHeight * 1.15 ? 42 : 36; w.yaw = r.yaw; w.pitch = r.pitch; w.zoom = scene.view.d / (r.far ?? d); } else { ride = null; setView(r.fit ? { ...scene.view, tall: null, ...r } : scene.view); } drawRides(); wake(); } }); b.setAttribute('aria-pressed', r.walk ? !!foot : !foot && (ride ? ride === r : !r.at && k === spot)); return b; })); }
const clampCam = () => { const w = cam.want, v = scene.view; w.pitch = Math.min(86, Math.max(sceneId === 'models' ? -12 : 12, w.pitch)); w.zoom = Math.min(7, Math.max(v.out ?? .6, w.zoom)); const b = scene.box; for (const [k, i] of [['tx', 0], ['ty', 1], ['tz', 2]]) w[k] = Math.min(b[i + 3], Math.max(b[i], w[k])); };
const FOV = 26;
/** Target and distance that put a whole box on the stage, seen from yaw and pitch. */
function fitBox(b, yaw, pitch, aspect, room = aspect > 1.5 && b[3] - b[0] > 8 ? 1.08 : .97) {
  const y = yaw * D2R, p = pitch * D2R, R = [Math.cos(y), 0, -Math.sin(y)], F = [-Math.sin(y) * Math.cos(p), -Math.sin(p), -Math.cos(y) * Math.cos(p)], U = [-Math.sin(y) * Math.sin(p), Math.cos(p), -Math.cos(y) * Math.sin(p)];
  const T = [(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2], tv = Math.tan(FOV / 2 * D2R) * room, th = tv * aspect, dot = (a, q) => a[0] * q[0] + a[1] * q[1] + a[2] * q[2]; let d = 1;
  for (let n = 0; n < 8; n++) {
    d = 1; const e = [9, -9, 9, -9], C = []; for (let i = 0; i < 8; i++) { const q = [(i & 1 ? b[3] : b[0]) - T[0], (i & 2 ? b[4] : b[1]) - T[1], (i & 4 ? b[5] : b[2]) - T[2]], c = [dot(q, R), dot(q, U), dot(q, F)]; C.push(c); d = Math.max(d, Math.abs(c[0]) / th - c[2], Math.abs(c[1]) / tv - c[2]); }
    for (const c of C) { const h = c[0] / (d + c[2]), v = c[1] / (d + c[2]); e[0] = Math.min(e[0], h); e[1] = Math.max(e[1], h); e[2] = Math.min(e[2], v); e[3] = Math.max(e[3], v); }
    const sx = (e[0] + e[1]) / 2 * d, sy = (e[2] + e[3]) / 2 * d; for (let k = 0; k < 3; k++) T[k] += R[k] * sx + U[k] * sy;
  }
  return { T, d };
}
function aim(c, v, s, aspect) {
  const fov = FOV, d = v.d / s.zoom, y = s.yaw * D2R, p = s.pitch * D2R; c.fov = fov; c.aspect = aspect; c.near = Math.max(.1, d - v.r * 4); c.far = d + v.r * 6;
  c.position.set(s.tx + Math.sin(y) * Math.cos(p) * d, s.ty + Math.sin(p) * d, s.tz + Math.cos(y) * Math.cos(p) * d); c.lookAt(s.tx, s.ty, s.tz); c.updateProjectionMatrix(); return d;
}
function pan(dx, dy) { const k = (scene.view.r * 2.3 / cam.zoom) / gl.clientHeight, y = cam.yaw * D2R, w = cam.want; if (ride) { ride = null; spot = -1; drawRides(); } w.tx -= (Math.cos(y) * dx + Math.sin(y) * dy) * k; w.tz -= (-Math.sin(y) * dx + Math.cos(y) * dy) * k; clampCam(); }

// ---- names over the machines
let named = true, tags = [], tagKey = '';
function makeTags() { tags = [...(scene.labels ?? [])].sort((a, b) => !a.live - !b.live).map(l => { const e = make('span', { textContent: l.text, className: l.cls ?? '' }); $('labels').append(e); return { ...l, e }; }); tagKey = ''; $('names').hidden = !tags.length; for (const t of tags) { t.w = t.e.offsetWidth; t.h = t.e.offsetHeight; } }
function placeTags() { // where two would touch, the one further down the list steps aside
  if (!tags.length) return; const W = gl.clientWidth, H = gl.clientHeight, key = [W, H, cam.yaw, cam.pitch, cam.zoom, cam.tx, cam.ty, cam.tz, ...(foot ? [foot.x, foot.z, foot.yaw, foot.look] : [])].map(v => v.toFixed(3)).join(); if (key === tagKey && !tags.some(t => t.follow)) return; tagKey = key;
  const tools = document.querySelector('.tools'), box = e => [e.offsetLeft - 4, e.offsetTop - 4, e.offsetLeft + e.offsetWidth + 4, e.offsetTop + e.offsetHeight + 4], taken = [[tools.offsetLeft - 4, 0, W, tools.offsetTop + tools.offsetHeight + 4], box(told ? $('about') : $('hint'))], v = new THREE.Vector3(), shown = new Map(), most = W < 600 ? 1 : 2;
  for (const t of tags) { let ok = false, up = 0; if (t.live) { const s = t.live(); if (s !== t.said) t.e.textContent = t.said = s; }
    const p = t.follow?.(); if ((named && (shown.get(t.text) ?? 0) < most) || t.live) for (const at of p ? t.live ? [p, p, p] : [p] : t.follow ? [] : t.at) { v.set(...at).project(camera); const x = Math.round((v.x / 2 + .5) * W - t.w / 2), y = Math.round((.5 - v.y / 2) * H - t.h) - up, r = [x - 5, y - 4, x + t.w + 5, y + t.h + 4];
      ok = v.z < 1 && (!foot || Math.hypot(at[0] - foot.x, at[2] - foot.z) < 17) && x > 2 && y > 2 && x + t.w < W - 2 && y + t.h < H - 2 && !taken.some(q => r[0] < q[2] && r[2] > q[0] && r[1] < q[3] && r[3] > q[1]); if (ok) { taken.push(r); t.e.style.transform = `translate(${x}px,${y}px)`; break; } up += t.h + 4; if (!t.live) up = 0; }
    if (ok) shown.set(t.text, (shown.get(t.text) ?? 0) + 1); t.e.classList.toggle('on', ok); }
}
$('names').addEventListener('click', () => { named = !named; $('names').setAttribute('aria-pressed', named); $('labels').replaceChildren(); makeTags(); wake(); });

// ---- tap a thing to hear what it is
let told = null;
const hintText = () => { const v = stage.classList.contains('full'); $('hint').textContent = sceneId === 'models' ? (v ? 'Two fingers zoom and move' : 'Drag to turn, pinch to zoom') : 'Tap anything to see what it does'; $('hint').classList.toggle('off', !!told); };
function tellAbout(i) { told = i; $('about').replaceChildren(...(i ? [make('b', { textContent: title(i.id) }), lineOf(i.id)] : [])); $('hint').classList.add('off'); wake(); }
function rayAt(x, y) { const r = gl.getBoundingClientRect(), v = new THREE.Vector3((x - r.left) / r.width * 2 - 1, 1 - (y - r.top) / r.height * 2, .5).unproject(camera), o = camera.position, d = v.sub(o).normalize(); return { o: [o.x, o.y, o.z], d: [d.x, d.y, d.z] }; }
/** Distance along a ray to a box in the model's own pixels (the placement is a turn and one scale, so its inverse is its transpose). */
function hitBox(i, { o, d }, grow = 0) {
  const B = i.base, k = B[5] * B[5] || 1, q = [o[0] - B[3], o[1] - B[7], o[2] - B[11]], T = v => [0, 1, 2].map(c => (B[c] * v[0] + B[4 + c] * v[1] + B[8 + c] * v[2]) / k), a = T(q), b = T(d); let t0 = 0, t1 = 1e9;
  for (let c = 0; c < 3; c++) { const lo = i.m.lo[c] - grow, hi = i.m.hi[c] + grow; if (Math.abs(b[c]) < 1e-9) { if (a[c] < lo || a[c] > hi) return null; continue; } const p = (lo - a[c]) / b[c], r = (hi - a[c]) / b[c]; t0 = Math.max(t0, Math.min(p, r)); t1 = Math.min(t1, Math.max(p, r)); } return t0 <= t1 ? t0 : null;
}
function hitQuads(i, { o, d }) { // the faces as they stand right now, so a tap through a gap reaches what is behind
  let best = null; i.m.bones.forEach((b, j) => { const M = i.pose.mats[j]; for (const q of b.quads) { const p = [5, 10, 15, 20].map(k => mulPoint(M, q[k], q[k + 1], q[k + 2]));
    for (const [u, v] of [[1, 2], [2, 3]]) { const e = p[u].map((c, n) => c - p[0][n]), f = p[v].map((c, n) => c - p[0][n]), h = cross(d, f), a = dot3(e, h); if (Math.abs(a) < 1e-9) continue; const s = o.map((c, n) => c - p[0][n]), U = dot3(s, h) / a; if (U < 0 || U > 1) continue; const w = cross(s, e), V = dot3(d, w) / a; if (V < 0 || U + V > 1) continue; const t = dot3(f, w) / a; if (t > 0 && (best === null || t < best)) best = t; } } }); return best;
}
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]], dot3 = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
function thingAt(x, y) {
  const ray = rayAt(x, y); let best = null, bd = 1e9, near = null, nd = 1e9;
  for (const i of [...scene.world.insts, ...(scene.others ?? [])]) { if (i.hidden || /^(skarn_shot|spire_shard)$/.test(i.id)) continue; const t = hitBox(i, ray, 1); if (t === null) continue; const h = /_(belt|dive|divider)/.test(i.id) || !i.pose ? t : hitQuads(i, ray); if (h !== null && h < bd) { bd = h; best = i; } if (t < nd) { nd = t; near = i; } }
  if (!best && !near && scene.cellAt && ray.d[1] < 0) { const k = (.06 - ray.o[1]) / ray.d[1]; return scene.cellAt(ray.o[0] + ray.d[0] * k, ray.o[2] + ray.d[2] * k); } // a flat thing on the ground
  return best ?? near;
}
function tell(e) {
  if (!scene || sceneId === 'models') return; let i = thingAt(e.clientX, e.clientY); // a finger is wide: look round the point before giving up
  if (!i && e.pointerType !== 'mouse') for (let k = 0; k < 8 && !i; k++) i = thingAt(e.clientX + Math.cos(k * .785) * 14, e.clientY + Math.sin(k * .785) * 14); tellAbout(i);
}
/** A white frame round the thing that was tapped, like the outline round a block you look at. */
function frameRound(i, w) {
  const L = i.m.lo.map(v => v - .5), H = i.m.hi.map(v => v + .5), P = n => mulPoint(i.base, n & 1 ? H[0] : L[0], n & 2 ? H[1] : L[1], n & 4 ? H[2] : L[2]); for (const [a, b] of [[0, 1], [2, 3], [4, 5], [6, 7], [0, 2], [1, 3], [4, 6], [5, 7], [0, 4], [1, 5], [2, 6], [3, 7]]) w.fx(P(a), P(b), .06, [1, 1, 1], 1);
}

{ // touch: one finger sideways turns and up-down still scrolls the page; two fingers zoom and move. Full view gives one finger everything.
  const P = new Map(); let gap = 0, mid = null, tap = null; const hint = () => $('hint').classList.add('off');
  gl.addEventListener('pointerup', e => { if (tap && tap.id === e.pointerId && Math.hypot(e.clientX - tap.x, e.clientY - tap.y) < 9) tell(e); tap = null; });
  gl.addEventListener('pointerdown', e => { tap = P.size || e.button ? null : { id: e.pointerId, x: e.clientX, y: e.clientY }; P.set(e.pointerId, [e.clientX, e.clientY]); if (e.pointerType === 'mouse') gl.setPointerCapture(e.pointerId); gap = 0; mid = null; });
  const gone = e => { P.delete(e.pointerId); gap = 0; mid = null; }; for (const n of ['pointerup', 'pointercancel', 'pointerleave']) gl.addEventListener(n, e => { if (n !== 'pointerleave' || e.pointerType !== 'mouse') gone(e); });
  gl.addEventListener('pointermove', e => {
    const p = P.get(e.pointerId); if (!p || !scene) return; const dx = e.clientX - p[0], dy = e.clientY - p[1]; if (tap && Math.hypot(e.clientX - tap.x, e.clientY - tap.y) < 5) return; P.set(e.pointerId, [e.clientX, e.clientY]); wake(); hint();
    if (foot) { foot.yaw -= dx * .3; foot.look = clamp(foot.look + dy * .25, -80, 80); return; } if (P.size === 1) { if (e.buttons === 2 || e.shiftKey) { pan(dx, dy); return; } cam.want.yaw -= dx * .36; if (e.pointerType === 'mouse' || stage.classList.contains('full')) cam.want.pitch += dy * .3; clampCam(); return; }
    const [a, b] = [...P.values()], g = Math.hypot(a[0] - b[0], a[1] - b[1]), m = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2]; if (gap) { cam.want.zoom *= g / gap; pan(m[0] - mid[0], m[1] - mid[1]); } gap = g; mid = m;
  });
  for (const n of ['touchstart', 'touchmove']) gl.addEventListener(n, e => { if (e.touches.length > 1) e.preventDefault(); }, { passive: false });
  gl.addEventListener('wheel', e => { if (!e.ctrlKey && !e.metaKey && !stage.classList.contains('full')) return; e.preventDefault(); cam.want.zoom *= Math.exp(-e.deltaY * (e.ctrlKey ? .01 : .0015)); clampCam(); wake(); }, { passive: false });
  gl.addEventListener('contextmenu', e => e.preventDefault()); gl.addEventListener('dblclick', () => { if (!foot) setView(scene.view); });
  gl.addEventListener('keydown', e => { if (foot) { const k = e.key.toLowerCase(); if (/^(arrow.*|[wasd]|shift)$/.test(k)) { foot.keys.add(k); e.preventDefault(); wake(); } return; } const w = cam.want, k = { ArrowLeft: () => w.yaw -= 12, ArrowRight: () => w.yaw += 12, ArrowUp: () => w.pitch += 8, ArrowDown: () => w.pitch -= 8, '+': () => w.zoom *= 1.2, '=': () => w.zoom *= 1.2, '-': () => w.zoom /= 1.2 }[e.key]; if (!k) return; e.preventDefault(); k(); clampCam(); wake(); });
}
/** On foot: a stick under the thumb, or W A S D; dragging anywhere else turns the head. */
function walking(f) { foot = f; stage.classList.toggle('walk', !!f); $('stick').hidden = !f; if (f) { tellAbout(null); setPaused(false); if (matchMedia('(pointer: fine)').matches) gl.focus({ preventScroll: true }); $('hint').textContent = matchMedia('(pointer: coarse)').matches ? 'Stick to walk, drag to look' : 'W A S D to walk, drag to look'; $('hint').classList.remove('off'); } else if (scene) hintText(); wake(); }
{ const s = $('stick'), knob = s.firstElementChild; let id = null; const at = e => { const r = s.getBoundingClientRect(), R = r.width / 2; let x = (e.clientX - r.left - R) / (R * .7), y = (e.clientY - r.top - R) / (R * .7); const l = Math.hypot(x, y); if (l > 1) { x /= l; y /= l; } if (foot) foot.go = [x, y]; knob.style.transform = `translate(${x * R * .55}px,${y * R * .55}px)`; wake(); }, off = () => { id = null; if (foot) foot.go = [0, 0]; knob.style.transform = ''; };
  s.addEventListener('pointerdown', e => { id = e.pointerId; s.setPointerCapture(id); e.preventDefault(); $('hint').classList.add('off'); at(e); }); s.addEventListener('pointermove', e => { if (e.pointerId === id) at(e); }); for (const n of ['pointerup', 'pointercancel']) s.addEventListener(n, off); }
addEventListener('keyup', e => foot?.keys.delete(e.key.toLowerCase())); addEventListener('blur', () => foot?.keys.clear());
const setPaused = v => { paused = v; stage.classList.toggle('paused', v); $('pause').setAttribute('aria-label', v ? 'Play' : 'Pause'); wake(); };
$('pause').addEventListener('click', () => setPaused(!paused));
const setFull = v => { stage.classList.toggle('full', v); document.documentElement.style.overflow = v ? 'hidden' : ''; $('full').setAttribute('aria-label', v ? 'Close full view' : 'Full view'); hintText(); wake(); };
$('full').addEventListener('click', () => setFull(!stage.classList.contains('full'))); addEventListener('keydown', e => { if (e.key === 'Escape' && stage.classList.contains('full')) setFull(false); });

// ---- the model list
const thumbs = new Map(), queue = []; let group = groupOf(pick.id);
const FIRST = ['colossus', 'mother_seam', 'deep_drill', 'din_dynamo', 'howler', 'echo_gate', 'echo_chamber', 'lava_engine', 'netherite_fabricator', 'netherite_belt_straight', 'netherite_clip', 'guard_ram', 'guard_monolith', 'tuner', 'skyship', 'seam_heart', 'echo_relay_on', 'hush_post', 'gun_wagon', 'gun_car'], first = id => { const k = FIRST.indexOf(id); return k < 0 ? 99 : k; };
const ORDER = LISTED.sort((a, b) => { if (first(a) !== first(b)) return first(a) - first(b); const R = ['stone', 'iron', 'diamond', 'netherite'], r = s => /_(belt|dive|divider|fabricator)/.test(s) ? R.findIndex(t => s.startsWith(t + '_')) : 9; return r(a) - r(b) || a.replace('_straight', '_').localeCompare(b.replace('_straight', '_')); });
function choose(id) { pick.id = id; group = groupOf(id); pick.anim = null; if (!hasGrades(id)) pick.grade = 0; show('models'); }
const hasGrades = id => model(id).tex.some(t => t.endsWith('_g0'));
function drawViewer() {
  const m = model(pick.id), S = m.size; $('m-name').textContent = nameOf(pick.id); $('m-what').textContent = lineOf(pick.id); const far = (k) => Math.round((scene.reach[1][k] - scene.reach[0][k]) / 16), D = group === 'Gear and vehicles' ? [far(0), far(1), far(2)] : S; $('m-info').textContent = (/rifle|gun$|launcher|lance|_clip$|_shell$/.test(pick.id) && pick.id !== 'long_gun') || pick.id === 'high_speed_rail' ? '' : `${D[0]} × ${D[2]} blocks, ${D[1]} high`;
  $('m-anims').replaceChildren(...scene.names.map(n => { const b = make('button', { type: 'button', textContent: n[0].toUpperCase() + n.slice(1), onclick: () => { scene.play(n); pick.anim = n; for (const c of $('m-anims').children) c.setAttribute('aria-pressed', c === b && (n !== 'damaged' || scene.anim === n)); setPaused(false); } }); b.setAttribute('aria-pressed', scene.anim === n); return b; }));
  $('m-grades').replaceChildren(...(hasGrades(pick.id) ? GRADE.map(([c, s, n], g) => { const chip = make('span', { className: 'chip' }); chip.style.background = c; chip.style.borderColor = s; const b = make('button', { type: 'button', onclick: () => { pick.grade = g; pick.anim = scene.anim; show('models', true); } }, chip, n); b.setAttribute('aria-pressed', pick.grade === g); return b; }) : []));
  if (!$('m-groups').children.length) $('m-groups').append(...GROUPS.map(n => make('button', { type: 'button', textContent: n, onclick: () => { group = n; drawGrid(); } })));
  drawGrid();
}
function drawGrid() {
  for (const b of $('m-groups').children) { b.setAttribute('role', 'tab'); b.setAttribute('aria-selected', b.textContent === group); }
  $('m-grid').replaceChildren(...ORDER.filter(id => groupOf(id) === group).map(id => { let c = thumbs.get(id); if (!c) { c = make('canvas', { width: 128, height: 128 }); thumbs.set(id, c); queue.push(id); } c.setAttribute('aria-hidden', 'true'); const b = make('button', { type: 'button', className: 'pick', onclick: () => { choose(id); stage.scrollIntoView({ block: 'nearest', behavior: calm ? 'auto' : 'smooth' }); } }, c, make('span', { textContent: nameOf(id) })); b.setAttribute('aria-pressed', id === pick.id); return b; })); wake();
}
let thumbRT = null;
function thumb(id) { // one small picture a frame, drawn by the same renderer
  const s = standWorld(id, 0, { bare: true }), c = new THREE.PerspectiveCamera(), n = 128; thumbRT ??= new THREE.WebGLRenderTarget(n, n, { samples: 4, generateMipmaps: false });
  if (s.m.anims.work) s.inst.anim = 'work'; s.world.pose(0); const f = fitBox(s.view.tight, 215, 28, 1, .94); aim(c, { r: s.view.r, d: f.d }, { yaw: 215, pitch: 28, zoom: 1, tx: f.T[0], ty: f.T[1], tz: f.T[2] }, 1);
  s.world.fogCol = [-1, 0, 0]; s.world.draw(c, s.box, thumbRT, 0); const px = new Uint8Array(n * n * 4); renderer.readRenderTargetPixels(thumbRT, 0, 0, n, n, px); const im = new ImageData(n, n); for (let y = 0; y < n; y++) im.data.set(px.subarray((n - 1 - y) * n * 4, (n - y) * n * 4), y * n * 4); thumbs.get(id).getContext('2d').putImageData(im, 0, 0); s.world.dispose();
}

// ---- loop
/** Where frames come slowly for a while, first the crowd thins out, then the picture gets coarser. If neither helps, the phone is only saving power and shows 30 a second anyway: then all of it comes back. */
let sharp = 2, slowed = 0, counted = -60, tries = 0, before = 0;
function ease(dt) {
  if (paused || window.__steady || tries < 0 || counted++ < 0) return; slowed += dt; if (counted < 45) return; const mean = slowed / counted; slowed = 0; counted = 0; if (mean < .0235) return;
  if (!tries) before = mean; if (++tries > 3 && mean > before * .9) { tries = -1; sharp = 2; scene.slower?.(true); return; }
  if (scene.slower && scene.crowd > 170) scene.slower(); else if (sharp > 1) sharp = Math.max(1, sharp - .35); else scene.slower?.(); counted = -20;
}
let prev = 0, told8 = -1; const perf = window.__perf = { frames: 0, cpu: 0 };
function frame(t) {
  requestAnimationFrame(frame); const dt = Math.min(.1, (t - prev) / 1000); prev = t; if (!scene || document.hidden) return;
  if (queue.length) { thumb(queue.shift()); wake(); } // the list fills even while the stage is scrolled away
  if (!(onScreen || stage.classList.contains('full'))) return;
  const w = cam.want; let move = false; for (const k of ['yaw', 'pitch', 'zoom', 'tx', 'ty', 'tz']) { const d = w[k] - cam[k]; if (Math.abs(d) > .0005) { cam[k] += d * Math.min(1, dt * 14); move = true; } else cam[k] = w[k]; }
  if (foot && foot.move(dt)) move = true; if (paused && !move && !dirty) return; if (dirty) dirty--; const c0 = performance.now();
  ease(dt); const W = gl.clientWidth, H = gl.clientHeight, d = Math.min(sharp, devicePixelRatio || 1); if (gl.width !== Math.round(W * d) || gl.height !== Math.round(H * d)) { renderer.setPixelRatio(d); renderer.setSize(W, H, false); scene.view.d = fitBox(scene.view.now, cam.yaw, cam.pitch, W / H).d; }
  const rate = paused ? 0 : dt, f = scene.step(rate); scene.world.begin(); scene.world.ticksF = f; if (told?.hidden) tellAbout(null); scene.frame(f, rate); scene.world.pose(rate); if (ride) { const p = ride.at(); cam.tx = w.tx = p[0]; cam.ty = w.ty = 1; cam.tz = w.tz = p[1]; } const X = foot ? foot.x : cam.tx, Z = foot ? foot.z : cam.tz; scene.look?.(X, Z); if (scene.flash?.(X)) { const v = $('veil'); v.classList.remove('on'); void v.offsetWidth; v.classList.add('on'); } if (scene.world.opts.near) scene.world.focus = [X, Z, foot ? 22 : [22, 34, 64].find(s => s > 26 / cam.zoom * (scene.view.d / 110)) ?? 64]; if (told) frameRound(told, scene.world); if (foot) foot.aim(camera, W / H); else aim(camera, scene.view, cam, W / H); if (scene.mist) scene.world.uni.uFogR.value.set(...scene.mist(foot ? 0 : scene.view.d / cam.zoom)); scene.world.draw(camera, scene.box, null, f); placeTags(); if (scene.facts && (paused || scene.world.ticks >> 3 !== told8)) { told8 = scene.world.ticks >> 3; scene.facts().forEach(([n], k) => { const b = $('facts').children[k].firstChild; if (b.textContent !== String(n)) b.textContent = n; }); } perf.frames++; perf.cpu += performance.now() - c0;
}
netherTree($('tree'), (id, view) => { if (!scene) return; if (view) { show('nether'); [...$('rides').children].find(b => b.textContent === id)?.click(); } else choose(id); stage.scrollIntoView({ block: 'nearest', behavior: calm ? 'auto' : 'smooth' }); });
for (const s of SCENES) { const b = make('button', { type: 'button', className: 'stop', textContent: s.name, onclick: () => show(s.id) }); b.dataset.id = s.id; b.setAttribute('role', 'tab'); $('stops').append(b); }
$('stops').addEventListener('keydown', e => { const i = SCENES.findIndex(s => s.id === sceneId), j = e.key === 'ArrowRight' ? i + 1 : e.key === 'ArrowLeft' ? i - 1 : -9; if (SCENES[j]) { show(SCENES[j].id); $('stops').children[j].focus(); } });
new IntersectionObserver(es => { onScreen = es[0].isIntersecting; wake(); }).observe(stage);
try {
  // names are measured, so their letters have to be there first
  await Promise.all([startEngine(gl), document.fonts.load('17px Jersey').catch(() => 0)]); camera = new THREE.PerspectiveCamera(); if (calm) setPaused(true); const want = location.hash.slice(1); show(SCENES.some(s => s.id === want) ? want : 'works'); $('status').classList.add('off'); requestAnimationFrame(frame); window.__ready = true; window.__cam = cam; window.__foot = () => foot; window.__pick = pick; window.__project = w => { const v = new THREE.Vector3(...w).project(camera); return [v.x / 2 + .5, .5 - v.y / 2]; }; window.__tell = { thingAt, tellAbout, title, lineOf, ids: ORDER };
} catch (e) { errors.push(String(e?.stack ?? e)); console.error(e); $('status').textContent = THREE ? 'This browser could not start the 3D view. The screens below still work.' : 'The 3D view needs a connection to cdn.jsdelivr.net. Reload once you are online.'; }
