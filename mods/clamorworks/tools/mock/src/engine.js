// One WebGL context, one big skinned mesh per scene, one instanced mesh for items, one for sparks, smoke and tracers.
let THREE = null, renderer = null, texArray = null, shadowRT = null;
/** uv 0..16 inside tile n of the shared atlas. */
const TILE = `vec3 tile(vec2 t, float n){ float c = mod(n,64.); return vec3((vec2(mod(c,8.),floor(c/8.)) + clamp(t/16.,.004,.996))/8., floor(n/64.)); }`; // 64 pictures to a layer: a phone need not have more than 256 layers
const SHADOW = 2048, MAX_LIGHTS = 30;
const QUAD_CORNERS = [0, 1, 2, 0, 2, 3];

const VERT_COMMON = `
uniform mat4 uSun; uniform vec3 uSunDir; uniform vec4 uLights[${MAX_LIGHTS}]; uniform vec3 uLightCol[${MAX_LIGHTS}]; uniform int uLightN;
out vec3 vSun; out vec3 vLamp; out float vShade;
void lightAt(vec3 p, vec3 n){
  // the face shading of Minecraft blocks, carried over to any angle
  vShade = min(n.x*n.x*.6 + n.y*n.y*((3.+n.y)/4.) + n.z*n.z*.8, 1.);
  vec3 sp = p + n*.045; vec4 s = uSun*vec4(sp,1.); vSun = s.xyz*.5+.5;
  if (dot(n,uSunDir) < .02) vSun.z = -9.;
  vLamp = vec3(0.);
  for (int i=0;i<uLightN;i++){ vec3 d = uLights[i].xyz-p; float r = length(d); float f = max(0.,1.-r/uLights[i].w);
    vLamp += uLightCol[i]*f*f*(.55+.45*max(0.,dot(n,d/max(r,.001)))); }
}`;
const FRAG_COMMON = `
${TILE}
uniform highp sampler2DArray uTex; uniform highp sampler2DShadow uShadow; uniform vec3 uSky; uniform vec3 uSunCol; uniform vec3 uFog; uniform vec2 uFogR;
in vec3 vSun; in vec3 vLamp; in float vShade; in float vDist;
float sunlight(){
  if (vSun.z < -5.) return 0.;
  if (vSun.x<0.||vSun.y<0.||vSun.x>1.||vSun.y>1.||vSun.z>1.) return 1.;
  float e = 1.7/${SHADOW}.;
  return (texture(uShadow,vec3(vSun.xy+vec2(-e,-e*.4),vSun.z))+texture(uShadow,vec3(vSun.xy+vec2(e*.4,-e),vSun.z))
        +texture(uShadow,vec3(vSun.xy+vec2(e,e*.4),vSun.z))+texture(uShadow,vec3(vSun.xy+vec2(-e*.4,e),vSun.z)))*.25;
}
vec3 lit(vec3 c, float glow){ vec3 l = (uSky + uSunCol*sunlight() + vLamp)*vShade; return c*mix(min(l,vec3(1.25)),vec3(1.06),glow); }
vec3 fog(vec3 c){ return mix(c,uFog,smoothstep(uFogR.x,uFogR.y,vDist)); }`;

