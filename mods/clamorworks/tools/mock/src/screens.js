// The in-game screens, part for part as client/screen/{Theme,Ui,MachineScreen,LoomScreen,DinScreen,ForkHud}.java draw them. One canvas pixel per GUI pixel.
const C = { EDGE: '#000000', STONE: '#c3c2bd', STONE_LIGHT: '#f7f6f1', STONE_DARK: '#5b5a57', SLOT: '#8b8a87', SLOT_DARK: '#38373a', SLOT_LIGHT: '#faf9f5', WELL: '#2b2b31', PLATE: '#a9a8a4', PLATE_LIGHT: '#d9d8d3', PLATE_DARK: '#6b6a68',
  DIM: '#5e5f68', DIM_LIGHT: '#73747d', DIM_DARK: '#3a3a42', COPPER: '#c56f4e', COPPER_LIGHT: '#e9a17c', COPPER_DARK: '#7a3b28', LABEL: '#404040', SOFT: '#5a5955', ALERT: '#7a3b28', WHITE: '#ffffff', SLOT_VEIL: '#8b8a87b0', DIM_VEIL: '#5e5f6898',
  FIRE_RIM: '#c8641e', FIRE: '#f09a32', FIRE_CORE: '#ffd070', FIRE_HEART: '#fff2c0', THREAD_EDGE: '#17171a' };
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const shade = (c, by) => '#' + [1, 3, 5].map(i => { const v = parseInt(c.slice(i, i + 2), 16); return Math.round(v + ((by > 0 ? 255 : 0) - v) * Math.abs(by)).toString(16).padStart(2, '0'); }).join('');
const plateOf = k => [C[k], C[k + '_LIGHT'], C[k + '_DARK']];

const FLAME = ['......aa......','......aaa.....','.....aabaa....','.a...abba..a..','.aa.aabba.aa..','.abaabcbaaba..','aabbabccbabba.','abbbbccccbbbaa','abbcbccccbcbba','abbcccddcccbba','aabccddddccbaa','.abbcddddcbba.','.aabbcddcbbaa.','...aabbbbaa...'];
const DROP = [[2, 7, 2], [3, 7, 2], [4, 6, 4], [5, 6, 4], [6, 5, 6], [7, 4, 8], [8, 3, 10], [9, 3, 10], [10, 3, 10], [11, 3, 10], [12, 4, 8], [13, 5, 6]];
class Gui {
  constructor(canvas, w, h, label) { this.cv = canvas; this.g = canvas.getContext('2d'); this.res = 1; canvas.gui = this; this.size(w, h); canvas.setAttribute('aria-label', label); canvas.setAttribute('role', 'img'); }
  /** One canvas pixel in `res` is one GUI pixel, so that what is drawn smaller than life stays sharp. */
  size(w, h, res = this.res) { if (this.w === w && this.h === h && this.res === res) return; this.w = w; this.h = h; this.res = res; this.cv.width = w * res; this.cv.height = h * res; this.g.setTransform(res, 0, 0, res, 0, 0); this.g.imageSmoothingEnabled = false; }
  fill(x, y, w, h, c) { if (w > 0 && h > 0) { this.g.fillStyle = c; this.g.fillRect(x, y, w, h); } }
  outline(x, y, w, h, c) { this.fill(x, y, w, 1, c); this.fill(x, y + h - 1, w, 1, c); this.fill(x, y + 1, 1, h - 2, c); this.fill(x + w - 1, y + 1, 1, h - 2, c); }
  panel(title) { const w = this.w, h = this.h, f = (...a) => this.fill(...a); this.g.clearRect(0, 0, w, h); f(2, 0, w - 4, h, C.EDGE); f(0, 2, w, h - 4, C.EDGE); f(1, 1, w - 2, h - 2, C.EDGE); f(2, 1, w - 4, h - 2, C.STONE); f(1, 2, w - 2, h - 4, C.STONE);
    f(2, 1, w - 5, 2, C.STONE_LIGHT); f(1, 2, 2, h - 5, C.STONE_LIGHT); f(3, 3, 1, 1, C.STONE_LIGHT); f(3, h - 3, w - 5, 2, C.STONE_DARK); f(w - 3, 3, 2, h - 5, C.STONE_DARK); f(w - 4, h - 4, 1, 1, C.STONE_DARK); if (title) this.text(title, 8, 7, C.LABEL); }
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
  /** Our flame, 14 x 14: it burns down from the top. */
  flame(x, y, left) { const out = FLAME.length - (left <= 0 ? 0 : Math.max(1, Math.round(FLAME.length * Math.min(1, left)))); FLAME.forEach((s, row) => { for (let i = 0; i < s.length; i++) if (s[i] !== '.') this.fill(x + i, y + row, 1, 1, row < out ? C.SLOT : { a: C.FIRE_RIM, b: C.FIRE, c: C.FIRE_CORE }[s[i]] ?? C.FIRE_HEART); }); }
  /** A line to type in. */
  field(x, y, w, h, s, hint, c = '#e0e0e0') { this.fill(x, y, w, h, '#a0a0a0'); this.fill(x + 1, y + 1, w - 2, h - 2, C.EDGE); this.text(s || hint, x + 4, y + (h - 8) / 2, s ? c : '#707070'); }
  /** The dark box of words beside the pointer. */
  note(all, x, y) { const lines = all.flatMap(l => { const out = ['']; for (const word of l.split(' ')) { const t = out.at(-1) ? out.at(-1) + ' ' + word : word; if (textWidth(t) > this.w - 20 && out.at(-1)) out.push(word); else out[out.length - 1] = t; } return out.map(t => [t, l === all[0]]); }); const w = Math.max(...lines.map(l => textWidth(l[0]))) + 8, h = lines.length * 10 + 6; x = clamp(x, 2, this.w - w - 2); y = clamp(y, 2, this.h - h - 2); this.fill(x, y, w, h, '#141418f4'); this.outline(x + 1, y + 1, w - 2, h - 2, C.DIM); lines.forEach(([l, main], i) => this.text(l, x + 4, y + 4 + 10 * i, main ? C.WHITE : '#a8a8a8')); }
  /** An item, or a fluid as a drop of it. */
  thing(id, x, y) { if (!id.startsWith('fluid:')) { this.icon(id, x, y); return; } const c = '#' + DATA.fluids[id.slice(6)].toString(16).padStart(6, '0'), rim = shade(c, -.55); for (const [r, X, w] of DROP) { this.fill(x + X, y + r, w, 1, rim); if (r > 3 && r < 13) this.fill(x + X + 1, y + r, w - 2, 1, c); } this.fill(x + 5, y + 8, 2, 3, shade(c, .4)); }
  clipped(s, x, y, w, c) { while (s && textWidth(s) > w) s = s.slice(0, -1); this.text(s, x, y, c); }
  /** Stands in for the game's own button, which the real screens use. */
  button(x, y, w, h, s, on) { this.fill(x, y, w, h, C.EDGE); const [a, b, c] = on ? ['#6f6e72', '#a5a4a8', '#4a494d'] : ['#2f2f31', '#3a3a3c', '#262628']; this.fill(x + 1, y + 1, w - 2, h - 2, a); this.fill(x + 1, y + 1, w - 2, 1, b); this.fill(x + 1, y + h - 3, w - 2, 2, c); const X = x + Math.floor((w - textWidth(s)) / 2), Y = y + Math.floor((h - 8) / 2); this.text(s, X + 1, Y + 1, on ? '#3e3e3e' : '#28282a'); this.text(s, X, Y, on ? C.WHITE : '#a0a0a0'); }
}

