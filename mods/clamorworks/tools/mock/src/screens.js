// The in-game screens, part for part as client/screen/{Theme,Ui,MachineScreen,LoomScreen,DinScreen,ForkHud}.java draw them. One canvas pixel per GUI pixel.
const C = { EDGE: '#000000', STONE: '#c3c2bd', STONE_LIGHT: '#f7f6f1', STONE_DARK: '#5b5a57', SLOT: '#8b8a87', SLOT_DARK: '#38373a', SLOT_LIGHT: '#faf9f5', WELL: '#2b2b31', PLATE: '#a9a8a4', PLATE_LIGHT: '#d9d8d3', PLATE_DARK: '#6b6a68',
  DIM: '#5e5f68', DIM_LIGHT: '#73747d', DIM_DARK: '#3a3a42', COPPER: '#c56f4e', COPPER_LIGHT: '#e9a17c', COPPER_DARK: '#7a3b28', LABEL: '#404040', SOFT: '#5a5955', ALERT: '#7a3b28', WHITE: '#ffffff', SLOT_VEIL: '#8b8a87b0', DIM_VEIL: '#5e5f6898',
  FIRE_RIM: '#c8641e', FIRE: '#f09a32', FIRE_CORE: '#ffd070', FIRE_HEART: '#fff2c0', THREAD_EDGE: '#17171a' };
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const shade = (c, by) => '#' + [1, 3, 5].map(i => { const v = parseInt(c.slice(i, i + 2), 16); return Math.round(v + ((by > 0 ? 255 : 0) - v) * Math.abs(by)).toString(16).padStart(2, '0'); }).join('');
const plateOf = k => [C[k], C[k + '_LIGHT'], C[k + '_DARK']];

