// The four stages. Each returns {world, view, box, tick(), frame(f, dt)}; f is how far we are between two 20-a-second ticks.
const tall = () => { const c = document.getElementById('gl'); return c.clientWidth / (c.clientHeight || 1) < 1.15; };
const easeTo = (a, b, k) => a + (b - a) * k;
const rand = (() => { let s = 1234567; return () => { s = (s * 1103515245 + 12345) & 0x7fffffff; return s / 0x7fffffff; }; })();

/** Where names go: over every machine that matches, then over one of each of the other kinds, wherever along its run there is room. The first have right of way. */
function labelsFor(w, every, one) {
  const top = i => { const m = i.m, p = mulPoint(i.base, (m.lo[0] + m.hi[0]) / 2, 0, (m.lo[2] + m.hi[2]) / 2); return [p[0], i.y + Math.min(m.hi[1] / 16, /_arm$/.test(i.id) ? 1.5 : 9) + .25, p[2]]; }, out = [];
  for (const i of w.insts) if (every.some(r => r.test(i.id))) out.push({ text: title(i.id), at: [top(i)] });
  for (const k of one) { const all = w.insts.filter(i => blockOf(i.id) === k); const mid = (all.length - 1) / 2; if (all.length) out.push({ text: title(k), at: all.map((i, n) => [Math.abs(n - mid), top(i)]).sort((a, b) => a[0] - b[0]).map(a => a[1]) }); }
  return out;
}
/** Smoke, sparks, tracers. */
class Fx {
  constructor() { this.p = []; }
  puff(x, y, z, o = {}) { this.p.push({ x, y, z, vx: (rand() - .5) * .25, vy: .6 + rand() * .3, vz: (rand() - .5) * .25, s: .16, grow: .22, life: 1.8, t: 0, c: [.93, .92, .88], a: .55, g: 0, ...o }); }
  beam(a, b, w, c, life) { this.p.push({ a, b, w, c, life, t: 0, al: 1 }); }
  shards(x, y, z, n, c, sp = 2.4) { for (let i = 0; i < n; i++) { const a = rand() * 6.283, v = sp * (.4 + rand() * .6); this.puff(x, y, z, { vx: Math.cos(a) * v, vz: Math.sin(a) * v, vy: 1.5 + rand() * 2.5, s: .07 + rand() * .08, grow: -.04, life: .8 + rand() * .4, c, a: 1, g: -8 }); } }
  draw(world, dt) {
    for (const p of this.p) {
      p.t += dt; const k = p.t / p.life; if (k >= 1) continue;
      if (p.a && p.b) { world.fx(p.a, p.b, p.w, p.c, (1 - k) * p.al); continue; }
      p.vy += p.g * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt; if (p.g && p.y < .05) { p.y = .05; p.vy = 0; p.vx *= .8; p.vz *= .8; }
      const P = [p.x, p.y, p.z]; world.fx(P, P, Math.max(.01, p.s + p.grow * p.t), p.c, p.g ? p.a : p.a * (1 - k) * Math.min(1, k * 8));
    }
    this.p = this.p.filter(p => p.t < p.life);
  }
}