const itemName = id => (DATA.names?.[id]) ?? (s => s[0].toUpperCase() + s.slice(1))(id.replace(/_/g, ' '));
/** Canvas position of a pointer event, in GUI pixels. */
const guiPoint = (cv, e) => { const r = cv.getBoundingClientRect(); return [(e.clientX - r.left) * cv.gui.w / r.width, (e.clientY - r.top) * cv.gui.h / r.height]; };
const within = ([px, py], x, y, w, h) => px >= x && px < x + w && py >= y && py < y + h;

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

// ---- research (client/screen/LoomScreen.java)
const TECHS = DATA.techs;
const javaHash = s => { let h = 0; for (let i = 0; i < s.length; i++) h = (Math.imul(h, 31) + s.charCodeAt(i)) | 0; return Math.imul(h, 0x9E3779B1); };
/** A system has the rows from..to of the board to itself. */
const SYSTEMS = [['all', 'book', 0, 1e9], ['factory', 'cog', 0, 7], ['trains', 'rail', 8, 9], ['drones', 'feather', 10, 12], ['logic', 'comparator', 13, 14], ['gear', 'crossbow', 15, 18], ['heavy', 'blast_furnace', 19, 1e9]].map(([id, icon, from, to]) => ({ id, icon, name: DATA.titles['system.' + id] ?? id, has: t => t.y >= from && t.y <= to }));
const ZOOMS = [.25, .35, .5, .7, 1];
function loomScreen(cv, width, ui) {
  const g = new Gui(cv, 176, 240, 'Research screen: technologies as punch cards tied together with thread, with a button for each system'), byId = new Map(TECHS.map(t => [t.id, t])), done = new Set(), depth = t => t.needs.length ? 1 + Math.max(...t.needs.map(n => byId.has(n) ? depth(byId.get(n)) : 0)) : 0;
  const sorted = [...TECHS].sort((a, b) => depth(a) - depth(b) || a.y - b.y); sorted.filter(t => depth(t) < 3 || (depth(t) === 3 && t.y < 9)).forEach(t => { if (t.needs.every(n => done.has(n))) done.add(t.id); }); const ready = t => t.needs.every(n => done.has(n));
  let cur = sorted.find(t => t.id === 'red_and_green' && !done.has(t.id) && ready(t)) ?? sorted.find(t => !done.has(t.id) && ready(t)) ?? null, prog = .42, sel = cur ?? sorted[0], t0 = 0, cam = null, drag = null, goal = null, zoom = 1, sought = '', found = new Set(), note = null;
  let system, shown, ids, rows; const show = s => { system = s; ids = new Set(TECHS.filter(s.has).map(t => t.id)); for (const t of TECHS) if (s.has(t)) t.needs.forEach(n => ids.add(n)); shown = TECHS.filter(t => ids.has(t.id)); rows = new Map([...new Set(shown.map(t => t.y))].sort((a, b) => a - b).map((y, i) => [y, i])); };
  show(SYSTEMS[0]); const first = s => TECHS.find(t => s.has(t) && !done.has(t.id) && ready(t)) ?? TECHS.find(s.has);
  // the smallest window of the game is wider than a phone held upright; there the systems get a line of their own
  const slim = () => g.w < 300, size = () => { const W = clamp(width(), 176, 520); g.size(W, W < 300 ? 290 : 300); }, top = () => slim() ? 41 : 19, foot = () => slim() ? 81 : 71, field = () => [8, top(), g.w - 16, g.h - top() - foot()], tab = i => slim() ? [8 + 23 * i, 21, 22, 17] : [62 + 18 * i, 3, 17, 15], box = () => [g.w - 94, 3, 86, 14], btn = () => [g.w - 75, g.h - 25, 67, 18];
  const X = t => 12 + 60 * t.x, Y = t => 12 + 40 * rows.get(t.y), ground = document.createElement('canvas'); ground.width = ground.height = 16; ground.getContext('2d').putImageData(new ImageData(LAYERS[layer('mock_deep_tiles')].slice(), 16, 16), 0, 0);
  const held = (c, a, b, v) => b - a <= v ? (a + b - v) / 2 : clamp(c, a, b - v), hold = () => { const [, , w, h] = field(), xs = shown.map(X), ys = shown.map(Y); cam[0] = held(cam[0], Math.min(...xs) - 12, Math.max(...xs) + 56, w / zoom); cam[1] = held(cam[1], Math.min(...ys) - 12, Math.max(...ys) + 40, h / zoom); };
  const centre = t => { const [, , w, h] = field(); goal = [X(t) + 22 - w / zoom / 2, Y(t) + 14 - h / zoom / 2]; }, turnTo = s => { show(s); if (!s.has(sel)) sel = first(s); centre(sel); };
  ui.board = t => { if (t) { const s = SYSTEMS.slice(1).find(s => s.has(t)) ?? SYSTEMS[0]; show(s); sel = t; centre(t); } };
  ui.zoom(by => { const [, , w, h] = field(), to = ZOOMS[clamp(ZOOMS.indexOf(zoom) + by, 0, 4)]; cam[0] += w / 2 / zoom - w / 2 / to; cam[1] += h / 2 / zoom - h / 2 / to; zoom = to; goal = null; hold(); });
  ui.search(words => { sought = words; const want = words.trim().toLowerCase(); found = new Set(); if (!want) return; if (system !== SYSTEMS[0]) show(SYSTEMS[0]); for (const t of TECHS) if (t.name.toLowerCase().includes(want) || PICKS.some(r => r.tech === t.id && itemName(r.out).toLowerCase().includes(want))) found.add(t); if (found.size && !found.has(sel)) { sel = [...found][0]; centre(sel); } });
  const say = (s, x, y) => { note = { s, x, y, t: 1.6 }; };
  const at = ([x, y]) => { const f = field(); if (!within([x, y], ...f)) return null; const bx = (x - f[0]) / zoom + cam[0], by = (y - f[1]) / zoom + cam[1]; return shown.find(t => within([bx, by], X(t) - 2, Y(t) - 2, 48, 32)) ?? null; };
  cv.addEventListener('pointerdown', e => { const p = guiPoint(cv, e); drag = { p, c: [...cam], moved: 0, id: e.pointerId, on: within(p, ...field()) }; if (drag.on) goal = null; });
  cv.addEventListener('pointermove', e => { const p = guiPoint(cv, e); if (!drag) { const i = SYSTEMS.findIndex((_, i) => within(p, ...tab(i))); if (i >= 0 && e.pointerType === 'mouse') say(SYSTEMS[i].name, p[0] + 6, p[1] + 10); return; } if (drag.id !== e.pointerId || !drag.on) return; drag.moved = Math.max(drag.moved, Math.hypot(p[0] - drag.p[0], p[1] - drag.p[1])); if (drag.moved < 3) return; cv.setPointerCapture(e.pointerId); cam[0] = drag.c[0] - (p[0] - drag.p[0]) / zoom; if (e.pointerType === 'mouse') cam[1] = drag.c[1] - (p[1] - drag.p[1]) / zoom; hold(); });
  const up = () => { drag = null; }; cv.addEventListener('pointercancel', up);
  cv.addEventListener('pointerup', e => { const p = guiPoint(cv, e); if (drag && drag.moved < 4) {
    const i = SYSTEMS.findIndex((_, i) => { const [x, y, w, h] = tab(i); return within(p, x, y - 3, w + 1, h + 6); }), t = at(p);
    if (i >= 0) { turnTo(SYSTEMS[i]); sought = ''; found.clear(); ui.clear(); say(SYSTEMS[i].name, tab(i)[0], top() + 4); } else if (within(p, ...box())) ui.type(); else if (within(p, ...btn())) { if (!done.has(sel.id) && ready(sel) && cur !== sel) { cur = sel; prog = 0; } } else if (t) { sel = t; centre(t); }
  } up(); });
  const card = t => {
    const x = X(t), y = Y(t), d = done.has(t.id), w = cur === t, r = !d && !w && ready(t), open = d || w || r, p = d ? 1 : w ? prog : 0; g.outline(x - 1, y - 1, 46, 30, t === sel ? C.WHITE : C.THREAD_EDGE); if (t === sel) g.outline(x - 2, y - 2, 48, 32, C.WHITE);
    g.raised(x, y, 44, 28, plateOf(d ? 'COPPER' : open ? 'PLATE' : 'DIM')); if (w) { const lit = clamp(Math.round(44 * p), 2, 42); g.raised(x, y, lit, 28, plateOf('COPPER')); g.fill(x + lit - 1, y + 1, 1, 26, Math.floor(t0 * 2) % 2 ? C.FIRE : C.FIRE_CORE); }
    if (zoom >= .45) { g.sunken(x + 4, y + 5, 18, 18, open ? C.SLOT : C.DIM_DARK); const h = javaHash(t.id); if (open) for (let c = 0; c < 6; c++) for (let q = 0; q < 5; q++) { if (!((h >>> (c * 5 + q)) & 1)) continue; const hx = x + 25 + c * 3, hy = y + 5 + q * 4; if (p >= (c + 1) / 6) g.fill(hx, hy, 2, 3, C.WELL); else g.fill(hx, hy + 1, 2, 1, C.PLATE_DARK); } g.icon(t.icon, x + 5, y + 6); }
    else { const p = ITEM_PIC.get(t.icon); if (p) g.g.drawImage(p, x + 9, y + 1, 26, 26); }
    if (found.size && !found.has(t)) g.fill(x, y, 44, 28, '#202024b0'); else if (!open) { if (zoom < .45) g.fill(x, y, 44, 28, C.DIM_VEIL); else g.fill(x + 5, y + 6, 16, 16, C.DIM_VEIL); }
  };
  const run = (x, y, w, h, c) => { g.fill(x - 1, y - 1, w + 2, h + 2, C.THREAD_EDGE); g.fill(x, y, w, h, c); };
  return dt => {
    size(); t0 += dt; if (!cam) { zoom = slim() ? .7 : .7; centre(sel); cam = goal; goal = null; } if (goal) { const k = calm ? 1 : 1 - Math.pow(.004, dt || .05); cam[0] += (goal[0] - cam[0]) * k; cam[1] += (goal[1] - cam[1]) * k; if (Math.hypot(goal[0] - cam[0], goal[1] - cam[1]) < .3) goal = null; } hold();
    if (cur) { prog += dt * .03; if (prog >= 1) { done.add(cur.id); cur = null; prog = 0; } }
    const W = g.w, H = g.h, [fx, fy, fw, fh] = field(), gx = g.g, cx = zoom === 1 ? Math.floor(cam[0]) : cam[0], cy = zoom === 1 ? Math.floor(cam[1]) : cam[1]; g.panel(DATA.titles.loom ?? 'Research');
    SYSTEMS.forEach((s, i) => { const [x, y, w, h] = tab(i); g.raised(x, y, w, h, plateOf(s === system ? 'COPPER' : 'PLATE')); const p = ITEM_PIC.get(s.icon); if (p) gx.drawImage(p, x + (w - 12) / 2, y + (h - 12) / 2, 12, 12); }); g.field(...box(), sought, DATA.titles.search ?? 'Search', sought.trim() && !found.size ? '#ff6060' : undefined);
    g.sunken(fx - 1, fy - 1, fw + 2, fh + 2, C.WELL); gx.save(); gx.beginPath(); gx.rect(fx, fy, fw, fh); gx.clip(); const mx = Math.floor(cx * zoom), my = Math.floor(cy * zoom); for (let x = -((mx % 16 + 16) % 16); x < fw; x += 16) for (let y = -((my % 16 + 16) % 16); y < fh; y += 16) gx.drawImage(ground, fx + x, fy + y); g.fill(fx, fy, fw, fh, '#00000078');
    gx.translate(fx, fy); gx.scale(zoom, zoom); gx.translate(-cx, -cy); const col = [C.DIM_LIGHT, C.PLATE_LIGHT, C.COPPER];
    const T = shown.flatMap(t => t.needs.filter(n => ids.has(n)).map(n => { const a = byId.get(n), bx = X(t); return { x0: X(a) + 44, x1: bx, mid: bx - 5 - 3 * (t.y % 4), y0: Y(a) + 13, y1: Y(t) + 13, k: done.has(t.id) ? 2 : done.has(a.id) ? 1 : 0 }; }));
    for (let pass = 0; pass < 6; pass++) for (const t of T) { if (t.k !== pass % 3) continue; const c = col[t.k]; if (pass < 3) { run(t.x0, t.y0, t.mid + 2 - t.x0, 2, c); run(t.mid, t.y1, t.x1 - t.mid, 2, c); } else if (t.y0 !== t.y1) { run(t.mid, Math.min(t.y0, t.y1), 2, Math.abs(t.y1 - t.y0) + 2, c); g.fill(t.mid - 1, t.y0, 1, 2, c); g.fill(t.mid + 2, t.y1, 1, 2, c); } }
    for (const t of shown) { const x = X(t), y = Y(t); if (x + 48 > cx && x - 4 < cx + fw / zoom && y + 32 > cy && y - 4 < cy + fh / zoom) card(t); } gx.restore();
    const F = H - foot(); g.text(sel.name, 8, F + 11, C.LABEL); if (cur) g.right(`${cur === sel || slim() ? '' : cur.name + ' '}${Math.floor(prog * 100)}%`, W - 8, F + 11, C.ALERT); g.wrap(sel.blurb, 8, F + 23, W - 16, C.SOFT, slim() ? 3 : 2); let n = 0; for (const [id, k] of Object.entries(sel.cards)) { if (8 + 18 * n + 16 > W - 105) break; g.stack(8 + 18 * n, H - 24, id, k); n++; } g.text('x ' + sel.units, 12 + 18 * n, H - 20, C.LABEL);
    const d = done.has(sel.id), w = cur === sel, r = ready(sel); g.button(W - 75, H - 25, 67, 18, d ? 'Done' : w ? 'Working' : r ? 'Start' : 'Locked', !d && !w && r);
    if (note) { note.t -= dt; if (note.t > 0 || calm) g.note([note.s], note.x, note.y); else note = null; }
  };
}

