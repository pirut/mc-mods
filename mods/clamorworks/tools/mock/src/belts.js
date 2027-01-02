// A small belt simulation with the rules of core.belt: 256 units to a block, 64 between items, two lanes, 20 ticks a second.
const UNIT = 256, GAP = 64, GATE = 112, DX = [0, 1, 0, -1], DZ = [-1, 0, 1, 0], LANE = 3; // lanes run 3 px either side of the middle
const SPEED = { stone: 16, iron: 32, diamond: 64, netherite: 128 };
// client/logistics/ItemDraw.java: a flat item and a block on a belt, and the same in an arm's hand
const FLAT = 6 / 16, CUBE = .225, HELD_FLAT = 8 / 16, HELD_CUBE = 6 / 16, STACKING = .016 / UNIT;
// client/logistics/BeltTracks.java: a dive goes down from 10 px in, and nothing is drawn where it would reach through the back
const BRINK = 10 / 16, STEEP = .65, DIVE_END = 208, CORNER = 2;
const ramp = (kind, t) => Math.max(0, (kind === 'in' ? t : 1 - t) - BRINK) * STEEP * 16;

/** Where an item lies in a cell, in pixels facing north: [x, y, z, heading clockwise from north, pitch]. */
function beltPoint(c, lane, t, out) {
  const px = 8 + (lane ? LANE : -LANE);
  if (c.kind === 'div' && out) { // straight in, round a small corner, straight out; worked out for the left side
    const left = out === 2, side = left ? px : 16 - px, leg = side - CORNER, bend = CORNER * Math.PI / 2, way = t * (2 * leg + bend), a = Math.min(1, Math.max(0, (way - leg) / bend)) * Math.PI / 2;
    const x = leg + CORNER * Math.cos(a) - Math.max(0, way - leg - bend), z = 16 - Math.min(leg, way) - CORNER * Math.sin(a); return [left ? x : 16 - x, 4, z, (left ? -a : a) / D2R, 0];
  }
  if (c.shape === 'left') { const a = t * Math.PI / 2; return [px * Math.sin(a), 4, px * Math.cos(a), 90 - 90 * t, 0]; }
  if (c.shape === 'right') { const a = t * Math.PI / 2, r = 16 - px; return [16 - r * Math.sin(a), 4, r * Math.cos(a), 90 * t - 90, 0]; }
  if (c.slope) return [px, 4 + 16 * (c.slope > 0 ? t : 1 - t), 16 - 16 * t, 0, 45 * c.slope];
  if (c.kind === 'in' || c.kind === 'out') { const k = ramp(c.kind, t); return [px, 4 - k, 16 - 16 * t, 0, k ? (c.kind === 'in' ? -1 : 1) * Math.atan(STEEP) / D2R : 0]; }
  return [px, 4, 16 - 16 * t, 0, 0];
}
const smooth01 = f => { f = Math.min(1, Math.max(0, f)); return f * f * (3 - 2 * f); };
function toWorld(c, p) {
  let x = p[0] / 16 - .5, z = p[2] / 16 - .5;
  for (let i = 0; i < c.dir; i++) [x, z] = [-z, x];
  return [c.x + .5 + x, c.y + p[1] / 16, c.z + .5 + z, c.dir * 90 + p[3], p[4]];
}