const WORLD_VERT = `
in vec4 aInfo; in vec4 aNorm; uniform highp sampler2D uBones; uniform float uTicks; uniform vec2 uGate;
out vec2 vUv; out float vPast; flat out float vLayer; flat out float vGlow; flat out float vScroll; out float vDist;
${VERT_COMMON}
mat4 bone(int i, out vec2 on){ int y=i/256, x=(i-y*256)*4; on=texelFetch(uBones,ivec2(x+3,y),0).xy; vec4 a=texelFetch(uBones,ivec2(x,y),0),b=texelFetch(uBones,ivec2(x+1,y),0),c=texelFetch(uBones,ivec2(x+2,y),0);
  return mat4(a.x,b.x,c.x,0., a.y,b.y,c.y,0., a.z,b.z,c.z,0., a.w,b.w,c.w,1.); }
void main(){
  vec2 st; mat4 m = bone(int(aInfo.y+.5), st); float on = st.x; vec4 w = m*vec4(position,1.); vPast = st.y>1.5 ? uGate.y-w.x : st.y>.5 ? w.x-uGate.x : -1.; // a car that goes through a portal ends there
  #ifdef DEPTH
    vUv=uv; vLayer=aInfo.x; gl_Position = uSun*w;
  #else
    lightAt(w.xyz, normalize(mat3(m)*aNorm.xyz));
    vUv=uv; vLayer=aInfo.x; vGlow=aInfo.z>.5 ? .02+.98*on : 0.; vScroll=aInfo.w; vec4 v=viewMatrix*w; vDist=-v.z; gl_Position=projectionMatrix*v;
  #endif
}`.replace('vDist;', 'vDist;\n#ifdef DEPTH\n#define SKIP 1\n#endif');
const WORLD_FRAG = `
precision highp float; in vec2 vUv; in float vPast; flat in float vLayer; flat in float vGlow; flat in float vScroll; uniform float uTicks; out vec4 o;
${FRAG_COMMON}
void main(){
  if (vPast>0.) discard; vec2 t = vUv; vec2 dx=dFdx(vUv)/128., dy=dFdy(vUv)/128.; if (vScroll>0.) t.y = mod(t.y+uTicks*vScroll/16., 16.);
  vec4 c = textureGrad(uTex, tile(t,vLayer), dx, dy);
  #ifndef GHOST
  if (c.a<.35) discard;
  #endif
  #ifdef GHOST
    o = vGlow>.5 ? vec4(fog(c.rgb*1.08), c.a*.82) : vec4(fog(lit(c.rgb,1.)*vec3(.72,.88,1.)+vec3(.1,.16,.2)), .46); return; // a glowing one is a veil, as in a portal
  #endif
  if (vGlow>.01) c.rgb *= .22+.78*vGlow; /* a slit is dark when nothing runs */ o = vec4(fog(lit(c.rgb, vGlow)),1.);
}`;
const DEPTH_FRAG = `precision highp float; uniform highp sampler2DArray uTex; in vec2 vUv; in float vPast; flat in float vLayer; out vec4 o; ${TILE} void main(){ if(vPast>0. || textureLod(uTex,tile(vUv,vLayer),0.).a<.35) discard; o=vec4(1.); }`;

// Items: the picture as three stacked sheets a sixteenth of its size apart, like a dropped item, or a small cube. aPart: normal and 1 for the cube's corners.
const ITEM_VERT = `
in vec4 iPos; in vec4 iRot; in vec4 aPart; // xyz + size; yaw, pitch, layer, 0 lies 1 stands 2 cube
out float vPast; out vec2 vUv; flat out float vLayer; out float vEdge; out float vDist;
${VERT_COMMON}
void main(){
  vPast = -1.; vec3 p = position*iPos.w, n = vec3(0.,1.,0.); if (aPart.w>.5) n = aPart.xyz; else p.y /= 32.;
  float c=cos(iRot.y), s=sin(iRot.y); p = vec3(p.x, c*p.y - s*p.z, s*p.y + c*p.z); n = vec3(n.x, c*n.y - s*n.z, s*n.y + c*n.z);
  c=cos(iRot.x); s=sin(iRot.x); p = vec3(c*p.x+s*p.z, p.y, -s*p.x+c*p.z); n = vec3(c*n.x+s*n.z, n.y, -s*n.x+c*n.z);
  if ((aPart.w>.5) != (iRot.w>1.5)) p = vec3(0.); // the other shape folds up into a point
  vec4 w = vec4(p+iPos.xyz,1.); vUv=uv*16.; vLayer=iRot.z; vEdge = aPart.w>.5 || position.y>1.5 || (iRot.w>.5 && position.y<.5) ? 1. : .62; // both faces of one that stands are its picture
  #ifdef DEPTH
    gl_Position = uSun*w;
  #else
    lightAt(w.xyz, n); vec4 v=viewMatrix*w; vDist=-v.z; gl_Position=projectionMatrix*v;
  #endif
}`;
const ITEM_FRAG = `
precision highp float; in vec2 vUv; flat in float vLayer; in float vEdge; out vec4 o;
${FRAG_COMMON}
void main(){ vec4 c = texture(uTex, tile(vUv,vLayer)); if (c.a<.35) discard; o = vec4(fog(lit(c.rgb*vEdge,0.)),1.); }`;