// ---- ember reactor (client/heat/ReactorPanel.java, with the rules of core/heat/Reactor.java run eight times as fast)
const GREEN = '#6fb093', GREEN_DARK = '#2f5446', RED = '#c23a2c';
function reactorScreen(cv) {
  const g = new Gui(cv, 176, 200, 'Ember reactor screen: a heat glass with a green band, cells in, ash out, how well it is in tune, and a drive in five steps');
  const HEAT = [0, 180, 400, 680, 1020, 1440], CELL = [1250000, 1250000, 1200000, 1120000, 1000000, 850000], lerp = (a, v) => a[Math.floor(v)] + ((a[Math.ceil(v)] ?? 0) - a[Math.floor(v)]) * (v % 1);
  let drive = 3, level = 3, temp = 648, song = .58, left = .62, cells = 6, ash = 2, mending = 0, cracked = false, t0 = 0, frames = 1;
  const yOf = t => 95 - Math.round(74 * clamp(t / 1150, 0, 1)), stepAt = p => within(p, 92, 80, 60, 22) ? 1 + Math.floor((p[0] - 92) / 12) : 0, set = d => { d = clamp(d, 0, 5); if (d !== drive) { drive = d; song = Math.max(0, song - .25); } };
  cv.addEventListener('click', e => { const p = guiPoint(cv, e); if (within(p, 72, 80, 20, 22)) set(drive - 1); else if (within(p, 152, 80, 22, 22)) set(drive + 1); else if (stepAt(p)) set(stepAt(p)); });
  const tick = () => {
    if (cracked) { temp += (temp > 300 ? -1.1 : 0); if (temp <= 300) { if (++mending >= 300) { cracked = false; mending = 0; drive = 3; level = 0; left = 1; frames = 1; } } return; }
    level = level < drive ? Math.min(drive, level + .02) : Math.max(drive, level - .25); const heat = lerp(HEAT, level); temp += (heat - .06 * (temp - 20) - Math.min(1180, Math.max(0, temp - 260) * 1.62)) / 900;
    song = clamp(song + (level > .5 && temp >= 560 && temp <= 760 ? 1 / 2400 : -1 / 300), 0, 1); left -= heat / (lerp(CELL, level) * (1 + .35 * song)); if (left <= 0) { left = 1; ash = ash % 16 + 1; cells = cells > 1 ? cells - 1 : 8; }
    if (temp >= 1150) { cracked = true; mending = 0; song = level = 0; temp = 1149; }
  };
  return dt => {
    t0 += dt; for (let n = Math.round(dt * 160); n > 0; n--) tick(); const top = yOf(temp), low = yOf(560), high = yOf(760), alarm = yOf(900), hot = temp >= 900, tuned = temp >= 560 && temp <= 760, blink = Math.floor(t0 * 3.3) % 2 === 0, heat = Math.round(cracked ? 0 : lerp(HEAT, level));
    g.panel(itemName('ember_reactor')); g.sunken(8, 20, 14, 76, C.WELL); g.fill(9, high, 12, low - high + 1, GREEN_DARK); g.fill(9, 21, 12, alarm - 20, '#4a2320'); const c = hot ? RED : tuned ? GREEN : C.FIRE, from = clamp(top, 21, 95), h = 95 - from; g.fill(9, from, 12, h, c); g.fill(9, from, 1, h, shade(c, .35)); g.fill(20, from, 1, h, shade(c, -.35)); for (let i = 89; i > 20; i -= 6) g.fill(9, i, 12, 1, '#00000040');
    g.fill(9, alarm, 12, 1, RED); g.fill(23, high, 2, low - high + 1, GREEN); g.fill(23, high, 4, 1, GREEN); g.fill(23, low, 4, 1, GREEN); g.fill(23, alarm, 4, 1, RED); if (cracked) for (let i = 0; i < 24; i++) g.fill(13 + Math.abs(i % 8 - 4), 23 + 3 * i, 2, 3, C.EDGE); if (hot && blink) g.outline(7, 19, 16, 78, RED);
    const says = clamp(top - 4, 20, 76); g.text(Math.round(temp) + '°', 28, says, hot ? RED : C.LABEL); if (hot) g.icon('bell_cast', 32 + (blink ? 1 : -1), says + 10);
    g.slot(74, 28, cracked ? null : 'ember_cell', cells); g.arrow(94, 36, 24, cracked ? 0 : 1 - left); g.sunken(122, 23, 26, 26, C.SLOT); g.stack(127, 28, song > .7 ? 'glowing_cell' : 'spent_cell', ash); g.slot(152, 28, cracked && temp <= 300 ? null : 'frame', frames); if (cracked && blink) g.outline(151, 27, 18, 18, C.COPPER);
    g.block(74, 54, 44, 'In tune', Math.floor(song * 100) + '%', song, GREEN); g.block(125, 54, 44, 'Makes', String(heat), heat / 1440, C.FIRE);
    g.right('Drive', 71, 87, C.SOFT); g.button(74, 84, 16, 14, '-', drive > 0); g.button(153, 84, 16, 14, '+', drive < 5); for (let i = 0; i < 5; i++) { const x = 92 + 12 * i, on = i < drive; g.raised(x, 84, 11, 14, plateOf(on ? cracked ? 'DIM' : 'COPPER' : 'PLATE')); g.text(String(i + 1), x + 3, 87, on ? C.WHITE : C.LABEL); }
    const [s, bad] = cracked ? temp > 300 ? [`Cracked. Still ${Math.round(temp)} degrees`, 1] : [`Mending: ${Math.floor(mending / 3)}%`, 0] : !drive ? ['Too cool to be in tune', 1] : temp < 560 ? ['Too cool to be in tune', 1] : temp > 760 ? ['Too hot to be in tune', 1] : song >= 1 ? ['In tune', 0] : ['Getting in tune', 0]; g.text(s, 8, 101, bad ? C.ALERT : C.LABEL);
    g.inventory(200, { '0,0': ['ember_cell', 24], '0,1': ['frame', 3], '1,4': ['steel_ingot', 41], 'h,0': ['spanner', 1], 'h,2': ['tuning_fork', 1], 'h,5': ['iron_swift_plate', 2] });
  };
}