/** An item in an arm's hand: upright, its middle on the bone `hold`. `lying` 1..0 tips it up, and lets it grow, as it leaves the belt. */
function holdItem(world, M, [x, y, z], lay, lying = 0) {
  const d = mulDir(M, 0, 0, -1), l = Math.hypot(d[0], d[2]) || 1, yaw = Math.atan2(d[0], d[2]), k = 1 - lying;
  if (isCube(lay)) { const size = CUBE + (HELD_CUBE - CUBE) * k; world.item(x, y - size / 2 * k, z, size, yaw, 0, lay); return; }
  const size = FLAT + (HELD_FLAT - FLAT) * k, pitch = k * Math.PI / 2, half = size / 32 * Math.sin(pitch); world.item(x - d[0] / l * half, y, z - d[2] / l * half, size, yaw, pitch, lay, 1);
}
// ---- arms: fetch from behind, turn, put down in front. `from` and `to` are ports: {take(want) -> item, give(item) -> bool, at: [x,y,z]}
const ARM_TICKS = { burner_arm: 40, swing_arm: 24, long_arm: 24, quick_arm: 12, bulk_arm: 16 };
class Arm {
  constructor(world, x, z, turns, id, from, to, o = {}) {
    const m = model(id); this.T = ARM_TICKS[id]; this.from = from; this.to = to; this.want = o.want; this.inst = world.place(id, x, o.y ?? 0, z, turns, { anim: null });
    this.p = this.q = 0; this.state = 'wait'; this.held = null; this.inst.arm = this; this.hold = m.index.get('hold') ?? m.index.get('hand') ?? m.bones.length - 1; this.dir = turns; this.grip = o.grip ?? 1;
    this.holds = [this.hold, m.index.get('hold_2'), m.index.get('hold_3')].filter(i => i !== undefined); // a bulk arm carries a heap in its scoop
  }
  tick() {
    this.q = this.p;
    if (this.state === 'wait') { const it = this.grip > 1 ? this.from.takeMany(this.grip) : this.from.take(this.want); if (it) { this.held = it; this.state = 'out'; this.grab = it.cur ? [...it.cur] : null; this.grabT = 1; } }
    else if (this.state === 'out') { this.p = Math.min(.5, this.p + 1 / this.T); if (this.p >= .5 && this.to.give(this.held, this.tip)) { this.held = null; this.state = 'back'; } }
    else { this.p += 1 / this.T; if (this.p >= 1) { this.p = 0; this.q -= 1; this.state = 'wait'; } }
  }
  frame(world, f, dt) {
    const ph = this.q + (this.p - this.q) * f, i = this.inst, L = i.m.anims.swing?.length ?? 1;
    i.pose.reset(); i.pose.apply('swing', ((ph % 1) + 1) % 1 * L * .99999); const mats = i.pose.compute(i.base), M = mats[this.hold]; this.tip = mulPoint(M, ...i.m.bones[this.hold].pivot);
    i.anim = 'swing'; i.time = ((ph % 1) + 1) % 1 * L * .99999; i.rate = 0;
    if (this.held) { let [x, y, z] = this.tip; if (this.grabT > 0 && this.grab) { const k = this.grabT = Math.max(0, this.grabT - dt * 10); x += (this.grab[0] - x) * k; y += (this.grab[1] - y) * k; z += (this.grab[2] - z) * k; }
      holdItem(world, M, [x, y, z], this.held.lay, this.grabT); if (this.held.n) this.holds.slice(1).forEach((h, k) => { if (this.held.n > 4 * (k + 1)) holdItem(world, mats[h], mulPoint(mats[h], ...i.m.bones[h].pivot), this.held.lay); }); }
  }
}
const beltPort = (belts, c) => ({
  take: want => belts.takeNear(c, want),
  give(it, tip) {
    // the lane further from the arm, like a person reaching over
    const near = l => { const w = toWorld(c, beltPoint(c, l, .5, 0)); return Math.hypot(w[0] - this.arm[0], w[2] - this.arm[1]); };
    const far = near(0) > near(1) ? 0 : 1; return !!belts.spawn(it.id, c, far, 128, tip);
  },
  arm: [0, 0],
});
function armOnBelt(belts, c, ax, az) { const p = beltPort(belts, c); p.arm = [ax + .5, az + .5]; return p; }
const crate = ids => { let n = 0; return { take: () => { const id = ids[n++ % ids.length]; return { id, lay: itemLayer(id) }; }, give: () => true }; };