let itemSeq = 0;
class Belts {
  constructor() { this.cells = new Map(); this.list = []; this.hidden = []; this.moved = 0; }
  get(x, y, z) { return this.cells.get(x + ',' + y + ',' + z); }
  put(x, y, z, dir, o = {}) {
    const c = { x, y, z, dir, kind: 'belt', slope: 0, tier: 'stone', shape: 'straight', lanes: [[], []], outs: [null, null, null], turn: [0, 0], ...o };
    c.speed = SPEED[c.tier]; this.cells.set(x + ',' + y + ',' + z, c); this.list.push(c); return c;
  }
  /** A run of belts from a list of corners [x, y, z]; slopes are added where y changes. */
  run(points, tier, o = {}) {
    const made = [];
    for (let i = 0; i + 1 < points.length; i++) {
      let [x, y, z] = points[i]; const [X, Y, Z] = points[i + 1], dx = Math.sign(X - x), dz = Math.sign(Z - z), dir = dx ? (dx > 0 ? 1 : 3) : (dz > 0 ? 2 : 0);
      let n = Math.abs(X - x) + Math.abs(Z - z); const last = i + 2 === points.length, rise = Y - y, first = Math.floor((n - Math.abs(rise)) / 2);
      for (let k = 0; k < n + (last ? 1 : 0); k++) {
        const s = k >= first && k < first + Math.abs(rise) ? Math.sign(rise) : 0;
        if (s < 0) y--;
        made.push(this.put(x, y, z, dir, { tier, slope: s, ...o })); if (s > 0) y++;
        x += dx; z += dz;
      }
    }
    return made;
  }
  dive(x, y, z, dir, span, tier) {
    const a = this.put(x, y, z, dir, { tier, kind: 'in' }), b = this.put(x + DX[dir] * span, y, z + DZ[dir] * span, dir, { tier, kind: 'out' }); let p = a;
    for (let i = 1; i < span; i++) { const h = { x: x + DX[dir] * i, y, z: z + DZ[dir] * i, dir, kind: 'under', slope: 0, tier, shape: 'straight', lanes: [[], []], outs: [null, null, null], speed: SPEED[tier], turn: [0, 0] }; this.list.push(h); p.diveNext = h; p = h; }
    p.diveNext = b; return [a, b];
  }
  ahead(c, d) {
    const x = c.x + DX[d], z = c.z + DZ[d], y = c.y + (c.slope === 1 ? 1 : 0); let t = this.get(x, y, z);
    if (!t || t.slope === -1) { const u = this.get(x, y - 1, z); t = u && u.slope === -1 && u.dir === d ? u : (t && t.slope === -1 ? null : t); }
    if (!t || t.kind === 'out') return null;
    const rel = (d - t.dir + 4) % 4; if (rel === 2 || (rel && (t.kind !== 'belt' || t.slope))) return null;
    return { cell: t, rel };
  }
  link() {
    for (const c of this.list) {
      if (c.diveNext) c.outs[0] = { cell: c.diveNext, rel: 0 }; else c.outs[0] = this.ahead(c, c.dir);
      if (c.kind === 'div') { c.outs[1] = this.ahead(c, (c.dir + 1) % 4); c.outs[2] = this.ahead(c, (c.dir + 3) % 4); }
    }
    for (const c of this.list) if (c.kind === 'belt' && !c.slope) {
      const f = []; for (const s of this.list) for (const o of s.outs) if (o && o.cell === c) f.push(o.rel);
      c.shape = f.length === 1 && f[0] === 1 ? 'left' : f.length === 1 && f[0] === 3 ? 'right' : 'straight';
    }
    const done = new Set(), order = []; // downstream first, so a full belt closes up in one tick
    const visit = c => { if (done.has(c)) return; done.add(c); for (const o of c.outs) if (o) visit(o.cell); order.push(c); };
    this.list.forEach(visit); this.order = order;
  }
  /** Lane and place an item arrives at when it leaves `lane` of a belt that meets the cell from side `rel`. */
  arrival(o, lane) {
    if (!o.rel || o.cell.shape !== 'straight') return [lane, 0, true];
    return [o.rel === 3 ? 1 : 0, 128, false]; // both lanes drop on the near lane, half way along, in turn
  }
  room(c, lane, pos) { for (const i of c.lanes[lane]) if (Math.abs(i.pos - pos) < GAP) return false; return true; }
  insert(c, lane, pos, it) {
    if (!this.room(c, lane, pos)) return false; const L = c.lanes[lane]; let k = 0; while (k < L.length && L[k].pos > pos) k++;
    L.splice(k, 0, it); it.pos = pos; it.cell = c; it.lane = lane; it.out = c.kind === 'div' ? this.pick(c, lane) : 0; return true;
  }
  pick(c, lane, skip = -1) { for (let i = 0; i < 3; i++) { const o = c.turn[lane]; c.turn[lane] = (o + 1) % 3; if (c.outs[o] && o !== skip) return o; } return 0; }
  spawn(id, c, lane, pos, from = null) {
    const it = { id, lay: itemLayer(id), seq: itemSeq++, out: 0, lag: 0, cur: null, prev: null };
    if (!this.insert(c, lane, pos, it)) return null; this.snap(it, from); return it;
  }
  snap(it, from) { const w = toWorld(it.cell, beltPoint(it.cell, it.lane, it.pos / UNIT, it.out)); it.cur = w; it.prev = w; if (from) this.glide(it, from, w, 4); }
  glide(it, from, to, n) { it.n = it.lag = n; it.off = [from[0] - to[0], from[1] - to[1], from[2] - to[2]]; }
  free(c, lane, o) { const [l, p, straight] = this.arrival(o, lane); if (!straight) return this.room(o.cell, l, p) ? 1e9 : UNIT - 1; const L = o.cell.lanes[l]; return L.length ? Math.max(0, L[L.length - 1].pos + UNIT - GAP) : 1e9; }
  tick() {
    for (const c of this.order) for (let k = 0; k < 2; k++) {
      const lane = k ^ (c.first & 1), L = c.lanes[lane]; let ahead = null;
      for (let i = 0; i < L.length; i++) {
        const it = L[i]; let lim, o = c.outs[it.out];
        if (i === 0) {
          lim = o ? this.free(c, lane, o) : UNIT - 24;
        } else lim = ahead.pos - GAP;
        if (c.kind === 'div' && it.pos <= GATE && Math.min(it.pos + c.speed, lim) > GATE) { // at the middle it takes the first exit, in turn, that has room, or waits
          const can = e => c.outs[e] && this.free(c, lane, c.outs[e]) >= UNIT && !L.some(j => j !== it && j.pos > GATE && j.out === e), e = [it.out, (it.out + 1) % 3, (it.out + 2) % 3].find(can);
          if (e === undefined) lim = GATE; else if (e !== it.out) { it.out = e; it.jump = true; if (i === 0) { o = c.outs[e]; lim = this.free(c, lane, o); } }
        }
        const p = Math.max(it.pos, Math.min(it.pos + c.speed, lim)); it.still = p === it.pos;
        if (p >= UNIT && i === 0 && o) {
          const [l, q, straight] = this.arrival(o, lane), np = straight ? p - UNIT : q;
          if (this.insert(o.cell, l, np, it)) { L.shift(); i--; this.moved++; if (!straight) { it.jump = true; c.first = lane ^ 1; } continue; }
          it.pos = UNIT - 1;
        } else it.pos = p;
        ahead = it;
      }
    }
    for (const c of this.list) for (const L of c.lanes) for (const it of L) {
      const w = toWorld(c, beltPoint(c, it.lane, it.pos / UNIT, it.out)); it.prev = it.cur;
      if (it.jump) { const d = Math.hypot(it.cur[0] - w[0], it.cur[1] - w[1], it.cur[2] - w[2]); this.glide(it, it.cur, w, Math.max(2, Math.ceil(d * UNIT / c.speed))); it.jump = false; }
      if (it.lag > 0) { it.lag--; const k = it.lag / it.n; w[0] += it.off[0] * k; w[1] += it.off[1] * k; w[2] += it.off[2] * k; }
      it.cur = w; it.under = c.kind === 'under' || (c.kind === 'in' && it.pos > DIVE_END) || (c.kind === 'out' && it.pos < UNIT - DIVE_END);
    }
  }
  /** Takes the item nearest the middle of a cell (either lane) that `want` agrees to. */
  takeNear(c, want = null) {
    let best = null, d = 97; for (const L of c.lanes) for (const i of L) { const e = Math.abs(i.pos - 128); if (e < d && (!want || want(i.id))) { d = e; best = i; } }
    if (best) { const L = c.lanes[best.lane]; L.splice(L.indexOf(best), 1); } return best;
  }
  remove(it) { const L = it.cell.lanes[it.lane]; L.splice(L.indexOf(it), 1); }
  draw(world, f) {
    for (const c of this.list) { if (c.kind === 'under') continue; for (const L of c.lanes) for (const it of L) {
      if (it.under) continue; const a = it.prev, b = it.cur; let dy = b[3] - a[3]; dy -= Math.round(dy / 360) * 360;
      const yaw = (a[3] + dy * f) * D2R, pitch = (a[4] + (b[4] - a[4]) * f) * D2R, flat = !isCube(it.lay);
      // flat ones are wider than the gap between them: each lies a hair higher than the one behind it
      world.item(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f + (flat ? .002 + STACKING * it.pos : 0), a[2] + (b[2] - a[2]) * f, flat ? FLAT : CUBE, -yaw, pitch, it.lay);
    } }
  }
  /** Frames and moving surfaces. */
  build(world) {
    for (const c of this.list) {
      if (c.kind === 'under') continue;
      if (c.kind === 'belt') {
        const s = c.slope > 0 ? 'up' : c.slope < 0 ? 'down' : c.shape; world.place(`${c.tier}_belt_${s}`, c.x, c.y, c.z, c.dir); beltSurface(world, c, s);
      } else if (c.kind === 'div') { world.place(`${c.tier}_divider`, c.x, c.y, c.z, c.dir, { anim: 'work' }); beltSurface(world, c, 'crossing'); }
      else { world.place(`${c.tier}_dive_${c.kind}`, c.x, c.y, c.z, c.dir); beltSurface(world, c, c.kind); }
    }
  }
}

