// ------------------------------------------------------------------------------------------------ under attack
// A crowd as client/skarn/SkarnMesh.java draws one: from afar every Skarn is two still poses of its `_far` model, swapped at each half stride.
const HORDE_VERT = `
in vec4 aLayers; in vec3 aNorm; in vec2 aHow; in vec4 iAt; in vec4 iIs; // pose and glow; x y z yaw; strides, grade, scale, hit
out float vPast; out vec2 vUv; flat out float vLayer; flat out float vGlow; flat out float vHit; out float vDist;
${VERT_COMMON}
void main(){
  vPast = -1.; float s = fract(iIs.x), on = step(abs(aHow.x - step(.5,s)), .25), c = cos(iAt.w), n = sin(iAt.w); vec3 p = (position - vec3(8.,0.,8.))/16.*iIs.z*on; p.y += .05*abs(sin(s*6.283))*on*iIs.z;
  vec4 w = vec4(c*p.x - n*p.z + iAt.x, p.y + iAt.y, n*p.x + c*p.z + iAt.z, 1.); int g = int(iIs.y+.5); vUv = uv; vLayer = g==0 ? aLayers.x : g==1 ? aLayers.y : g==2 ? aLayers.z : aLayers.w;
  #ifdef DEPTH
    gl_Position = uSun*w;
  #else
    lightAt(w.xyz, vec3(c*aNorm.x - n*aNorm.z, aNorm.y, n*aNorm.x + c*aNorm.z)); vGlow = aHow.y; vHit = iIs.w; vec4 v = viewMatrix*w; vDist = -v.z; gl_Position = projectionMatrix*v;
  #endif
}`;
const HORDE_FRAG = `
precision highp float; in vec2 vUv; flat in float vLayer; flat in float vGlow; flat in float vHit; out vec4 o;
${FRAG_COMMON}
void main(){ vec4 c = texture(uTex, tile(vUv,vLayer)); if (c.a<.35) discard; o = vec4(fog(mix(lit(c.rgb,vGlow), vec3(1.,.62,.4), vHit)),1.); }`;
class Horde {
  constructor(world, id, max) { this.id = id; this.max = max; this.at = new Float32Array(max * 4); this.is = new Float32Array(max * 4); this.n = 0; this.m = model(id + '_far'); (world.hordes ??= []).push(this); }
  build() {
    const m = this.m, P = [], U = [], N = [], L = [], H = [], I = [], a = m.anims.walk, pose = new Pose(m);
    [0, a.length / 2].forEach((t, which) => { pose.reset(); pose.apply('walk', t); const M = pose.compute(); m.bones.forEach((b, i) => {
      if (Math.hypot(M[i][0], M[i][4], M[i][8]) < .05) return; // the step it is not making
      for (const q of b.quads) { const k0 = P.length / 3, t = m.tex[q[0]], g = [0, 1, 2, 3].map(g => layer(t.endsWith('_g0') ? t.slice(0, -1) + g : t)), n = mulDir(M[i], q[2], q[3], q[4]), l = Math.hypot(...n) || 1;
        for (let k = 5; k < 25; k += 5) { P.push(...mulPoint(M[i], q[k], q[k + 1], q[k + 2])); U.push(q[k + 3], q[k + 4]); N.push(n[0] / l, n[1] / l, n[2] / l); L.push(...g); H.push(which, q[1]); } I.push(...QUAD_CORNERS.map(k => k0 + k)); } }); });
    const g = new THREE.InstancedBufferGeometry(); for (const [k, v, n] of [['position', P, 3], ['uv', U, 2], ['aNorm', N, 3], ['aLayers', L, 4], ['aHow', H, 2]]) g.setAttribute(k, new THREE.Float32BufferAttribute(v, n)); g.setIndex(I);
    this.attrs = [['iAt', this.at], ['iIs', this.is]].map(([k, v]) => { const b = new THREE.InstancedBufferAttribute(v, 4); b.setUsage(THREE.DynamicDrawUsage); g.setAttribute(k, b); return b; }); g.instanceCount = 0; return this.geo = g;
  }
  add(x, y, z, yaw, stride, grade, scale, hit) { if (this.n >= this.max) return; const k = this.n++ * 4, a = this.at, b = this.is; a[k] = x; a[k + 1] = y; a[k + 2] = z; a[k + 3] = yaw; b[k] = stride; b[k + 1] = grade; b[k + 2] = scale; b[k + 3] = hit; }
  send() { this.geo.instanceCount = this.n; for (const b of this.attrs) { b.clearUpdateRanges(); if (this.n) { b.addUpdateRange(0, this.n * 4); b.needsUpdate = true; } } this.n = 0; }
}

