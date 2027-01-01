// ------------------------------------------------------------------------------------------------ trains
/** A closed line of rails from a list of moves such as 'W3 N1 W1'. Bends are quarter circles round a block's corner, as client/rail/RailCurve.java has them. */
class Track {
  constructor(x, z, moves) {
    const dirs = []; for (const m of moves.split(' ')) for (let n = +m.slice(1); n--;) dirs.push('NESW'.indexOf(m[0]));
    this.cells = []; let s = 0; dirs.forEach((d, i) => { const from = dirs[(i + dirs.length - 1) % dirs.length], c = { x, z, from, to: d, s, bend: from !== d, len: from === d ? 1 : Math.PI / 4 }; s += c.len; this.cells.push(c); x += DX[d]; z += DZ[d]; }); this.length = s;
  }
  wrap(s) { return ((s % this.length) + this.length) % this.length; }
  at(s) { s = this.wrap(s); let a = 0, b = this.cells.length - 1; while (a < b) { const m = (a + b + 1) >> 1; if (this.cells[m].s <= s) a = m; else b = m - 1; }
    const c = this.cells[a], t = s - c.s, X = c.x + .5, Z = c.z + .5; if (!c.bend) return [X + DX[c.to] * (t - .5), Z + DZ[c.to] * (t - .5)];
    const k = t / c.len * Math.PI / 2, qx = X + (DX[c.to] - DX[c.from]) / 2, qz = Z + (DZ[c.to] - DZ[c.from]) / 2; // the corner the bend goes round
    return [qx - DX[c.to] / 2 * Math.cos(k) + DX[c.from] / 2 * Math.sin(k), qz - DZ[c.to] / 2 * Math.cos(k) + DZ[c.from] / 2 * Math.sin(k)]; }
  /** Where along the line the middle of a cell is. */
  mid(x, z) { const c = this.cells.find(c => c.x === x && c.z === z); return c.s + c.len / 2; }
  has(x, z) { return this.cells.some(c => c.x === x && c.z === z); }
  lay(w) { for (const c of this.cells) { const side = [(c.from + 2) % 4, c.to], t = !c.bend ? c.to % 2 : [0, 1, 2, 3].find(t => side.includes((2 + t) % 4) && side.includes((1 + t) % 4)), U = [[0, 16], [16, 16], [16, 0], [0, 0]], P = [[0, 1], [1, 1], [1, 0], [0, 0]];
    w.quad(c.bend ? 'mock_rail_curve' : 'mock_rail', P.map((p, i) => [c.x + p[0], .0625, c.z + p[1], ...U[(i + t) % 4]]), [0, 1, 0]); } }
}
const TRAIN_TOP = .3, TRAIN_BEND = .17, TRAIN_PULL = .008, WAGON = 24;
function trainsScene() {
  const w = new World({ ...DAY }), B = new Belts(), fx = new Fx(), jobs = [], arms = [], mach = [], L = new Track(21, 14, 'W16 N1 W1 N1 W1 N6 E1 N1 E1 N1 E17 S1 E1 S1 E1 S6 W1 S1 W1 S1 W1');
  const ore = (x, z) => x > 15 && x < 21 && z > 6 && z < 11;
  island(w, 0, 0, 28, 19, 3, (x, z) => L.has(x, z) ? 'mock_gravel' : x > 5 && x < 16 && z > 4 && z < 14 ? works(x, z) : (z === 15 && x > 7 && x < 16) || (z === 3 && x > 8 && x < 18) ? 'mock_planks' : null, { hole: ore, bare: (x, z) => x > 2 && x < 25 && z > 2 && z < 16 });
  L.lay(w); tree(w, 26, 17, 5); tree(w, 25, -1, 5); tree(w, 1, 2, 4); const sky = clouds(w, 14, 9, 27, 10);
  for (let x = 16; x < 21; x++) for (let z = 7; z < 11; z++) w.place('lode_iron_' + [3, 2, 3, 1, 2][(x * 5 + z * 3) % 5], x, -1, z, (x * 7 + z) % 4, { anim: 'idle' });

  const mine = new Works({}, 'raw_iron', 7, { cap: 2 }), kiln = new Works({ raw_iron: 1 }, 'iron_ingot', 14, { start: 2, cap: 6 });
  mine.inst = w.place('bore', 18, 0, 8, 2, { anim: 'work', hang: ['raw_iron', 'raw_iron'] }); kiln.inst = w.place('arc_kiln', 10, 0, 9, 2, { anim: 'work', hang: ['raw_iron', 'iron_ingot'] }); mach.push(mine, kiln);
  B.run([[18, 0, 10], [18, 0, 12], [8, 0, 12]], 'iron'); B.run([[16, 0, 6], [8, 0, 6]], 'iron'); B.link(); B.build(w); let lane = 0;
  jobs.push(() => { if (mine.done && B.spawn('raw_iron', B.get(18, 0, 10), lane, 24)) { mine.done--; lane ^= 1; } });

  // two stations, and a signal wherever a stretch of line begins. A stretch takes one train at a time
  const stops = [{ name: 'Mine', s: L.mid(7, 14), full: true }, { name: 'Works', s: L.mid(17, 4) + .5, full: false }], flags = [w.place('station_post', 7, 0, 15, 1, { anim: 'idle', flag: 0 }), w.place('station_post', 18, 0, 3, 3, { anim: 'idle', flag: 1 })];
  const signal = (kind, x, z, turns, at) => ({ s: at, lights: ['red', 'amber', 'green'].map(c => { const i = w.place(`${kind}_${c}`, x, 0, z, turns, { free: true }); i.hidden = c !== 'green'; return i; }) });
  const gates = [signal('rail_signal', 21, 15, 1, L.mid(20, 14)), signal('chain_signal', 5, 15, 1, L.mid(6, 14)), signal('rail_signal', 5, 3, 3, L.mid(6, 4)), signal('chain_signal', 21, 3, 3, L.mid(20, 4))].sort((a, b) => a.s - b.s); gates.forEach(g => { g.by = null; });
  const car = id => ({ id, load: 0, fuel: 0, inst: w.place(id, 0, 0, 0, 0, { free: true, anim: 'roll', full: 0, fluid: 'water' }) });
  const trains = [{ cars: ['engine', 'cargo_car', 'cargo_car'], s: stops[0].s - 2, goal: 0 }, { cars: ['engine', 'tank_car', 'cargo_car'], s: stops[1].s - 7, goal: 1 }].map(t => ({ ...t, cars: t.cars.map(car), v: 0, rest: 0, rolled: 0, ps: t.s, prolled: 0, len: t.cars.length * 2 })); trains[1].cars[1].load = trains[1].cars[2].load = WAGON; trains[0].cars[1].load = 7;
  const ahead = (a, b) => L.wrap(b - a), inside = (t, g) => { const n = gates[(gates.indexOf(g) + 1) % 4], len = ahead(g.s, n.s), h = ahead(g.s, t.s); return h < len || h - t.len < 0 || ahead(g.s, t.s - t.len) < len; };
  const wagonAt = (x, z) => { for (const t of trains) if (!t.v) for (let k = 1; k < t.cars.length; k++) { const p = L.at(t.s - 1 - 2 * k); if (Math.abs(p[0] - x - .5) < .9 && Math.abs(p[1] - z - .5) < .3 && t.cars[k].id === 'cargo_car') return { t, c: t.cars[k] }; } };
  const load = (x, z) => ({ give: () => { const q = wagonAt(x, z); if (!q || q.t.goal || q.c.load >= WAGON) return false; q.c.load++; return true; } }), unload = (x, z) => ({ take: () => { const q = wagonAt(x, z); if (!q || !q.t.goal || !q.c.load) return null; q.c.load--; return { id: 'raw_iron', lay: itemLayer('raw_iron') }; } });
  const arm = (id, x, z, d, from, to, o) => arms.push(new Arm(w, x, z, d, id, from, to, o)), at = (x, z, ax, az) => armOnBelt(B, B.get(x, 0, z), ax, az);
  for (const x of [9, 10, 11, 12]) arm('quick_arm', x, 13, 2, at(x, 12, x, 13), load(x, 14)); for (const x of [12, 13, 14, 15]) arm('quick_arm', x, 5, 2, unload(x, 4), at(x, 6, x, 5));
  arm('quick_arm', 10, 7, 2, at(10, 6, 10, 7), kiln, { want: id => kiln.wants(id) }); jobs.push(() => { const e = B.get(8, 0, 6); for (const l of e.lanes) if (l.length && l[0].pos > 225) B.remove(l[0]); });
  w.place('mock_chest', 13, 0, 9, 1); arm('swing_arm', 12, 9, 1, kiln, { give: () => true }); w.place('mock_chest', 7, 0, 6, 3);
  w.place('tank', 2, 0, 16, 1); pipes(w, [[4, 16], [5, 16], [6, 16], [7, 16]], [[3, 16], [7, 15]]); const boil = w.place('boiler', 13, 0, 1, 2, { anim: 'work' }); pipes(w, [[15, 2], [16, 2], [17, 2], [18, 2]], [[14, 2], [18, 3]]);
  poles(w, [[6, 10, 'line_post'], [14, 10, 'line_post'], [14, 7, 'line_post'], [22, 7, 'line_post']], [[0, 1], [1, 2], [2, 3]]);
  w.finish(); const top = chimney(boil);

  const all = () => {
    w.ticks++; for (const j of jobs) j(); B.tick(); for (const a of arms) a.tick(); for (const m of mach) m.tick();
    for (const t of trains) {
      t.ps = t.s; t.prolled = t.rolled; const stop = stops[t.goal], there = ahead(t.s, stop.s); for (const c of t.cars) if (c.fuel) c.fuel--;
      if (t.rest > 0 || (!t.v && (there < .06 || there > L.length - .06))) { // in the station: stay until full, or until empty
        t.v = 0; t.rest = t.rest || 1; const tank = t.cars.find(c => c.id === 'tank_car'); if (tank) tank.load = clamp(tank.load + (stop.full ? .22 : -.22), 0, WAGON); if (t.cars.every(c => c.id === 'engine' || (stop.full ? c.load >= WAGON : c.load <= 0))) t.rest++; if (t.rest > 24) { t.rest = 0; t.goal ^= 1; } continue;
      }
      let free = there; for (const g of gates) { const d = ahead(t.s, g.s); if (d > 9) continue; const other = trains.find(o => o !== t && (inside(o, g) || g.by === o)); if (other) free = Math.min(free, Math.max(0, d - .8)); else if (d < 6) g.by = t; }
      for (const g of gates) if (g.by === t && inside(t, g) && ahead(t.s, g.s) > 9) g.by = null;
      let top = TRAIN_TOP; for (let k = 0; k <= t.len; k++) { const s = L.wrap(t.s - k + .5); if (L.cells.find(c => c.s <= s && s < c.s + c.len)?.bend) { top = TRAIN_BEND; break; } }
      t.v = Math.min(t.v + TRAIN_PULL, top + Math.max(0, t.v - top) * .9, Math.sqrt(2 * .006 * Math.max(0, free)) + (free > .02 ? .004 : 0), free); if (t.v < 1e-4) t.v = 0; t.s += t.v; t.rolled += t.v;
    }
    for (const g of gates) { const now = trains.some(t => inside(t, g)) ? 0 : g.by ? 1 : 2; g.lights.forEach((i, k) => i.hidden = k !== now); }
    if (w.ticks % 8 === 0) fx.puff(top[0], top[1] + .1, top[2], { c: [.95, .95, .95], a: .8, s: .2 });
    for (const t of trains) if (w.ticks % (t.v > .02 ? 3 : 14) === 0) { const e = t.cars[0].inst, i = e.m.index.get('smoke'), p = mulPoint(e.pose.mats[i], ...e.m.bones[i].pivot); fx.puff(...p, { c: [.62, .61, .6], a: .7, s: .2, grow: .3 }); }
  };
  for (let i = 0; i < 200; i++) all(); fx.p = [];
  return { world: w, belts: B, trains, box: [-.4, -1.8, -.4, 28.4, 4, 19.4], view: { fit: [2, 0, 2.5, 25, 1.5, 17], yaw: -22, pitch: 39, r: 15, out: .55, tall: { yaw: -62, pitch: 44, fit: [1.5, 0, 2.5, 26, 1.5, 17] } },
    labels: [...labelsFor(w, [/station_post/, /^bore|_kiln|^tank$|^boiler/, /^rail_signal_red|^chain_signal_red/], ['quick_arm', 'iron_belt', 'mock_chest', 'pipe']), ...trains.flatMap(t => t.cars.map(c => ({ text: title(c.id), at: [[0, 0, 0]], follow: () => [c.inst.base[3] + c.inst.base[0] * 8 + c.inst.base[2] * 8, 1.75, c.inst.base[11] + c.inst.base[8] * 8 + c.inst.base[10] * 8] })))],
    step: makeTicker(all), frame(f, dt) {
      sky(dt); B.draw(w, f); for (const a of arms) a.frame(w, f, dt);
      for (const t of trains) { const s = t.ps + (t.s - t.ps) * f, r = t.prolled + (t.rolled - t.prolled) * f; t.cars.forEach((c, k) => {
        const a = L.at(s - .5 - 2 * k), b = L.at(s - 1.5 - 2 * k), i = c.inst; i.base = placement((a[0] + b[0]) / 2 - .5, .0625, (a[1] + b[1]) / 2 - .5, Math.atan2(a[0] - b[0], b[1] - a[1]) / (Math.PI / 2)); i.time = (r / 1.6 % 1) * i.m.anims.roll.length; i.rate = 0; i.on = t.v || t.rest ? 1 : .8;
        if (c.id === 'tank_car') World.fill(i, c.load / WAGON); if (c.id === 'cargo_car') for (let n = 1; n < 5; n++) { const j = i.m.index.get('load_' + n) * 3; i.pose.code.fill(c.load >= n * WAGON / 4 - 3 ? 1 : 0, j, j + 3); } }); }
      fx.draw(w, dt); return f;
    } };
}
