// The packed models and textures, and the pose maths of docs/SPEC.md section 3.
const DATA = await (async () => {
  const text = atob(document.getElementById('cw-data').textContent.trim()), raw = new Uint8Array(text.length); for (let i = 0; i < raw.length; i++) raw[i] = text.charCodeAt(i);
  return new Response(new Blob([raw]).stream().pipeThrough(new DecompressionStream('gzip'))).json();
})();

// Every texture becomes one 16x16 layer, cut from a single picture. Item pictures get the prefix "item/".
const LAYERS = [], LAYER_OF = new Map(), ITEM_PIC = new Map();
{
  const img = new Image(); img.src = 'data:image/png;base64,' + DATA.atlas; await img.decode(); DATA.atlas = null;
  const c = document.createElement('canvas'); c.width = img.width; c.height = img.height; const g = c.getContext('2d', { willReadFrequently: true }); g.drawImage(img, 0, 0);
  const all = g.getImageData(0, 0, c.width, c.height).data, names = [...DATA.block, ...DATA.item.map(n => 'item/' + n)];
  names.forEach((n, i) => {
    const X = i % 64 * 16, Y = (i >> 6) * 16, px = new Uint8ClampedArray(1024); for (let y = 0; y < 16; y++) { const o = ((Y + y) * c.width + X) * 4; px.set(all.subarray(o, o + 64), y * 64); }
    LAYER_OF.set(n, i); LAYERS.push(px);
    if (n.startsWith('item/')) { const q = document.createElement('canvas'); q.width = q.height = 16; q.getContext('2d').putImageData(new ImageData(px.slice(), 16, 16), 0, 0); ITEM_PIC.set(n.slice(5), q); }
  });
  const miss = new Uint8ClampedArray(1024);
  for (let i = 0; i < 256; i++) miss.set(((i >> 2) + (i >> 6)) & 1 ? [201, 166, 255, 255] : [110, 90, 128, 255], i * 4);
  LAYER_OF.set('missing', LAYERS.length); LAYERS.push(miss);
  const white = new Uint8ClampedArray(1024).fill(255); LAYER_OF.set('white', LAYERS.length); LAYERS.push(white);
}
const layer = n => LAYER_OF.get(n) ?? LAYER_OF.get('missing');
const ITEM_ALIAS = {};
/** A grey fluid texture in a fluid's colour, as the game tints the bone `fluid`. */
function tinted(name, [r, g, b]) {
  const key = `${name}#${r},${g},${b}`; if (!LAYER_OF.has(key)) { const px = LAYERS[layer(name)].slice(); for (let i = 0; i < 1024; i += 4) { px[i] *= r / 255; px[i + 1] *= g / 255; px[i + 2] *= b / 255; if (px[i + 3]) px[i + 3] = 255; } LAYER_OF.set(key, LAYERS.length); LAYERS.push(px); }
  return LAYER_OF.get(key);
}
const FLUID = { water: [0x4c, 0x86, 0xb8], oil: [0xf0, 0x9a, 0x32], lava: [16, 8, 0].map(b => DATA.fluids.lava >> b & 255) }, FLAG = [[0xe0, 0x8a, 0x2c], [0x3f, 0x8f, 0xc8]];
/** Blocks among the items ride as small cubes with their own texture. A cube's layer number has a half added, which is how the rest of the page knows. */
const CUBES = { stone: 'mock_stone', cobblestone: 'mock_cobble', white_wool: 'mock_wool', oak_planks: 'mock_planks', oak_log: 'mock_log', glass: 'mock_glass', iron_block: 'mock_iron', shingles: 'mock_roof' };
const isCube = lay => lay % 1 > 0;
const itemLayer = n => CUBES[n] ? layer(CUBES[n]) + .5 : LAYER_OF.get('item/' + (ITEM_ALIAS[n] ?? n)) ?? LAYER_OF.get('missing');