const FX_VERT = `
in vec4 iA; in vec4 iB; in vec4 iCol; out vec4 vCol; out vec2 vP; flat out float vBeam;
void main(){
  vec4 a = viewMatrix*vec4(iA.xyz,1.), b = viewMatrix*vec4(iB.xyz,1.); vec3 d = b.xyz-a.xyz; float l=length(d);
  vec3 side = l<.0001 ? vec3(1.,0.,0.) : normalize(cross(d, -a.xyz)); vec3 up = l<.0001 ? vec3(0.,1.,0.) : vec3(0.);
  vec3 p = mix(a.xyz,b.xyz,position.y+.5) + side*position.x*iA.w + up*position.y*iA.w; vCol=iCol; vP=position.xy*2.; vBeam = l<.0001?0.:1.;
  gl_Position = projectionMatrix*vec4(p,1.);
}`;
const FX_FRAG = `precision highp float; uniform highp sampler2DArray uTex; in vec4 vCol; in vec2 vP; flat in float vBeam; out vec4 o; ${TILE}
void main(){ float a = vCol.a; if (vCol.r<0.) { vec2 q = vCol.b>2.5 ? vec2(vP.y,-vP.x) : vCol.b>1.5 ? -vP : vCol.b>.5 ? vec2(-vP.y,vP.x) : vP; vec4 c = textureLod(uTex, tile(q*8.+8., vCol.g), 0.); if (c.a<.35) discard; o = vec4(c.rgb,1.); return; } if (a<0.) { a = -a*pow(max(0.,1.-length(vP)),2.); } o = vec4(vCol.rgb,a); }`;

async function startEngine(canvas) {
  THREE = await import('__THREE_URL__');
  renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: false, powerPreference: 'high-performance' });
  renderer.autoClear = false; renderer.outputColorSpace = THREE.LinearSRGBColorSpace; // the shaders already write screen colours
  renderer.info.autoReset = true;
  const deep = Math.ceil(LAYERS.length / 64), px = new Uint8Array(deep * 128 * 128 * 4);
  LAYERS.forEach((l, i) => { const t = bleed(l), o = ((i >> 6) * 16384 + ((i >> 3) & 7) * 2048 + (i & 7) * 16) * 4; for (let y = 0; y < 16; y++) px.set(t.subarray(y * 64, y * 64 + 64), o + y * 512); });
  texArray = new THREE.DataArrayTexture(px, 128, 128, deep);
  texArray.format = THREE.RGBAFormat; texArray.type = THREE.UnsignedByteType; texArray.colorSpace = THREE.NoColorSpace; // shaded in sRGB, as the game does
  texArray.magFilter = THREE.NearestFilter; texArray.minFilter = THREE.NearestMipmapLinearFilter; texArray.generateMipmaps = true; texArray.needsUpdate = true;
}
/** Clear pixels take a neighbour's colour so that far mip levels do not darken cut-out edges. */
function bleed(src) {
  const p = new Uint8ClampedArray(src);
  for (let pass = 0; pass < 2; pass++) for (let i = 0; i < 256; i++) if (!src[i * 4 + 3] && !(p[i * 4] | p[i * 4 + 1] | p[i * 4 + 2])) {
    const x = i & 15, y = i >> 4;
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) { const X = x + dx, Y = y + dy, j = (Y * 16 + X) * 4; if (X < 0 || Y < 0 || X > 15 || Y > 15) continue;
      if (p[j] | p[j + 1] | p[j + 2]) { p[i * 4] = p[j]; p[i * 4 + 1] = p[j + 1]; p[i * 4 + 2] = p[j + 2]; break; } }
  }
  return p;
}

const QN = [[0, 0, -1], [0, 0, 1], [-1, 0, 0], [1, 0, 0], [0, 1, 0], [0, -1, 0]];

