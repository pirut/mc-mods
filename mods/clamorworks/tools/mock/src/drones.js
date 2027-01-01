// ------------------------------------------------------------------------------------------------ drones
/** core/drone/Flight.java: up, across in a shallow arc, and down onto the spot. Gives x, y, z from the start, yaw (0 north, clockwise) and pitch (nose down). */
const Flight = {
  ticks(dx, dy, dz, speed) { const way = Math.hypot(dx, dy, dz); return way < .05 ? 1 : Math.ceil(way / speed + Math.min(9, 2 + way)); },
  sample(id, dx, dy, dz, t, out) {
    t = clamp(t, 0, 1); const flat = Math.hypot(dx, dz), way = Math.hypot(flat, dy), ramp = Math.min(.5, 3 / Math.max(3, way) + .08), v = 1 / (1 - ramp), s = t < ramp ? v * t * t / (2 * ramp) : t > 1 - ramp ? 1 - v * (1 - t) * (1 - t) / (2 * ramp) : v * (t - ramp / 2);
    const hump = 1 - (2 * t - 1) ** 4, aside = ((id * 37 & 15) / 15 - .5) * Math.min(1.6, flat * .12) * hump, higher = (id * 11 & 7) / 7 * Math.min(1, flat * .06) * hump;
    out[0] = dx * s; out[1] = dy * s + Math.min(5.5, .35 + way * .16) * hump + higher; out[2] = dz * s; out[3] = null; if (flat > 1e-6) { out[0] -= dz / flat * aside; out[2] += dx / flat * aside; out[3] = Math.atan2(dx, -dz) / D2R; }
    const pace = flat < .3 ? 0 : Math.min(1, flat / 4), push = t < ramp ? 1 - t / ramp : t > 1 - ramp ? -(t - 1 + ramp) / ramp : 0, cruise = Math.min(1, Math.min(t, 1 - t) / Math.max(.02, ramp * .6)); out[4] = pace * (16 * push * Math.min(1, t / .03) * Math.min(1, (1 - t) / .03) + 9 * cruise); return out;
  },
};
/** A small house: [x, y, z, item], from the ground up. */
function hutPlan(X, Z) {
  const P = [], W = 6, D = 5, put = (x, y, z, t) => P.push([X + x, y, Z + z, t]);
  for (let y = 0; y < 3; y++) for (let x = 0; x < W; x++) for (let z = 0; z < D; z++) { if (x && x < W - 1 && z && z < D - 1) continue; const corner = (x === 0 || x === W - 1) && (z === 0 || z === D - 1); if (z === D - 1 && x === 2 && y < 2) continue; // the way in
    put(x, y, z, corner ? 'oak_log' : y === 0 ? 'cobblestone' : y === 1 && ((z === D - 1 && x === 4) || (z === 0 && (x === 2 || x === 3)) || z === 2) ? 'glass' : 'oak_planks'); }
  for (let r = 0; r < 3; r++) for (let x = 0; x < W; x++) for (const z of r < 2 ? [r, D - 1 - r] : [2]) put(x, 3 + r, z, 'shingles');
  for (const x of [0, W - 1]) { for (const z of [1, 2, 3]) put(x, 3, z, 'oak_planks'); put(x, 4, 2, 'oak_planks'); }
  return P.sort((a, b) => a[1] - b[1] || b[2] + b[0] * .3 - a[2] - a[0] * .3);
}
// core/drone/Cost.java: power for each block flown, more with a load; a pad puts back exactly what was spent
const DRONE = { empty: 18, piece: 1.5, climb: 4, builder: .5, tower: 3, sip: .1, battery: 8100, pad: 45, crate: 8 };
const flightCost = (way, pieces, builder) => (way + Math.min(DRONE.climb, way)) * (DRONE.empty + DRONE.piece * pieces) * (builder ? DRONE.builder : 1);
function dronesScene() {
  const w = new World({ ...DAY }), B = new Belts(), fx = new Fx(), jobs = [], arms = [], mach = [], HX = 15, HZ = 6;
  island(w, 0, 0, 24, 17, 3, (x, z) => (x < 8 && x > 0 && z > 0 && z < 6) || (x > 8 && x < 14 && z > 4 && z < 10) ? works(x, z) : x >= HX && x < HX + 6 && z >= HZ && z < HZ + 5 ? 'mock_planks' : (z === 11 || z === 12) && x > 5 && x < 21 && pickOf(x, z, 5) ? 'mock_gravel' : null, { bare: (x, z) => x > 6 && x < 22 && z > 4 && z < 14 });
  tree(w, 22, 1, 5); tree(w, 9, -1, 4); tree(w, 16, 0, 4); const sky = clouds(w, 12, 8, 24, 9);
  const tower = w.place('drone_tower', 11, 0, 7, 2, { anim: 'work' }), pads = [0, 1, 2, 3].map(k => { const p = tower.m.bones[tower.m.index.get('pad_' + k)].pivot; return { at: mulPoint(tower.base, ...p), by: null, lamp: tower.m.index.get('lamp_' + k) }; }); tower.lit = {};
  const chest = (x, z, tag) => { w.place('mock_chest', x, 0, z, 2); w.place('tag_' + tag, x, 0, z - .0625, 2); return { x, z, tag, at: [x + .5, .95, z + .5] }; };
  const A = chest(5, 12, 'supply'), R = chest(6, 2, 'request'), C = chest(3, 6, 'supply'), S = chest(8, 14, 'store'), E = chest(14, 13, 'buffer');

  const fab = new Works({ iron_ingot: 3 }, 'cog', 40, { start: 1, n: 2, cap: 4 }), stock = new Map([[A, 6], [R, 9], [C, 3], [S, 20], [E, 12]]);
  fab.inst = w.place('stone_fabricator', 2, 0, 2, 2, { anim: 'work', hang: ['cog', 'cog'] }); mach.push(fab);
  const src = B.put(0, 0, 12, 1, { tier: 'stone', kind: 'out' }); jobs.push(feeder(B, src, ['iron_ingot'], [.5, .5])); B.run([[1, 0, 12], [3, 0, 12]], 'stone'); B.run([[16, 0, 13], [17, 0, 13]], 'stone'); const away = B.put(18, 0, 13, 1, { tier: 'stone', kind: 'in' }); jobs.push(drain(B, away)); B.link(); B.build(w);
  const arm = (id, x, z, d, from, to) => arms.push(new Arm(w, x, z, d, id, from, to)), box = (c, id, cap) => ({ take: () => { if (stock.get(c) <= 0) return null; stock.set(c, stock.get(c) - 1); return { id, lay: itemLayer(id) }; }, give: () => { if (stock.get(c) >= cap) return false; stock.set(c, stock.get(c) + 1); return true; } });
  arm('quick_arm', 15, 13, 1, box(E, 'cobblestone', 99), armOnBelt(B, B.get(16, 0, 13), 15, 13)); arm('quick_arm', 4, 12, 1, armOnBelt(B, B.get(3, 0, 12), 4, 12), box(A, 'iron_ingot', 24)); arm('quick_arm', 5, 2, 3, box(R, 'iron_ingot', 30), fab); arm('swing_arm', 3, 5, 2, fab, box(C, 'cog', 24));
  w.place('sunplate', 21, 0, 14, 2, { anim: 'work' }); poles(w, [[18, 15, 'line_post'], [13, 10, 'line_post'], [7, 7, 'line_post'], [1, 4, 'line_post']], [[0, 1], [1, 2], [2, 3]]);

  // every block of the house is there twice: as it will look, see-through, and for real
  const plan = hutPlan(HX, HZ).map(([x, y, z, id]) => { const c = { x, y, z, id, real: w.nBones++, faint: w.nBones++, size: 0, want: 0, by: null }, tex = id === 'oak_log' ? { side: 'mock_log', up: 'mock_log_top', down: 'mock_log_top' } : CUBES[id];
    for (const g of [false, true]) { w.ghost = g; const e = g ? .012 : 0, q = (n, pts) => w.quad(typeof tex === 'string' ? tex : n[1] ? tex.up : tex.side, pts.map((p, i) => [x + e + p[0] * (1 - 2 * e), y + e + p[1] * (1 - 2 * e), z + e + p[2] * (1 - 2 * e), i === 1 || i === 2 ? 16 : 0, i < 2 ? 16 : 0]), n, g ? c.faint : c.real);
      q(QN[0], [[1, 0, 0], [0, 0, 0], [0, 1, 0], [1, 1, 0]]); q(QN[1], [[0, 0, 1], [1, 0, 1], [1, 1, 1], [0, 1, 1]]); q(QN[2], [[0, 0, 0], [0, 0, 1], [0, 1, 1], [0, 1, 0]]); q(QN[3], [[1, 0, 1], [1, 0, 0], [1, 1, 0], [1, 1, 1]]); q(QN[4], [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]]); q(QN[5], [[0, 0, 0], [1, 0, 0], [1, 0, 1], [0, 0, 1]]); } w.ghost = false; return c; });
  let mode = 'build', pause = 0;
  const make = (id, n, pad) => { const i = w.place(id, 0, 0, 0, 0, { free: true, anim: 'fly' }), p = pads[pad], d = { id, n, i, pos: [...p.at], yaw: 180, pitch: 0, legs: [], held: null, load: 0, charge: DRONE.battery * (.45 + (n * 7 % 10) / 18), spent: 0, home: p, state: 'pad', wait: 10 + n * 9, leg: null }; d.prev = [...d.pos, 180, 0]; return d; };
  const drones = [0, 1, 2, 3].map(k => make('carrier_drone', k, k)).concat([0, 1, 2, 3, 4, 5].map(k => make('builder_drone', k + 4, k % 4))); drones.forEach((d, k) => { if (k > 3) { d.pos = [13 + k, 3.2, 11]; d.state = 'free'; } });
  w.finish();

  const over = c => [c.x + .5, c.y + 1.03, c.z + .5], go = (d, to, then) => { const c = flightCost(Math.hypot(to[0] - d.pos[0], to[1] - d.pos[1], to[2] - d.pos[2]), d.load, d.id === 'builder_drone'); d.charge -= c; d.spent += c; d.leg = { a: [...d.pos], b: to, k: 0, n: Flight.ticks(to[0] - d.pos[0], to[1] - d.pos[1], to[2] - d.pos[2], d.id === 'builder_drone' ? .46 : .44), then }; d.state = 'fly'; };
  const by = (c, d) => [c.at[0] + Math.cos(d.n * 2.4) * .42, c.at[1] + d.n % 3 * .3, c.at[2] + Math.sin(d.n * 2.4) * .42]; // several at one chest keep out of each other's blades
  const act = (d, name, n, then) => { d.state = 'act'; d.act = name; d.actT = 0; d.wait = n; d.then = then; }, grab = (d, then) => act(d, 'grab', 8, then), ends = d => { d.state = 'free'; };
  const wares = ['cobblestone', 'oak_planks', 'cobblestone', 'shingles', 'cobblestone', 'glass']; let ware = 0, round = 0;
  const trips = [], rests = d => d.state === 'pad', filling = p => p.by && rests(p.by) && p.by.charge < DRONE.battery, draw = () => DRONE.tower + drones.filter(rests).length * DRONE.sip + pads.filter(filling).length * DRONE.pad;
  const errand = d => { // a carrier's: what is there to fetch, and who asks for it
    const o = [[A, R, () => 'iron_ingot', 26], [S, E, () => wares[ware++ % wares.length], 40], [C, S, () => 'cog', 60]]; for (let k = 0; k < 3; k++) { const [a, b, id, cap] = o[round++ % 3]; if (stock.get(a) < DRONE.crate || stock.get(b) >= cap) continue; stock.set(a, stock.get(a) - DRONE.crate); d.spent = 0;
      go(d, by(a, d), () => grab(d, () => { d.held = itemLayer(id()); d.load = DRONE.crate; go(d, by(b, d), () => grab(d, () => { d.held = null; d.load = 0; stock.set(b, stock.get(b) + DRONE.crate); trips.push((d.spent + d.spent * .2) / DRONE.crate); if (trips.length > 14) trips.shift(); ends(d); })); })); return true; } return false; };
  const build = d => {
    if (mode === 'build') { const c = plan.find(c => !c.by && !c.want); if (!c) return false; c.by = d; go(d, by(E, d), () => grab(d, () => { d.held = itemLayer(c.id); d.load = 1; stock.set(E, Math.max(4, stock.get(E) - 1)); go(d, over(c), () => act(d, 'build', 12, () => { c.want = 1; c.by = null; d.held = null; d.load = 0; dust(c); ends(d); })); })); return true; }
    if (mode === 'clear') { const c = plan.findLast(c => !c.by && c.want); if (!c) return false; c.by = d; go(d, over(c), () => act(d, 'build', 12, () => { c.want = 0; c.by = null; d.held = itemLayer(c.id); d.load = 1; dust(c); go(d, by(S, d), () => grab(d, () => { d.held = null; d.load = 0; stock.set(S, stock.get(S) + 1); ends(d); })); })); return true; }
    return false; };
  const dust = c => { for (let n = 0; n < 5; n++) fx.puff(c.x + rand(), c.y + rand(), c.z + rand(), { s: .14, grow: .2, life: .6, a: .6, c: [.86, .82, .74] }); };
  let shown = 34; const all = () => {
    w.ticks++; shown += (draw() - shown) * .003; for (const j of jobs) j(); B.tick(); for (const a of arms) a.tick(); for (const m of mach) m.tick();
    for (const d of drones) {
      d.prev = [...d.pos, d.yaw, d.pitch]; if (d.act) d.actT += .05;
      if (d.state === 'fly') { const l = d.leg, o = []; l.k++; Flight.sample(d.n, l.b[0] - l.a[0], l.b[1] - l.a[1], l.b[2] - l.a[2], l.k / l.n, o); d.pos = [l.a[0] + o[0], l.a[1] + o[1], l.a[2] + o[2]]; d.pitch = o[4]; if (o[3] !== null) { let dy = o[3] - d.yaw; dy -= Math.round(dy / 360) * 360; d.yaw += clamp(dy, -18, 18); } if (l.k >= l.n) { d.pos = [...l.b]; d.pitch = 0; d.leg = null; l.then(); } }
      else if (d.state === 'act') { if (--d.wait <= 0) { d.act = null; const t = d.then; d.then = null; t(); } }
      else if (rests(d)) { d.charge = Math.min(DRONE.battery, d.charge + DRONE.pad); if (--d.wait <= 0 && d.charge >= DRONE.battery) { d.state = 'free'; if (d.home) d.home.by = null; d.home = null; } }
      if (d.state === 'free') { // work first; with little left in the battery, or nothing to do, to a pad on the tower
        const low = d.charge < DRONE.battery * .3, p = low && pads.find(p => !p.by), rest = p => { p.by = d; d.home = p; go(d, p.at, () => { d.state = 'pad'; d.wait = 20; }); }; if (p) rest(p); else if (low || !(d.id === 'builder_drone' ? build(d) : errand(d))) { const q = pads.find(p => !p.by); if (q && d.charge < DRONE.battery * .8) rest(q); else d.pos[1] += (3.4 - d.pos[1]) * .04; } }
    }
    for (const c of plan) { c.was = c.size; c.size += (c.want - c.size) * .45; if (Math.abs(c.want - c.size) < .01) c.size = c.want; }
    if (mode === 'build' && plan.every(c => c.want)) { mode = 'done'; pause = 170; } else if (mode === 'done' && --pause <= 0) mode = 'clear'; else if (mode === 'clear' && plan.every(c => !c.want && !c.by)) { mode = 'rest'; pause = 40; } else if (mode === 'rest' && --pause <= 0) mode = 'build';
  };
  pads.forEach((p, k) => { p.by = drones[k]; }); for (let i = 0; i < 460; i++) all(); fx.p = []; const M = new Float64Array(IDENT);
  const sized = (slot, c, k) => { M[0] = M[5] = M[10] = k; M[3] = (c.x + .5) * (1 - k); M[7] = (c.y + .5) * (1 - k); M[11] = (c.z + .5) * (1 - k); w.setBone(slot, M); };
  return { world: w, belts: B, drones, plan, facts: () => [[Math.round(shown), 'power all in all'], [trips.length ? Math.round(trips.reduce((a, b) => a + b, 0) / trips.length) : 0, 'power an item, by drone'], [0, 'power an item, by belt']], get mode() { return mode; }, box: [-.4, -1.8, -.4, 24.4, 7, 17.4], view: { fit: [1, 0, 1, 23, 4, 16], yaw: -20, pitch: 34, r: 13, out: .55, tall: { yaw: 22, pitch: 36, fit: [3.5, 0, 1.5, 22, 4.5, 15.5] } },
    labels: [...labelsFor(w, [ /^tag_/, /_fabricator/], ['sunplate', 'swing_arm', 'line_post']), { text: 'Hut, from a plan', at: [[HX + 3, 6.3, HZ + 2.5]] }, { text: '188 power', cls: 'speed', live: () => `${Math.round(shown)} power`, at: [], follow: () => [11.5, 4.5, 7.5] }, ...drones.filter((_, k) => k % 4 === 0).map(d => ({ text: title(d.id), at: [[0, 0, 0]], follow: () => d.state === 'pad' ? null : [d.pos[0], d.pos[1] + .75, d.pos[2]] }))],
    step: makeTicker(all), frame(f, dt) {
      sky(dt); B.draw(w, f); for (const a of arms) a.frame(w, f, dt); const now = (w.ticks + f) / 20;
      for (const c of plan) { const k = (c.was ?? c.size) + (c.size - (c.was ?? c.size)) * f; sized(c.real, c, k < .01 ? 0 : k); sized(c.faint, c, mode === 'build' && !c.want ? 1 : 0); }
      pads.forEach(p => { tower.lit[p.lamp] = filling(p) ? .6 + .4 * Math.sin(now * 5) : 0; });
      for (const d of drones) {
        const q = [0, 1, 2].map(k => d.prev[k] + (d.pos[k] - d.prev[k]) * f), i = d.i, rest = d.state === 'pad'; let dy = d.yaw - d.prev[3]; dy -= Math.round(dy / 360) * 360; const yaw = d.prev[3] + dy * f, pitch = -(d.prev[4] + (d.pitch - d.prev[4]) * f) * D2R, c = Math.cos(pitch), s = Math.sin(pitch), h = 4.8;
        const T = [1, 0, 0, 0, 0, c, -s, h - c * h + s * 8, 0, s, c, 8 - s * h - c * 8]; i.base = mul(placement(q[0] - .5, q[1] + (rest ? 0 : Math.sin(now * 3 + d.n) * .03), q[2] - .5, yaw / 90), T); const a = rest ? 'idle' : 'fly'; if (i.anim !== a) { i.anim = a; i.time = rand(); }
        i.over = d.act && i.m.anims[d.act] ? [d.act, d.actT + f * .05] : null; if (d.held !== null) { const p = mulPoint(i.base, 8, 0, 8), y = yaw * D2R; if (isCube(d.held)) w.item(p[0], p[1] - .3, p[2], .34, -y, 0, d.held); else w.item(p[0], p[1] - .17, p[2], .42, -y, Math.PI / 2, d.held, 1); } }
      fx.draw(w, dt); return f;
    } };
}
