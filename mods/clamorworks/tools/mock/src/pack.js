// ------------------------------------------------------------------------------------------------ Skarn in small packs, and guns that aim at them
const wrapTurn = a => a - Math.round(a / 360) * 360, wrapRad = a => a - Math.round(a / 6.28318531) * 6.28318531;
/** Which way a placed model faces, in degrees clockwise from north. */
const facing = b => Math.atan2(-b[2], b[0]) / D2R;
class Pack {
  /** kinds: {id: how many whole models}; tail: '' or '_cinder'. The scene says where each goes: steer(f) gives its step for this tick, or nothing when it has arrived. */
  constructor(w, kinds, o) {
    Object.assign(this, { w, tail: '', grade: 0, seam: SEAM[0], near: 30, back: [60, 120], ...o }); this.foes = []; this.bolts = []; this.cells = new Map(); this.far = {}; this.pool = [];
    for (const [id, n] of Object.entries(kinds)) { this.far[id] = new Horde(w, id + this.tail, this.max ?? 90); for (let k = 0; k < n; k++) { const i = w.place(id + this.tail, 0, 0, 0, 0, { free: true, grade: this.grade, anim: 'walk' }); i.hidden = true; this.pool.push({ id, i, foe: null }); } }
  }
  add(id, x, z, o = {}) {
    const s = SKARN[id], f = { kind: id, id: id + this.tail, s, m: model(id + this.tail), full: null, get hidden() { return this.state === 'gone'; }, get base() { return placement(this.x - .5, this.y, this.z - .5, this.yaw / (Math.PI / 2), 1); } };
    this.reset(Object.assign(f, o), x, z); this.foes.push(f); return f;
  }
  reset(f, x, z) { f.x = f.px = x; f.z = f.pz = z; f.y = f.py = 0; f.hp = f.s.hp * (this.tough ?? 1); f.yaw = f.pyaw = rand() * 6.28; f.stride = f.pstride = rand(); f.pace = f.s.v * (.85 + rand() * .3); f.state = 'walk'; f.rise = 0; f.hit = 0; f.still = 0; f.atk = Math.floor(rand() * 30); f.wait = 0; f.push = null; f.lies = 0; }
  centre(f) { return [f.x, f.y + f.m.hi[1] / 16 * .5, f.z]; }
  shard(c, n, col, sp) { if (this.fx.p.length < 500) this.fx.shards(...c, n, col, sp); }
  get alive() { return this.foes.filter(f => f.state === 'walk' || f.state === 'hang'); }
  hurt(f, n) {
    if (f.state !== 'walk' && f.state !== 'hang') return; f.hp -= n; f.hit = 3; if (f.hp > 0) return; const c = this.centre(f), few = f.kind === 'skarn_chipper'; f.state = 'dead'; this.fell?.(f); this.shard(c, few ? 4 : 9, this.seam, 2.2); this.shard(c, few ? 3 : 8, [.3, .28, .28], 2.6);
    if (f.full) { const i = f.full.i; i.anim = 'death'; i.time = 0; i.rate = 1; f.wait = Math.round((i.m.anims.death?.length ?? 1) * 20) + 12; } else f.wait = 9;
  }
  release(f) { if (f.full) { f.full.i.hidden = true; f.full.foe = null; f.full = null; } }
  tick() {
    const C = 2.6, K = (x, z) => Math.floor(x / C) * 512 + Math.floor(z / C), cells = this.cells; cells.clear(); for (const f of this.foes) if (f.state === 'walk') { const k = K(f.x, f.z), L = cells.get(k); if (L) L.push(f); else cells.set(k, [f]); }
    for (const f of this.foes) {
      f.px = f.x; f.pz = f.z; f.py = f.y; f.pyaw = f.yaw; f.pstride = f.stride; if (f.hit > 0) f.hit--;
      if (f.state === 'gone') { if (--f.wait <= 0) this.again(f); continue; }
      if (f.state === 'dead') { if (--f.wait <= 0) { this.release(f); f.state = 'gone'; f.wait = this.back[0] + Math.floor(rand() * this.back[1]); } continue; }
      f.rise = Math.min(1, f.rise + .05); if (f.state === 'hang') continue; f.y = Math.max(0, f.y - .25);
      if (f.push) { f.x += f.push[0]; f.z += f.push[1]; if (--f.push[2] <= 0) f.push = null; continue; } if (f.lies > 0) { f.lies--; continue; }
      const g = this.steer(f); f.arrived = !g?.length; if (f.arrived) { f.atk++; if (typeof g === 'number') f.yaw += wrapRad(g - f.yaw) * .2; continue; } let [vx, vz] = g;
      for (let i = -1; i < 2; i++) for (let j = -1; j < 2; j++) for (const o of cells.get(K(f.x + i * C, f.z + j * C)) ?? []) if (o !== f) { const dx = f.x - o.x, dz = f.z - o.z, q = Math.hypot(dx, dz) || .01, r = (f.s.w + o.s.w) * .5; if (q < r) { const k = Math.min(.07, (r - q) * .22) * o.s.w / (f.s.w + o.s.w) * 1.6; vx += dx / q * k; vz += dz / q * k; } }
      f.x += vx; f.z += vz; f.yaw += clamp(wrapRad(Math.atan2(vx, -vz) - f.yaw), -.2, .2); f.stride += Math.hypot(vx, vz) / f.s.step;
    }
    for (const b of this.bolts) if (++b.k >= b.n) this.hurt(b.f, b.hit); this.bolts = this.bolts.filter(b => b.k < b.n);
    // whole models for the ones that are being looked at, the nearest first
    const [cx, cz] = this.eye?.() ?? [0, 0], D = f => f.state === 'hang' ? -1 : Math.hypot(f.x - cx, f.z - cz), L = this.foes.filter(f => f.state === 'walk' || f.state === 'hang').map(f => [D(f), f]).sort((a, b) => a[0] - b[0]);
    for (const [d, f] of L) { if (f.full) { if (d > this.near * 1.3) this.release(f); continue; } if (d > this.near) break; let p = this.pool.find(p => !p.foe && p.id === f.kind); if (!p) { const out = [...L].reverse().find(([e, o]) => o.full && o.kind === f.kind && e > d + 4); if (!out) continue; p = out[1].full; this.release(out[1]); } p.foe = f; f.full = p; p.i.hidden = false; p.i.anim = 'walk'; }
    for (const [, f] of L) if (f.full) { const i = f.full.i, A = i.m.anims, set = a => { if (i.anim !== a) { i.anim = a; i.time = 0; } };
      if (f.state === 'hang') { set(f.hangs); i.rate = 1; continue; } if (!f.arrived || f.push || f.lies) { set('walk'); i.time = f.stride * A.walk.length; i.rate = 0; continue; } const n = Math.round(A.attack.length * 20) + 10, q = f.atk % n; i.rate = 1; if (f.calm) set('idle'); else if (!q) { i.anim = 'attack'; i.time = 0; } else if (q === n - 10) set('idle'); if (!f.calm && q === Math.round((A.attack.hit ?? .5) * 20)) this.strikes?.(f); }
  }
  draw(f) {
    for (const e of this.foes) { if (e.state === 'gone') continue; const x = easeTo(e.px, e.x, f), y = easeTo(e.py, e.y, f), z = easeTo(e.pz, e.z, f), dead = e.state === 'dead', yaw = e.pyaw + wrapRad(e.yaw - e.pyaw) * f, up = .35 + .65 * e.rise, flat = e.push ? 1 - e.push[2] / 6 : Math.min(1, e.lies / 8);
      if (e.full) { const sink = dead && e.wait < 10 ? (10 - e.wait) / 10 : 0; let b = placement(x - .5 + (e.hit ? (rand() - .5) * .06 : 0), y - sink * .5 + flat * e.s.w * .2, z - .5, yaw / (Math.PI / 2), up * (1 - sink * .6)); if (flat) { const c = Math.cos(1.45 * flat), s = Math.sin(1.45 * flat); b = mul(b, [1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 8 - c * 8]); } e.full.i.base = b; }
      else this.far[e.kind].add(x, y + (dead ? (e.wait - 9) * .05 : 0), z, yaw, easeTo(e.pstride, e.stride, f) + (e.arrived && !e.calm ? e.atk / 14 : 0), this.grade, dead ? up * (.3 + .7 * Math.min(1, e.wait / 9)) : up, e.hit ? .22 : 0); }
    for (const h of Object.values(this.far)) h.send();
    for (const b of this.bolts) { const c = this.centre(b.f), P = q => b.a.map((v, k) => v + (c[k] - v) * q); this.w.fx(P(Math.max(0, (b.k + f - .9) / b.n)), P(Math.min(1, (b.k + f) / b.n)), .1, [1, .82, .44], 1); }
  }
}
/** A turret or a wagon's gun: turns to the nearest Skarn in range and fires. Bolts come five to a second and a half, a beam goes through all in its line. */
class Gun {
  constructor(w, i, o = {}) {
    Object.assign(this, { w, i, kind: 'bolt', range: 15, turn: 12, every: 9, hit: 1, cool: Math.floor(rand() * 9), fire: 99, yaw: 0, pitch: 0, pyaw: 0, ppitch: 0, ...o }); const m = i.m; this.yb = m.index.get('yaw'); this.pb = m.index.get('pitch'); let best = 1e9; this.tip = [8, 20, 0];
    const under = b => { for (let q = b; q >= 0; q = m.parent[q]) if (q === this.pb) return true; return false; }; m.bones.forEach((b, j) => { if (under(j)) for (const q of b.quads) { let sy = 0, sz = 0; for (let v = 5; v < 25; v += 5) { sy += q[v + 1] / 4; sz += q[v + 2] / 4; } if (sz < best && q[4] < -.5) { best = sz; this.tip = [8, sy, sz]; } } });
  }
  get at() { return this.tipW ?? mulPoint(this.i.base, 8, 20, 8); }
  tick(pack) {
    this.pyaw = this.yaw; this.ppitch = this.pitch; this.fire++; this.cool--; const i = this.i, A = i.m.anims, m = mulPoint(i.base, 8, 20, 8), home = facing(i.base); if (i.anim === 'fire' && this.fire * .05 >= A.fire.length) { i.anim = this.rest ?? 'idle'; i.time = 0; } if (this.beam && --this.beam.n <= 0) this.beam = null;
    let best = null, bd = this.range; for (const f of pack.foes) { if (f.state !== 'walk' && f.state !== 'hang') continue; const d = Math.hypot(f.x - m[0], f.z - m[2]) - (f.state === 'hang' ? 2 : 0) + (f === this.aim ? -3 : 0); if (d < bd) { bd = d; best = f; } } this.aim = best;
    if (!best) { this.yaw += clamp(wrapTurn((this.idle ?? 0) - this.yaw), -2, 2); this.pitch *= .9; return; }
    const c = pack.centre(best), dx = c[0] - m[0], dz = c[2] - m[2], far = Math.hypot(dx, dz) || .1, err = wrapTurn(Math.atan2(dx, -dz) / D2R - home - this.yaw); this.yaw += clamp(err, -this.turn, this.turn); this.pitch = easeTo(this.pitch, clamp(Math.atan2(c[1] - m[1], far) / D2R, -35, 75), .4);
    if (this.cool > 0 || Math.abs(err) > this.turn + 4) return; this.fire = 0; i.anim = 'fire'; i.time = 0; i.rate = 1; const a = [...this.at];
    if (this.kind === 'lens') { this.cool = 32; this.beam = { to: [m[0] + dx / far * this.range, .5, m[2] + dz / far * this.range], n: 8 }; for (const f of pack.foes) { const qx = f.x - m[0], qz = f.z - m[2], q = (qx * dx + qz * dz) / far; if (q > 0 && q < this.range && Math.abs(qx * dz - qz * dx) / far < .5 + f.s.w / 2) pack.hurt(f, 6); } return; }
    this.cool = this.every; this.shots = (this.shots ?? 0) + 1; pack.bolts.push({ a, f: best, k: 0, n: Math.max(2, Math.round(far / 2.6)), hit: this.hit });
  }
  frame(f) {
    const e = this.i.pose.extra; e[this.yb * 3 + 1] = -(this.pyaw + wrapTurn(this.yaw - this.pyaw) * f); e[this.pb * 3] = easeTo(this.ppitch, this.pitch, f); this.tipW = mulPoint(this.i.pose.mats[this.pb], ...this.tip); const m = this.tipW;
    if (this.beam) { const a = Math.min(1, this.beam.n / 5); this.w.fx(m, this.beam.to, .22, [1, .72, .3], .45 * a); this.w.fx(m, this.beam.to, .08, [1, .95, .76], a); } if (this.kind === 'bolt') this.w.flash(m, 1.2, this.fire, this.cool & 3);
  }
}