class Gui {
  constructor(canvas, w, h, label) { this.cv = canvas; this.g = canvas.getContext('2d'); this.size(w, h); canvas.setAttribute('aria-label', label); canvas.setAttribute('role', 'img'); }
  size(w, h) { if (this.w === w && this.h === h) return; this.w = w; this.h = h; this.cv.width = w; this.cv.height = h; this.g.imageSmoothingEnabled = false; }
  fill(x, y, w, h, c) { if (w > 0 && h > 0) { this.g.fillStyle = c; this.g.fillRect(x, y, w, h); } }
  outline(x, y, w, h, c) { this.fill(x, y, w, 1, c); this.fill(x, y + h - 1, w, 1, c); this.fill(x, y + 1, 1, h - 2, c); this.fill(x + w - 1, y + 1, 1, h - 2, c); }
  panel(title) { const w = this.w, h = this.h, f = (...a) => this.fill(...a); this.g.clearRect(0, 0, w, h); f(2, 0, w - 4, h, C.EDGE); f(0, 2, w, h - 4, C.EDGE); f(1, 1, w - 2, h - 2, C.EDGE); f(2, 1, w - 4, h - 2, C.STONE); f(1, 2, w - 2, h - 4, C.STONE);
    f(2, 1, w - 5, 2, C.STONE_LIGHT); f(1, 2, 2, h - 5, C.STONE_LIGHT); f(3, 3, 1, 1, C.STONE_LIGHT); f(3, h - 3, w - 5, 2, C.STONE_DARK); f(w - 3, 3, 2, h - 5, C.STONE_DARK); f(w - 4, h - 4, 1, 1, C.STONE_DARK); this.text(title, 8, 7, C.LABEL); }
  sunken(x, y, w, h, c) { this.fill(x, y, w - 1, 1, C.SLOT_DARK); this.fill(x, y + 1, 1, h - 2, C.SLOT_DARK); this.fill(x + 1, y + h - 1, w - 1, 1, C.SLOT_LIGHT); this.fill(x + w - 1, y + 1, 1, h - 2, C.SLOT_LIGHT); this.fill(x + w - 1, y, 1, 1, c); this.fill(x, y + h - 1, 1, 1, c); this.fill(x + 1, y + 1, w - 2, h - 2, c); }
  raised(x, y, w, h, [face, light, dark]) { this.fill(x, y, w, h, face); this.fill(x, y, w - 1, 1, light); this.fill(x, y + 1, 1, h - 2, light); this.fill(x + 1, y + h - 1, w - 1, 1, dark); this.fill(x + w - 1, y + 1, 1, h - 2, dark); }
  slot(x, y, id, n) { this.sunken(x - 1, y - 1, 18, 18, C.SLOT); if (id) this.stack(x, y, id, n); }
  gauge(x, y, w, h, f, c) { this.sunken(x, y, w, h, C.WELL); let k = Math.round((w - 2) * clamp(f, 0, 1)); if (f > 0) k = Math.max(1, k); this.fill(x + 1, y + 1, k, h - 2, c); this.fill(x + 1, y + 1, k, 1, shade(c, .35)); this.fill(x + 1, y + h - 2, k, 1, shade(c, -.35)); for (let i = 5; i < w - 2; i += 6) this.fill(x + 1 + i, y + 1, 1, h - 2, '#00000040'); }
  block(x, y, w, name, value, f, c = C.COPPER) { this.text(name, x, y, C.SOFT); this.text(value, x, y + 10, C.LABEL); this.gauge(x, y + 20, w, 8, f, c); }
  arrow(x, y, w, done) { const lit = Math.round(w * clamp(done, 0, 1)), shaft = Math.max(0, w - 8), part = (from, pw, h) => { const top = y - h / 2; this.fill(x + from, top, pw, h, C.SLOT); this.fill(x + from, top, pw, 1, C.STONE_DARK); const k = Math.min(pw, lit - from); this.fill(x + from, top, k, h, C.COPPER); this.fill(x + from, top, k, 1, C.COPPER_LIGHT); this.fill(x + from, top + h - 1, k, 1, C.COPPER_DARK); };
    part(0, shaft, 6); for (let i = 0; i < 4; i++) part(shaft + 2 * i, 2, 14 - 4 * i); }
  text(s, x, y, c, k = 1) { x = Math.round(x); this.g.fillStyle = c; for (const ch of s) { if (ch === ' ') { x += 4 * k; continue; } const G = GLYPHS[ch] ?? GLYPHS['?']; for (let r = 0; r < 8; r++) for (let b = 0; b < 5; b++) if (G.rows[r] & (16 >> b)) this.g.fillRect(x + b * k, y + r * k, k, k); x += (G.w + 1) * k; } return x; }
  right(s, x, y, c) { this.text(s, x - textWidth(s) - 1, y, c); }
  icon(id, x, y) { const p = ITEM_PIC.get(id); if (p) this.g.drawImage(p, x, y); else this.outline(x + 3, y + 3, 10, 10, C.DIM); }
  stack(x, y, id, n) { this.icon(id, x, y); if (n > 1) { const s = String(n), X = x + 16 - textWidth(s); this.text(s, X + 1, y + 10, '#3e3e3e'); this.text(s, X, y + 9, C.WHITE); } }
  inventory(H, items = {}) { for (let r = 0; r < 4; r++) for (let c = 0; c < 9; c++) { const it = items[(r === 3 ? 'h' : r) + ',' + c]; this.slot(8 + 18 * c, r === 3 ? H - 24 : H - 82 + 18 * r, it?.[0], it?.[1]); } }
  wrap(s, x, y, w, c, lines = 9) { let line = '', n = 0; for (const word of s.split(' ')) { const t = line ? line + ' ' + word : word; if (textWidth(t) > w) { this.text(line, x, y, c); if (++n >= lines) return; y += 10; line = word; } else line = t; } this.text(line, x, y, c); }
  /** Stands in for the game's own button, which the real screens use. */
  button(x, y, w, h, s, on) { this.fill(x, y, w, h, C.EDGE); const [a, b, c] = on ? ['#6f6e72', '#a5a4a8', '#4a494d'] : ['#2f2f31', '#3a3a3c', '#262628']; this.fill(x + 1, y + 1, w - 2, h - 2, a); this.fill(x + 1, y + 1, w - 2, 1, b); this.fill(x + 1, y + h - 3, w - 2, 2, c); const X = x + Math.floor((w - textWidth(s)) / 2), Y = y + Math.floor((h - 8) / 2); this.text(s, X + 1, Y + 1, on ? '#3e3e3e' : '#28282a'); this.text(s, X, Y, on ? C.WHITE : '#a0a0a0'); }
}