// ---- models
/** Minecraft's own blocks where a scene needs one to be tapped or named: [x0, y0, z0, x1, y1, z1, {face: texture}, bone, glow], in pixels. */
function ownModel(id, boxes) {
  const tex = [], bones = [{ name: 'root', parent: null, pivot: [8, 0, 8], rot: [0, 0, 0], baked: true, quads: [] }], T = t => { let i = tex.indexOf(t); if (i < 0) i = tex.push(t) - 1; return i; };
  for (const [x0, y0, z0, x1, y1, z1, faces, name = 'root', glow = 0] of boxes) {
    let b = bones.find(q => q.name === name); if (!b) bones.push(b = { name, parent: 'root', pivot: [8, 0, 8], rot: [0, 0, 0], baked: false, quads: [] });
    const put = (f, n, pts, uv) => { const t = faces[f] ?? faces.side; if (t) b.quads.push([T(t), glow, ...n, ...pts.flatMap(p => [...p, ...uv(p)])]); };
    put('front', [0, 0, -1], [[x1, y0, z0], [x0, y0, z0], [x0, y1, z0], [x1, y1, z0]], p => [16 - p[0], 16 - p[1]]); put('back', [0, 0, 1], [[x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]], p => [p[0], 16 - p[1]]);
    put('left', [-1, 0, 0], [[x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]], p => [p[2], 16 - p[1]]); put('right', [1, 0, 0], [[x1, y0, z1], [x1, y0, z0], [x1, y1, z0], [x1, y1, z1]], p => [16 - p[2], 16 - p[1]]);
    put('up', [0, 1, 0], [[x0, y1, z1], [x1, y1, z1], [x1, y1, z0], [x0, y1, z0]], p => [p[0], p[2]]); put('down', [0, -1, 0], [[x0, y0, z0], [x1, y0, z0], [x1, y0, z1], [x0, y0, z1]], p => [p[0], 16 - p[2]]);
  }
  DATA.models[id] = { id, size: [1, 1, 1], own: true, tex, anims: {}, bones };
}
const WHOLE = [0, 0, 0, 16, 16, 16];
ownModel('mock_furnace', [[...WHOLE, { side: 'mock_furnace_side', front: 'mock_furnace_front', up: 'mock_furnace_top', down: 'mock_furnace_top' }], [3, 3, -.03, 13, 9, 0, { side: null, front: 'mock_furnace_front' }, 'fire', 1]]);
ownModel('mock_chest', [[1, 0, 1, 15, 14, 15, { side: 'mock_chest_side', front: 'mock_chest_front', up: 'mock_chest_top', down: 'mock_chest_top' }]]);
ownModel('mock_wall', [[...WHOLE, { side: 'mock_deep_bricks' }]]); ownModel('mock_wool', [[...WHOLE, { side: 'mock_wool' }]]);
for (const m of Object.values(DATA.models)) for (const b of m.bones) for (const c of b.name === 'fluid' || b.name === 'window' ? Object.values(FLUID) : b.name === 'flag' ? FLAG : []) for (const q of b.quads) tinted(m.tex[q[0]], c); // before the textures go to the card
tinted('mock_lava', [150, 104, 104]); // the sea of lava far below is darker than a lake close by
/** How often the one-pixel layer of a full tank is stretched; in the other machines it is drawn full already. */
const FULL = { tank: 38, tank_car: 11 };
const PLACEHOLDER_SIZE = { bore: [3, 3, 3], mixer: [3, 3, 3], still: [3, 4, 3], great_bell: [5, 6, 5], tank: [3, 3, 3], seep_jack: [3, 3, 3], reckoner: [3, 2, 3],
  arc_kiln: [3, 2, 3], stone_fabricator: [3, 2, 3], iron_fabricator: [3, 2, 3], diamond_fabricator: [3, 2, 3], boiler: [3, 2, 3], steam_engine: [3, 2, 3],
  flywheel: [3, 2, 3], geode: [3, 2, 3], sunplate: [3, 1, 3], burner_drill: [1, 2, 1], bolt_turret: [1, 2, 1], lens_turret: [1, 2, 1], pylon: [1, 3, 1], line_post: [1, 2, 1] };