// ---- a train's route (client/rail/TrainScreen.java)
const RULES = ['until full', 'until empty', 'for', 'until quiet', 'on signal'];
function trainScreen(cv) {
  const g = new Gui(cv, 248, 234, 'Train screen: its name, a list of stops with when to leave each, its fuel and how full it is'), names = ['Ember Pit', 'Hill Mine', 'Night Yard', 'Works'];
  let stops = [{ at: 'Hill Mine', rule: 0, s: 0 }, { at: 'Works', rule: 1, s: 0 }, { at: 'Night Yard', rule: 2, s: 20 }], now = 0, go = true, t = 0, here = true, cargo = .34, heat = .8, coal = 23, open = -1, note = null;
  const timed = s => s.rule === 2 || s.rule === 3, next = () => { now = stops.length ? (now + 1) % stops.length : 0; here = false; t = 0; };
  cv.addEventListener('click', e => { const p = guiPoint(cv, e), list = 24 + open * 20 + 18; if (open >= 0) { const r = Math.floor((p[1] - list - 2) / 12); if (p[0] >= 26 && p[0] < 138 && names[r]) stops[open].at = names[r]; open = -1; return; } note = null;
    if (within(p, 178, 2, 62, 20)) { go = !go; return; } if (within(p, 8, 124, 84, 18) && stops.length < 5) { stops.push({ at: names.find(n => stops.every(s => s.at !== n)) ?? names[0], rule: 3, s: 5 }); open = stops.length - 1; return; }
    const r = Math.floor((p[1] - 24) / 20), s = stops[r]; if (p[1] < 24 || !s) return; const x = p[0], by = w => { if (timed(s)) s.s = clamp(s.s + w, 1, 3600); else s.s = clamp(s.s + w, 0, 3600); };
    if (x < 25) { now = r; here = false; t = 0; } else if (x < 109) open = r; else if (x < 169) { s.rule = (s.rule + 1) % 5; s.s = s.rule === 2 ? 20 : s.rule === 3 ? 5 : 0; note = [['Leaves when every car is full', 'Leaves when every car is empty', `Leaves after ${s.s} seconds`, `Leaves when nothing went in or out for ${s.s} seconds`, 'Leaves when its post gets redstone'][s.rule], 110, 24 + r * 20 + 20, 2.4]; }
    else if (x < 182) by(-5); else if (x >= 207 && x < 220) by(5); else if (x >= 220 && x < 231) { if (r) { stops.splice(r - 1, 0, ...stops.splice(r, 1)); now = now === r ? r - 1 : now === r - 1 ? r : now; } } else if (x >= 231) { stops.splice(r, 1); if (now >= stops.length) now = 0; } });
  return dt => {
    const s = stops[now]; if (go && s) { t += dt; heat -= dt / 60; if (heat <= 0) { heat = 1; coal = coal > 1 ? coal - 1 : 32; } if (!here) { if (t > 4) { here = true; t = 0; } } else { if (s.rule === 0) cargo = Math.min(1, cargo + dt * .13); if (s.rule === 1) cargo = Math.max(0, cargo - dt * .16); if (s.rule === 0 ? cargo >= 1 : s.rule === 1 ? cargo <= 0 : t > (s.rule === 2 ? Math.min(6, s.s) : 4)) next(); } }
    g.panel(''); g.field(8, 5, 150, 14, 'Ore Hauler', ''); g.button(178, 4, 62, 16, go ? 'Stop' : 'Go', go || stops.length);
    for (let r = 0; r < 5; r++) { const y = 24 + r * 20, s = stops[r]; if (!s) { g.sunken(8, y, 233, 18, C.PLATE); continue; } g.button(8, y, 16, 18, r === now ? '>' : String(r + 1), r !== now || !go); g.button(26, y, 82, 18, s.at, true); g.button(110, y, 58, 18, RULES[s.rule], true); const n = timed(s) ? s.s + 's' : s.s ? `<${s.s}s` : '-'; g.button(170, y, 11, 18, '-', timed(s) || s.s > 0); g.sunken(181, y, 27, 18, C.PLATE); g.text(n, 195 - textWidth(n) / 2, y + 5, C.LABEL); g.button(208, y, 11, 18, '+', true); g.button(220, y, 10, 18, '^', r > 0); g.button(231, y, 10, 18, 'x', true); }
    if (!stops.length) g.text('Add the stations it should go to, in order', 14, 29, C.SOFT); g.button(8, 124, 84, 16, 'Add a stop', stops.length < 5); g.clipped(!stops.length ? 'Has no route yet' : !go ? 'Parked' : here ? 'At the station' : `On the way to ${stops[now].at}`, 96, 128, 146, stops.length ? C.LABEL : C.ALERT);
    g.text('Fuel', 182, 150, C.LABEL); g.flame(222, 147, heat); g.slot(182, 162, 'coal', coal); g.slot(200, 162); g.slot(218, 162); g.text('Cars: 3', 182, 184, C.SOFT); g.text(`Cargo: ${Math.round(cargo * 100)}%`, 182, 195, C.SOFT); g.inventory(233, { '0,0': ['raw_iron', 64], '0,1': ['raw_iron', 17], '1,0': ['coal', 48], '2,8': ['rail', 64], 'h,0': ['spanner', 1], 'h,2': ['rail_signal', 12], 'h,3': ['station_post', 2], 'h,6': ['cargo_car', 1] });
    if (open >= 0) { const y = 24 + open * 20 + 18, h = names.length * 12 + 4; g.fill(26, y, 112, h, C.EDGE); g.fill(27, y + 1, 110, h - 2, C.STONE); names.forEach((n, i) => { const on = stops[open]?.at === n; if (on) g.fill(27, y + 2 + i * 12, 110, 12, C.COPPER); g.text(n, 30, y + 4 + i * 12, on ? C.WHITE : C.LABEL); }); }
    if (note) { note[3] -= dt; if (note[3] > 0) g.note([note[0]], note[1], note[2]); else note = null; }
  };
}