const itemName = id => (DATA.names?.[id]) ?? (s => s[0].toUpperCase() + s.slice(1))(id.replace(/_/g, ' '));
/** Canvas position of a pointer event, in GUI pixels. */
const guiPoint = (cv, e) => { const r = cv.getBoundingClientRect(); return [(e.clientX - r.left) * cv.width / r.width, (e.clientY - r.top) * cv.height / r.height]; };

// ---- fabricator
const PICKS = DATA.recipes, TECH_NAME = Object.fromEntries(DATA.techs.map(t => [t.id, t.name]));
function fabricatorScreen(cv) {
  const g = new Gui(cv, 176, 222, 'Fabricator screen: recipes, then ingredients, progress, result and power, then the inventory');
  let pick = Math.max(0, PICKS.findIndex(r => r.out === 'relay')), prog = .55, out = 4, hover = -1, scroll = 0; const rows = Math.ceil(PICKS.length / 9), inv = { '0,0': ['iron_ingot', 48], '0,1': ['copper_ingot', 31], '0,2': ['cog', 12], '1,0': ['coal', 22], 'h,0': ['spanner', 1], 'h,1': ['tuning_fork', 1], 'h,3': ['iron_belt', 64], 'h,4': ['swing_arm', 8] };
  const depth = new Map(DATA.techs.map(t => [t.id, t.x])), locked = r => r.tech && depth.get(r.tech) > 4; // the first techs are known here
  const at = e => { const [x, y] = guiPoint(cv, e), c = Math.floor((x - 7) / 18), r = Math.floor((y - 21) / 18), i = (r + scroll) * 9 + c; return c >= 0 && c < 9 && r >= 0 && r < 3 && i < PICKS.length ? i : -1; };
  cv.addEventListener('click', e => { const i = at(e), [, y] = guiPoint(cv, e); if (i >= 0 && i !== pick && !locked(PICKS[i])) { pick = i; prog = 0; out = 0; hover = -1; } else if (i >= 0 && locked(PICKS[i])) hover = i; });
  const more = $('fab-more'); if (more) more.onclick = () => { scroll = scroll + 3 >= rows ? 0 : Math.min(rows - 3, scroll + 3); };
  cv.addEventListener('pointermove', e => { if (e.pointerType === 'mouse') hover = at(e); }); cv.addEventListener('pointerleave', e => { if (e.pointerType === 'mouse') hover = -1; });
  return dt => {
    const r = PICKS[pick], need = Object.entries(r.need); prog += dt * 20 / r.ticks * .94; if (prog >= 1) { prog = 0; out = out >= 32 ? r.n : out + r.n; }
    g.panel(itemName('iron_fabricator')); g.sunken(6, 20, 164, 56, C.SLOT);
    for (let i = 0; i < 27; i++) { const k = i + scroll * 9, R = PICKS[k], x = 8 + 18 * (i % 9), y = 22 + 18 * Math.floor(i / 9), dim = R && locked(R); if (!R) continue;
      if (k === pick) { g.raised(x - 1, y - 1, 18, 18, plateOf('COPPER')); g.fill(x + 1, y + 1, 14, 14, C.PLATE); } else g.raised(x - 1, y - 1, 18, 18, plateOf(dim ? 'DIM' : 'PLATE')); g.icon(R.out, x, y); if (dim) g.fill(x, y, 16, 16, C.DIM_VEIL); if (k === hover) g.fill(x, y, 16, 16, '#ffffff80'); }
    if (rows > 3) { g.fill(171, 21, 2, 54, C.STONE_DARK); g.fill(171, 21 + Math.floor(54 * scroll / rows), 2, Math.floor(162 / rows), C.STONE_LIGHT); }
    need.forEach(([id, n], i) => g.slot(8 + 18 * (i % 3), 86 + 18 * Math.floor(i / 3), id, Math.min(64, n * 2 + i)));
    const x0 = 8 + 18 * Math.min(3, need.length); g.arrow(x0 + 1, 103, 99 - x0 - 3, prog); g.sunken(99, 90, 26, 26, C.SLOT); if (out) g.stack(104, 95, r.out, out); g.block(138, 88, 31, 'Power', '94%', .94);
    const h = PICKS[hover], made = q => `${q.n > 1 ? q.n + ' ' : ''}${itemName(q.out)} in ${+(q.ticks / 20).toFixed(1)} s`; g.text(h && locked(h) ? `Needs ${TECH_NAME[h.tech]}` : made(h ?? r), 8, 127, h && locked(h) ? C.ALERT : C.LABEL); g.inventory(222, inv);
  };
}