function placeholder(id) {
  const s = PLACEHOLDER_SIZE[id] ?? (id.startsWith('skarn') ? [1, 1, 1] : [1, 1, 1]), quads = [];
  const x0 = 8 - s[0] * 8 + 1, x1 = 8 + s[0] * 8 - 1, z0 = 8 - s[2] * 8 + 1, z1 = 8 + s[2] * 8 - 1, y1 = (id.includes('_belt_') ? 3 / 16 : s[1]) * 16 - 1;
  const f = (n, c) => quads.push([0, 0, ...n, ...c.flatMap((p, i) => [...p, i === 1 || i === 2 ? 16 : 0, i < 2 ? 16 : 0])]);
  f([0, 0, -1], [[x1, 0, z0], [x0, 0, z0], [x0, y1, z0], [x1, y1, z0]]); f([0, 0, 1], [[x0, 0, z1], [x1, 0, z1], [x1, y1, z1], [x0, y1, z1]]);
  f([-1, 0, 0], [[x0, 0, z0], [x0, 0, z1], [x0, y1, z1], [x0, y1, z0]]); f([1, 0, 0], [[x1, 0, z1], [x1, 0, z0], [x1, y1, z0], [x1, y1, z1]]);
  f([0, 1, 0], [[x0, y1, z1], [x1, y1, z1], [x1, y1, z0], [x0, y1, z0]]);
  return { id, size: s, tex: ['missing'], missing: true, anims: {}, bones: [{ name: 'root', parent: null, pivot: [8, 0, 8], rot: [0, 0, 0], baked: true, quads }] };
}

// New things that have no model of their own in the game: rails lie flat, clips and shells are flat pictures a pixel thick. The list shows them too.
if (LAYER_OF.has('high_speed_rail')) { ownModel('high_speed_rail', [[0, 1, 0, 16, 1, 16, { side: null, up: 'high_speed_rail' }], [0, 1, 16, 16, 1, 32, { side: null, up: 'high_speed_rail' }]]); DATA.models.high_speed_rail.own = false; for (const q of DATA.models.high_speed_rail.bones[0].quads) for (let k = 5; k < 25; k += 5) q[k + 4] = q[k + 2] > 16 || (q[k + 2] === 16 && q[7] > 16) ? q[k + 2] - 16 : q[k + 2]; }
for (const id of ['bolt_clip', 'hard_clip', 'diamond_clip', 'netherite_clip', 'ember_shell']) if (ITEM_PIC.has(id)) { const t = 'item/' + id; ownModel(id, [7.5, 8, 8.5].map(z => [0, 0, z, 16, 16, z, { side: null, front: t, back: t }])); DATA.models[id].own = false; }