// ---- how it's made (client/screen/HandbookScreen.java, filled from core/Ways.java)
const FOUND = { GROUND: 'Lies in patches at the surface. Put a drill on it: it can\'t be made or carried.', FAR_GROUND: 'Lies at the surface far from where the world begins. Only an ore drill with acid gets anything out of it.', WELL: 'Wells up at the surface here and there. It never runs dry.', NEST: 'Skarn grow it, away from where the world begins. Break it for shards.', SKARN: 'Skarn leave it behind when they fall, and broken nests give a lot.', BELL: 'Ringing the Great Bell also gives some.', CREATIVE: 'For creative mode only.' };
const ROLE = { AMMO: 'Ammunition for', RESEARCH: 'Research: eaten by', CASTING: '60 of them go into', PLATE: 'Fits into', PLUG: 'Fits into armour (the plug-in key opens it)', MENDS: 'Mends', HOME: 'Lives in', FEEDS: 'Used up by' };
const WAY_NOTE = { ON_TOP: 'Put it on top', AT_WATER: 'On or beside water', BURNS_FUEL: 'Burns fuel, such as coal', NEEDS_HEAT: 'With heat pipes from a reactor', IN_TUNE: 'If the reactor was in tune most of the time', OUT_OF_TUNE: 'If the reactor was not in tune' };
const SHELF = [['Belts, arms, pipes and power poles', /_belt$|_dive$|_divider$|_arm$|^pipe|^line_post$|^pylon$|^tin_hopper$/], ['Trains', /^(engine|cargo_car|tank_car|gun_car|station_post|rail_signal|chain_signal|high_speed_rail)$/], ['Drones and plans', /drone|_tag$|^plan|_marker$/], ['Signals and numbers', /_cable$|^(sensor|comparer|calculator|constant_board|ledger_board)/],
  ['Weapons, armour plug-ins and vehicles', /^plug_|rifle|_gun$|launcher|lance|_shell$|_flask$|_charge$|repair_kit|swivel|^(buggy|crawler|walker|flame_turret|listening_post)$/], ['Heavy industry', /plate$|^drum|_cell$|ember|fuel_brick|^(heat_|turbine|tuning_mast|pump$)/], ['The land, Skarn and turrets', /^lode_|^seep$|^geode|skarn|spire|turret$/], ['Machines', null], ['Tools, parts and punch cards', /./], ['Fluids', /^fluid:/]];
