// ------------------------------------------------------------------------------------------------ one model on a stand
/** Some things come in parts or in several lights: a walker on its legs, a tag on a chest, a signal that changes. */
const CYCLE = { echo_relay_on: ['echo_relay_away', 'echo_relay_none'], rail_signal_green: ['rail_signal_red', 'rail_signal_amber'], chain_signal_green: ['chain_signal_red', 'chain_signal_amber'], comparer: ['comparer_on'], sensor: ['sensor_on'], constant_board: ['constant_board_off'], heat_pipe_core_0: ['heat_pipe_core_1', 'heat_pipe_core_2'], heat_pipe_straight_0: ['heat_pipe_straight_1', 'heat_pipe_straight_2'] };
const SKIN = { crawler: 'roll', walker: null }, STANDS = 5; // how high a walker carries its cabin
function kit(w, id, grade) {
  const more = CYCLE[id], put = (id, x, y, z, turns, o) => w.place(id, x, y, z, turns, { grade, ...o }), inst = put(id, 0, id === 'walker' ? STANDS : 0, /^tag_/.test(id) ? .0625 : 0, 0, { free: !!more || id === 'walker' }), m = inst.m, lo = [...m.lo], hi = [...m.hi], parts = [];
  if (id === 'gun_car') inst.pose.extra[m.index.get('pitch') * 3] = 34; // its barrel never lies level
  const grow = (l, h) => { for (let k = 0; k < 3; k++) { lo[k] = Math.min(lo[k], l[k]); hi[k] = Math.max(hi[k], h[k]); } };
  if (id === 'gun_car') grow([1, 0, -14], [15, 50, 22]);
  if (/^tag_/.test(id)) { put('mock_chest', 0, 0, 0, 0); grow([1, 0, 0], [15, 14, 15]); }
  if (id === 'crawler') for (const x of [0, 36 / 16]) { const t = put('crawler_track', x, 0, 0, 0, { anim: 'roll', rate: .5 }); parts.push(t); grow([t.m.lo[0] + x * 16, t.m.lo[1], t.m.lo[2]], [t.m.hi[0] + x * 16, t.m.hi[1], t.m.hi[2]]); }
  if (id === 'walker') { // hips a block out, feet 2.1, as core/gear/Legs.java stands them
    const d = 1.1 * Math.SQRT2, h = STANDS, far = Math.hypot(d, h), a = Math.atan2(d, h) / D2R, b = Math.acos(far / 6) / D2R; lo[1] = 0; hi[1] += STANDS * 16; grow([-30, 0, -30], [46, 0, 46]);
    for (const [x, z] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) { const t = put('walker_leg', x, STANDS + .25 - 100 / 16, z, Math.atan2(x, -z) / (Math.PI / 2), { free: true }); t.pose.extra[t.m.index.get('thigh') * 3] = a + b; t.pose.extra[t.m.index.get('shin') * 3] = -2 * b; t.pose.extra[t.m.index.get('foot') * 3] = b - a; }
  }
  if (id === 'skyship') for (const k of ['mount_l', 'mount_r']) { const g = put('skyship_gun', 0, 0, 0, 0, { free: true, anim: 'idle' }), q = m.index.get(k); g.on = () => { g.base = mul(inst.pose.mats[q], [1, 0, 0, m.bones[q].pivot[0] - 8, 0, 1, 0, m.bones[q].pivot[1], 0, 0, 1, m.bones[q].pivot[2] - 8]); }; g.on(); parts.push(g); }
  if (id === 'echo_gate') gateVeil(w, 0, 0);
  const cycle = more ? [inst, ...more.map(id => put(id, 0, 0, 0, 0, { free: true }))] : null; if (cycle) cycle.forEach((c, k) => c.hidden = k > 0);
  return { inst, lo, hi, cycle, parts };
}
function standWorld(id, grade, o = {}) {
  const hot = /^(Nether|Cinder Skarn)$/.test(groupOf(id)), w = new World({ ...(hot && !o.bare ? { ...HELL, sky: [.8, .72, .7] } : DAY), skyTop: o.bare ? null : hot ? HELL.skyTop : DAY.skyTop, sunDir: [.5, .78, -.5], maxItems: 8, maxFx: 16, ...o }), { inst, lo, hi, cycle, parts } = kit(w, id, grade), m = inst.m;
  const span = Math.max(hi[0] - 8, 8 - lo[0], hi[2] - 8, 8 - lo[2]) / 16, R = Math.min(3.5, Math.max(.5, Math.ceil(span * 2 - .2) / 2)) + .25, y0 = Math.min(0, lo[1] / 16);
  const gy = 0;
  if (!o.bare) { const r = Math.ceil(R - .76); for (let x = -r; x <= r; x++) for (let z = -r; z <= r; z++) w.box(x, gy - 1, z, x + 1, gy, z + 1, hot ? { up: pickOf(x + 9, z + 9, 2) ? 'mock_rack_a' : 'mock_rack_b', side: 'mock_rack_a' } : { up: pickOf(x + 9, z + 9, 2) ? 'mock_grass_a' : 'mock_grass_b', side: 'mock_grass_side' }, (x > -r ? 'w' : '') + (x < r ? 'e' : '') + (z > -r ? 'n' : '') + (z < r ? 's' : '') + 'd'); }
  const t = /^(stone|iron|diamond|netherite)_(belt_(straight|left|right|up|down)|dive.*|divider.*)$/.exec(id);
  if (t) { const k = t[3] ?? (t[2].startsWith('divider') ? 'crossing' : /exit|out/.test(t[2]) ? 'out' : 'in'); const c = { x: 0, y: 0, z: 0, dir: 0, tier: t[1], speed: SPEED[t[1]], kind: k === 'in' || k === 'out' ? k : 'belt', slope: k === 'up' ? 1 : k === 'down' ? -1 : 0, shape: k === 'left' || k === 'right' ? k : 'straight' }; beltSurface(w, c, k); }
  w.finish(); const r = Math.max(R * 1.3, Math.hypot(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) / 32);
  return { world: w, inst, m, cycle, parts, reach: [lo, hi], box: [Math.min(.5 - R, lo[0] / 16) - .6, gy - .4, Math.min(.5 - R, lo[2] / 16) - .6, Math.max(.5 + R, hi[0] / 16) + .6, hi[1] / 16 + 1, Math.max(.5 + R, hi[2] / 16) + .6], view: { fit: [Math.min(.5 - R * .9, lo[0] / 16), gy - .2, Math.min(.5 - R * .9, lo[2] / 16), Math.max(.5 + R * .9, hi[0] / 16), hi[1] / 16, Math.max(.5 + R * .9, hi[2] / 16)], tight: [lo[0] / 16, lo[1] / 16, lo[2] / 16, hi[0] / 16, hi[1] / 16, hi[2] / 16], yaw: 205, pitch: 26, r } };
}
function viewerScene(state) {
  const s = standWorld(state.id, state.grade), i = s.inst, names = s.m.anims.off ? ['on', 'off'] : [...Object.keys(s.m.anims), ...(s.m.bones.some(b => /^(hurt|torn|crack2)$/.test(b.name)) ? ['damaged'] : [])]; let worn = state.anim === 'damaged'; const wear = v => { worn = v; for (const k of s.m.shy) if (/^(hurt|torn|crack)/.test(s.m.bones[k].name)) i.pose.code.fill(v ? 1 : 0, k * 3, k * 3 + 3); }; let anim = state.anim && names.includes(state.anim) && !worn ? state.anim : (['work', 'idle', 'swing'].find(n => names.includes(n)) ?? names[0] ?? null);
  i.anim = anim === 'on' ? null : anim; wear(worn); if (anim === 'swing') i.rate = .8; let hold = 0;
  const bone = (...n) => n.map(k => s.m.index.get(k)).find(k => k !== undefined), yb = bone('yaw', 'turret', 'gun_yaw'), pb = bone('pitch', 'cannon', 'gun_pitch'); let tm = 0;
  return { ...s, names, get anim() { return worn ? 'damaged' : i.anim ?? names[0]; }, play(n) { if (n === 'damaged') { wear(!worn); if (i.anim === 'wreck') i.anim = 'idle'; return; } wear(false); i.anim = n === 'on' ? null : n; if (names[1] === 'off') i.lit = { [s.m.index.get('glass')]: n === 'on' ? 1 : 0 }; i.time = 0; i.rate = n === 'swing' ? .8 : 1; },
    step: makeTicker(() => { s.world.ticks++; }), frame(f, dt) { for (const g of s.parts) if (typeof g.on === 'function') g.on(); if (state.id === 'colossus') for (const k of s.m.shy) if (/^rubble/.test(s.m.bones[k].name)) i.pose.code.fill(mulPoint(i.pose.mats[k], ...s.m.bones[k].pivot)[1] > -1.1 ? 1 : 0, k * 3, k * 3 + 3); /* stones it breaks out of the ground */
      tm += dt; if (state.id === 'flywheel') setCharge(i, tm + 5); const a = s.m.anims[i.anim]; if (a && !a.loop && i.time > a.length + .9) i.time = 0; // one-shots play again after a rest
      if (yb !== undefined) { i.pose.extra[yb * 3 + 1] = Math.sin(tm * .6) * 38; if (pb !== undefined) i.pose.extra[pb * 3] = /^(long_gun|gun_car)$/.test(state.id) ? 42 + Math.sin(tm * .9) * 10 : Math.sin(tm * .9) * 12; } if (s.cycle) s.cycle.forEach((c, k) => c.hidden = k !== Math.floor(tm / 1.6) % s.cycle.length); if (/^tank(_car)?$/.test(state.id)) World.fill(i, .5 - .42 * Math.cos(tm * .7));
      const h = s.m.index.get('hold'), L = s.m.anims.swing?.length; if (h !== undefined && i.anim === 'swing') { const k = (i.time + dt * i.rate) % L / L; if (k < .5) { const M = i.pose.mats[h], p = mulPoint(M, ...s.m.bones[h].pivot); holdItem(s.world, M, p, itemLayer('iron_ingot')); } } // it carries something, as in the game
      return f; } };
}