// ---- loom
const TECHS = DATA.techs;
const javaHash = s => { let h = 0; for (let i = 0; i < s.length; i++) h = (Math.imul(h, 31) + s.charCodeAt(i)) | 0; return Math.imul(h, 0x9E3779B1); };
function loomScreen(cv, width) {
  const g = new Gui(cv, 176, 240, 'Loom board: technologies as punch cards tied together with thread'); const byId = new Map(TECHS.map(t => [t.id, t]));
  const minY = Math.min(...TECHS.map(t => t.y)), minX = Math.min(...TECHS.map(t => t.x)), done = new Set(), depth = t => t.needs.length ? 1 + Math.max(...t.needs.map(n => byId.has(n) ? depth(byId.get(n)) : 0)) : 0;
  const sorted = [...TECHS].sort((a, b) => depth(a) - depth(b) || a.y - b.y); sorted.slice(0, 9).forEach(t => done.add(t.id)); const ready = t => t.needs.every(n => done.has(n));
  let cur = sorted.find(t => !done.has(t.id) && ready(t)) ?? null, prog = .42, sel = cur ?? sorted[0], t0 = 0, cam = null, drag = null, goal = null;
  const pos = t => [12 + 60 * (t.x - minX), 12 + 40 * (t.y - minY)], maxX = Math.max(...TECHS.map(t => pos(t)[0])) + 56, maxY = Math.max(...TECHS.map(t => pos(t)[1])) + 40;
  const size = () => { const W = clamp(width(), 176, 400); g.size(W, W < 300 ? 250 : 240); }; const foot = () => g.w < 300 ? 79 : 69, field = () => [8, 19, g.w - 16, g.h - 21 - foot()];
  const ground = document.createElement('canvas'); ground.width = ground.height = 16; ground.getContext('2d').putImageData(new ImageData(LAYERS[layer('mock_deep_tiles')].slice(), 16, 16), 0, 0); // narrower than any game window: one more line of text
  const hold = () => { const [, , w, h] = field(); cam[0] = clamp(cam[0], 0, Math.max(0, maxX - w)); cam[1] = clamp(cam[1], 0, Math.max(0, maxY - h)); };
  const btn = () => [g.w - 75, g.h - 25, 67, 18];
  cv.addEventListener('pointerdown', e => { const p = guiPoint(cv, e); drag = { p, c: [...cam], moved: 0, id: e.pointerId }; goal = null; });
  cv.addEventListener('pointermove', e => { if (!drag || drag.id !== e.pointerId) return; const p = guiPoint(cv, e), [x, y, , h] = field(); drag.moved = Math.max(drag.moved, Math.hypot(p[0] - drag.p[0], p[1] - drag.p[1])); if (drag.p[1] > y + h || drag.moved < 3) return; cv.setPointerCapture(e.pointerId); cam[0] = drag.c[0] - p[0] + drag.p[0]; if (e.pointerType === 'mouse') cam[1] = drag.c[1] - p[1] + drag.p[1]; hold(); });
  const up = () => { drag = null; }; cv.addEventListener('pointercancel', up);
  cv.addEventListener('pointerup', e => { if (drag && drag.moved < 4) { const [x, y] = guiPoint(cv, e), [fx, fy, fw, fh] = field(), b = btn(); if (x >= b[0] && x < b[0] + b[2] && y >= b[1] && y < b[1] + b[3]) { if (!done.has(sel.id) && ready(sel) && cur !== sel) { cur = sel; prog = 0; } }
    else if (y > fy && y < fy + fh) for (const t of TECHS) { const [cx, cy] = pos(t), X = fx + cx - cam[0], Y = fy + cy - cam[1]; if (x >= X - 2 && x < X + 46 && y >= Y - 4 && y < Y + 32) { sel = t; goal = [cx + 22 - fw / 2, cy + 14 - fh / 2]; } } } up(); });
  const card = (t, X, Y) => {
    const d = done.has(t.id), w = cur === t, r = !d && !w && ready(t), open = d || w || r, p = d ? 1 : w ? prog : 0, h = javaHash(t.id); g.outline(X - 1, Y - 1, 46, 30, t === sel ? C.WHITE : C.THREAD_EDGE); if (t === sel) g.outline(X - 2, Y - 2, 48, 32, C.WHITE);
    g.raised(X, Y, 44, 28, plateOf(d ? 'COPPER' : open ? 'PLATE' : 'DIM')); if (w) { const lit = clamp(Math.round(44 * p), 2, 42); g.raised(X, Y, lit, 28, plateOf('COPPER')); g.fill(X + lit - 1, Y + 1, 1, 26, Math.floor(t0 * 2) % 2 ? C.FIRE : C.FIRE_CORE); }
    g.sunken(X + 4, Y + 5, 18, 18, open ? C.SLOT : C.DIM_DARK); g.icon(t.icon, X + 5, Y + 6); if (!open) { g.fill(X + 5, Y + 6, 16, 16, C.DIM_VEIL); return; }
    for (let c = 0; c < 6; c++) for (let q = 0; q < 5; q++) { if (!((h >>> (c * 5 + q)) & 1)) continue; const x = X + 25 + c * 3, y = Y + 5 + q * 4; if (p >= (c + 1) / 6) g.fill(x, y, 2, 3, C.WELL); else g.fill(x, y + 1, 2, 1, C.PLATE_DARK); }
  };
  const run = (x, y, w, h, c) => { g.fill(x - 1, y - 1, w + 2, h + 2, C.THREAD_EDGE); g.fill(x, y, w, h, c); };
  return dt => {
    size(); t0 += dt; if (!cam) { const [x, y] = pos(cur ?? sel), f = field(); cam = [x + 22 - f[2] / 2, y + 14 - f[3] / 2]; } if (goal) { const k = calm ? 1 : 1 - Math.pow(.002, dt || .05); cam[0] += (goal[0] - cam[0]) * k; cam[1] += (goal[1] - cam[1]) * k; } hold();
    if (cur) { prog += dt * .03; if (prog >= 1) { done.add(cur.id); cur = null; prog = 0; } }
    const W = g.w, H = g.h, [fx, fy, fw, fh] = field(), gx = g.g, cx = Math.floor(cam[0]), cy = Math.floor(cam[1]), ox = fx - cx, oy = fy - cy; g.panel(DATA.titles.loom ?? 'Research'); if (cur) g.right(`${W > 300 ? cur.name + ' ' : ''}${Math.floor(prog * 100)}%`, W - 8, 7, C.LABEL);
    g.sunken(fx - 1, fy - 1, fw + 2, fh + 2, C.WELL); gx.save(); gx.beginPath(); gx.rect(fx, fy, fw, fh); gx.clip(); for (let x = -((cx % 16 + 16) % 16); x < fw; x += 16) for (let y = -((cy % 16 + 16) % 16); y < fh; y += 16) gx.drawImage(ground, fx + x, fy + y); g.fill(fx, fy, fw, fh, '#00000078');
    const T = TECHS.flatMap(t => t.needs.filter(n => byId.has(n)).map(n => { const a = byId.get(n), [ax, ay] = pos(a), [bx, by] = pos(t); return { x0: ax + 44, x1: bx, mid: bx - 5 - 3 * (((t.y % 4) + 4) % 4), y0: ay + 13, y1: by + 13, k: done.has(t.id) ? 2 : done.has(a.id) ? 1 : 0 }; })), col = [C.DIM_LIGHT, C.PLATE_LIGHT, C.COPPER];
    for (let pass = 0; pass < 6; pass++) for (const t of T) { if (t.k !== pass % 3) continue; const c = col[t.k]; if (pass < 3) { run(ox + t.x0, oy + t.y0, t.mid + 2 - t.x0, 2, c); run(ox + t.mid, oy + t.y1, t.x1 - t.mid, 2, c); } else if (t.y0 !== t.y1) { run(ox + t.mid, oy + Math.min(t.y0, t.y1), 2, Math.abs(t.y1 - t.y0) + 2, c); g.fill(ox + t.mid - 1, oy + t.y0, 1, 2, c); g.fill(ox + t.mid + 2, oy + t.y1, 1, 2, c); } }
    for (const t of TECHS) { const [x, y] = pos(t); if (ox + x > W || ox + x < -60) continue; card(t, ox + x, oy + y); } gx.restore();
    const F = H - foot(); g.text(sel.name, 8, F + 9, C.LABEL); g.wrap(sel.blurb, 8, F + 21, W - 16, C.SOFT, W < 300 ? 3 : 2); let n = 0; for (const [id, k] of Object.entries(sel.cards)) { if (8 + 18 * n + 16 > W - 105) break; g.stack(8 + 18 * n, H - 24, id, k); n++; } g.text('x ' + sel.units, 12 + 18 * n, H - 20, C.LABEL);
    const d = done.has(sel.id), w = cur === sel, r = ready(sel); g.button(W - 75, H - 25, 67, 18, d ? 'Done' : w ? 'Working' : r ? 'Start' : 'Locked', !d && !w && r);
  };
}