// ---- the land: a piece of Minecraft-like ground floating in the sky, drawn block by block
const DAY = { sky: [.77, .78, .81], sun: [.25, .24, .2], fog: [.66, .82, .98], skyTop: [.4, .63, .95] };
const NIGHT = { sky: [.24, .27, .4], sun: [.09, .1, .15], fog: [.075, .09, .17], skyTop: [.02, .025, .06] };
const pickOf = (x, z, n) => ((x * 73856093 ^ z * 19349663) >>> 3) % n;
/** Ground over x0..x1, z0..z1 (blocks) plus a ragged grass rim. floorAt(x, z) gives the top texture, or nothing for grass. */
const GRASS = { top: ['mock_grass_b', 'mock_grass_a'], rim: 'mock_grass_side', under: 'mock_dirt', deep: 'mock_stone' };
function island(w, x0, z0, x1, z1, rim, floorAt, o = {}) {
  const S = o.soil ?? GRASS;
  const inside = (x, z) => x >= x0 && x < x1 && z >= z0 && z < z1, out = (x, z) => Math.max(x0 - x, x - x1 + 1, z0 - z, z - z1 + 1, 0), deep = new Map(), K = (x, z) => x * 1000 + z;
  for (let x = x0 - rim - 1; x <= x1 + rim; x++) for (let z = z0 - rim - 1; z <= z1 + rim; z++) { const d = out(x, z); if (d > rim || (d === rim && pickOf(x, z, 5) < 2)) continue; const e = Math.min(x - x0 + rim, x1 + rim - 1 - x, z - z0 + rim, z1 + rim - 1 - z); deep.set(K(x, z), 2 + Math.min(3, Math.floor(e / 2)) + pickOf(x + 7, z, 2)); }
  for (const [k, d] of deep) {
    const x = Math.floor((k + 500) / 1000), z = k - x * 1000, top = (inside(x, z) && floorAt?.(x, z)) || null, holes = o.hole?.(x, z);
    if (!holes) w.quad(top ?? S.top[pickOf(x, z, 2)], [[x, 0, z + 1, 0, 16], [x + 1, 0, z + 1, 16, 16], [x + 1, 0, z, 16, 0], [x, 0, z, 0, 0]], [0, 1, 0]);
    for (const [dx, dz, n, c] of [[0, -1, [0, 0, -1], [1, 0, 0, 0]], [0, 1, [0, 0, 1], [0, 1, 1, 1]], [-1, 0, [-1, 0, 0], [0, 0, 0, 1]], [1, 0, [1, 0, 0], [1, 1, 1, 0]]]) {
      const nd = deep.get(K(x + dx, z + dz)) ?? 0; for (let y = nd; y < d; y++) { const t = y === 0 ? (top ? S.deep : S.rim) : y < 2 ? S.under : S.deep; w.quad(t, [[x + c[0], -y - 1, z + c[1], 0, 16], [x + c[2], -y - 1, z + c[3], 16, 16], [x + c[2], -y, z + c[3], 16, 0], [x + c[0], -y, z + c[1], 0, 0]], n); }
    }
    if (!top && !holes && !o.bare?.(x, z)) { const r = pickOf(x * 3 + 1, z * 5 + 2, 100); const p = o.plants ?? 34; if (r < p) plant(w, x, z, r < p * .79 ? 'mock_blades' : r < p * .91 ? 'mock_flower_a' : 'mock_flower_b'); }
  }
}
function plant(w, x, z, t) { for (const [a, b, c, d] of [[.15, .15, .85, .85], [.85, .15, .15, .85]]) w.quad(t, [[x + a, 0, z + b, 0, 16], [x + c, 0, z + d, 16, 16], [x + c, 1, z + d, 16, 0], [x + a, 1, z + b, 0, 0]], [0, 1, 0]); }
const cube = (w, x, y, z, t, skip = '') => w.box(x, y, z, x + 1, y + 1, z + 1, t, skip);
function tree(w, x, z, h = 5) {
  for (let y = 0; y < h; y++) cube(w, x, y, z, { side: 'mock_log', up: 'mock_log_top', down: 'mock_log_top' }, y ? 'ud' : 'd');
  for (let y = h - 2; y <= h + 1; y++) { const r = y < h ? 2 : 1; for (let a = -r; a <= r; a++) for (let b = -r; b <= r; b++) { if (!a && !b && y < h) continue; if (Math.abs(a) === r && Math.abs(b) === r && (y > h || pickOf(x + a + y * 3, z + b, 3) < 2)) continue; cube(w, x + a, y, z + b, 'mock_leaves'); } }
}
/** A lamp on a short post. */
function lamp(w, x, z, r = 7, k = 1) { w.box(x + .4375, 0, z + .4375, x + .5625, 1, z + .5625, 'mock_log', 'd'); const g = .28; for (const [n, p] of [[[0, 0, -1], [[1, 0, 0], [0, 0, 0], [0, 1, 0], [1, 1, 0]]], [[0, 0, 1], [[0, 0, 1], [1, 0, 1], [1, 1, 1], [0, 1, 1]]], [[-1, 0, 0], [[0, 0, 0], [0, 0, 1], [0, 1, 1], [0, 1, 0]]], [[1, 0, 0], [[1, 0, 1], [1, 0, 0], [1, 1, 0], [1, 1, 1]]], [[0, 1, 0], [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]]]])
  w.quad('mock_lantern', p.map(([a, b, c], i) => [x + .5 + (a - .5) * 2 * g, 1 + b * .625, z + .5 + (c - .5) * 2 * g, i === 1 || i === 2 ? 16 : 0, i < 2 ? 16 : 0]), n, 0, 1); if (k) w.light(x + .5, 1.5, z + .5, r, [1.05 * k, .7 * k, .34 * k]); }
