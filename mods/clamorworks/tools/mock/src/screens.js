// The in-game screens of SCREENS.md, drawn with nothing but flat rectangles, item pictures and text, one canvas pixel per GUI pixel.
const C = { PAPER: '#f2f1ed', INK: '#111111', MID: '#5f5e5a', GREY: '#c9c6bf', PALE: '#dedbd4', SIGNAL: '#2438e0' };
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));

class Gui {
  constructor(canvas, w, h, label) { this.cv = canvas; this.g = canvas.getContext('2d'); this.size(w, h); canvas.setAttribute('aria-label', label); canvas.setAttribute('role', 'img'); }
  size(w, h) { if (this.w === w && this.h === h) return; this.w = w; this.h = h; this.cv.width = w; this.cv.height = h; this.g.imageSmoothingEnabled = false; }
  fill(x, y, w, h, c) { if (w > 0 && h > 0) { this.g.fillStyle = c; this.g.fillRect(x, y, w, h); } }
  box(x, y, w, h, c, in_) { this.fill(x, y, w, h, c); this.fill(x + 1, y + 1, w - 2, h - 2, in_ ?? C.PAPER); }
  text(s, x, y, c, k = 1) { x = Math.round(x); this.g.fillStyle = c; for (const ch of s) { if (ch === ' ') { x += 4 * k; continue; } const G = GLYPHS[ch] ?? GLYPHS['?']; for (let r = 0; r < 8; r++) for (let b = 0; b < 5; b++) if (G.rows[r] & (16 >> b)) this.g.fillRect(x + b * k, y + r * k, k, k); x += (G.w + 1) * k; } return x; }
  right(s, x, y, c) { this.text(s, x - textWidth(s), y, c); }
  icon(id, x, y) { const p = ITEM_PIC.get(id); if (p) this.g.drawImage(p, x, y); else this.box(x + 3, y + 3, 10, 10, C.MID); }
  panel(title) { this.fill(0, 0, this.w, this.h, C.INK); this.fill(1, 1, this.w - 2, this.h - 2, C.PAPER); this.text(title, 8, 7, C.INK); this.fill(0, 18, this.w, 1, C.INK); }
  cell(x, y, id, n) { this.box(x - 1, y - 1, 19, 19, C.INK); if (id) this.stack(x, y, id, n); }
  stack(x, y, id, n) { this.icon(id, x, y); if (n > 1) { const s = String(n), X = x + 17 - textWidth(s); for (const [a, b] of [[-1, 0], [1, 0], [0, -1], [0, 1]]) this.text(s, X + a, y + 9 + b, C.PAPER); this.text(s, X, y + 9, C.INK); } }
  block(x, y, w, name, value, f) { this.text(name, x, y, C.MID); this.text(value, x, y + 10, C.INK); this.fill(x, y + 27, w, 1, C.INK); this.fill(x, y + 22, Math.round(w * clamp(f, 0, 1)), 5, C.INK); }
  inventory(H, items = {}) { for (let r = 0; r < 4; r++) for (let c = 0; c < 9; c++) { const it = items[(r === 3 ? 'h' : r) + ',' + c]; this.cell(8 + 18 * c, r === 3 ? H - 24 : H - 82 + 18 * r, it?.[0], it?.[1]); } }
  wrap(s, x, y, w, c, lines = 9) { let line = '', n = 0; for (const word of s.split(' ')) { const t = line ? line + ' ' + word : word; if (textWidth(t) > w) { this.text(line, x, y, c); if (++n >= lines) return; y += 10; line = word; } else line = t; } this.text(line, x, y, c); }
  button(x, y, w, s, on) { if (on) this.fill(x, y, w, 16, C.INK); else this.box(x, y, w, 16, C.GREY); this.text(s, x + Math.floor((w - textWidth(s)) / 2), y + 4, on ? C.PAPER : C.MID); }
}