// ---- Din map. Grades: body colour and seam colour, also used by the scenes and the viewer.
const GRADE = [['#66748a', '#ffb347', 'Slate'], ['#8a5040', '#fff4e2', 'Clay'], ['#d9d4c6', '#d0203a', 'Chalk'], ['#26232c', '#4dff9a', 'Obsidian']];
function dinScreen(cv) {
  const g = new Gui(cv, 176, 200, 'Din map: loudness as squares over a grid of chunks, with Skarn nests marked'); let v = 0;
  const din = new Map(), key = (x, z) => x + ',' + z, soak = new Set(), water = new Set(), works = [[7, 7], [8, 7], [7, 8], [9, 9]], nests = [[13, 3, 0], [3, 2, 1], [14, 14, 2]];
  for (let z = 0; z < 17; z++) for (let x = 0; x < 17; x++) { if (Math.hypot((x - 13) / 3.2, (z - 8.2) / 2.5) + Math.sin(x * 2.1 + z * 1.7) * .16 < 1) soak.add(key(x, z)); if (Math.abs(z - 13 + Math.sin(x * .55) * 1.6) < .8 && x < 11) water.add(key(x, z));
    let v = 0; for (const [a, b] of works) v += 17 * Math.exp(-((x - a) ** 2 + (z - b) ** 2) / 7); if (x > 10) v *= soak.has(key(x, z)) ? .3 : .55; din.set(key(x, z), v); }
  const MAP = [['#5f6b7a', '#ffb347'], ['#8e4f3c', '#ffffff'], ['#d8d3c2', '#c4283c'], ['#232128', '#7dffa8']], LAND = ['#7f9650', '#758b49', '#8aa25a'], SOFT = ['#55753d', '#4b6936', '#618347'], WATER = ['#4b6ca8', '#43629b', '#587ab6'];
  const mark = (x, y, v) => { if (v >= 40) g.raised(x, y, 8, 8, [C.FIRE, C.FIRE_CORE, C.FIRE_RIM]); else if (v >= 15) g.raised(x + 1, y + 1, 6, 6, plateOf('COPPER')); else if (v >= 5) g.raised(x + 2, y + 2, 4, 4, plateOf('COPPER')); else if (v >= 1) g.fill(x + 3, y + 3, 2, 2, C.COPPER_DARK); };
  const land = (x, y, t, X, Z) => { g.fill(x, y, 8, 8, t[0]); const h = Math.imul(Math.imul(X, 73428767) ^ Math.imul(Z, 912931), 0x9E3779B1); for (let i = 0; i < 3; i++) { const sx = (h >>> i * 6) & 3, sy = (h >>> (i * 6 + 2)) & 3; g.fill(x + sx * 2, y + sy * 2, i === 0 ? Math.min(4, 8 - sx * 2) : 2, 2, t[1 + i % 2]); } };
  const nest = (x, y, k) => { const [a, e] = MAP[k]; g.fill(x - 5, y - 5, 11, 11, C.EDGE); g.raised(x - 4, y - 4, 9, 9, [a, shade(a, .3), shade(a, -.4)]); g.fill(x - 2, y - 1, 2, 2, e); g.fill(x + 1, y - 1, 2, 2, e); };
  return () => {
    g.panel(DATA.titles.din ?? 'Noise'); g.sunken(7, 25, 138, 138, LAND[0]);
    for (let z = 0; z < 17; z++) for (let x = 0; x < 17; x++) { const k = key(x, z), X = 8 + 8 * x, Y = 26 + 8 * z; land(X, Y, water.has(k) ? WATER : soak.has(k) ? SOFT : LAND, x + 40, z - 12); mark(X, Y, din.get(k)); }
    for (const [x, z, k] of nests) nest(12 + 8 * x, 30 + 8 * z, k); const X = 73, Y = 91; g.fill(X - 1, Y - 1, 8, 8, C.EDGE); g.fill(X + 5, Y + 1, 4, 4, C.EDGE); g.raised(X, Y, 6, 6, [C.WHITE, C.WHITE, C.PLATE]); g.fill(X + 6, Y + 2, 2, 2, C.WHITE);
    [0, 1, 5, 15, 40].forEach((v, i) => { g.sunken(148, 25 + 16 * i, 10, 10, LAND[0]); mark(149, 26 + 16 * i, v); g.text(String(v), 160, 27 + 16 * i, C.LABEL); }); const here = din.get(key(8, 8)); g.text(String(Math.floor(here)), 8, 172, here >= 40 ? C.ALERT : C.LABEL, 2); g.right('Slate nest 7 NE', 168, 172, C.LABEL); g.right('wakes at 40', 168, 182, C.SOFT);
  };
}