const MODELS = new Map();
function model(id) {
  let m = MODELS.get(id); if (m) return m;
  m = DATA.models[id] ?? placeholder(id);
  const idx = new Map(m.bones.map((b, i) => [b.name, i]));
  m.index = idx;
  // bones the game handles itself: item icons hang on `item` and `sign`, `charge` grows upwards from its pivot
  m.hang = m.bones.map((b, i) => b.quads.length || !/^(item|sign)\d*$/.test(b.name) ? null : [i, b.name.startsWith('item') ? 0 : 1]).filter(Boolean);
  m.charge = m.bones.map((b, i) => /^charge\d*$/.test(b.name) ? i : -1).filter(i => i >= 0);
  m.fluid = m.index.get('fluid') ?? m.index.get('window') ?? -1; m.dyed = new Set([m.fluid, m.index.get('flag') ?? -1]);
  // what the game's code shows only when something has happened: wounds, holes, a boss's later phases, an anchor out
  m.shy = m.bones.map((b, i) => /^((hurt|torn)(_2)?|crack[23](_\w+)?|anchor|hoop[12]|rubble\d)$/.test(b.name) ? i : -1).filter(i => i >= 0);
  const touched = new Set([...m.hang.map(h => h[0]), ...m.charge, ...m.shy, ...(m.fluid < 0 ? [] : [m.fluid]), ...['yaw', 'pitch', 'glass', 'turret', 'cannon', 'gun_yaw', 'gun_pitch', 'thigh', 'shin', 'foot'].filter(n => idx.has(n)).map(n => idx.get(n))]);
  for (const a of Object.values(m.anims)) for (const c of a.channels) if (idx.has(c.bone)) touched.add(idx.get(c.bone));
  // parents first, whatever order the file has
  m.order = []; const seen = new Set();
  const visit = i => { if (seen.has(i)) return; seen.add(i); const p = m.bones[i].parent; if (p !== null && idx.has(p)) visit(idx.get(p)); m.order.push(i); };
  m.bones.forEach((_, i) => visit(i));
  m.parent = m.bones.map(b => b.parent === null || !idx.has(b.parent) ? -1 : idx.get(b.parent));
  m.moving = m.bones.map(() => false);
  for (const i of m.order) m.moving[i] = touched.has(i) || (m.parent[i] >= 0 && m.moving[m.parent[i]]);
  m.quadCount = m.bones.reduce((n, b) => n + b.quads.length, 0);
  let lo = [1e9, 1e9, 1e9], hi = [-1e9, -1e9, -1e9]; const pose = new Pose(m); for (const b of m.shy) pose.code.fill(0, b * 3, b * 3 + 3); if (m.anims.idle) pose.apply('idle', 0); pose.compute();
  for (const b of m.bones) { if (b.name.startsWith('puff') || Math.hypot(pose.mats[idx.get(b.name)][0], pose.mats[idx.get(b.name)][4], pose.mats[idx.get(b.name)][8]) < .01) continue; const M = pose.mats[idx.get(b.name)];
    for (const q of b.quads) for (let k = 5; k < 25; k += 5) { const p = mulPoint(M, q[k], q[k + 1], q[k + 2]); for (let a = 0; a < 3; a++) { lo[a] = Math.min(lo[a], p[a]); hi[a] = Math.max(hi[a], p[a]); } } }
  m.lo = lo; m.hi = hi;
  MODELS.set(id, m); return m;
}

// ---- 3x4 matrices, row major: [m00 m01 m02 tx, m10 ...]
const D2R = Math.PI / 180;
function mul(a, b, o = new Float64Array(12)) {
  for (let r = 0; r < 12; r += 4) {
    const x = a[r], y = a[r + 1], z = a[r + 2], t = a[r + 3];
    const v0 = x * b[0] + y * b[4] + z * b[8], v1 = x * b[1] + y * b[5] + z * b[9], v2 = x * b[2] + y * b[6] + z * b[10], v3 = x * b[3] + y * b[7] + z * b[11] + t;
    o[r] = v0; o[r + 1] = v1; o[r + 2] = v2; o[r + 3] = v3;
  }
  return o;
}
const mulPoint = (m, x, y, z) => [m[0] * x + m[1] * y + m[2] * z + m[3], m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]];
const mulDir = (m, x, y, z) => [m[0] * x + m[1] * y + m[2] * z, m[4] * x + m[5] * y + m[6] * z, m[8] * x + m[9] * y + m[10] * z];
const IDENT = new Float64Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0]);

/** Block-space placement: model pixels -> world blocks, turned so that north points to dir (0 north, 1 east, 2 south, 3 west). */
function placement(x, y, z, turns = 0, scale = 1) {
  const a = -turns * Math.PI / 2, c = Math.cos(a), s = Math.sin(a), k = scale / 16;
  const m = new Float64Array([c * k, 0, s * k, 0, 0, k, 0, y, -s * k, 0, c * k, 0]);
  m[3] = x + .5 - (m[0] * 8 + m[2] * 8); m[11] = z + .5 - (m[8] * 8 + m[10] * 8);
  return m;
}