/** Square clouds drifting below the island, each on a bone of its own. */
function clouds(w, cx, cz, R, n = 9) {
  const C = []; for (let i = 0; i < n; i++) {
    const a = i / n * 6.283 + .4, d = R * (.9 + rand() * .9), bone = w.nBones++, x = Math.cos(a) * d, z = Math.sin(a) * d, y = -20 - rand() * 10, S = 2, W = 4 + Math.floor(rand() * 4), D = 2 + Math.floor(rand() * 3), on = (p, q) => p >= 0 && q >= 0 && p < W && q < D && !((p === 0 || p === W - 1) && (q === 0 || q === D - 1) && (p + q + i) % 2);
    for (let p = 0; p < W; p++) for (let q = 0; q < D; q++) if (on(p, q)) { const X = (p - W / 2) * S, Z = (q - D / 2) * S, f = (n, pts) => w.quad('mock_cloud', pts.map((v, j) => [X + v[0] * S, v[1] * 1.5, Z + v[2] * S, j === 1 || j === 2 ? 16 : 0, j < 2 ? 16 : 0]), n, bone);
      f([0, 1, 0], [[0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]]); if (!on(p, q - 1)) f([0, 0, -1], [[1, 0, 0], [0, 0, 0], [0, 1, 0], [1, 1, 0]]); if (!on(p, q + 1)) f([0, 0, 1], [[0, 0, 1], [1, 0, 1], [1, 1, 1], [0, 1, 1]]); if (!on(p - 1, q)) f([-1, 0, 0], [[0, 0, 0], [0, 0, 1], [0, 1, 1], [0, 1, 0]]); if (!on(p + 1, q)) f([1, 0, 0], [[1, 0, 1], [1, 0, 0], [1, 1, 0], [1, 1, 1]]); }
    C.push({ bone, x: cx + x, y, z: cz + z });
  }
  const M = new Float64Array(IDENT); let t = 0; return dt => { t += dt * .35; for (const c of C) { const s = R * 1.7, x = ((c.x - cx + t + s) % (2 * s) + 2 * s) % (2 * s) - s + cx; M[3] = x; M[7] = c.y; M[11] = c.z; w.setBone(c.bone, M); } };
}
const works = (x, z) => ['mock_tile_a', 'mock_tile_b', 'mock_tile_c', 'mock_tile_c'][pickOf(x, z, 4)];

function makeTicker(fn) { let acc = 0; return (dt) => { acc = Math.min(acc + dt * 20, 5); while (acc >= 1) { fn(); acc -= 1; } return acc; }; }
function feeder(belts, c, ids, density = [1, 1]) {
  // a belt end in the ground that keeps sending things out, `density` of the places used on each lane
  const debt = [0, 0], n = [0, 0];
  return () => { for (const l of [0, 1]) { if (!density[l]) continue; debt[l] += c.speed; if (debt[l] >= GAP) { const s = Array.isArray(ids[0]) ? ids[l] : ids; if (rand() > density[l]) { debt[l] -= GAP; continue; } if (belts.spawn(s[n[l] % s.length], c, l, Math.min(40, debt[l] - GAP))) { n[l]++; debt[l] -= GAP; } else debt[l] = GAP; } } };
}
const drain = (belts, c) => () => { for (const L of c.lanes) while (L.length && L[0].pos > 205) belts.remove(L[0]); };