class World {
  constructor(opts = {}) {
    this.P = []; this.U = []; this.I = []; this.N = []; this.nBones = 1; this.insts = []; this.lights = []; this.opts = opts; this.ghosts = []; this.ghost = false;
    this.sky = opts.sky ?? [.76, .77, .8]; this.sun = opts.sun ?? [.26, .25, .21]; this.fogCol = opts.fog ?? [.62, .78, .96]; this.sunDir = opts.sunDir ?? [-.5, .82, .3];
    this.maxItems = opts.maxItems ?? 1200; this.maxFx = opts.maxFx ?? 500; this.nItems = 0; this.nFx = 0; this.ticks = 0; this.bones = null;
  }
  quad(tex, pts, n, bone = 0, glow = 0, scroll = 0) { // pts: 4 x [x,y,z,u,v]
    const l = typeof tex === 'number' ? tex : layer(tex); if (this.ghost) this.ghosts.push(this.P.length / 12);
    if (this.solid && !bone && !this.ghost) this.solid.add(pts, n);
    for (const p of pts) { this.P.push(p[0], p[1], p[2]); this.U.push(p[3], p[4]); this.I.push(l, bone, glow, scroll); this.N.push(n[0] * 127, n[1] * 127, n[2] * 127, 0); }
  }
  /** Plain textured box in blocks, 1 tile per block. tex: name or {up, side, down}. */
  box(x0, y0, z0, x1, y1, z1, tex, skip = '') {
    const T = f => typeof tex === 'string' ? tex : (tex[f] ?? tex.side);
    const face = (f, key, n, o, du, dv, w, h) => {
      if (skip.includes(f)) return;
      for (let i = 0; i < w; i++) for (let j = 0; j < h; j++) {
        const a = Math.min(1, w - i), b = Math.min(1, h - j), p = (s, t) => [o[0] + du[0] * s + dv[0] * t, o[1] + du[1] * s + dv[1] * t, o[2] + du[2] * s + dv[2] * t];
        const u = a * 16, v = b * 16, top = f === 'u' || f === 'd';
        const v0 = top ? 16 : Math.min(16, 16), base = top ? 0 : (h - j > 1 ? 0 : 0);
        this.quad(T(key), [[...p(i, j), 0, base + v], [...p(i + a, j), u, base + v], [...p(i + a, j + b), u, base], [...p(i, j + b), 0, base]], n);
      }
    };
    const X = x1 - x0, Y = y1 - y0, Z = z1 - z0;
    face('n', 'side', QN[0], [x1, y0, z0], [-1, 0, 0], [0, 1, 0], X, Y); face('s', 'side', QN[1], [x0, y0, z1], [1, 0, 0], [0, 1, 0], X, Y);
    face('w', 'side', QN[2], [x0, y0, z0], [0, 0, 1], [0, 1, 0], Z, Y); face('e', 'side', QN[3], [x1, y0, z1], [0, 0, -1], [0, 1, 0], Z, Y);
    face('u', 'up', QN[4], [x0, y1, z1], [1, 0, 0], [0, 0, -1], X, Z); face('d', 'down', QN[5], [x0, y0, z0], [1, 0, 0], [0, 0, 1], X, Z);
  }
  /** Puts a model in the world. Bones that can move get a matrix of their own; the rest are merged into the ground mesh. */
  place(id, x, y, z, turns = 0, o = {}) {
    const m = model(id), base = placement(x, y, z, turns, o.scale ?? 1), pose = new Pose(m); for (const b of m.shy) pose.code.fill(0, b * 3, b * 3 + 3); pose.compute(base);
    const inst = { id, m, pose, base, x, y, z, turns, anim: o.anim ?? null, time: o.time ?? 0, rate: o.rate ?? 1, slot: m.bones.map(() => 0), free: !!o.free, hidden: false, dirty: true };
    const tex = m.tex.map(t => layer(o.swap?.[t] ?? (o.grade && t.endsWith('_g0') ? t.slice(0, -1) + o.grade : t)));
    m.bones.forEach((b, i) => {
      const own = o.free || m.moving[i]; if (own) inst.slot[i] = this.nBones++;
      const M = pose.mats[i];
      for (const q of b.quads) {
        const pts = []; for (let k = 5; k < 25; k += 5) pts.push(own ? q.slice(k, k + 5) : [...mulPoint(M, q[k], q[k + 1], q[k + 2]), q[k + 3], q[k + 4]]);
        let n = [q[2], q[3], q[4]]; if (!own) { n = mulDir(M, ...n); const l = Math.hypot(...n) || 1; n = n.map(v => v / l); }
        this.quad(m.dyed.has(i) ? tinted(m.tex[q[0]], i === m.fluid ? FLUID[o.fluid ?? (/flame/.test(id) ? 'oil' : 'water')] : FLAG[o.flag ?? 0]) : tex[q[0]], pts, n, inst.slot[i], q[1]);
      }
    });
    const icons = o.hang ?? HANG[id] ?? (/drone/.test(id) ? null : ['cog', 'cog']); // what a drone carries changes all the time, so it is drawn as an item
    if (icons) for (const [i, k] of m.hang) this.icon(icons[k], m.bones[i].pivot, inst.slot[i], !k, !k && /kiln/.test(id) ? 1 : 0); // in a kiln it sits in the fire
    World.fill(inst, o.full ?? .7);
    this.insts.push(inst); return inst;
  }
  /** An item picture as client/MachineRenderer.java hangs it: 9 px across, facing north round a bone's pivot; on a sign a thin sheet just off the plate. */
  icon(item, [x, y, z], bone, thick, glow) {
    const l = LAYER_OF.get('item/' + item) ?? layer('missing'), r = 4.5; for (const d of thick ? [-.28, 0, .28] : [-.19]) this.quad(l, [[x + r, y - r, z + d, 0, 16], [x - r, y - r, z + d, 16, 16], [x - r, y + r, z + d, 16, 0], [x + r, y + r, z + d, 0, 0]], [0, 0, -1], bone, glow);
  }
  /** Shows or hides what hangs on a machine's `item` bones, and fills its `charge` bones (0..1). */
  static show(inst, on) { for (const [i, k] of inst.m.hang) if (!k) inst.pose.code.fill(on ? 1 : 0, i * 3, i * 3 + 3); }
  /** Shows or hides a bone by its name. */
  static bone(inst, name, on) { const i = inst.m.index.get(name); if (i !== undefined) inst.pose.code.fill(on ? 1 : 0, i * 3, i * 3 + 3); }
  static fill(inst, f) { const i = inst.m.fluid; if (i >= 0) inst.pose.code[i * 3 + 1] = Math.max(.001, f * (FULL[inst.id] ?? 1)); }
  static charge(inst, f) { for (const i of inst.m.charge) inst.pose.code[i * 3 + 1] = Math.max(.001, f); }
  light(x, y, z, r, col) { const l = { p: [x, y, z], r, col, k: 1 }; this.lights.push(l); return l; }
  /** A wire that hangs between two points: two crossed ribbons, 1 px wide. */
  wire(a, b, sag = .5, tex = 'mock_wire', bone = 0) {
    const n = Math.max(8, Math.ceil(Math.hypot(a[0] - b[0], a[2] - b[2]) * 2)), w = .5 / 16;
    const at = t => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t - sag * 4 * t * (1 - t), a[2] + (b[2] - a[2]) * t];
    let dx = b[0] - a[0], dz = b[2] - a[2]; const l = Math.hypot(dx, dz) || 1; const sx = -dz / l * w, sz = dx / l * w;
    const T = LAYER_OF.has(tex) ? tex : 'missing';
    for (let i = 0; i < n; i++) {
      const p = at(i / n), q = at((i + 1) / n);
      this.quad(T, [[p[0] + sx, p[1], p[2] + sz, 0, 2], [p[0] - sx, p[1], p[2] - sz, 2, 2], [q[0] - sx, q[1], q[2] - sz, 2, 0], [q[0] + sx, q[1], q[2] + sz, 0, 0]], [0, 1, 0], bone);
      this.quad(T, [[p[0], p[1] - w, p[2], 0, 2], [p[0], p[1] + w, p[2], 2, 2], [q[0], q[1] + w, q[2], 2, 0], [q[0], q[1] - w, q[2], 0, 0]], [sx / w * .9, .4, sz / w * .9], bone);
    }
  }
  finish() {
    const n = this.P.length / 3, g = new THREE.BufferGeometry(); this.verts = n;
    g.setAttribute('position', new THREE.BufferAttribute(new Float32Array(this.P), 3)); g.setAttribute('uv', new THREE.BufferAttribute(new Float32Array(this.U), 2));
    g.setAttribute('aInfo', new THREE.BufferAttribute(new Uint16Array(this.I), 4)); g.setAttribute('aNorm', new THREE.BufferAttribute(new Int8Array(this.N), 4));
    const index = list => { const ix = new Uint32Array(list.length * 6); list.forEach((i, j) => { for (let k = 0; k < 6; k++) ix[j * 6 + k] = i * 4 + QUAD_CORNERS[k]; }); return new THREE.BufferAttribute(ix, 1); };
    const faint = new Set(this.ghosts), solid = []; for (let i = 0; i < n / 4; i++) if (!faint.has(i)) solid.push(i); g.setIndex(index(solid)); this.P = this.U = this.I = this.N = null;
    const rows = Math.ceil(this.nBones / 256); this.boneData = new Float32Array(rows * 1024 * 4);
    this.boneTex = new THREE.DataTexture(this.boneData, 1024, rows, THREE.RGBAFormat, THREE.FloatType); this.boneTex.needsUpdate = true; this.setBone(0, IDENT);

    let sh = shadowRT; if (!sh) { // one shadow picture, shared by every world
      sh = shadowRT = new THREE.WebGLRenderTarget(SHADOW, SHADOW, { generateMipmaps: false }); sh.depthTexture = new THREE.DepthTexture(SHADOW, SHADOW, THREE.UnsignedIntType);
      sh.depthTexture.compareFunction = THREE.LessEqualCompare; sh.depthTexture.magFilter = sh.depthTexture.minFilter = THREE.LinearFilter;
    }
    this.shadow = sh;
    const lp = Array.from({ length: MAX_LIGHTS }, () => new THREE.Vector4()), lc = Array.from({ length: MAX_LIGHTS }, () => new THREE.Vector3());
    const d = new THREE.Vector3(...this.sunDir).normalize();
    this.uni = { uTex: { value: texArray }, uBones: { value: this.boneTex }, uTicks: { value: 0 }, uGate: { value: new THREE.Vector2(...(this.opts.gate ?? [1e9, -1e9])) }, uShadow: { value: sh.depthTexture }, uSun: { value: new THREE.Matrix4() }, uSunDir: { value: d },
      uSky: { value: new THREE.Vector3(...this.sky) }, uSunCol: { value: new THREE.Vector3(...this.sun) }, uFog: { value: new THREE.Vector3(...this.fogCol) },
      uFogR: { value: new THREE.Vector2(...(this.opts.fogRange ?? [400, 800])) }, uLights: { value: lp }, uLightCol: { value: lc }, uLightN: { value: 0 } };
    const mk = (vs, fs, extra = {}) => new THREE.ShaderMaterial({ glslVersion: THREE.GLSL3, uniforms: this.uni, vertexShader: vs, fragmentShader: fs, side: THREE.DoubleSide, toneMapped: false, ...extra });
    const depthU = Object.fromEntries(Object.entries(this.uni).filter(([k]) => k !== 'uShadow'));
    const mkDepth = vs => new THREE.ShaderMaterial({ glslVersion: THREE.GLSL3, uniforms: depthU, vertexShader: vs, fragmentShader: DEPTH_FRAG, defines: { DEPTH: 1 }, side: THREE.DoubleSide, colorWrite: false, polygonOffset: true, polygonOffsetFactor: 1.5, polygonOffsetUnits: 2 });
    this.scene = new THREE.Scene(); this.depthScene = new THREE.Scene();
    const add = (geo, mat, dep, order = 0) => { const a = new THREE.Mesh(geo, mat); a.frustumCulled = false; a.renderOrder = order; this.scene.add(a); if (dep) { const b = new THREE.Mesh(geo, dep); b.frustumCulled = false; this.depthScene.add(b); } return a; };
    if (this.opts.skyTop) { // a plain two-tone sky behind everything
      const sg = new THREE.BufferGeometry(); sg.setAttribute('position', new THREE.Float32BufferAttribute([-1, -1, 0, 3, -1, 0, -1, 3, 0], 3));
      add(sg, new THREE.ShaderMaterial({ glslVersion: THREE.GLSL3, uniforms: this.skyUni = { a: { value: new THREE.Vector3(...this.opts.skyTop) }, b: { value: new THREE.Vector3(...this.fogCol) } }, depthTest: false, depthWrite: false,
        vertexShader: 'out float h; void main(){ h = position.y*.5+.5; gl_Position = vec4(position.xy,1.,1.); }', fragmentShader: 'precision highp float; in float h; uniform vec3 a; uniform vec3 b; out vec4 o; void main(){ o = vec4(mix(b,a,clamp(h,0.,1.)),1.); }' }), null, -5);
    }
    add(g, mk(WORLD_VERT, WORLD_FRAG), mkDepth(WORLD_VERT));
    if (this.ghosts.length) { const t = new THREE.BufferGeometry(); for (const k in g.attributes) t.setAttribute(k, g.attributes[k]); t.setIndex(index(this.ghosts)); add(t, mk(WORLD_VERT, WORLD_FRAG, { defines: { GHOST: 1 }, transparent: true, depthWrite: false, side: THREE.FrontSide }), null, 3); }
    for (const h of this.hordes ?? []) add(h.build(), mk(HORDE_VERT, HORDE_FRAG), mkDepth(HORDE_VERT));

    const ig = new THREE.InstancedBufferGeometry(), ip = [], iu = [], ii = [], ia = [];
    for (let s = 0; s < 3; s++) { const b = s * 4; ip.push(-.5, s, .5, .5, s, .5, .5, s, -.5, -.5, s, -.5); iu.push(0, 1, 1, 1, 1, 0, 0, 0); ii.push(...QUAD_CORNERS.map(k => b + k)); for (let k = 0; k < 4; k++) ia.push(0, 1, 0, 0); }
    for (const n of QN) { const b = ip.length / 3, [x, y, z] = n, U = x ? [0, 0, -x] : [z || 1, 0, 0], V = y ? [0, 0, -y] : [0, 1, 0]; for (const [u, v] of [[-.5, -.5], [.5, -.5], [.5, .5], [-.5, .5]]) { ip.push(...[0, 1, 2].map(k => n[k] * .5 + U[k] * u + V[k] * v + (k === 1 ? .5 : 0))); iu.push(u + .5, .5 - v); ia.push(...n, 1); } ii.push(...QUAD_CORNERS.map(k => b + k)); }
    ig.setAttribute('position', new THREE.Float32BufferAttribute(ip, 3)); ig.setAttribute('uv', new THREE.Float32BufferAttribute(iu, 2)); ig.setAttribute('aPart', new THREE.Float32BufferAttribute(ia, 4)); ig.setIndex(ii);
    this.iPos = new THREE.InstancedBufferAttribute(new Float32Array(this.maxItems * 4), 4); this.iRot = new THREE.InstancedBufferAttribute(new Float32Array(this.maxItems * 4), 4);
    this.iPos.setUsage(THREE.DynamicDrawUsage); this.iRot.setUsage(THREE.DynamicDrawUsage); ig.setAttribute('iPos', this.iPos); ig.setAttribute('iRot', this.iRot); ig.instanceCount = 0; this.itemGeo = ig;
    add(ig, mk(ITEM_VERT, ITEM_FRAG), mkDepth(ITEM_VERT));

    const fg = new THREE.InstancedBufferGeometry(); fg.setAttribute('position', new THREE.Float32BufferAttribute([-.5, -.5, 0, .5, -.5, 0, .5, .5, 0, -.5, .5, 0], 3)); fg.setIndex(QUAD_CORNERS);
    this.fA = new THREE.InstancedBufferAttribute(new Float32Array(this.maxFx * 4), 4); this.fB = new THREE.InstancedBufferAttribute(new Float32Array(this.maxFx * 4), 4); this.fC = new THREE.InstancedBufferAttribute(new Float32Array(this.maxFx * 4), 4);
    for (const [k, a] of [['iA', this.fA], ['iB', this.fB], ['iCol', this.fC]]) { a.setUsage(THREE.DynamicDrawUsage); fg.setAttribute(k, a); } fg.instanceCount = 0; this.fxGeo = fg;
    add(fg, new THREE.ShaderMaterial({ glslVersion: THREE.GLSL3, uniforms: { uTex: this.uni.uTex }, vertexShader: FX_VERT, fragmentShader: FX_FRAG, transparent: true, depthWrite: false, side: THREE.DoubleSide }), null, 5);
    return this;
  }
  setBone(slot, m, on = 1, cut = 0) { this.boneData.set(m, slot * 16); this.boneData[slot * 16 + 12] = on; this.boneData[slot * 16 + 13] = cut; }
  dispose() { for (const s of [this.scene, this.depthScene]) s.traverse(o => { o.geometry?.dispose(); o.material?.dispose(); }); this.boneTex.dispose(); }
  /** Poses every model; call once a frame before drawing. */
  pose(dt) {
    for (const i of this.insts) {
      if (i.hidden) { if (i.wasHidden) continue; i.wasHidden = true; for (const s of i.slot) if (s) this.boneData.fill(0, s * 16, s * 16 + 16); continue; }
      i.wasHidden = false; i.time += dt * i.rate; i.pose.reset();
      if (i.anim) i.pose.apply(i.anim, i.time); if (i.over) i.pose.apply(...i.over);
      const mats = i.pose.compute(i.base); for (let k = 0; k < mats.length; k++) if (i.slot[k]) this.setBone(i.slot[k], mats[k], i.lit?.[k] ?? i.on ?? 1, i.cut ?? 0);
    }
  }
  item(x, y, z, size, yaw, pitch, lay, stands = 0) {
    if (this.nItems >= this.maxItems) return; const a = this.iPos.array, b = this.iRot.array, k = this.nItems++ * 4;
    a[k] = x; a[k + 1] = y; a[k + 2] = z; a[k + 3] = size; b[k] = yaw; b[k + 1] = pitch; b[k + 2] = Math.floor(lay); b[k + 3] = isCube(lay) ? 2 : stands;
  }
  fx(a, b, w, col, alpha) {
    if (this.nFx >= this.maxFx) return; const k = this.nFx++ * 4, A = this.fA.array, B = this.fB.array, C = this.fC.array;
    A[k] = a[0]; A[k + 1] = a[1]; A[k + 2] = a[2]; A[k + 3] = w; B[k] = b[0]; B[k + 1] = b[1]; B[k + 2] = b[2]; C[k] = col[0]; C[k + 1] = col[1]; C[k + 2] = col[2]; C[k + 3] = alpha;
  }
  /** A pixel star at a muzzle: one picture in the first tick, another in the second, turned at random. */
  flash(p, size, tick, turn) { const n = 'muzzle_flash_' + tick; if (tick < 2 && LAYER_OF.has(n)) this.fx(p, p, size, [-1, layer(n), turn], 1); }
  /** The light and the sky of another land, for a scene that has two. */
  mood(m) { const u = this.uni; u.uSky.value.set(...m.sky); u.uSunCol.value.set(...m.sun); u.uFog.value.set(...m.fog); u.uFogR.value.set(...(m.fogRange ?? [400, 800])); this.fogCol = m.fog; this.skyUni.a.value.set(...m.skyTop); this.skyUni.b.value.set(...m.fog); }
  begin() { this.nItems = 0; this.nFx = 0; }
  draw(camera, box, target = null, f = 0) {
    const u = this.uni; this.boneTex.needsUpdate = true; u.uTicks.value = (this.ticks + f - 1) % 4096; // items are drawn between the last tick and this one
    this.itemGeo.instanceCount = this.nItems; this.fxGeo.instanceCount = this.nFx;
    for (const [a, n] of [[this.iPos, this.nItems], [this.iRot, this.nItems], [this.fA, this.nFx], [this.fB, this.nFx], [this.fC, this.nFx]]) { a.clearUpdateRanges(); if (n) { a.addUpdateRange(0, n * 4); a.needsUpdate = true; } }
    let n = 0; for (const l of this.lights) { if (n >= MAX_LIGHTS || l.k <= 0) continue; u.uLights.value[n].set(...l.p, l.r); u.uLightCol.value[n].set(l.col[0] * l.k, l.col[1] * l.k, l.col[2] * l.k); n++; } u.uLightN.value = n;
    if (!this.sunCam || this.focus) { // the shadow box fits the scene once; over a long scene it goes along with what is looked at, in steps of one of its own pixels
      const c = this.sunCam ?? new THREE.OrthographicCamera(), F = this.focus, [x0, y0, z0, x1, y1, z1] = F ? [F[0] - F[2], box[1], F[1] - F[2], F[0] + F[2], box[4], F[1] + F[2]] : box;
      if (!this.sunCam) { const mid = new THREE.Vector3((box[0] + box[3]) / 2, (box[1] + box[4]) / 2, (box[2] + box[5]) / 2); c.position.copy(mid).addScaledVector(u.uSunDir.value, 60); c.up.set(0, 0, -1); c.lookAt(mid); c.updateMatrixWorld(true); this.sunInv = c.matrixWorld.clone().invert(); }
      let a = 1e9, b = -1e9, e = 1e9, f = -1e9, near = 1e9, far = -1e9;
      for (let i = 0; i < 8; i++) { const v = new THREE.Vector3(i & 1 ? x1 : x0, i & 2 ? y1 : y0, i & 4 ? z1 : z0).applyMatrix4(this.sunInv); a = Math.min(a, v.x); b = Math.max(b, v.x); e = Math.min(e, v.y); f = Math.max(f, v.y); near = Math.min(near, -v.z); far = Math.max(far, -v.z); }
      if (F) { const px = (b - a) / SHADOW, py = (f - e) / SHADOW, da = Math.round(a / px) * px - a, de = Math.round(e / py) * py - e; a += da; b += da; e += de; f += de; }
      Object.assign(c, { left: a, right: b, bottom: e, top: f, near: near - 2, far: far + 2 }); c.updateProjectionMatrix(); u.uSun.value.multiplyMatrices(c.projectionMatrix, this.sunInv); this.sunCam = c;
    }
    renderer.setRenderTarget(this.shadow); renderer.clear(true, true, false); renderer.render(this.depthScene, this.sunCam);
    renderer.setRenderTarget(target); const bare = this.fogCol[0] < 0; renderer.setClearColor(bare ? 0 : new THREE.Color().setRGB(...this.fogCol, THREE.LinearSRGBColorSpace), bare ? 0 : 1);
    renderer.clear(true, true, false); renderer.render(this.scene, camera);
  }
}