/** The moving band between the rails. Its picture slides one pixel per 16 units, which is exactly how fast the items go. */
function beltSurface(world, c, kind) {
  const tex = `${c.tier}_surface`, bend = kind === 'left' || kind === 'right', m = kind === 'crossing' ? 4 : 2; // between a divider's corner posts there is less room
  const T = bend ? [0, 1, 2, 3, 4, 5, 6].map(i => i / 6) : kind === 'in' ? [0, BRINK, .96] : kind === 'out' ? [.04, 1 - BRINK, 1] : kind === 'crossing' ? [0, .75] : [0, 1];
  const edge = (x, t) => { if (bend) { const r = kind === 'left' ? x : 16 - x, a = t * Math.PI / 2, X = r * Math.sin(a); return [kind === 'left' ? X : 16 - X, 4, r * Math.cos(a)]; } return [x, kind === 'crossing' ? 4 : beltPoint(c, 0, t, 0)[1], 16 - 16 * t]; };
  for (let i = 0; i + 1 < T.length; i++) {
    const W = (x, t) => { const p = edge(x, t), w = toWorld(c, [p[0], p[1], p[2], 0, 0]); return [w[0], w[1], w[2], x, 16 - 16 * t]; };
    const pts = [W(m, T[i]), W(16 - m, T[i]), W(16 - m, T[i + 1]), W(m, T[i + 1])];
    const a = pts[0], b = pts[1], d = pts[3], ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
    let nn = [uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx]; const l = Math.hypot(...nn) || 1; nn = nn.map(q => q / l); if (nn[1] < 0) nn = nn.map(q => -q);
    world.quad(tex, pts, nn, 0, 0, c.speed);
  }
}
