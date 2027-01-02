// ------------------------------------------------------------------------------------------------ on foot: what one can stand on and what is in the way, a quarter of a block fine
class Solid {
  constructor(areas) { this.areas = areas.map(([x0, z0, x1, z1]) => { const w = (x1 - x0) * 4, d = (z1 - z0) * 4; return { x0, z0, x1, z1, w, d, floor: new Float32Array(w * d).fill(-9), wall: new Uint8Array(w * d) }; }); }
  add(pts, n) {
    let x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9, z0 = 1e9, z1 = -1e9; for (const p of pts) { x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]); y0 = Math.min(y0, p[1]); y1 = Math.max(y1, p[1]); z0 = Math.min(z0, p[2]); z1 = Math.max(z1, p[2]); }
    if (y1 < -.3 || y0 > 1.75) return; const top = n[1] > .5 && y1 <= .62, wall = y1 > .62; if (!top && !wall) return;
    for (const a of this.areas) { if (x1 < a.x0 || x0 >= a.x1 || z1 < a.z0 || z0 >= a.z1) continue; const i0 = Math.max(0, Math.floor((x0 - a.x0) * 4 + .01)), i1 = Math.min(a.w - 1, Math.max(i0, Math.ceil((x1 - a.x0) * 4 - .01) - 1)), j0 = Math.max(0, Math.floor((z0 - a.z0) * 4 + .01)), j1 = Math.min(a.d - 1, Math.max(j0, Math.ceil((z1 - a.z0) * 4 - .01) - 1));
      for (let j = j0; j <= j1; j++) for (let i = i0; i <= i1; i++) { const k = j * a.w + i; if (top) { if (y1 > a.floor[k]) a.floor[k] = y1; } else a.wall[k] = 1; } }
  }
  /** Height of the floor at a point, or null where nobody can stand. */
  at(x, z) { for (const a of this.areas) { const i = Math.floor((x - a.x0) * 4), j = Math.floor((z - a.z0) * 4); if (i < 0 || j < 0 || i >= a.w || j >= a.d) continue; const k = j * a.w + i; return a.wall[k] || a.floor[k] < -1 ? null : a.floor[k]; } return null; }
}
class Walker {
  constructor(scene) { const s = scene.walk; Object.assign(this, { scene, solid: scene.world.solid, x: s.x, z: s.z, yaw: s.yaw, look: -6, y: 0, go: [0, 0], keys: new Set(), bob: 0, way: 0 }); this.y = this.solid.at(s.x, s.z) ?? 0; }
  free(x, z) { const h = this.solid.at(x, z); if (h === null || h > this.y + .62) return false; for (const [a, b] of [[.24, 0], [-.24, 0], [0, .24], [0, -.24]]) { const q = this.solid.at(x + a, z + b); if (q === null || q > this.y + .62) return false; } return true; }
  move(dt) {
    const K = k => this.keys.has(k) ? 1 : 0; let sx = this.go[0] + K('d') + K('arrowright') - K('a') - K('arrowleft'), sz = this.go[1] + K('s') + K('arrowdown') - K('w') - K('arrowup'); const l = Math.hypot(sx, sz); if (l > 1) { sx /= l; sz /= l; }
    const a = this.yaw * D2R, v = K('shift') ? 8.5 : 5; let dx = (Math.cos(a) * sx - Math.sin(a) * sz) * v, dz = (Math.sin(a) * sx + Math.cos(a) * sz) * v; this.bob += Math.hypot(dx, dz) * dt;
    const c = this.scene.belts?.get(Math.floor(this.x), 0, Math.floor(this.z)); if (c && c.kind === 'belt' && this.y < .5) { dx += DX[c.dir] * c.speed / UNIT * 20; dz += DZ[c.dir] * c.speed / UNIT * 20; } // a belt takes you along
    const n = Math.max(1, Math.ceil(Math.hypot(dx, dz) * dt / .2)); for (let k = 0; k < n; k++) { const X = this.x + dx * dt / n, Z = this.z + dz * dt / n; if (this.free(X, Z)) { this.x = X; this.z = Z; } else if (this.free(X, this.z)) this.x = X; else if (this.free(this.x, Z)) this.z = Z; else break; }
    const h = this.solid.at(this.x, this.z) ?? this.y; this.y += (h - this.y) * Math.min(1, dt * 12); const t = this.scene.walk.door?.(this); if (t) { [this.x, this.z] = t; if (t[2] !== undefined) this.yaw = t[2]; this.y = this.solid.at(t[0], t[1]) ?? 0; }
    return Math.hypot(sx, sz) > 0 || !!t || !!c;
  }
  aim(c, aspect) { const y = this.y + 1.62 + Math.sin(this.bob * 3.6) * .025, a = this.yaw * D2R, p = this.look * D2R; c.fov = aspect < 1 ? 78 : 62; c.aspect = aspect; c.near = .06; c.far = 260; c.position.set(this.x, y, this.z); c.lookAt(this.x + Math.sin(a) * Math.cos(p), y + Math.sin(p), this.z - Math.cos(a) * Math.cos(p)); c.updateProjectionMatrix(); }
}