function sampleKeys(ch, t, out) {
  const k = ch.keys, n = k.length;
  if (t <= k[0][0]) { out[0] = k[0][1]; out[1] = k[0][2]; out[2] = k[0][3]; return; }
  for (let i = 1; i < n; i++) if (t < k[i][0]) {
    const a = k[i - 1], b = k[i]; let f = (t - a[0]) / (b[0] - a[0]); if (ch.ease === 'smooth') f = f * f * (3 - 2 * f);
    out[0] = a[1] + (b[1] - a[1]) * f; out[1] = a[2] + (b[2] - a[2]) * f; out[2] = a[3] + (b[3] - a[3]) * f; return;
  }
  const l = k[n - 1]; out[0] = l[1]; out[1] = l[2]; out[2] = l[3];
}

/** bone = parent * T(pivot+pos) * Rz * Ry * Rx * S * T(-pivot) */
class Pose {
  constructor(m) {
    this.m = m; const n = m.bones.length;
    this.rot = new Float64Array(n * 3); this.pos = new Float64Array(n * 3); this.scl = new Float64Array(n * 3).fill(1); this.code = new Float64Array(n * 3).fill(1);
    this.extra = new Float64Array(n * 3); this.mats = m.bones.map(() => new Float64Array(12)); this.tmp = [0, 0, 0]; this.loc = new Float64Array(12);
  }
  reset() { this.rot.fill(0); this.pos.fill(0); this.scl.fill(1); }
  apply(name, time) {
    const a = this.m.anims[name]; if (!a) return false;
    const t = a.loop ? ((time % a.length) + a.length) % a.length : Math.min(Math.max(time, 0), a.length);
    for (const ch of a.channels) {
      const i = this.m.index.get(ch.bone); if (i === undefined) continue;
      sampleKeys(ch, t, this.tmp); const d = ch.prop === 'rot' ? this.rot : ch.prop === 'pos' ? this.pos : this.scl;
      d[i * 3] = this.tmp[0]; d[i * 3 + 1] = this.tmp[1]; d[i * 3 + 2] = this.tmp[2];
    }
    return true;
  }
  compute(base = IDENT) {
    const m = this.m, L = this.loc;
    for (const i of m.order) {
      const b = m.bones[i], j = i * 3, p = b.pivot;
      const rx = (b.rot[0] + this.rot[j] + this.extra[j]) * D2R, ry = (b.rot[1] + this.rot[j + 1] + this.extra[j + 1]) * D2R, rz = (b.rot[2] + this.rot[j + 2] + this.extra[j + 2]) * D2R;
      const cx = Math.cos(rx), sx = Math.sin(rx), cy = Math.cos(ry), sy = Math.sin(ry), cz = Math.cos(rz), sz = Math.sin(rz);
      const X = this.scl[j] * this.code[j], Y = this.scl[j + 1] * this.code[j + 1], Z = this.scl[j + 2] * this.code[j + 2];
      L[0] = cz * cy * X; L[1] = (cz * sy * sx - sz * cx) * Y; L[2] = (cz * sy * cx + sz * sx) * Z;
      L[4] = sz * cy * X; L[5] = (sz * sy * sx + cz * cx) * Y; L[6] = (sz * sy * cx - cz * sx) * Z;
      L[8] = -sy * X; L[9] = cy * sx * Y; L[10] = cy * cx * Z;
      for (let r = 0; r < 3; r++) L[r * 4 + 3] = p[r] + this.pos[j + r] - (L[r * 4] * p[0] + L[r * 4 + 1] * p[1] + L[r * 4 + 2] * p[2]);
      mul(m.parent[i] < 0 ? base : this.mats[m.parent[i]], L, this.mats[i]);
    }
    return this.mats;
  }
}