const shelfOf = id => id.startsWith('fluid:') ? 9 : DATA.specs[id] && !/heat_|turbine|tuning_mast|^pump$|ember/.test(id) || id === 'tank' ? 7 : SHELF.findIndex(s => s[1]?.test(id));
const seconds = t => t / 20 >= 9.95 ? Math.round(t / 20) + ' s' : (t / 20).toFixed(1) + ' s', plainly = n => n === Math.round(n) ? String(n) : n < .1 ? n.toFixed(2) : (Math.round(n * 10 + 1e-6) / 10).toFixed(1);
const noiseOf = d => d <= 0 ? 'silent' : `${plainly(d)}, ${d < .2 ? 'quiet' : d < .6 ? 'can be heard' : d < 1.2 ? 'loud' : 'very loud'}`;
const BACK_SIGN = [0b000010000, 0b000110000, 0b001110000, 0b011111111, 0b111111111, 0b011111111, 0b001110000, 0b000110000, 0b000010000];
function handbookScreen(cv, width, ui, hands = null, first = 'relay') {
  const g = new Gui(cv, 196, 300, 'How it\'s made: a page for every item, with how to get it and what it is for'), past = []; let id = first, scroll = 0, rows = [], length = 0, sought = '', links = [], foot = [], wide = 0, hover = null, note = null, drag = null;
  const FY = 21, fw = () => g.w - 22, fh = () => g.h - FY - 8 - (hands?.queue.length ? 22 : 0), most = () => Math.max(0, length - fh()), known = t => !t || (TECHS.find(q => q.id === t)?.x ?? 9) < 4;
  const row = (h, draw) => { rows.push([h, draw]); length += h; }, heading = s => row(18, y => { g.clipped(s, 8, y + 6, fw(), C.LABEL); g.fill(8, y + 15, fw(), 1, C.SLOT); g.fill(8, y + 16, fw(), 1, C.STONE_LIGHT); });
  const split = (s, w) => { const out = ['']; for (const word of (s ?? '').split(' ')) { const t = out.at(-1) ? out.at(-1) + ' ' + word : word; if (textWidth(t) > w && out.at(-1)) out.push(word); else out[out.length - 1] = t; } return out; }, words = (s, c = C.SOFT) => split(s, fw()).forEach(l => row(10, y => g.text(l, 8, y + 1, c)));
  const picture = (id, n, x, y, says = itemName(id)) => { g.thing(id, x, y); if (n > 1) { const s = String(n), X = x + 16 - textWidth(s); g.text(s, X + 1, y + 10, '#3e3e3e'); g.text(s, X, y + 9, C.WHITE); } links.push([x - 1, y - 1, 18, 18, id, says]); }, slot = (id, n, x, y, says) => { g.sunken(x, y, 18, 18, C.SLOT); picture(id, n, x + 1, y + 1, says); };
  const way = w => { const tech = TECHS.find(t => t.id === w.tech), more = WAY_NOTE[w.note]; row(22 + 10 * (!!tech + !!more), y => {
    let x = 8; const room = Math.max(1, Math.floor((fw() - 25 - 18 * (w.in.length + w.fin.length + w.out.length + w.fout.length)) / 18)); for (const [m, t] of w.by.slice(-room)) { /* in a narrow book only the best of the machines */ g.raised(x, y + 1, 18, 18, plateOf('PLATE')); picture(m, 0, x + 1, y + 2, t > 0 ? `${itemName(m)}: ${seconds(t)}` : itemName(m)); x += 18; } x += 6; for (const [i, n] of [...w.in, ...w.fin]) { slot(i, n, x, y + 1, n ? `${n} ${itemName(i)}` : itemName(i)); x += 18; }
    const ax = x + 2, ay = y + 10; for (let i = 0; i < 6; i++) g.fill(ax + i, ay - 2, 1, 5, C.SLOT); for (let i = 0; i < 4; i++) g.fill(ax + 6 + 2 * i, ay - 7 + 2 * i, 2, 14 - 4 * i, C.SLOT); x += 19; for (const [i, n] of [...w.out, ...w.fout]) { slot(i, n, x, y + 1, `${n} ${itemName(i)}`); x += 18; }
    const time = w.by.find(m => m[1] > 0)?.[1], s = time ? seconds(time) : '', tx = 8 + fw() - textWidth(s); if (s && tx > x) g.text(s, tx, y + 6, C.SOFT); let l = y + 21; if (more) { g.clipped(more, 10, l, fw() - 2, C.SOFT); l += 10; }
    if (tech) { const d = known(tech.id), s = d ? `Research: ${tech.name}, done` : `Needs research: ${tech.name}`; g.clipped(s, 10, l, fw() - 2, d ? C.SOFT : C.ALERT); links.push([10, l - 1, textWidth(s), 10, { tech }, 'To the research board']); } }); };
  const users = (s, by) => { words(s); const n = Math.floor(fw() / 18); for (let i = 0; i < by.length; i += n) row(20, y => by.slice(i, i + n).forEach((b, k) => slot(b, 0, 8 + 18 * k, y))); };
  const facts = l => { const n = fw() > 220 ? 2 : 1, col = fw() / n; for (let i = 0; i < l.length; i += n) row(10, y => l.slice(i, i + n).forEach(([a, b], k) => { const x = 8 + k * col; g.text(a, x, y + 1, C.SOFT); g.clipped(b, x + textWidth(a) + 5, y + 1, col - textWidth(a) - 9, C.LABEL); })); };
  const factsOf = id => { const s = DATA.specs[id], a = DATA.arms[id]; if (a) return [['Power', a[2] ? `uses ${plainly(a[2])}` : 'none, burns fuel'], ['Noise', noiseOf(a[3] / a[0])], ['Speed', `swings in ${seconds(a[0])}`], ['Takes', `${a[4]} at a swing`], ['Reaches', a[1] > 1 ? `${a[1]} blocks` : '1 block']]; if (!s) return null;
    const pace = { DRILL: () => `one in ${seconds(70 / s.speed)}`, CRAFT: () => Math.round(s.speed * 100) + '%', PUMP: () => `${plainly(s.speed * 20)}/s`, ENGINE: () => `${plainly(s.speed * 20)} steam/s` }, p = pace[{ CHEM: 'CRAFT', REFINE: 'CRAFT', SMELT: 'CRAFT', SEEP: 'PUMP', BOIL: 'PUMP', MOVE: 'PUMP', EXCHANGE: 'PUMP', TURBINE: 'ENGINE' }[s.cat] ?? s.cat];
    return [['Power', s.use ? `uses ${plainly(s.use)}` : s.make ? `makes ${plainly(s.make)}` : s.store ? `stores ${plainly(s.store)}` : s.fuel ? 'none, burns fuel' : 'needs none'], ['Noise', s.cat === 'REACTOR' ? 'by its drive' : noiseOf(s.din)], ...(p ? [['Speed', p()]] : []), ['Size', `${s.wide} x ${s.wide}, ${s.high} high`], ...(s.tank ? [['Holds', `${s.tank} each`]] : [])]; };
  const page = () => {
    const tip = split(DATA.tips[id] ?? (DATA.things[id]?.ours ? DATA.look[id] : ''), fw() - 44); row(Math.max(40, 14 + 10 * tip.length), y => { g.sunken(8, y, 36, 36, C.SLOT); g.g.save(); g.g.translate(10, y + 2); g.g.scale(2, 2); g.thing(id, 0, 0); g.g.restore(); g.clipped(itemName(id), 50, y + 2, fw() - 44, C.LABEL); tip.forEach((l, i) => g.text(l, 50, y + 14 + 10 * i, C.SOFT)); });
    const f = factsOf(id); if (f) facts(f); heading('How to get it'); let n = rows.length; if (hands && DEED.has(id)) { const it = id; row(learned(DEED.get(id).tech) ? 40 : 21, y => hands.strip(g, it, y, fw(), links)); n = rows.length; } const T = DATA.things[id] ?? { uses: [] }; if (T.from) words(FOUND[T.from]); DATA.ways.filter(w => [...w.out, ...w.fout].some(o => o[0] === id)).forEach(way); if (n === rows.length) words(T.ours ? 'Nothing in the factory makes it.' : 'Minecraft\'s own. Found in the world, or made by its own recipes.');
    heading('What it is for'); n = rows.length; T.uses.forEach(([r, by]) => users(ROLE[r], by)); DATA.ways.filter(w => [...w.in, ...w.fin].some(o => o[0] === id)).sort((a, b) => known(b.tech) - known(a.tech)).forEach(way); if (n === rows.length) words(DATA.specs[id] || DATA.arms[id] || model(id)?.missing === undefined ? 'To be placed and used. No recipe asks for it.' : 'No recipe asks for it.'); };
  const list = () => { const want = sought.trim().toLowerCase(), all = Object.keys(DATA.things).filter(i => want ? itemName(i).toLowerCase().includes(want) || (DATA.tips[i] ?? '').toLowerCase().includes(want) : DATA.things[i].ours || i.startsWith('fluid:')), cols = Math.max(1, Math.floor(fw() / 130)), cw = fw() / cols;
    const put = (name, l) => { if (!l.length) return; heading(name); for (let i = 0; i < l.length; i += cols) row(20, y => l.slice(i, i + cols).forEach((q, k) => { const x = 8 + k * cw; slot(q, 0, x, y + 1); g.clipped(itemName(q), x + 22, y + 6, cw - 24, C.LABEL); links.push([x + 18, y, cw - 18, 20, q, itemName(q)]); })); };
    SHELF.forEach(([name], k) => put(name, all.filter(i => (DATA.things[i].ours || i.startsWith('fluid:')) && shelfOf(i) === k).sort((a, b) => itemName(a).localeCompare(itemName(b))))); put('Minecraft\'s own', all.filter(i => !DATA.things[i].ours && !i.startsWith('fluid:'))); if (!rows.length) words('Nothing is called that.'); };
  const fill = () => { rows = []; length = 0; if (id) page(); else list(); row(4, () => {}); scroll = clamp(scroll, 0, most()); wide = g.w; }, go = to => { if (to === id) return; past.push([id, scroll, sought]); id = to; scroll = 0; sought = ''; ui.clear(); fill(); };
  ui.search(words => { if (id) { past.push([id, scroll, '']); id = null; } sought = words; scroll = 0; fill(); }); ui.scroll(by => { scroll = clamp(scroll + by * (fh() - 30), 0, most()); });
  const press = p => { if (p[1] < 19 && p[0] < 64) { const k = Math.floor((p[0] - 7) / 18); if (k === 0 && past.length) { [id, scroll, sought] = past.pop(); ui.clear(sought); const s = scroll; fill(); scroll = clamp(s, 0, most()); } else if (k === 1) go(null); else if (k === 2) ui.board(null); return; } if (within(p, g.w - 96, 0, 92, 19)) { ui.type(); return; } const q = hands?.queue.length && p[1] > FY + fh() ? foot.find(l => within(p, ...l.slice(0, 4))) : null; if (q) { q[4].run(); return; } if (p[1] < FY || p[1] > FY + fh()) return; const l = links.findLast(l => within(p, ...l.slice(0, 4))); if (l) l[4].run ? l[4].run() : l[4].tech ? ui.board(l[4].tech) : go(l[4]); };
  cv.addEventListener('click', e => press(guiPoint(cv, e))); cv.addEventListener('pointermove', e => { if (e.pointerType === 'mouse') hover = guiPoint(cv, e); }); cv.addEventListener('pointerleave', () => { hover = null; });
  ui.open?.(to => go(to));
  return () => {
    g.size(clamp(width(), 176, 380), g.h); if (wide !== g.w) fill(); links = []; g.panel(''); if (g.w > 220) g.clipped(DATA.titles.page ?? 'How it\'s made', 66, 7, g.w - 166, C.LABEL);
    [0, 1, 2].forEach(k => { const x = 8 + 18 * k; g.raised(x, 3, 17, 15, plateOf(k === 1 && !id ? 'COPPER' : 'PLATE')); if (k) g.g.drawImage(ITEM_PIC.get(k === 1 ? 'book' : 'reckoner'), x + 2.5, 4.5, 12, 12); else BACK_SIGN.forEach((b, r) => { for (let i = 0; i < 9; i++) if (b >> 8 - i & 1) g.fill(x + 4 + i, 6 + r, 1, 1, C.LABEL); }); }); g.field(g.w - 94, 3, 86, 14, sought, DATA.titles.search ?? 'Search');
    g.g.save(); g.g.beginPath(); g.g.rect(8, FY, g.w - 16, fh()); g.g.clip(); let y = FY - Math.floor(scroll); for (const [h, draw] of rows) { if (y + h > FY && y < FY + fh()) draw(y); y += h; } g.g.restore();
    if (hands) { foot = []; hands.foot(g, foot); }
    if (most()) { const bar = Math.max(12, fh() * fh() / length); g.fill(g.w - 11, FY, 4, fh(), C.STONE_DARK); g.raised(g.w - 11, FY + Math.floor((fh() - bar) * scroll / most()), 4, Math.floor(bar), [C.PLATE, C.STONE_LIGHT, C.PLATE_DARK]); }
    if (hover) { const l = links.findLast(l => within(hover, ...l.slice(0, 4)) && hover[1] > FY); if (l) g.note([l[5]], hover[0] + 8, hover[1] - 6); }
  };
}