// speed in blocks a tick, length of a stride and width as in core/skarn; the walk here is at a little over half speed, or a wave would cross this small field in seven seconds
const SKARN = { skarn_chipper: { hp: 1, v: .235, step: 1.25, w: .8, reach: .8, n: 16 }, skarn_ram: { hp: 4, v: .17, step: 1.04, w: 1.5, reach: 1.3, n: 5 }, skarn_lobber: { hp: 3, v: .15, step: 2, w: 1.2, reach: 7, n: 4 }, skarn_monolith: { hp: 16, v: .115, step: 2.1, w: 2.6, reach: 2, n: 2 } };
const SEAM = [[1, .7, .28], [1, .96, .88], [1, .22, .3], [.3, 1, .6]], PACE = .58, CROWD = 340;
function attackScene() {
  const w = new World({ ...NIGHT, maxFx: 1100 }), fx = new Fx(), W = 46, WALL = 37, D = 48, G = [1, 3];
  island(w, 0, 0, W, D, 2, (x, z) => z > WALL && x > 2 && x < W - 3 && !(pickOf(x, z, 7) === 0 && (z < WALL + 2 || z > D - 3)) ? works(x, z) : pickOf(x + 3, z, 13) === 0 && z < WALL - 1 ? 'mock_gravel' : null, { bare: (x, z) => z > WALL - 2 || pickOf(x, z * 3, 3) < 2 });
  tree(w, 1, 30, 5); tree(w, W - 3, 27, 4); tree(w, W - 2, 12, 4); const sky = clouds(w, W / 2, D / 2, 36, 8);
  const nests = [[6, 3, 'geode', 0], [15, 2, 'geode_tall', 0], [23, 4, 'geode_small', 0], [31, 2, 'geode', 1], [40, 3, 'geode_tall', 1]].map(([x, z, id, k]) => { w.light(x + .5, 1.3, z + .5, 6, SEAM[G[k]].map(v => v * .9)); return w.place(id, x, 0, z, 0, { anim: 'idle', grade: G[k], time: rand() * 2 }); });

  // the wall, with the flame turrets in its gaps, and the rest behind it
  const flames = [8, 23, 37]; for (let x = 1; x < W - 1; x++) if (!flames.includes(x)) { w.place('mock_wall', x, 0, WALL, 0); if (x % 5 === 1) w.place('mock_wall', x, 1, WALL, 0); }
  const T = [[4, 1, 'bolt_turret'], [12, 1, 'bolt_turret'], [18, 1, 'lens_turret'], [28, 1, 'bolt_turret'], [33, 1, 'lens_turret'], [41, 1, 'bolt_turret'], ...flames.map(x => [x, 0, 'flame_turret']), [14, 6, 'long_gun'], [33, 6, 'long_gun']].map(([x, dz, id], k) => {
    const z = WALL + dz, i = w.place(id, x, 0, z, 0, { anim: id === 'long_gun' ? null : 'idle' }), m = i.m, yb = m.index.get('yaw'), pb = m.index.get('pitch') ?? yb, mb = m.index.get('mouth'); let tip = mb === undefined ? [8, 24, 0] : m.bones[mb].pivot, best = 1e9;
    const under = b => { for (let q = b; q >= 0; q = m.parent[q]) if (q === pb) return true; return false; };
    if (mb === undefined) m.bones.forEach((b, j) => { if (under(j)) for (const q of b.quads) { let sy = 0, sz = 0; for (let v = 5; v < 25; v += 5) { sy += q[v + 1] / 4; sz += q[v + 2] / 4; } if (sz < best && q[4] < -.5) { best = sz; tip = [8, sy, sz]; } } });
    return { i, x, z, yb, pb, tip, id: id.split('_')[0], yaw: 0, pitch: 0, pyaw: 0, ppitch: 0, cool: k * 7, fire: 99, flash: w.light(x + .5, 2, z - .3, { flame: 7, long: 9 }[id.split('_')[0]] ?? 4, id === 'flame_turret' ? [1.5, .72, .2] : [1.3, .95, .5]) };
  }); T.forEach(t => t.flash.k = 0);
  w.place('iron_fabricator', 21, 0, D - 4, 2, { anim: 'work' }); w.place('steam_engine', 26, 0, D - 4, 2, { anim: 'work' }); w.place('listening_post', 7, 0, D - 5, 0, { anim: 'work' }); w.place('tank', 40, 0, D - 5, 0, { fluid: 'oil' });
  for (const [x, z] of [[19, 0], [19, 1], [19, 2], [19, 3], [28, 0], [28, 1], [28, 2], [28, 3]]) { w.place('mock_wool', x, 0, D - 6 + z, 0); if (z) w.place('mock_wool', x, 1, D - 6 + z, 0); }
  poles(w, [[4, D - 7, 'line_post'], [18, D - 7, 'line_post'], [29, D - 7, 'line_post'], [43, D - 7, 'line_post']], [[0, 1], [1, 2], [2, 3]]);
  for (const [x, z] of [[2, WALL + 1], [16, WALL + 1], [30, WALL + 1], [44, WALL + 1], [10, D - 2], [37, D - 2]]) lamp(w, x, z, 7.5);
  for (const x of [21.5, 26.5]) w.light(x, 1, D - 2, 5, [.8, .5, .22]); // light from the machines' windows
  const blast = [0, 1, 2].map(() => { const l = w.light(0, 0, 0, 10, [2, 1.2, .5]); l.k = 0; return l; }); let blastN = 0;

  const spires = DATA.models.spire ? [[11, 6, 0], [27, 5, 0], [36, 6, 1]].map(([x, z, k], n) => { const i = w.place('spire', x, 0, z, 2, { free: true, anim: 'idle', grade: G[k] }), s = w.place('spire_shard', 0, 0, 0, 0, { free: true, anim: 'idle', grade: G[k] }); s.hidden = true; return { i, x, z, k, shard: s, wait: 20 + n * 34, hp: 34, state: 'idle', t: 0, fly: -1, yaw: 0, pitch: 0 }; }) : [];
  const crowd = Object.fromEntries(Object.keys(SKARN).map(id => [id, new Horde(w, id, CROWD)])), pool = [];
  for (const [id, s] of Object.entries(SKARN)) for (const g of G) for (let n = 0; n < s.n; n++) { const i = w.place(id, 0, 0, 0, 0, { free: true, grade: g, anim: 'walk' }); i.hidden = true; pool.push({ id, g, i, foe: null }); }
  const rocks = [0, 1, 2, 3, 4, 5].map(k => { const i = w.place('skarn_shot', 0, 0, 0, 0, { free: true, grade: G[k & 1], anim: 'idle' }); i.hidden = true; return { i, t: -1 }; });
  w.finish();

  let want = CROWD, near = [], volley = 0; const foes = [], bolts = [], shells = [], cells = new Map(), CELL = 2.6, K = (x, z) => Math.floor(x / CELL) * 64 + Math.floor(z / CELL) + 128;
  const spawn = (f, z) => { const r = rand(); f.id = r < .78 ? 'skarn_chipper' : r < .9 ? 'skarn_ram' : r < .982 ? 'skarn_lobber' : 'skarn_monolith'; f.s = SKARN[f.id]; f.m = model(f.id); f.x = f.px = 1.5 + rand() * (W - 3); f.z = f.pz = z ?? rand() * 5; f.g = G[f.x < W / 2 ? 0 : 1]; f.goal = clamp(f.x + (rand() - .5) * 8, 2, W - 2); f.end = WALL - f.s.reach - (f.id === 'skarn_lobber' ? rand() * 3 : 0); f.hp = f.s.hp; f.yaw = f.pyaw = Math.PI; f.stride = f.pstride = rand(); f.pace = f.s.v * PACE * (.85 + rand() * .3); f.state = 'walk'; f.rise = z === undefined ? 0 : 1; f.hit = 0; f.atk = Math.floor(rand() * 30); f.wait = 0; };
  for (let n = 0; n < CROWD * 1.25; n++) { const f = { full: null, get hidden() { return this.state === 'nest'; }, get base() { return placement(this.x - .5, 0, this.z - .5, this.yaw / (Math.PI / 2), 1); } }; spawn(f, rand() * (WALL - 7)); foes.push(f); }
  const centre = f => [f.x, f.m.hi[1] / 16 * .55, f.z], shard = (c, n, g, sp) => { if (fx.p.length < 700) fx.shards(...c, n, g, sp); };
  const hurt = (f, n) => {
    if (f.state !== 'walk') return; f.hp -= n; f.hit = 3; if (f.hp > 0) return; const c = centre(f); f.state = 'dead'; shard(c, f.id === 'skarn_chipper' ? 3 : 7, SEAM[f.g], 2); shard(c, f.id === 'skarn_chipper' ? 2 : 6, [.42, .42, .42], 2.4);
    if (f.full) { const i = f.full.i; i.anim = 'death'; i.time = 0; i.rate = 1; f.wait = Math.round((i.m.anims.death?.length ?? 1) * 20) + 16; } else f.wait = 9;
  };
  const release = f => { if (f.full) { f.full.i.hidden = true; f.full.foe = null; f.full = null; } };
  const around = (x, z, r, fn) => { const a = Math.ceil(r / CELL); for (let i = -a; i <= a; i++) for (let j = -a; j <= a; j++) { const L = cells.get(K(x + i * CELL, z + j * CELL)); if (L) for (const f of L) fn(f); } };
  /** A spire rears back, lets go at the hit of its `attack`, and grows a new shard. Shells bring it down; some time later it comes up again. */
  const spireTick = s => {
    const i = s.i, play = (a, next) => { i.anim = a; i.time = 0; i.rate = 1; s.state = a; s.t = 0; s.next = next; }; s.t += .05;
    if (s.fly >= 0) { s.fly += 1 / 26; if (s.fly >= 1) { s.fly = -1; s.shard.hidden = true; shard(s.b, 12, SEAM[G[s.k]], 3); shard(s.b, 6, [.42, .42, .42], 2.6); } }
    if (s.state === 'gone') { if (s.t > 5) { i.hidden = false; play('grow'); } return; }
    if (s.hp <= 0 && s.state !== 'death') { play('death'); return; }
    if (s.state === 'death') { if (s.t > 2.6) { s.state = 'gone'; s.t = 0; s.hp = 34; i.hidden = true; } return; }
    if (s.state === 'grow') { if (s.t > 3) play('idle'); return; }
    if (s.state === 'idle' && --s.wait <= 0) { const t = T[Math.floor(rand() * T.length)], dx = t.x - s.x; s.b = [t.x + .5 + (rand() - .5) * 2, 1.2, WALL + .4]; s.aim = -Math.atan2(dx, WALL - s.z) / D2R; s.sent = false; play('attack'); }
    if (s.state === 'attack') { if (s.t < 1) { s.yaw = easeTo(s.yaw, s.aim, .12); s.pitch = easeTo(s.pitch, 14, .1); } const a = i.m.anims.attack, hit = a.hit ?? 1.2; if (!s.sent && s.t >= hit) { s.sent = true; s.fly = 0; s.a = mulPoint(i.pose.mats[i.m.index.get('launch')], ...i.m.bones[i.m.index.get('launch')].pivot); } if (s.t > a.length) { s.wait = 30 + rand() * 50; play('idle'); } }
  };
  const all = () => {
    w.ticks++; for (const s of spires) spireTick(s); cells.clear(); let alive = 0;
    for (const f of foes) { if (f.state === 'walk') { alive++; const k = K(f.x, f.z), L = cells.get(k); if (L) L.push(f); else cells.set(k, [f]); } }
    near = [];
    for (const f of foes) {
      f.px = f.x; f.pz = f.z; f.pyaw = f.yaw; f.pstride = f.stride; if (f.hit > 0) f.hit--;
      if (f.state === 'nest') { if (--f.wait <= 0 && alive < want) { spawn(f); alive++; } continue; }
      if (f.state === 'dead') { if (--f.wait <= 0) { release(f); f.state = 'nest'; f.wait = 10 + Math.floor(rand() * 40); } continue; }
      f.rise = Math.min(1, f.rise + .06); f.arrived = f.z >= f.end - .05;
      if (!f.arrived) { // on towards the wall, each pushed aside by its neighbours
        const ax = (f.goal - f.x) * .5, az = f.end - f.z, d = Math.hypot(ax, az) || 1; let vx = ax / d * f.pace, vz = az / d * f.pace;
        for (let i = -1; i < 2; i++) for (let j = -1; j < 2; j++) { const L = cells.get(K(f.x + i * CELL, f.z + j * CELL)); if (L) for (const o of L) if (o !== f) { const dx = f.x - o.x, dz = f.z - o.z, q = Math.hypot(dx, dz) || .01, r = (f.s.w + o.s.w) * .46; if (q < r) { const k = Math.min(.07, (r - q) * .22) * o.s.w / (f.s.w + o.s.w) * 1.6; vx += dx / q * k; vz += dz / q * k; } } }
        f.x = clamp(f.x + vx, .6, W - .6); f.z = Math.min(f.z + vz, f.end); const y = Math.atan2(vx, -vz); let dy = y - f.yaw; dy -= Math.round(dy / 6.2832) * 6.2832; f.yaw += clamp(dy, -.12, .12); f.stride += Math.hypot(vx, vz) / f.s.step;
      } else { let dy = Math.PI - f.yaw; dy -= Math.round(dy / 6.2832) * 6.2832; f.yaw += dy * .2; f.atk++; }
      if (f.z > WALL - 11) near.push(f);
    }
    // the ones in front get their whole model; the pool is small, so the nearest come first
    near.sort((a, b) => b.z - a.z); for (const f of near) if (!f.full && f.state === 'walk') { const p = pool.find(p => !p.foe && p.id === f.id && p.g === f.g); if (p) { p.foe = f; f.full = p; p.i.hidden = false; p.i.anim = 'walk'; p.i.time = f.stride * (p.i.m.anims.walk.length); } }
    for (const f of near) if (f.full && f.state === 'walk') {
      const i = f.full.i, L = i.m.anims.attack?.length ?? 1, N = Math.round(L * 20) + 12;
      if (!f.arrived) { if (i.anim !== 'walk') i.anim = 'walk'; i.time = f.stride * i.m.anims.walk.length; i.rate = 0; continue; }
      if (f.atk % N === 0 || i.anim === 'walk') { i.anim = 'attack'; i.time = 0; i.rate = 1; f.atk = 0; } if (f.atk % N === Math.round(L * 20)) { i.anim = 'idle'; i.time = 0; }
      if (f.atk % N === Math.round(L * 10)) { const r = f.id === 'skarn_lobber' && rocks.find(r => r.t < 0); if (r) { const c = centre(f); r.t = 0; r.a = [c[0], c[1] + .7, c[2]]; r.b = [f.x + (rand() - .5) * 4, 1, WALL + .5]; } else if (f.id !== 'skarn_lobber') shard([f.x, .9, WALL], 4, [.4, .4, .46], 1.6); }
    }
    for (const t of T) {
      t.pyaw = t.yaw; t.ppitch = t.pitch; t.fire++; const X = t.x + .5, Z = t.z + .5; let best = null, bd = { bolt: 13, lens: 14, flame: 7.5, long: 0 }[t.id];
      if (t.id === 'long') { if (!t.aim || t.aim.state !== 'walk' || t.cool === 24) { t.aim = null; for (let n = 0; n < 14; n++) { const f = foes[Math.floor(rand() * foes.length)]; if (f.state !== 'walk' || f.z > WALL - 12 || Math.abs(f.x - X) > 17) continue; if (!t.aim || f.z > t.aim.z) t.aim = f; } } best = t.aim; }
      else for (const f of near) { if (f.state !== 'walk') continue; const d = Math.hypot(f.x - X, f.z - Z) + (t.id === 'flame' ? 0 : Math.abs(f.x - X) * .2); if (d < bd) { bd = d; best = f; } }
      if (t.id === 'flame') { const on = !!best; if ((t.i.anim === 'fire') !== on) { t.i.anim = on ? 'fire' : 'idle'; t.i.time = 0; } t.flash.k = on ? .8 + rand() * .3 : Math.max(0, t.flash.k - .2); }
      else { if (t.i.anim === 'fire' && t.fire * .05 >= (t.i.m.anims.fire?.length ?? .3)) { t.i.anim = t.i.m.anims.idle ? 'idle' : null; t.i.time = 0; } t.flash.k = Math.max(0, 1 - t.fire / (t.id === 'lens' ? 9 : t.id === 'long' ? 6 : 3)); }
      t.cool--; if (!best) { t.yaw *= .97; t.pitch *= .9; continue; }
      const c = centre(best), dx = c[0] - X, dz = c[2] - Z, dy = c[1] - t.tip[1] / 16, far = Math.hypot(dx, dz), wy = Math.atan2(dx, -dz) / D2R, wp = t.id === 'long' ? 34 : Math.atan2(dy, far) / D2R, turn = t.id === 'long' ? 3 : 9, e = clamp(wy - t.yaw, -turn, turn); t.yaw += e; t.pitch = easeTo(t.pitch, wp, .3);
      const m = t.tipW ?? [X, 1.6, t.z];
      if (t.id === 'flame') { const a = t.yaw * D2R, sx = Math.sin(a), sz = -Math.cos(a); around(X, Z - 4, 6, f => { const qx = f.x - X, qz = f.z - Z, q = qx * sx + qz * sz, side = Math.abs(qx * sz - qz * sx); if (q > 0 && q < 8 && side < .5 + q * .3) hurt(f, .11); });
        if (fx.p.length < 900) for (let n = 0; n < 3; n++) { const sp = 11 + rand() * 4, b = a + (rand() - .5) * .34; fx.puff(...m, { vx: Math.sin(b) * sp, vz: -Math.cos(b) * sp, vy: -1 + rand() * 1.5, s: .22, grow: 1.7, life: .42 + rand() * .2, c: [[1, .95, .75], [1, .82, .44], [.94, .6, .2], [.78, .39, .12]][Math.floor(rand() * 4)], a: .8 }); } continue; }
      if (t.cool > 0 || Math.abs(wy - t.yaw) > 3) continue; t.fire = 0; t.i.anim = 'fire'; t.i.time = 0;
      if (t.id === 'lens') { t.cool = 32; t.beam = { to: [X + dx / far * 15, .5, Z + dz / far * 15], n: 8 }; for (const f of near) { const qx = f.x - X, qz = f.z - Z, q = (qx * dx + qz * dz) / far; if (q > 0 && q < 15 && Math.abs(qx * dz - qz * dx) / far < .5 + f.s.w / 2) hurt(f, 3); } }
      else if (t.id === 'long') { t.cool = 46; const lead = Math.round(16 + far * .5), up = ++volley % 4 === 0 && spires.find(s => s.state === 'idle' && Math.abs(s.x - X) < 16), to = up ? [up.x + .5, .5, up.z + .5] : [best.x, .2, Math.min(WALL - 8, best.z + best.pace * lead)]; shells.push({ a: [...m], b: to, n: lead, k: 0, h: 5 + far * .28 }); fx.puff(...m, { s: 1, grow: 1.2, life: 1.1, c: [.8, .8, .8], a: .6 }); }
      else { t.cool = 9; bolts.push({ a: [...m], f: best, k: 0, n: Math.max(2, Math.round(far / 2.4)) }); }
    }
    for (const t of T) if (t.beam && --t.beam.n <= 0) t.beam = null;
    for (const b of bolts) if (++b.k >= b.n) { b.done = true; hurt(b.f, 1); } for (let i = bolts.length; i--;) if (bolts[i].done) bolts.splice(i, 1);
    for (const s of shells) if (++s.k >= s.n) { s.done = true; for (const q of spires) if (Math.hypot(q.x + .5 - s.b[0], q.z + .5 - s.b[2]) < 3) q.hp -= 9; around(s.b[0], s.b[2], 3.4, f => { const d = Math.hypot(f.x - s.b[0], f.z - s.b[2]); if (d < 3.4) hurt(f, 7 - d); }); const l = blast[blastN++ % 3]; l.p = [s.b[0], 1.6, s.b[2]]; l.k = 1;
      fx.beam([s.b[0], .6, s.b[2]], [s.b[0], .61, s.b[2]], 5, [1, .85, .5], .18); for (let n = 0; n < 16; n++) { const a = rand() * 6.283, v = 1 + rand() * 3; fx.puff(s.b[0], .5, s.b[2], { vx: Math.cos(a) * v, vz: Math.sin(a) * v, vy: 1 + rand() * 4, s: .7, grow: .9, life: .7 + rand() * .7, c: n < 7 ? [1, .72, .3] : [.34, .32, .34], a: .75 }); } shard([s.b[0], .4, s.b[2]], 10, [.38, .3, .22], 5); } for (let i = shells.length; i--;) if (shells[i].done) shells.splice(i, 1);
    for (const l of blast) l.k = Math.max(0, l.k - .09);
    for (const s of rocks) if (s.t >= 0) { s.t += 1 / 24; if (s.t >= 1) { s.t = -1; s.i.hidden = true; shard(s.b, 7, [.5, .5, .55], 2); } }
  };
  for (let i = 0; i < 200; i++) { all(); for (const t of T) t.tipW = null; } fx.p = [];
  const step = makeTicker(all);
  return { world: w, foes, turrets: T, others: foes, box: [-.4, -1.8, -.4, W + .4, 5, D + .4], night: true, get crowd() { return want; }, slower(back) { want = back ? CROWD : Math.max(110, Math.round(want * .8)); },
    view: { fit: [4, 0, 1, 42, 2, D - 2], yaw: 12, pitch: 29, r: 24, out: .75, tall: { yaw: 8, pitch: 36, fit: [9, 0, 3, 37, 2, D - 1] } },
    labels: [...spires.slice(0, 2).map((s, k) => ({ text: title('spire'), at: [], follow: () => { const q = k && s.i.hidden ? spires[2] : s; return q.i.hidden ? null : [q.x + .5, 4.6, q.z + .5]; } })), ...labelsFor(w, [/^(flame|lens|bolt)_turret/, /long_gun/, /listening_post/], ['geode', 'mock_wall', 'mock_wool', 'tank', 'iron_fabricator', 'steam_engine']).slice(0, 18)],
    step, frame(f, dt) {
      sky(dt); for (const e of foes) { if (e.state === 'nest') continue; const x = e.px + (e.x - e.px) * f, z = e.pz + (e.z - e.pz) * f, dead = e.state === 'dead', yaw = e.pyaw + (e.yaw - e.pyaw) * f, up = .35 + .65 * e.rise;
        if (e.full) { const sink = dead && e.wait < 14 ? (14 - e.wait) / 14 : 0; e.full.i.base = placement(x - .5 + (e.hit ? (rand() - .5) * .06 : 0), -sink * .5, z - .5, yaw / (Math.PI / 2), up * (1 - sink * .6)); }
        else crowd[e.id].add(x, dead ? (e.wait - 9) * .05 : 0, z, yaw, e.pstride + (e.stride - e.pstride) * f + (e.arrived ? e.atk / 14 : 0), e.g, dead ? up * (.3 + .7 * e.wait / 9) : up, e.hit ? .22 : 0); }
      for (const h of Object.values(crowd)) h.send();
      for (const t of T) { const yaw = t.pyaw + (t.yaw - t.pyaw) * f, pitch = t.ppitch + (t.pitch - t.ppitch) * f; if (t.yb !== undefined) t.i.pose.extra[t.yb * 3 + 1] = -yaw; if (t.pb !== undefined) { t.i.pose.extra[t.pb * 3] = pitch; t.tipW = mulPoint(t.i.pose.mats[t.pb], ...t.tip); }
        const m = t.tipW ?? [t.x + .5, 1.6, t.z]; if (t.id !== 'flame') t.flash.p = [m[0], m[1], m[2]]; else { const a = t.yaw * D2R; t.flash.p = [m[0] + Math.sin(a) * 2.5, 1.2, m[2] - Math.cos(a) * 2.5]; w.fx(m, m, .8, [1, .8, .4], -t.flash.k); }
        if (t.beam) { const a = Math.min(1, t.beam.n / 5); w.fx(m, t.beam.to, .22, [1, .72, .3], .45 * a); w.fx(m, t.beam.to, .08, [1, .95, .76], a); }
        if (t.id === 'bolt') w.flash(m, 1.2, t.fire, (t.x + t.cool) & 3); if (t.id === 'long') w.flash(m, 2, t.fire, t.x & 3); }
      for (const s of spires) { const i = s.i, e = i.pose.extra; e[i.m.index.get('yaw') * 3 + 1] = s.yaw; e[i.m.index.get('pitch') * 3] = s.pitch; if (s.fly >= 0 && s.a) { const P = q => [easeTo(s.a[0], s.b[0], q), easeTo(s.a[1], s.b[1], q) + 4 * 3.4 * q * (1 - q), easeTo(s.a[2], s.b[2], q)], k = Math.min(1, s.fly + f / 26), p = P(k), q = P(Math.min(1, k + .02)), dx = q[0] - p[0], dy = q[1] - p[1], dz = q[2] - p[2], tip = Math.atan2(dy, Math.hypot(dx, dz)), c = Math.cos(tip), n = Math.sin(tip); s.shard.hidden = false; s.shard.base = mul(placement(p[0] - .5, p[1] - .5, p[2] - .5, Math.atan2(dx, -dz) / (Math.PI / 2)), [1, 0, 0, 0, 0, c, -n, 8 - c * 8 + n * 8, 0, n, c, 8 - n * 8 - c * 8]); w.fx(P(Math.max(0, k - .06)), p, .22, SEAM[G[s.k]], .5); } }
      for (const b of bolts) { const c = centre(b.f), k = Math.min(1, (b.k + f) / b.n), k0 = Math.max(0, k - .9 / Math.max(1, b.n)), P = q => [b.a[0] + (c[0] - b.a[0]) * q, b.a[1] + (c[1] - b.a[1]) * q, b.a[2] + (c[2] - b.a[2]) * q]; w.fx(P(k0), P(k), .1, [1, .82, .44], 1); }
      for (const s of shells) { const P = q => [easeTo(s.a[0], s.b[0], q), easeTo(s.a[1], s.b[1], q) + 4 * s.h * q * (1 - q), easeTo(s.a[2], s.b[2], q)], k = Math.min(1, (s.k + f) / s.n); w.fx(P(Math.max(0, k - .05)), P(k), .26, [.55, .55, .6], 1); w.fx(P(Math.max(0, k - .16)), P(Math.max(0, k - .05)), .16, [1, .8, .5], .5); }
      for (const s of rocks) if (s.t >= 0 && s.a) { const k = Math.min(1, s.t + f / 24), y = s.a[1] + (s.b[1] - s.a[1]) * k + 4 * 2.6 * k * (1 - k); s.i.hidden = false; s.i.base = placement(easeTo(s.a[0], s.b[0], k) - .5, y - .5, easeTo(s.a[2], s.b[2], k) - .5, k * 5); }
      nests.forEach((n, k) => { const c = [n.x + .5, 1.1, n.z + .5]; w.fx(c, c, 3.4, SEAM[G[k < 3 ? 0 : 1]], -.24); });
      fx.draw(w, dt); return f;
    } };
}