// ------------------------------------------------------------------------------------------------ 1. belts
function beltsScene() {
  const w = new World({ ...DAY }), B = new Belts(), jobs = [], arms = [];
  island(w, 0, 0, 14, 13, 4, works, { bare: (x, z) => z > 13 && x > 2 && x < 9 }); tree(w, 0, -3, 5); tree(w, 17, 4, 4); tree(w, 9, -4, 4); const sky = clouds(w, 7, 6, 17);
  const src = (x, z, d, tier, ids, den) => { const c = B.put(x, 0, z, d, { tier, kind: 'out' }); jobs.push(feeder(B, c, ids, den)); return c; };
  const sink = (x, z, d, tier) => { const c = B.put(x, 0, z, d, { tier, kind: 'in' }); jobs.push(drain(B, c)); return c; };
  // diamond: across the back half, ducking under the iron trunk
  src(13, 5, 3, 'diamond', ['relay', 'cell', 'relay', 'motor'], [.8, .62]); B.run([[12, 0, 5], [11, 0, 5]], 'diamond'); B.dive(10, 0, 5, 3, 4, 'diamond'); B.run([[5, 0, 5], [1, 0, 5]], 'diamond'); sink(0, 5, 3, 'diamond');
  // stone: both lanes full, two corners, then onto one lane of the trunk
  src(0, 10, 1, 'stone', [['iron_ingot'], ['cog']], [1, .82]); B.run([[1, 0, 10], [5, 0, 10], [5, 0, 8], [7, 0, 8]], 'stone');
  // iron trunk: copper on the right lane only until the stone belt joins
  src(8, 12, 0, 'iron', ['wire_coil', 'copper_ingot'], [0, .9]); B.run([[8, 0, 11], [8, 0, 4]], 'iron');
  B.put(8, 0, 3, 0, { tier: 'iron', kind: 'div' });
  B.run([[8, 0, 2], [8, 0, 1], [12, 0, 1]], 'iron'); sink(13, 1, 1, 'iron');
  B.run([[9, 0, 3], [12, 0, 3]], 'iron');
  B.run([[7, 0, 3], [3, 0, 3]], 'iron'); B.cells.delete('3,0,3'); B.list = B.list.filter(c => !(c.x === 3 && c.z === 3));
  B.put(3, 0, 3, 2, { tier: 'iron' }); B.put(3, 0, 4, 2, { tier: 'iron', slope: 1 }); B.put(3, 1, 5, 2, { tier: 'iron' }); B.put(3, 0, 6, 2, { tier: 'iron', slope: -1 });
  B.run([[3, 0, 7], [1, 0, 7]], 'iron'); sink(0, 7, 3, 'iron');
  B.link(); B.build(w);
  const box = (x, z) => w.box(x + .0625, 0, z + .0625, x + .9375, .875, z + .9375, { side: 'mock_crate', up: 'mock_crate_top' }, 'd');
  const arm = (id, x, z, d, from, to, o) => arms.push(new Arm(w, x, z, d, id, from, to, o)), at = (x, z, ax, az) => armOnBelt(B, B.get(x, 0, z), ax, az);
  arm('quick_arm', 12, 4, 2, at(12, 3, 12, 4), at(12, 5, 12, 4));
  arm('swing_arm', 2, 8, 2, at(2, 7, 2, 8), crate(['cog'])); box(2, 9);
  arm('burner_arm', 3, 11, 0, crate(['steel_ingot']), at(3, 10, 3, 11)); box(3, 12);
  arm('long_arm', 10, 8, 1, at(8, 8, 10, 8), crate(['cog'])); box(12, 8);
  poles(w, [[11, 10, 'line_post'], [6, 1, 'line_post']], [[0, 1]]);
  w.finish();
  const step = makeTicker(() => { for (const j of jobs) j(); B.tick(); for (const a of arms) a.tick(); w.ticks++; });
  for (let i = 0; i < 260; i++) { for (const j of jobs) j(); B.tick(); w.ticks++; }
  return { world: w, belts: B, box: [-.4, -1.8, -.4, 14.4, 2.6, 13.4], labels: labelsFor(w, [/_divider/], ['long_arm', 'quick_arm', 'swing_arm', 'burner_arm', 'stone_belt', 'iron_belt', 'diamond_belt', 'diamond_dive', 'line_post']),
    view: { fit: [0, 0, 0, 14, .4, 13], yaw: -28, pitch: 46, r: 9, tall: { yaw: -13, pitch: 56 } },
    step, frame(f, dt) { sky(dt); B.draw(w, f); for (const a of arms) a.frame(w, f, dt); return f; } };
}

