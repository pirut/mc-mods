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
  /** Flat pictures on the ground, straight and bent, turned the way the line goes. */
  lay(w, rail, bend) { for (const c of this.cells) { const side = [(c.from + 2) % 4, c.to], t = !c.bend ? c.to % 2 : [0, 1, 2, 3].find(t => side.includes((2 + t) % 4) && side.includes((1 + t) % 4)), U = [[0, 16], [16, 16], [16, 0], [0, 0]], P = [[0, 1], [1, 1], [1, 0], [0, 0]];
    w.quad(c.bend ? bend : rail, P.map((p, i) => [c.x + p[0], .0625, c.z + p[1], ...U[(i + t) % 4]]), [0, 1, 0]); } }
  /** A ring with slanting corners, c steps each. The bends of a slanting line, left and right in turn, don't slow a train down (core/rail/Train.java). */
  static ring(x0, z0, x1, z1, c) { const n = x1 - x0 - 2 * c, m = z1 - z0 - 2 * c, r = s => Array(c).fill(s).join(' '); return new Track(x1 - c, z1, `W${n} ${r('N1 W1')} N${m} ${r('E1 N1')} E${n} ${r('S1 E1')} S${m} ${r('W1 S1')}`); }
}
// docs/SPEC3.md section 1, blocks a tick: what each rail allows, what an engine with two full cars gains, and the brakes
const PLAIN_TOP = .9, FAST_TOP = 2, PULL = .01125, PULL_TO = 1.71, BRAKE = .0425, WEIGHT = { engine: [40, 40], cargo_car: [12, 34], tank_car: [13, 36], gun_car: [30, 30], gun_wagon: [24, 30] }, WAGON = 48;
const fitRoom = room => room <= 0 ? 0 : Math.sqrt(BRAKE * BRAKE + 2 * BRAKE * room) - BRAKE;
function trainsScene() {
  const w = new World({ ...DAY, near: true }), B = new Belts(), fx = new Fx(), jobs = [], arms = [], mach = [], bulk = DATA.models.bulk_arm ? 'bulk_arm' : 'quick_arm', fast = LAYER_OF.has('high_speed_rail') ? ['high_speed_rail', 'high_speed_rail_corner'] : ['mock_rail', 'mock_rail_curve'];
  const L = Track.ring(-23, 3, 52, 17, 3), F = Track.ring(-41, -3, 67, 22, 9), ore = (x, z) => x > 15 && x < 21 && z > 7 && z < 12, onL = new Set(L.cells.map(c => c.x + ',' + c.z)), onF = new Set(F.cells.map(c => c.x + ',' + c.z));
  island(w, -44, -6, 71, 26, 2, (x, z) => onL.has(x + ',' + z) || onF.has(x + ',' + z) ? 'mock_gravel' : x > 5 && x < 16 && z > 3 && z < 17 ? works(x, z) : (z === 18 && x > 7 && x < 16) || (z === 2 && x > 8 && x < 18) ? 'mock_planks' : null, { hole: ore, bare: (x, z) => (x > 2 && x < 25 && z > 1 && z < 19) || onL.has(x + ',' + z) || onF.has(x + ',' + z), plants: 14 });
  L.lay(w, 'mock_rail', 'mock_rail_curve'); F.lay(w, ...fast); for (const [x, z, h] of [[27, 10, 5], [-30, 8, 5], [-34, 14, 4], [59, 9, 5], [62, 15, 4], [26, -6, 4], [-4, -6, 5], [40, -6, 5], [-26, -6, 4]]) tree(w, x, z, h); const sky = clouds(w, 12, 9, 62, 12);
  for (let x = 16; x < 21; x++) for (let z = 8; z < 12; z++) w.place('lode_iron_' + [3, 2, 3, 1, 2][(x * 5 + z * 3) % 5], x, -1, z, (x * 7 + z) % 4, { anim: 'idle' });

  const mine = new Works({}, 'raw_iron', 4, { cap: 2 }), kiln = new Works({ raw_iron: 1 }, 'iron_ingot', 14, { start: 2, cap: 6 }), many = id => ({ take: () => ({ id, lay: itemLayer(id) }), takeMany: n => ({ id, lay: itemLayer(id), n }), give: () => true });
  mine.inst = w.place('bore', 18, 0, 9, 2, { anim: 'work', hang: ['raw_iron', 'raw_iron'] }); kiln.inst = w.place('arc_kiln', 10, 0, 10, 2, { anim: 'work', hang: ['raw_iron', 'iron_ingot'] }); mach.push(mine, kiln);
  B.run([[18, 0, 11], [18, 0, 13], [8, 0, 13]], 'iron'); B.run([[16, 0, 7], [8, 0, 7]], 'iron'); B.link(); B.build(w); let lane = 0;
  jobs.push(() => { if (mine.done && B.spawn('raw_iron', B.get(18, 0, 11), lane, 24)) { mine.done--; lane ^= 1; } });

  // two stations on the plain ring, and a signal wherever a stretch of line begins. A stretch takes one train at a time
  const stops = [{ s: L.mid(7, 17), full: true }, { s: L.mid(17, 3) + .5, full: false }]; w.place('station_post', 7, 0, 18, 1, { anim: 'idle', flag: 0 }); w.place('station_post', 18, 0, 2, 3, { anim: 'idle', flag: 1 });
  const signal = (kind, x, z, turns, at) => ({ s: at, lights: ['red', 'amber', 'green'].map(c => { const i = w.place(`${kind}_${c}`, x, 0, z, turns, { free: true }); i.hidden = c !== 'green'; return i; }) });
  const gates = [signal('rail_signal', 21, 18, 1, L.mid(20, 17)), signal('chain_signal', 5, 18, 1, L.mid(6, 17)), signal('rail_signal', 5, 2, 3, L.mid(6, 3)), signal('chain_signal', 21, 2, 3, L.mid(20, 3))].sort((a, b) => a.s - b.s); gates.forEach(g => { g.by = null; });
  // two dens between the lines. What lives there goes for every train that comes by, and the Gun Wagons shoot while they run
  const guns = [], pack = new Pack(w, { skarn_chipper: 18, skarn_ram: 5 }, { grade: 0, seam: SEAM[0], fx, max: 60, near: 46, back: [40, 100], tough: 2 }), dens = [[37, 10], [-10, 10]].map(([x, z]) => { w.place('geode', x, 0, z, 2, { anim: 'idle' }); w.place('geode_small', x + 3, 0, z + 2, 1, { anim: 'idle', time: 1 }); w.light(x + .5, 1.2, z + .5, 5, [1, .7, .28]); return { x, z, s: [L.mid(x, 17), L.mid(x, 3)], at: null }; });
  const car = id => { const inst = w.place(id, 0, 0, 0, 0, { free: true, anim: 'roll', full: 0, fluid: 'water' }); if (id === 'gun_car') inst.pose.extra[inst.m.index.get('pitch') * 3] = 34; const c = { id, load: 0, inst, hp: 1, grip: new Set() }; if (id === 'gun_wagon') { inst.anim = 'idle'; c.gun = new Gun(w, inst, { range: 16, turn: 18, every: 9, idle: 180 }); guns.push(c); } return c; };
  const trains = [{ on: L, top: PLAIN_TOP, cars: ['engine', 'cargo_car', 'cargo_car', 'gun_wagon'], s: stops[0].s - 2, goal: 0 }, { on: L, top: PLAIN_TOP, cars: ['engine', 'tank_car', 'cargo_car', 'gun_wagon'], s: stops[1].s - 2, goal: 1 }, { on: F, top: FAST_TOP, cars: ['engine', 'gun_wagon', 'gun_car', 'cargo_car', 'cargo_car'], s: 40, goal: -1 }, { on: F, top: FAST_TOP, cars: ['engine', 'cargo_car', 'cargo_car', 'cargo_car'], s: 40 + F.length / 2, goal: -1 }].map(t => ({ ...t, cars: t.cars.map(car), v: t.goal < 0 ? t.top : 0, rest: 0, rolled: 0, ps: t.s, prolled: 0, len: t.cars.length * 2 }));
  const slow = trains.slice(0, 2); for (const t of trains.slice(1)) for (const c of t.cars.slice(1)) if (!/^gun/.test(c.id)) c.load = WAGON; trains[0].cars[1].load = 12;
  const ahead = (a, b) => L.wrap(b - a), inside = (t, g) => { const n = gates[(gates.indexOf(g) + 1) % 4], len = ahead(g.s, n.s), h = ahead(g.s, t.s); return h < len || ahead(g.s, t.s - t.len) < len; };
  const wagonAt = (x, z) => { for (const t of slow) if (!t.v) for (let k = 1; k < t.cars.length; k++) { const p = L.at(t.s - 1 - 2 * k); if (Math.abs(p[0] - x - .5) < .9 && Math.abs(p[1] - z - .5) < .3 && t.cars[k].id === 'cargo_car') return { t, c: t.cars[k] }; } };
  const load = (x, z) => ({ give: it => { const q = wagonAt(x, z); if (!q || q.t.goal || q.c.load >= WAGON) return false; q.c.load = Math.min(WAGON, q.c.load + (it.n ?? 1)); return true; } }), unload = (x, z) => ({ takeMany: n => { const q = wagonAt(x, z); if (!q || !q.t.goal || !q.c.load) return null; n = Math.min(n, q.c.load); q.c.load -= n; return { id: 'raw_iron', lay: itemLayer('raw_iron'), n }; } });
  const arm = (id, x, z, d, from, to, o) => arms.push(new Arm(w, x, z, d, id, from, to, o)), at = (x, z, ax, az) => armOnBelt(B, B.get(x, 0, z), ax, az), box = (x, z, d = 2) => w.place('mock_chest', x, 0, z, d);
  for (const x of [10, 12]) { arm('quick_arm', x, 14, 2, at(x, 13, x, 14), many()); box(x, 15); arm(bulk, x, 16, 2, many('raw_iron'), load(x, 17), { grip: 12 }); }
  for (const x of [12, 15]) { arm(bulk, x, 4, 2, unload(x, 3), many(), { grip: 12 }); box(x, 5); arm('quick_arm', x, 6, 2, many('raw_iron'), at(x, 7, x, 6)); }
  arm('quick_arm', 10, 8, 2, at(10, 7, 10, 8), kiln, { want: id => kiln.wants(id) }); jobs.push(() => { const e = B.get(8, 0, 7); for (const l of e.lanes) if (l.length && l[0].pos > 225) B.remove(l[0]); });
  box(13, 10, 1); arm('swing_arm', 12, 10, 1, kiln, many()); box(7, 7, 3); jobs.push(() => { for (const l of B.get(8, 0, 13).lanes) if (l.length && l[0].pos > 225) B.remove(l[0]); }); box(7, 13, 3);
  w.place('tank', 2, 0, 19, 1); pipes(w, [[4, 19], [5, 19], [6, 19], [7, 19]], [[3, 19], [7, 18]]); const boil = w.place('boiler', 13, 0, 0, 2, { anim: 'work' }); pipes(w, [[15, 1], [16, 1], [17, 1], [18, 1]], [[14, 1], [18, 2]]);
  poles(w, [[6, 11, 'line_post'], [14, 11, 'line_post'], [14, 8, 'line_post'], [22, 7, 'line_post']], [[0, 1], [1, 2], [2, 3]]); const row = Array.from({ length: 12 }, (_, k) => [-32 + k * 8, -5, 'line_post']); poles(w, row, row.slice(1).map((_, k) => [k, k + 1]));
  for (const [k, n] of [['skarn_chipper', 11], ['skarn_ram', 2]]) dens.forEach((d, j) => { for (let i = 0; i < n; i++) { const f = pack.add(k, d.x + .5 + (rand() - .5) * 9, d.z + (rand() - .5) * 6, { den: d, home: [d.x + .5 + (rand() - .5) * 11, d.z + .5 + (rand() - .5) * 5], spot: (rand() - .5) * 15 }); f.rise = 1; } });
  pack.again = f => { pack.reset(f, f.den.x + .5 + (rand() - .5) * 2, f.den.z + 1.5); f.home = [f.den.x + .5 + (rand() - .5) * 11, f.den.z + .5 + (rand() - .5) * 5]; }; pack.eye = () => eye; let eye = [12, 10];
  const go = (f, x, z, near, v) => { const dx = x - f.x, dz = z - f.z, d = Math.hypot(dx, dz); return d < near ? null : [dx / d * v, dz / d * v]; };
  pack.steer = f => { const q = f.den.at, r = q && go(f, f.den.x + f.spot, q.z + (q.z > 10 ? -2.1 : 2.1), .4, f.pace); f.calm = !q; if (q) return r ?? (q.z > 10 ? Math.PI : 0); return go(f, ...f.home, .5, f.pace * .4) ?? f.yaw; };
  const leap = () => { for (const f of pack.foes) {
    if (f.state === 'hang') { const c = f.car, [hx, hz] = c.head, [s, a] = f.slot, out = f.kind === 'skarn_ram' ? 1.25 : .94, X = c.x - hz * out * s + hx * a, Z = c.z + hx * out * s + hz * a; f.leap = Math.min(1, f.leap + .2); const k = f.leap; f.x += (X - f.x) * k; f.z += (Z - f.z) * k; f.y = .0625 + Math.sin(k * Math.PI) * .9; const dx = c.x - f.x, dz = c.z - f.z; f.yaw = Math.atan2(dx, -dz); f.hangs = c.v < .02 ? 'hang' : dz * hx - dx * hz < 0 ? 'hang_left' : 'hang_right';
      if (k >= 1) c.hp = Math.max(.06, c.hp - (f.kind === 'skarn_ram' ? .0055 : .0028)); if (++f.held > 260) letGo(f); continue; }
    if (f.state !== 'walk' || !f.den.at) continue; for (const t of slow) for (const c of t.cars) { if (!c.head || Math.abs(c.x - f.x) > 1.3 || Math.abs(c.z - f.z) > 2.9) continue; const s = (f.x - c.x) * -c.head[1] + (f.z - c.z) * c.head[0] > 0 ? 1 : -1, a = [-.5, .5].find(a => !c.grip.has(s * 2 + a)); if (a === undefined) continue; c.grip.add(s * 2 + a); Object.assign(f, { state: 'hang', car: c, slot: [s, a], leap: 0, held: 0, hangs: 'hang' }); break; } } };
  const letGo = f => { if (!f.car) return; f.car.grip.delete(f.slot[0] * 2 + f.slot[1]); f.car = null; if (f.state === 'hang') f.state = 'walk'; }; pack.fell = letGo;
  w.finish(); const top = chimney(boil), nose = t => t.on.at(t.ps + (t.s - t.ps) * (w.ticksF ?? 0) - 1);

  const all = () => {
    w.ticks++; for (const j of jobs) j(); B.tick(); for (const a of arms) a.tick(); for (const m of mach) m.tick();
    for (const t of trains) {
      t.ps = t.s; t.prolled = t.rolled; let free = 1e9;
      if (t.goal >= 0) {
        const stop = stops[t.goal], there = ahead(t.s, stop.s); free = there;
        if (t.rest > 0 || (!t.v && (there < .01 || there > L.length - .01))) { // in the station: stay until full, or until empty
          t.v = 0; t.rest = t.rest || 1; for (const c of t.cars) c.hp = Math.min(1, c.hp + .008); const tank = t.cars.find(c => c.id === 'tank_car'); if (tank) tank.load = clamp(tank.load + (stop.full ? .8 : -.8), 0, WAGON); if (t.cars.every(c => /^(engine|gun)/.test(c.id) || (stop.full ? c.load >= WAGON : c.load <= 0))) t.rest++; if (t.rest > 8) { t.rest = 0; t.goal ^= 1; } continue;
        }
        const far = t.v * t.v / 2 / BRAKE + 3; for (const g of gates) { const d = ahead(t.s, g.s); if (d > far) continue; const other = slow.find(o => o !== t && (inside(o, g) || g.by === o)); if (other) free = Math.min(free, Math.max(0, d - .8)); else g.by = t; }
        for (const g of gates) if (g.by === t && inside(t, g) && ahead(t.s, g.s) > 12) g.by = null;
      }
      const mass = t.cars.reduce((n, c) => n + easeTo(...WEIGHT[c.id], c.load / WAGON), 0); t.v = Math.min(t.v + PULL * 108 / mass * Math.min(1, PULL_TO / Math.max(t.v, .01)), t.top, Math.max(.01, fitRoom(free)), free); t.s += t.v; t.rolled += t.v; if (free - t.v < 1e-6) t.v = 0;
    }
    for (const t of trains) t.cars.forEach((c, k) => { const a = t.on.at(t.s - .5 - 2 * k), b = t.on.at(t.s - 1.5 - 2 * k), d = Math.hypot(a[0] - b[0], a[1] - b[1]); c.x = (a[0] + b[0]) / 2; c.z = (a[1] + b[1]) / 2; c.v = t.v; c.head = [(a[0] - b[0]) / d, (a[1] - b[1]) / d]; if (c.gun) c.inst.base = placement(c.x - .5, .0625, c.z - .5, Math.atan2(a[0] - b[0], b[1] - a[1]) / (Math.PI / 2)); if (c.hp < .3 && w.ticks % 5 === 0) fx.puff(c.x, 1.3, c.z, { c: [.25, .24, .24], a: .7, s: .24, grow: .5 }); });
    for (const d of dens) { d.at = null; for (const t of slow) if (t.v > .04) for (const s of d.s) { const q = ahead(t.s, s); if (q < 42 || q > L.length - 18) d.at = { z: s === d.s[0] ? 17.5 : 3.5 }; } } leap(); pack.tick(); for (const c of guns) c.gun.tick(pack);
    for (const g of gates) { const now = slow.some(t => inside(t, g)) ? 0 : g.by ? 1 : 2; g.lights.forEach((i, k) => i.hidden = k !== now); }
    if (w.ticks % 8 === 0) fx.puff(top[0], top[1] + .1, top[2], { c: [.95, .95, .95], a: .8, s: .2 });
    for (const t of trains) if (w.ticks % (t.v > 1 ? 1 : t.v > .02 ? 2 : 14) === 0) { const e = t.cars[0].inst, i = e.m.index.get('smoke'), p = mulPoint(e.pose.mats[i], ...e.m.bones[i].pivot); fx.puff(...p, { c: [.62, .61, .6], a: .7, s: .2, grow: .4, life: t.v > 1 ? 1.1 : 1.8 }); }
  };
  for (let i = 0; i < 90; i++) all(); fx.p = []; pack.bolts = [];
  const on = c => [c.inst.base[3] + c.inst.base[0] * 8 + c.inst.base[2] * 8, 1.75, c.inst.base[11] + c.inst.base[8] * 8 + c.inst.base[10] * 8], speed = t => `${Math.round(t.v * 20)} blocks/s`;
  const rail = (x, z) => { const k = Math.floor(x) + ',' + Math.floor(z), f = onF.has(k); return f || onL.has(k) ? { id: f ? 'high_speed_rail' : 'mock_rail', m: { lo: [0, 0, 0], hi: [16, 1, 16] }, base: placement(Math.floor(x), 0, Math.floor(z)) } : null; };
  return { world: w, belts: B, trains, gates, box: [-44, -1.8, -6, 71, 5, 26], cellAt: rail, view: { fit: [-8, 0, -4, 36, 2, 23], yaw: -24, pitch: 33, r: 40, out: .36, tall: { yaw: -58, pitch: 33, fit: [-2, 0, -3, 40, 1.5, 22] } },
    pack, guns, others: pack.foes, look: (x, z) => { eye = [x, z]; }, rides: [{ name: 'Station' }, { name: 'Gun Wagon', at: () => { const c = trains[0].cars[3], p = L.at(trains[0].ps + (trains[0].s - trains[0].ps) * (w.ticksF ?? 0) - 5.5); return p; }, yaw: -38, pitch: 25, far: 31 }, { name: 'Ore train', at: () => nose(trains[0]), yaw: -30, pitch: 24 }, { name: 'Express', at: () => nose(trains[2]), yaw: -30, pitch: 22 }],
    labels: [...trains.map(t => ({ text: '40 blocks/s', live: () => speed(t), cls: 'speed', at: [[0, 0, 0]], follow: () => on(t.cars[0]) })), ...[trains[0], trains[2]].map(t => { const c = t.cars.find(c => c.gun); return { text: title('gun_wagon'), at: [], follow: () => [c.inst.base[3] + c.inst.base[0] * 8 + c.inst.base[2] * 8, 2.5, c.inst.base[11] + c.inst.base[8] * 8 + c.inst.base[10] * 8] }; }), ...labelsFor(w, [/^bulk_arm/, /station_post/, /^bore|_kiln|^tank$|^boiler/, /^rail_signal_red|^chain_signal_red/], ['geode', 'quick_arm', 'iron_belt', 'mock_chest']), { text: title('high_speed_rail'), at: [[20, .2, 22.5], [10, .2, 22.5], [30, .2, 22.5], [30, .2, -2.5]] }, { text: title('mock_rail'), at: [[28, .2, 17.5], [0, .2, 17.5], [30, .2, 3.5]] }],
    step: makeTicker(all), frame(f, dt) {
      sky(dt); B.draw(w, f); for (const a of arms) a.frame(w, f, dt);
      for (const t of trains) { const s = t.ps + (t.s - t.ps) * f, r = t.prolled + (t.rolled - t.prolled) * f; t.cars.forEach((c, k) => {
        const a = t.on.at(s - .5 - 2 * k), b = t.on.at(s - 1.5 - 2 * k), i = c.inst; i.base = placement((a[0] + b[0]) / 2 - .5, .0625, (a[1] + b[1]) / 2 - .5, Math.atan2(a[0] - b[0], b[1] - a[1]) / (Math.PI / 2)); const roll = (r / 1.6 % 1) * (i.m.anims.roll?.length ?? 1); if (c.gun) i.over = ['roll', roll]; else { i.time = roll; i.rate = 0; } World.bone(i, 'hurt', c.hp < .5); World.bone(i, 'hurt_2', c.hp < .25); i.on = t.v || t.rest ? 1 : .8;
        if (c.id === 'tank_car') World.fill(i, c.load / WAGON); if (c.id === 'cargo_car') for (let n = 1; n < 5; n++) { const j = i.m.index.get('load_' + n) * 3; i.pose.code.fill(c.load >= n * WAGON / 4 - 3 ? 1 : 0, j, j + 3); } }); } pack.draw(f); for (const c of guns) c.gun.frame(f);
      fx.draw(w, dt); return f;
    } };
}