const itemName = id => (DATA.names?.[id]) ?? (s => s[0].toUpperCase() + s.slice(1))(id.replace(/_/g, ' '));
/** Canvas position of a pointer event, in GUI pixels. */
const guiPoint = (cv, e) => { const r = cv.getBoundingClientRect(); return [(e.clientX - r.left) * cv.width / r.width, (e.clientY - r.top) * cv.height / r.height]; };

// ---- fabricator
const PICKS = DATA.recipes, TECH_NAME = Object.fromEntries(DATA.techs.map(t => [t.id, t.name]));
function fabricatorScreen(cv) {
  const g = new Gui(cv, 176, 222, 'Fabricator screen: recipes, then ingredients, progress, result and power, then the inventory');
  let pick = Math.max(0, PICKS.findIndex(r => r.out === 'relay')), prog = .55, out = 4, hover = -1, scroll = 0; const rows = Math.ceil(PICKS.length / 9), inv = { '0,0': ['iron_ingot', 48], '0,1': ['copper_ingot', 31], '0,2': ['cog', 12], '1,0': ['coal', 22], 'h,0': ['spanner', 1], 'h,1': ['tuning_fork', 1], 'h,3': ['canvas_belt', 64], 'h,4': ['swing_arm', 8] };
  const depth = new Map(DATA.techs.map(t => [t.id, t.x])), locked = r => r.tech && depth.get(r.tech) > 4; // the first techs are known here
  const at = e => { const [x, y] = guiPoint(cv, e), c = Math.floor((x - 7) / 18), r = Math.floor((y - 21) / 18), i = (r + scroll) * 9 + c; return c >= 0 && c < 9 && r >= 0 && r < 3 && i < PICKS.length ? i : -1; };
  cv.addEventListener('click', e => { const i = at(e), [, y] = guiPoint(cv, e); if (i >= 0 && i !== pick && !locked(PICKS[i])) { pick = i; prog = 0; out = 0; hover = -1; } else if (i >= 0 && locked(PICKS[i])) hover = i; });
  const more = $('fab-more'); if (more) more.onclick = () => { scroll = scroll + 3 >= rows ? 0 : Math.min(rows - 3, scroll + 3); };
  cv.addEventListener('pointermove', e => { if (e.pointerType === 'mouse') hover = at(e); }); cv.addEventListener('pointerleave', e => { if (e.pointerType === 'mouse') hover = -1; });
  return dt => {
    const r = PICKS[pick], need = Object.entries(r.need); prog += dt * 20 / r.ticks * .94; if (prog >= 1) { prog = 0; out = out >= 32 ? r.n : out + r.n; }
    g.panel('Line fabricator');
    for (let i = 0; i < 27; i++) { const R = PICKS[i + scroll * 9]; if (!R) continue; const x = 8 + 18 * (i % 9), y = 22 + 18 * Math.floor(i / 9), k = i + scroll * 9; if (k === hover) g.fill(x, y, 17, 17, C.PALE); if (k === pick) g.box(x - 1, y - 1, 19, 19, C.INK); g.icon(R.out, x, y); if (locked(R)) g.fill(x, y, 16, 16, '#f2f1edb8'); }
    if (rows > 3) g.fill(171, 22 + Math.round(54 * scroll / rows), 2, Math.round(162 / rows), C.INK); g.fill(0, 78, 176, 1, C.INK);
    need.forEach(([id, n], i) => g.cell(8 + 18 * (i % 3), 86 + 18 * Math.floor(i / 3), id, Math.min(64, n * 2 + i)));
    const x0 = 8 + 18 * Math.min(3, need.length), y = need.length > 3 ? 103 : 95, w = 99 - x0; g.fill(x0, y, w, 1, C.INK); g.fill(x0, y - 5, Math.round(w * prog), 5, C.SIGNAL);
    g.box(99, y - 13, 27, 27, C.INK); if (out) g.stack(104, y - 8, r.out, out); g.block(138, 88, 31, 'Power', '94%', .94);
    const h = PICKS[hover]; g.text(h && locked(h) ? `Needs ${TECH_NAME[h.tech]}` : (q => `${q.n > 1 ? q.n + ' ' : ''}${q.n > 1 ? itemName(q.out).toLowerCase() : itemName(q.out)} in ${+(q.ticks / 20).toFixed(1)} s`)(h ?? r), 8, 127, h && locked(h) ? C.INK : C.MID); g.inventory(222, inv);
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
  const size = () => { const W = clamp(width(), 176, 400); g.size(W, W < 300 ? 250 : 240); }; const foot = () => g.w < 300 ? 79 : 69, field = () => [1, 19, g.w - 2, g.h - 19 - foot()]; // narrower than any game window: one more line of text
  const hold = () => { const [, , w, h] = field(); cam[0] = clamp(cam[0], 0, Math.max(0, maxX - w)); cam[1] = clamp(cam[1], 0, Math.max(0, maxY - h)); };
  const btn = () => [g.w - 75, g.h - 24, 67, 16];
  cv.addEventListener('pointerdown', e => { const p = guiPoint(cv, e); drag = { p, c: [...cam], moved: 0, id: e.pointerId }; goal = null; });
  cv.addEventListener('pointermove', e => { if (!drag || drag.id !== e.pointerId) return; const p = guiPoint(cv, e), [x, y, , h] = field(); drag.moved = Math.max(drag.moved, Math.hypot(p[0] - drag.p[0], p[1] - drag.p[1])); if (drag.p[1] > y + h || drag.moved < 3) return; cv.setPointerCapture(e.pointerId); cam[0] = drag.c[0] - p[0] + drag.p[0]; if (e.pointerType === 'mouse') cam[1] = drag.c[1] - p[1] + drag.p[1]; hold(); });
  const up = () => { drag = null; }; cv.addEventListener('pointercancel', up);
  cv.addEventListener('pointerup', e => { if (drag && drag.moved < 4) { const [x, y] = guiPoint(cv, e), [fx, fy, fw, fh] = field(), b = btn(); if (x >= b[0] && x < b[0] + b[2] && y >= b[1] && y < b[1] + b[3]) { if (!done.has(sel.id) && ready(sel) && cur !== sel) { cur = sel; prog = 0; } }
    else if (y > fy && y < fy + fh) for (const t of TECHS) { const [cx, cy] = pos(t), X = fx + cx - cam[0], Y = fy + cy - cam[1]; if (x >= X - 2 && x < X + 46 && y >= Y - 4 && y < Y + 32) { sel = t; goal = [cx + 22 - fw / 2, cy + 14 - fh / 2]; } } } up(); });
  const card = (t, X, Y) => {
    const d = done.has(t.id), w = cur === t, r = !d && ready(t), lock = !d && !r && !w, h = javaHash(t.id), p = d ? 1 : w ? prog : 0;
    if (sel === t) g.box(X - 3, Y - 3, 50, 34, C.INK); if (d || w) g.fill(X, Y, 44, 28, d ? C.INK : C.SIGNAL); else g.box(X, Y, 44, 28, lock ? C.GREY : C.INK);
    g.fill(X + 4, Y + 5, 18, 18, C.PAPER); g.icon(t.icon, X + 5, Y + 6); if (lock) { g.fill(X + 5, Y + 6, 16, 16, '#f2f1eda6'); return; }
    for (let c = 0; c < 6; c++) for (let q = 0; q < 5; q++) { const x = X + 25 + c * 3, y = Y + 5 + q * 4; if (((h >>> (c * 5 + q)) & 1) && p >= (c + 1) / 6) g.fill(x, y, 2, 3, C.PAPER); else if (r) g.fill(x, y + 1, 2, 1, C.GREY); }
  };
  return dt => {
    size(); if (!cam) { const [x, y] = pos(cur ?? sel), f = field(); cam = [x + 22 - f[2] / 2, y + 14 - f[3] / 2]; } if (goal) { const k = calm ? 1 : 1 - Math.pow(.002, dt || .05); cam[0] += (goal[0] - cam[0]) * k; cam[1] += (goal[1] - cam[1]) * k; } hold();
    if (cur) { prog += dt * .03; if (prog >= 1) { done.add(cur.id); cur = null; prog = 0; } }
    const W = g.w, H = g.h, [fx, fy, fw, fh] = field(), gx = g.g; g.panel('Loom'); if (cur) g.right(`${W > 300 ? cur.name + ' ' : ''}${Math.floor(prog * 100)}%`, W - 8, 7, C.INK);
    gx.save(); gx.beginPath(); gx.rect(fx, fy, fw, fh); gx.clip(); const ox = fx - Math.round(cam[0]), oy = fy - Math.round(cam[1]);
    const T = TECHS.flatMap(t => t.needs.filter(n => byId.has(n)).map(n => { const a = byId.get(n), [ax, ay] = pos(a), [bx, by] = pos(t); return { x0: ax + 44, x1: bx, mx: bx - 4 - 3 * (((t.y % 4) + 4) % 4), y0: ay + 14, y1: by + 14, k: done.has(t.id) ? 2 : done.has(a.id) ? 1 : 0 }; })).sort((p, q) => p.k - q.k), col = k => k ? C.INK : C.GREY, th = k => k === 2 ? 2 : 1;
    for (const t of T) { g.fill(ox + t.x0, oy + t.y0, t.mx - t.x0 + th(t.k), th(t.k), col(t.k)); g.fill(ox + t.mx, oy + t.y1, t.x1 - t.mx, th(t.k), col(t.k)); }
    for (const t of T) if (t.y0 !== t.y1) { const a = Math.min(t.y0, t.y1), h = Math.abs(t.y1 - t.y0); g.fill(ox + t.mx - 1, oy + a + 2, 2 + th(t.k), h - 2, C.PAPER); } for (const t of T) { g.fill(ox + t.mx - 1, oy + t.y0, 2, th(t.k), col(t.k)); g.fill(ox + t.mx, oy + t.y1, 3, th(t.k), col(t.k)); const a = Math.min(t.y0, t.y1), h = Math.abs(t.y1 - t.y0); g.fill(ox + t.mx, oy + a, th(t.k), h + th(t.k), col(t.k)); }
    for (const t of TECHS) { const [x, y] = pos(t); if (ox + x > W || ox + x < -60) continue; card(t, ox + x, oy + y); } gx.restore();
    const F = H - foot(); g.fill(0, F, W, 1, C.INK); g.text(sel.name, 8, F + 9, C.INK); g.wrap(sel.blurb, 8, F + 21, W - 16, C.MID, W < 300 ? 3 : 2); let n = 0; for (const [id, k] of Object.entries(sel.cards)) { if (8 + 18 * n + 16 > W - 105) break; g.stack(8 + 18 * n, H - 24, id, k); n++; } g.text('x ' + sel.units, 12 + 18 * n, H - 20, C.INK);
    const d = done.has(sel.id), w = cur === sel, r = ready(sel); g.button(...btn().slice(0, 3), d ? 'Done' : w ? 'Working' : r ? 'Start' : 'Locked', !d && !w && r);
  };
}

// ---- Din map. Grades: body colour and seam colour, also used by the scenes and the viewer.
const GRADE = [['#6f7c8a', '#ffb347', 'Slate'], ['#8a5442', '#f4f1e8', 'Clay'], ['#ded9c9', '#d8203c', 'Chalk'], ['#1d1b22', '#4dff9a', 'Obsidian']];
function dinScreen(cv) {
  const g = new Gui(cv, 176, 200, 'Din map: loudness as black squares over a grid of chunks, with Skarn nests marked'); let v = 0;
  const din = new Map(), key = (x, z) => x + ',' + z, soak = new Set(), water = new Set(), works = [[7, 7], [8, 7], [7, 8], [9, 9]], nests = [[13, 3, 0], [3, 2, 1], [14, 14, 2]];
  for (let z = 0; z < 17; z++) for (let x = 0; x < 17; x++) { if (Math.hypot((x - 13) / 3.2, (z - 8.2) / 2.5) + Math.sin(x * 2.1 + z * 1.7) * .16 < 1) soak.add(key(x, z)); if (Math.abs(z - 13 + Math.sin(x * .55) * 1.6) < .8 && x < 11) water.add(key(x, z));
    let v = 0; for (const [a, b] of works) v += 17 * Math.exp(-((x - a) ** 2 + (z - b) ** 2) / 7); if (x > 10) v *= soak.has(key(x, z)) ? .3 : .55; din.set(key(x, z), v); }
  const dot = (x, y, v) => { const r = v >= 40 ? 4 : v >= 15 ? 3 : v >= 5 ? 2 : v >= 1 ? 1 : 0; g.fill(x + 4 - r, y + 4 - r, 2 * r, 2 * r, C.INK); };
  const nest = (x, y, n) => { g.fill(x - 5, y - 5, 11, 11, C.PAPER); g.box(x - 4, y - 4, 9, 9, C.INK); const o = Math.floor((7 - (2 * n - 1)) / 2); for (let i = 0; i < n; i++) g.fill(x - 3 + o + 2 * i, y - 2, 1, 5, C.INK); };
  return () => {
    g.panel('Din'); g.box(7, 25, 138, 138, C.INK);
    for (let z = 0; z < 17; z++) for (let x = 0; x < 17; x++) { const k = key(x, z), X = 8 + 8 * x, Y = 26 + 8 * z; if (water.has(k)) g.fill(X, Y, 8, 8, C.GREY); else if (soak.has(k)) g.fill(X, Y, 8, 8, C.PALE); dot(X, Y, din.get(k)); }
    for (const [x, z, k] of nests) nest(12 + 8 * x, 30 + 8 * z, k + 1); const X = 73, Y = 91; g.fill(X - 1, Y - 1, 8, 8, C.PAPER); g.fill(X + 1, Y - 3, 4, 3, C.PAPER); g.fill(X, Y, 6, 6, C.SIGNAL); g.fill(X + 2, Y - 2, 2, 2, C.SIGNAL);
    [0, 1, 5, 15, 40].forEach((v, i) => { dot(149, 26 + 16 * i, v); g.text(String(v), 160, 27 + 16 * i, C.MID); }); g.text(String(Math.round(din.get(key(8, 8)))), 8, 172, C.INK, 2); g.right('Slate nest 7 NE', 169, 172, C.INK); g.right('wakes at 40', 169, 182, C.MID);
  };
}

// ---- HUD strip
function hudScreen(cv, slider) {
  const g = new Gui(cv, 82, 15, 'Loudness strip: a tuning fork slides towards the grey end where Skarn wake'); let v = 0, t = 0;
  return dt => {
    t += dt; const din = +slider.value; v += (din - v) * (1 - Math.pow(.85, dt * 20)); g.g.clearRect(0, 0, 82, 15); g.box(0, 3, 82, 9, C.INK); g.fill(62, 4, 19, 7, C.GREY); g.fill(61, 4, 1, 7, C.INK);
    const fx = Math.min(78, Math.max(3, Math.round(1 + 60 * Math.min(1.3, v / 40)))), k = Math.floor(t * 20), o = v >= 40 ? k % 2 : v >= 15 ? Math.floor(k / 2) % 2 : 0, F = (e, c) => { for (const [x, y, w, h] of [[fx - 2 - o, 0, 1, 12], [fx + 2 + o, 0, 1, 12], [fx - 2, 12, 5, 1], [fx, 13, 1, 2]]) g.fill(x - e, y - e, w + 2 * e, h + 2 * e, c); }; F(1, C.PAPER); F(0, C.SIGNAL);
  };
}