// ------------------------------------------------------------------------------------------------ 2. the works
/** A machine with a recipe: {id: count} in, id out. */
class Works {
  constructor(need, out, ticks, o = {}) { this.need = need; this.out = out; this.ticks = ticks; this.have = {}; for (const k in need) this.have[k] = need[k] * (o.start ?? 0); this.done = 0; this.t = 0; this.cap = o.cap ?? 4; this.n = o.n ?? 1; this.run = 0; }
  tick() {
    const ok = !this.cut && this.done < this.cap && Object.entries(this.need).every(([k, n]) => this.have[k] >= n);
    if (ok) { if (++this.t >= this.ticks) { this.t = 0; for (const k in this.need) this.have[k] -= this.need[k]; if (this.out) this.done += this.n; } }
    this.run = easeTo(this.run, ok ? 1 : 0, .15); if (this.inst) { this.inst.rate = this.run * (this.speed ?? 1); this.inst.on = this.run; World.show(this.inst, this.run > .3); }
  }
  take(want) { if (!this.done || (want && !want(this.out))) return null; this.done--; return { id: this.out, lay: itemLayer(this.out) }; }
  wants(id) { return id in this.need && this.have[id] < this.need[id] * 3; }
  give(it) { if (!this.wants(it.id)) return false; this.have[it.id]++; return true; }
}
/** Poles and their wires, from the numbers in PostKind.java: one wire from each insulator to its partner, left to left. Cross-arms turn across the line. */
function poles(w, list, pairs, cut = -1) {
  const taut = cut < 0 ? 0 : w.nBones++, slack = cut < 0 ? 0 : w.nBones++; let sw = null;
  const P = list.map(([x, z, id], i) => { const near = pairs.find(p => p.includes(i)), o = near && list[near[0] === i ? near[1] : near[0]], turn = o && Math.abs(o[0] - x) > Math.abs(o[1] - z) ? 1 : 0; const inst = w.place(id, x, 0, z, turn, i === cut ? { free: true } : {}); if (i === cut) sw = inst; return { x, z, arm: turn ? [0, 1] : [1, 0], pins: DATA.posts[id] ?? [[0, model(id).hi[1] - 1]] }; });
  for (const [i, j] of pairs) { const a = P[i], c = P[j], dx = c.x - a.x, dz = c.z - a.z, s = p => p.arm[0] * -dz + p.arm[1] * dx >= 0 ? 1 : -1;
    for (const k of [-1, 1]) { const end = p => { const o = p.pins[0][0] / 16 * s(p) * k; return [p.x + .5 + p.arm[0] * o, p.pins[0][1] / 16, p.z + .5 + p.arm[1] * o]; }, A = end(a), B = end(c); const sag = .05 + Math.hypot(B[0] - A[0], B[1] - A[1], B[2] - A[2]) * .055, on = i === cut || j === cut; w.wire(A, B, sag, 'mock_wire', on ? taut : 0); if (on) w.wire(A, B, sag * 2.1, 'mock_wire_off', slack); } }
  // a pole that is switched off: its lever down, its glass dark, its wires slack and black
  const none = new Float64Array(12); return off => { w.setBone(taut, off ? none : IDENT); w.setBone(slack, off ? IDENT : none); sw.anim = off ? 'off' : null; sw.time = 0; sw.lit = { [sw.m.index.get('glass')]: off ? 0 : 1 }; };
}
/** Fills and empties a store over 24 seconds; it turns faster the fuller it is. */
function setCharge(i, t) { const f = .5 - .46 * Math.cos(t * Math.PI / 12); World.charge(i, f); i.rate = .3 + 1.9 * f; }
/** Middle of the highest face that looks up: where smoke leaves. */
function chimney(i) { let y = -1e9, n = 0, x = 0, z = 0; i.m.bones.forEach((b, j) => { for (const q of b.quads) if (q[3] > .9) { const c = [0, 0, 0]; for (let k = 5; k < 25; k += 5) { const p = mulPoint(i.pose.mats[j], q[k], q[k + 1], q[k + 2]); for (let a = 0; a < 3; a++) c[a] += p[a] / 4; } if (c[1] > y + .01) { y = c[1]; n = x = z = 0; } if (c[1] > y - .01) { n++; x += c[0]; z += c[2]; } } }); return [x / n, y, z / n]; }
function worksScene() {
  const w = new World({ ...DAY }), B = new Belts(), jobs = [], arms = [], mach = [], fx = new Fx(), F = tall() ? 3 : 2; // fronts look at the camera
  const pond = (x, z) => x < 3 && z > 15 && z < 19 && x > -4, onLode = (x, z) => x < 5 && x >= 0 && ((z > 0 && z < 6) || (z > 6 && z < 12) || (z > 12 && z < 16 && x < 3));
  island(w, 0, 0, 24, 18, 4, (x, z) => x < 5 || z > 17 ? null : works(x, z), { hole: (x, z) => pond(x, z) || onLode(x, z), bare: (x, z) => (x >= 0 && x < 6 && z >= 0) || z > 15 }); tree(w, 26, 3, 5); tree(w, 26, 11, 4); tree(w, 21, -3, 5); const sky = clouds(w, 12, 9, 25, 11);
  // the ground the bores stand on
  const patch = (x0, z0, x1, z1, id) => { for (let x = x0; x <= x1; x++) for (let z = z0; z <= z1; z++) { const n = id + '_' + [3, 2, 3, 1, 2, 0][(x * 5 + z * 3) % 6]; if (DATA.models[n]) w.place(n, x, -1, z, (x * 7 + z) % 4, { anim: 'idle' }); } };
  patch(0, 1, 4, 5, 'lode_iron'); patch(0, 7, 4, 11, 'lode_copper'); patch(0, 13, 2, 15, 'lode_coal');
  const put = (id, x, z, d, M, o = {}) => { const i = w.place(id, x, 0, z, d, { anim: 'work', hang: M && [/kiln|reckoner/.test(id) ? Object.keys(M.need)[0] : M.out ?? Object.keys(M.need)[0], M.out ?? Object.keys(M.need)[0]], ...o }); if (M) { M.inst = i; M.speed = o.rate ?? 1; mach.push(M); } return i; };
  const arm = (id, x, z, d, from, to, o) => arms.push(new Arm(w, x, z, d, id, from, to, o)), at = (x, z, ax, az) => armOnBelt(B, B.get(x, 0, z), ax, az);

  const oreI = new Works({}, 'raw_iron', 9, { cap: 2 }), oreC = new Works({}, 'raw_copper', 11, { cap: 2 }), coal = new Works({}, 'coal', 30, { cap: 2 });
  put('bore', 2, 3, F, oreI); put('bore', 2, 9, F, oreC); put('burner_drill', 1, 14, F, coal);
  const kI = [0, 1].map(() => new Works({ raw_iron: 1 }, 'iron_ingot', 40, { start: 2 })), kC = new Works({ raw_copper: 1 }, 'copper_ingot', 22, { start: 2 });
  put('mock_furnace', 8, 3, F, kI[0], { free: true }); put('mock_furnace', 8, 1, F, kI[1], { free: true }); put('arc_kiln', 9, 9, F, kC);
  // recipes as in core.Recipes: cog = 3 iron + 1 coal -> 4, relay = 4 wire coil + 1 cog + 1 coal -> 2, brass card = 3 copper + 1 iron + 1 coal -> 2
  const fCog = new Works({ iron_ingot: 3, coal: 1 }, 'cog', 40, { start: 1, n: 4, cap: 5 }), fRelay = new Works({ wire_coil: 4, cog: 1, coal: 1 }, 'relay', 70, { start: 1, n: 2 }), fCard = new Works({ copper_ingot: 3, iron_ingot: 1, coal: 1 }, 'brass_card', 55, { start: 1, n: 2 }), rk = new Works({ brass_card: 1 }, null, 60, { start: 2 });
  put('stone_fabricator', 15, 5, F, fCog); put('iron_fabricator', 15, 11, F, fRelay); put('diamond_fabricator', 21, 12, F, fCard); put('reckoner', 21, 6, F, rk);

  B.run([[4, 0, 3], [6, 0, 3], [6, 0, 1]], 'stone'); B.run([[10, 0, 1], [10, 0, 3], [11, 0, 3]], 'stone'); B.run([[4, 0, 9], [6, 0, 9]], 'stone'); B.run([[2, 0, 14], [4, 0, 14]], 'stone');
  const line = (x, z1, tier, ids, den) => { jobs.push(feeder(B, B.put(x, 0, 0, 2, { tier, kind: 'out' }), ids, den)); B.run([[x, 0, 1], [x, 0, z1 - 1]], tier); jobs.push(drain(B, B.put(x, 0, z1, 2, { tier, kind: 'in' }))); };
  line(12, 14, 'iron', [['iron_ingot', 'copper_ingot', 'iron_ingot'], ['wire_coil', 'coal', 'wire_coil']], [.34, .8]); line(18, 14, 'diamond', [['copper_ingot', 'copper_ingot', 'iron_ingot'], ['coal', 'copper_ingot', 'iron_ingot']], [.6, .6]);
  B.run([[14, 0, 8], [16, 0, 8]], 'stone'); B.run([[20, 0, 9], [22, 0, 9]], 'stone');
  B.link(); B.build(w);
  const spill = (M, c) => { let l = 0; return () => { if (M.done && B.spawn(M.out, c, l, 24)) { M.done--; l ^= 1; } }; };
  jobs.push(spill(oreI, B.get(4, 0, 3)), spill(oreC, B.get(4, 0, 9)), spill(coal, B.get(2, 0, 14)));
  arm('burner_arm', 7, 3, 1, at(6, 3, 7, 3), kI[0]); arm('burner_arm', 7, 1, 1, at(6, 1, 7, 1), kI[1]); arm('swing_arm', 7, 9, 1, at(6, 9, 7, 9), kC);
  arm('burner_arm', 9, 3, 1, kI[0], at(10, 3, 9, 3)); arm('burner_arm', 9, 1, 1, kI[1], at(10, 1, 9, 1)); arm('swing_arm', 11, 9, 1, kC, at(12, 9, 11, 9));
  const only = (M) => ({ want: id => M.wants(id) });
  arm('quick_arm', 13, 5, 1, at(12, 5, 13, 5), fCog, only(fCog)); arm('swing_arm', 15, 7, 2, fCog, at(15, 8, 15, 7)); arm('swing_arm', 16, 9, 2, at(16, 8, 16, 9), fRelay, only(fRelay));
  arm('quick_arm', 13, 11, 1, at(12, 11, 13, 11), fRelay, { want: id => id !== 'cog' && fRelay.wants(id) }); arm('swing_arm', 17, 11, 1, fRelay, at(18, 11, 17, 11));
  arm('quick_arm', 19, 12, 1, at(18, 12, 19, 12), fCard, only(fCard)); arm('swing_arm', 20, 10, 0, fCard, at(20, 9, 20, 10)); arm('swing_arm', 22, 8, 0, at(22, 9, 22, 8), rk, only(rk));
  const fire = new Works({ coal: 1 }, null, 70, { start: 3 }); const boil = put('boiler', 7, 15, F, fire), top = chimney(boil); arm('burner_arm', 5, 14, 1, at(4, 14, 5, 14), fire, only(fire));
  put('steam_engine', 16, 15, F, null); const wheel = put('flywheel', 21, 15, F, null); put('sunplate', 21, 2, F, null);
  // water in, steam across
  for (let z = 16; z < 19; z++) for (let x = -3; x < 3; x++) { w.quad('mock_water', [[x, -.13, z + 1, 0, 16], [x + 1, -.13, z + 1, 16, 16], [x + 1, -.13, z, 16, 0], [x, -.13, z, 0, 0]], [0, 1, 0]); for (const [dx, dz, c, n] of [[0, -1, [0, 0, 1, 0], [0, 0, 1]], [0, 1, [1, 1, 0, 1], [0, 0, -1]], [-1, 0, [0, 1, 0, 0], [1, 0, 0]], [1, 0, [1, 0, 1, 1], [-1, 0, 0]]]) if (!pond(x + dx, z + dz)) w.quad('mock_dirt', [[x + c[0], -1, z + c[1], 0, 16], [x + c[2], -1, z + c[3], 16, 16], [x + c[2], 0, z + c[3], 16, 0], [x + c[0], 0, z + c[1], 0, 0]], n); }
  w.place('intake_pump', 3, 0, 17, 1, { anim: 'work' });
  pipes(w, [[4, 17], [5, 17], [6, 17], [7, 17]], [[3, 17], [7, 16]]); pipes(w, [[9, 15], [10, 15], [11, 15], [12, 15], [13, 15], [14, 15]], [[8, 15], [15, 15]]);
  const posts = [[6, 6, 'line_post'], [11, 6, 'line_post'], [13, 13, 'line_post'], [18, 16, 'line_post'], [19, 9, 'line_post'], [19, 3, 'line_post'], [6, 12, 'pylon']];
  const power = poles(w, posts, [[0, 1], [1, 2], [2, 3], [3, 4], [4, 5], [0, 6], [6, 2]], 5);
  w.finish(); let off = null; const lever = () => { const now = w.ticks % 420 > 300; if (now !== off) { power(off = now); rk.cut = now; } }; // somebody saves power at the research desk now and then
  const all = () => { for (const j of jobs) j(); B.tick(); for (const a of arms) a.tick(); for (const m of mach) m.tick(); w.ticks++; lever(); };
  for (let i = 0; i < 460; i++) all();
  const puffs = boil.m.bones.some(b => b.name.startsWith('puff'));
  const step = makeTicker(() => { all(); if (!puffs && w.ticks % 8 === 0) fx.puff(top[0], top[1] + .1, top[2], { c: [.95, .95, .95], a: .85, s: .22 });
    setCharge(wheel, w.ticks / 20); });
  return { world: w, belts: B, mach, box: [-.4, -1.8, -.4, 24.4, 5, 18.4], view: { fit: [0, 0, 1, 17, 2.4, 12.5], yaw: -24, pitch: 40, r: 14, out: .34, tall: { yaw: -118, pitch: 46, fit: [1, 0, 1.4, 18.6, 2.6, 6.8] } },
    labels: labelsFor(w, [/_fabricator|_kiln|^bore|^boiler|engine|flywheel|reckoner|sunplate|burner_drill|pump/], ['swing_arm', 'stone_belt', 'iron_belt', 'burner_arm', 'mock_furnace', 'diamond_belt', 'pylon', 'line_post', 'pipe']),
    step, frame(f, dt) { sky(dt); B.draw(w, f); for (const a of arms) a.frame(w, f, dt); fx.draw(w, dt); return f; } };
}
/** Straight pieces in a run, else a joint with an arm towards each neighbour, as in blockstates/pipe.json. */
function pipes(w, cells, ends, o = {}) {
  const has = (x, z) => [...cells, ...ends].some(c => c[0] === x && c[1] === z);
  for (const [x, z] of cells) {
    const on = [0, 1, 2, 3].filter(d => has(x + DX[d], z + DZ[d])); if (on.length === 2 && on[1] - on[0] === 2) { w.place('pipe_straight', x, 0, z, on[0], o); continue; }
    w.place('pipe_core', x, 0, z, 0, o); for (const d of on) w.place('pipe_arm_north', x, 0, z, d, o);
  }
}