// ---- drones (client/drone/TowerScreen.java and WishScreen.java): what they cost is said where one chooses them
function towerScreen(cv) {
  const g = new Gui(cv, 176, 206, 'Drone Tower screen: its drones, power and pads, what the drones take now and what each item costs'); let t = 0, note = null; const pads = [.2, .55, .8, 1.5];
  const habit = ['Cobblestone: 480 a minute by drone, 96 power.', 'A belt would do it for nothing.'];
  cv.addEventListener('click', e => { const p = guiPoint(cv, e); note = within(p, 4, 81, 168, 14) ? [habit, 8, 96, 4] : within(p, 4, 95, 168, 24) ? [['Every block flown costs power', 'More with a load, nothing at rest but a sip', 'Belts carry for nothing, trains for a little coal'], 8, 118, 4] : within(p, 120, 36, 50, 18) ? [[`${pads.filter(v => v < 1).length} drones charging`, '0 waiting for a pad'], 90, 52, 3] : within(p, 126, 4, 42, 30) ? [['Pads draw 45 power each', 'An empty battery is full again in 9 seconds'], 20, 40, 3] : null; });
  return dt => {
    t += dt; for (let i = 0; i < 4; i++) { pads[i] += dt / 9; if (pads[i] > 1.35 + i * .2) pads[i] = .25; } const busy = pads.filter(v => v < 1).length, rest = [3 - Math.min(2, busy), 2], fly = [5 + Math.min(2, busy), 4];
    g.panel(itemName('drone_tower')); for (let i = 0; i < 12; i++) g.slot(8 + 18 * (i % 6), 20 + 18 * Math.floor(i / 6), i < rest[0] ? 'carrier_drone' : i >= 6 && i < 6 + rest[1] ? 'builder_drone' : null);
    g.block(126, 7, 42, 'Power', '92%', .92); pads.forEach((v, i) => { g.sunken(126 + i * 11, 40, 9, 9, C.WELL); if (v < 1) g.fill(127 + i * 11, 41, 7, 7, C.FIRE_CORE); });
    ['carrier_drone', 'builder_drone'].forEach((id, i) => { g.icon(id, 8 + 54 * i, 60); g.text(`${rest[i]} / ${rest[i] + fly[i]}`, 28 + 54 * i, 64, C.LABEL); }); g.fill(8, 79, 160, 1, C.SLOT); g.fill(8, 80, 160, 1, C.STONE_LIGHT);
    g.clipped('Better on a belt: Cobblestone', 8, 85, 160, C.ALERT); g.clipped(`They take ${3 + busy * 45} power now`, 8, 98, 160, C.LABEL); g.clipped('Each item brought: about 214', 8, 109, 160, C.SOFT);
    g.inventory(206, { '0,0': ['carrier_drone', 2], '0,1': ['builder_drone', 1], '1,3': ['cobblestone', 64], 'h,0': ['spanner', 1], 'h,2': ['supply_tag', 6], 'h,3': ['request_tag', 4], 'h,6': ['stone_belt', 48] });
    if (note) { note[3] -= dt; if (note[3] > 0 || calm) g.note(note[0], note[1], note[2]); else note = null; }
  };
}
function requestScreen(cv) {
  const g = new Gui(cv, 176, 174, 'Request tag screen: items asked for with their amounts, and about what each costs to have brought'), want = [['iron_ingot', 128, 84], ['cog', 64, 96], ['wire_coil', 64, 131], ['relay', 16, 252], ['cobblestone', 96, 214], ['logic_core', 8, -1]]; let on = 1;
  const at = p => { const c = Math.floor((p[0] - 7) / 18), r = Math.floor((p[1] - 19) / 18), i = r * 9 + c; return c >= 0 && c < 9 && r >= 0 && r < 2 && want[i] ? i : -1; };
  cv.addEventListener('click', e => { const p = guiPoint(cv, e), i = at(p); if (i >= 0) on = i; else if (within(p, 112, 54, 60, 24)) want[on][1] = want[on][1] % 256 + (want[on][1] < 16 ? 8 : 16); });
  return () => {
    g.panel('Request'); for (let i = 0; i < 18; i++) { const x = 8 + 18 * (i % 9), y = 20 + 18 * Math.floor(i / 9), w = want[i]; if (i === on) { g.raised(x - 1, y - 1, 18, 18, plateOf('COPPER')); g.fill(x + 1, y + 1, 14, 14, C.PLATE); if (w) g.stack(x, y, w[0], w[1]); } else g.slot(x, y, w?.[0], w?.[1]); }
    const [id, n, price] = want[on]; g.clipped(itemName(id), 8, 63, 106, C.LABEL); g.field(118, 60, 50, 14, String(n), ''); g.clipped(price < 0 ? 'No supply chest has any' : `Each costs about ${price} power`, 8, 78, 160, C.SOFT);
    g.inventory(174, { '0,0': ['iron_ingot', 22], '0,4': ['cog', 9], '2,1': ['coal', 31], 'h,0': ['spanner', 1], 'h,1': ['request_tag', 3] });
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

// ---- copying a block's settings (logic/Stamp.java says it above the hotbar)
function stampScreen(cv, copy, paste) {
  const g = new Gui(cv, 176, 104, 'Two fabricators seen in the game: the settings of one are copied and put on the other'); let step = 0, t = 0, own = false;
  const pic = new Image(); pic.src = 'data:image/png;base64,' + DATA.big; const say = (k, mine) => { step = k; t = 0; own ||= mine; }; copy.onclick = () => say(1, true); paste.onclick = () => say(step ? 2 : 3, true);
  return dt => {
    t += dt; if (!own && t > [1.6, 3, 3.6, 3][step]) say((step + 1) % 3); const aim = step === 2 || (step === 1 && t > 1.2) ? 1 : 0, big = (id, x, y, k) => { const p = ITEM_PIC.get(id); if (p) g.g.drawImage(p, x, y, 16 * k, 16 * k); };
    g.fill(0, 0, 176, 62, '#8fbcf2'); g.fill(0, 62, 176, 42, '#72994c'); for (let i = 0; i < 44; i++) g.fill((i * 37) % 176, 64 + (i * 23) % 38, 3, 1, i % 2 ? '#81a957' : '#658a43'); for (const k of [0, 1]) { const x = 16 + 84 * k;  if (pic.complete) g.g.drawImage(pic, x - 2, 12, 64, 64); g.raised(x + 22, 4, 16, 16, plateOf('PLATE')); if (k === 0 || step === 2) big('relay', x + 24, 6, .75); }
    const cx = 46 + 84 * aim, cy = 46; g.fill(cx - 4, cy, 9, 1, C.WHITE); g.fill(cx, cy - 4, 1, 9, C.WHITE);
    const s = [null, 'Copied: Relay. X puts it on another block', 'Iron Fabricator: Relay', 'Nothing copied yet. Look at a block and press C'][step]; if (s) { const l = []; for (const w of s.split(' ')) { const q = l.length ? l.at(-1) + ' ' + w : w; if (!l.length || textWidth(q) > 168) l.push(w); else l[l.length - 1] = q; } l.forEach((q, i) => { const x = 88 - textWidth(q) / 2, y = 94 - 10 * (l.length - i - 1); g.text(q, x + 1, y + 1, '#3f3f3f'); g.text(q, x, y, C.WHITE); }); }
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