// ---- HUD strip
function hudScreen(cv, slider) {
  const g = new Gui(cv, 82, 15, 'Loudness strip: a tuning fork slides towards the glowing end where Skarn wake'); let v = 0, t = 0;
  return dt => {
    t += dt; const din = +slider.value; v += (din - v) * (1 - Math.pow(.85, dt * 20)); g.g.clearRect(0, 0, 82, 15); g.fill(0, 3, 82, 9, C.EDGE); g.fill(1, 4, 80, 7, C.WELL); g.fill(62, 4, 19, 7, '#5a2a1c');
    const fx = Math.min(78, Math.max(3, Math.round(1 + 60 * Math.min(1.3, v / 40)))), k = Math.floor(t * 20), o = v >= 40 ? k % 2 : v >= 15 ? Math.floor(k / 2) % 2 : 0, F = (e, c) => { for (const [x, y, w, h] of [[fx - 2 - o, 0, 1, 12], [fx + 2 + o, 0, 1, 12], [fx - 2, 12, 5, 1], [fx, 13, 1, 2]]) g.fill(x - e, y - e, w + 2 * e, h + 2 * e, c); }; const lit = Math.min(fx, 80), c = v >= 40 ? C.FIRE : C.COPPER; g.fill(1, 4, lit, 7, c); g.fill(1, 4, lit, 1, shade(c, .35)); g.fill(1, 10, lit, 1, shade(c, -.35)); g.fill(61, 4, 1, 7, C.FIRE_CORE); F(1, C.EDGE); F(0, '#e6e6e6');
  };
}
