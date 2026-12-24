import * as THREE from 'three';
import { FBXLoader } from 'three/addons/loaders/FBXLoader.js';
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js';
import { TGALoader } from 'three/addons/loaders/TGALoader.js';

const rad = d => d * Math.PI / 180, deg = r => r * 180 / Math.PI;
const X = new THREE.Vector3(1, 0, 0), Y = new THREE.Vector3(0, 1, 0), Z = new THREE.Vector3(0, 0, 1);
const DOWN = new THREE.Vector3(0, -1, 0);
const quat = (axis, d) => new THREE.Quaternion().setFromAxisAngle(axis, rad(d));
const AVATAR = '/downloads/avatar/';

// He is modelled in centimetres, facing +z, with his left towards +x.
export async function loadFigure() {
  const manager = new THREE.LoadingManager();
  const tga = new TGALoader(manager);
  manager.addHandler(/\.tga$/i, tga);
  const blank = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==';
  manager.setURLModifier(u => /\.(tga|png|jpe?g)$/i.test(u) && !u.startsWith(AVATAR) ? blank : u);
  const root = await new FBXLoader(new THREE.LoadingManager()).loadAsync(AVATAR + 'Sports_Male_04.fbx').catch(e => { throw e; });
  const texture = async (n, srgb) => {
    const t = await tga.loadAsync(AVATAR + `m026_${n}.tga`);
    if (srgb) t.colorSpace = THREE.SRGBColorSpace;
    t.anisotropy = 8; t.generateMipmaps = true; t.minFilter = THREE.LinearMipmapLinearFilter; t.wrapS = t.wrapT = THREE.RepeatWrapping;
    t.needsUpdate = true;
    return t;
  };
  const [bc, bn, hc, hn] = await Promise.all([texture('body_color', true), texture('body_normal'), texture('head_color', true), texture('head_normal')]);
  let mesh; root.traverse(n => { if (n.isSkinnedMesh) mesh = n; });
  const skin = (map, normalMap) => new THREE.MeshStandardMaterial({ map, normalMap, roughness: 0.78, metalness: 0 });
  mesh.material = mesh.material.map(m => /head/.test(m.name) ? skin(hc, hn) : skin(bc, bn));
  mesh.castShadow = true; mesh.receiveShadow = true; mesh.frustumCulled = false;
  root.updateMatrixWorld(true);
  return new Figure(root, mesh);
}

const LIMBS = ['UpperArm', 'Forearm', 'Hand', 'Thigh', 'Calf', 'Foot'];
const NEXT = { UpperArm: 'Forearm', Forearm: 'Hand', Hand: 'Finger2', Thigh: 'Calf', Calf: 'Foot' };

class Figure {
  constructor(root, mesh) {
    Object.assign(this, { root, mesh, bones: {}, bind: {}, stand: {} });
    root.traverse(n => { if (n.isBone) { this.bones[n.name] = n; this.bind[n.name] = n.getWorldQuaternion(new THREE.Quaternion()); } });
    this.home = this.bones.Bip01.position.clone();
    // Standing to attention: every limb turned from the modelled stance to straight down.
    for (const s of ['L', 'R']) for (const part of LIMBS) {
      const name = `Bip01_${s}_${part}`;
      this.stand[name] = this.bind[name].clone();
      if (!NEXT[part]) continue;
      const dir = this.at(`Bip01_${s}_${NEXT[part]}`).sub(this.at(name)).normalize();
      this.stand[name].premultiply(new THREE.Quaternion().setFromUnitVectors(dir, DOWN));
    }
    this.order = []; root.traverse(n => { if (n.isBone) this.order.push(n); });
    this.vertices = {};
    const { skinIndex, skinWeight } = mesh.geometry.attributes;
    for (let i = 0; i < skinIndex.count; i++) {
      let best = 0; for (let k = 1; k < 4; k++) if (skinWeight.getComponent(i, k) > skinWeight.getComponent(i, best)) best = k;
      (this.vertices[mesh.skeleton.bones[skinIndex.getComponent(i, best)].name] ??= []).push(i);
    }
    this.rest = Object.fromEntries(this.order.map(b => [b.name, b.quaternion.clone()]));
    this.segment = { thigh: this.at('Bip01_R_Thigh').distanceTo(this.at('Bip01_R_Calf')), shin: this.at('Bip01_R_Calf').distanceTo(this.at('Bip01_R_Foot')) };
  }
  at(name) { return this.bones[name].getWorldPosition(new THREE.Vector3()); }

  /** The lowest point of the skin moved by the bones matching [pattern]. */
  lowest(pattern) {
    const v = new THREE.Vector3(); let low = Infinity;
    for (const [name, list] of Object.entries(this.vertices)) if (pattern.test(name)) for (const i of list) {
      this.mesh.getVertexPosition(i, v); v.applyMatrix4(this.mesh.matrixWorld); if (v.y < low) low = v.y;
    }
    return low;
  }

  /**
   * pose.trunk, pose.head: lean in degrees. pose.L / pose.R: absolute limb angles from straight
   * down, arm, forearm, hand, thigh, shin, foot (0 = flat). In a side view they grow forwards, in a
   * front view outwards. The splays hold a side-view limb away from the body, and the rolls turn it
   * about its own length. pose.whole turns the finished body, to lie it on its side.
   */
  pose(pose) {
    const front = pose.front;
    this.whole = pose.whole ?? new THREE.Quaternion();
    this.turns = {}; this.want = {};
    const lean = d => front ? quat(Z, -d) : quat(X, d);
    const trunk = lean(pose.trunk ?? 0), set = (n, q) => { this.want[n] = q.clone().multiply(this.bind[n]); };
    for (const n of ['Bip01', 'Bip01_Pelvis', 'Bip01_Spine', 'Bip01_Spine1', 'Bip01_Spine2']) set(n, trunk);
    const head = pose.head ?? 0, base = pose.trunk ?? 0;
    set('Bip01_Neck', lean(base + (head - base) * 0.45)); set('Bip01_Head', lean(head));
    for (const s of ['L', 'R']) {
      const out = s === 'L' ? 1 : -1, p = pose[s];
      const limb = (part, angle, spread, roll = 0) => this.turn(s, part,
        (front ? quat(Z, out * angle) : quat(X, -angle)).multiply(quat(Z, front ? 0 : out * spread)).multiply(quat(Y, out * roll)));
      const armSplay = p.armSplay ?? 7, legSplay = p.legSplay ?? 0;
      limb('UpperArm', p.arm ?? 0, armSplay, p.armRoll); limb('Forearm', p.forearm ?? p.arm ?? 0, p.forearmSplay ?? armSplay * 0.6, p.forearmRoll);
      limb('Hand', p.hand ?? p.forearm ?? p.arm ?? 0, p.handSplay ?? armSplay * 0.3, p.handRoll);
      limb('Thigh', p.thigh ?? 0, legSplay); limb('Calf', p.shin ?? p.thigh ?? 0, legSplay);
      this.turn(s, 'Foot', quat(X, -(p.foot ?? 0)));
      if (p.toe != null) set(`Bip01_${s}_Toe0`, quat(X, -p.toe));
      const raised = Math.max(0, Math.abs((p.arm ?? 0) - (front ? 0 : base)) - 40);
      set(`Bip01_${s}_Clavicle`, trunk.clone().multiply(quat(Z, front ? out * raised * 0.28 : 0)));
      this.curl(s, p.curl ?? 0);
    }
    this.apply();
  }
  turn(s, part, q) { const n = `Bip01_${s}_${part}`; this.turns[n] = q; this.want[n] = q.clone().multiply(this.stand[n]); }
  /** Closes the fingers: 0 = relaxed, 1 = a fist. */
  curl(s, amount) {
    const out = s === 'L' ? 1 : -1, hand = `Bip01_${s}_Hand`;
    for (const f of [1, 2, 3, 4]) ['', 1, 2].forEach((k, n) => {
      const name = `Bip01_${s}_Finger${f}${k}`;
      if (!amount) return delete this.want[name];
      const settled = this.stand[hand].clone().multiply(this.bind[hand].clone().invert()).multiply(this.bind[name]);
      this.want[name] = this.turns[hand].clone().multiply(quat(Z, -out * amount * [70, 155, 205][n])).multiply(settled);
    });
  }
  apply() {
    const world = {}, spare = new THREE.Quaternion();
    for (const b of this.order) {
      const parent = world[b.parent.name] ?? b.parent.getWorldQuaternion(new THREE.Quaternion());
      if (this.want[b.name]) b.quaternion.copy(spare.copy(parent).invert().multiply(this.whole).multiply(this.want[b.name]));
      else b.quaternion.copy(this.rest[b.name]);
      world[b.name] = parent.clone().multiply(b.quaternion);
    }
    this.root.updateMatrixWorld(true);
  }
  /** Bends an arm or a leg so that its wrist or ankle is at [target], with the elbow or knee towards [pole]. */
  reach(s, kind, target, pole, rolls = {}) {
    const [a, b, c] = kind === 'arm' ? ['UpperArm', 'Forearm', 'Hand'] : ['Thigh', 'Calf', 'Foot'];
    const n = p => `Bip01_${s}_${p}`;
    const from = this.at(n(a)), l1 = from.distanceTo(this.at(n(b))), l2 = this.at(n(b)).distanceTo(this.at(n(c)));
    const line = new THREE.Vector3(...target).sub(from), d = Math.min(line.length(), (l1 + l2) * 0.9995);
    const along = line.normalize(), side = new THREE.Vector3(...pole);
    side.addScaledVector(along, -side.dot(along)).normalize();
    const angle = Math.acos((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d));
    const first = along.clone().multiplyScalar(Math.cos(angle)).addScaledVector(side, Math.sin(angle));
    const second = along.clone().multiplyScalar(d).addScaledVector(first, -l1).normalize();
    this.aim(s, a, first, rolls.upper); this.aim(s, b, second, rolls.lower); this.apply();
  }
  /** Points one part of a limb along [dir]. */
  aim(s, part, dir, roll = 0) {
    const local = dir.clone().normalize().applyQuaternion(this.whole.clone().invert());
    this.turn(s, part, new THREE.Quaternion().setFromUnitVectors(DOWN, local).multiply(quat(Y, (s === 'L' ? 1 : -1) * roll)));
  }
  /** Moves him so that [name] is at the given height and depth; null leaves one alone. */
  put(name, y, z, x) { const p = this.at(name); this.move(x == null ? 0 : x - p.x, y == null ? 0 : y - p.y, z == null ? 0 : z - p.z); }
  move(dx, dy, dz) { this.root.position.add(new THREE.Vector3(dx, dy, dz)); this.root.updateMatrixWorld(true); }
  place(x, y, z) { this.root.position.set(x, y, z); this.root.updateMatrixWorld(true); }

  /** The angle at joint b as the app's camera would see it: square on, from the side or the front. */
  seenAngle(a, b, c, front) {
    const flat = n => { const p = this.at(n); return front ? [p.x, p.y] : [p.z, p.y]; };
    const [A, B, C] = [flat(a), flat(b), flat(c)];
    const u = [A[0] - B[0], A[1] - B[1]], v = [C[0] - B[0], C[1] - B[1]];
    return deg(Math.acos((u[0] * v[0] + u[1] * v[1]) / Math.hypot(...u) / Math.hypot(...v)));
  }
}

const I = { nose: 0, L: { sh: 11, el: 13, wr: 15, hip: 23, kn: 25, an: 27, toe: 31 }, R: { sh: 12, el: 14, wr: 16, hip: 24, kn: 26, an: 28, toe: 32 } };

/** Reads the app's landmarks back into limb angles. */
function fromApp(frame, front) {
  const P = frame.points, down = (a, b) => deg(Math.atan2(P[b][0] - P[a][0], P[b][1] - P[a][1]));
  const side = (s, m) => {
    const j = I[s], g = (a, b) => m * down(j[a], j[b]);
    return { arm: g('sh', 'el'), forearm: g('el', 'wr'), thigh: g('hip', 'kn'), shin: g('kn', 'an'), foot: front ? 0 : g('an', 'toe') - 81 };
  };
  const mid = (a, b) => [(P[a][0] + P[b][0]) / 2, (P[a][1] + P[b][1]) / 2];
  const h = mid(23, 24), s = mid(11, 12), n = P[0];
  const up = (a, b) => deg(Math.atan2(b[0] - a[0], a[1] - b[1]));
  return { front, trunk: up(h, s), head: up(s, n), L: side('L', front ? 1 : 1), R: side('R', front ? -1 : 1) };
}

export class Studio {
  constructor(size) {
    this.size = size;
    const r = this.renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, preserveDrawingBuffer: true });
    r.setPixelRatio(1); r.setSize(size * 2, size * 2); r.setClearColor(0, 0);
    r.shadowMap.enabled = true; r.shadowMap.type = THREE.VSMShadowMap;
    r.toneMapping = THREE.NoToneMapping;
    const s = this.scene = new THREE.Scene();
    s.add(new THREE.HemisphereLight(0xffffff, 0xdfe6e1, 2.5));
    this.key = new THREE.DirectionalLight(0xfff4e6, 1.9); s.add(this.key, this.key.target);
    this.key.castShadow = true; this.key.shadow.mapSize.set(1024, 1024); this.key.shadow.radius = 14; this.key.shadow.blurSamples = 25; this.key.shadow.bias = -0.0008; this.key.shadow.normalBias = 1.2;
    Object.assign(this.key.shadow.camera, { left: -130, right: 130, top: 130, bottom: -130, near: 10, far: 700 });
    this.floor = new THREE.Mesh(new THREE.PlaneGeometry(800, 800), new THREE.ShadowMaterial({ opacity: 0.2 }));
    this.floor.rotation.x = -Math.PI / 2; this.floor.receiveShadow = true; s.add(this.floor);
    this.camera = new THREE.PerspectiveCamera(16, 1, 10, 3000);
    this.props = new THREE.Group(); s.add(this.props);
  }
  set(scene) {
    this.props.clear(); scene.props?.(this.props, props);
    const look = new THREE.Vector3(...scene.look), far = scene.height / 2 / Math.tan(rad(8));
    const y = rad(scene.yaw), pitch = rad(scene.pitch ?? 6);
    const flat = scene.back ? new THREE.Vector3(Math.sin(y), 0, -Math.cos(y)) : scene.front ? new THREE.Vector3(Math.sin(y), 0, Math.cos(y)) : new THREE.Vector3(-Math.cos(y), 0, Math.sin(y));
    this.camera.position.copy(look).addScaledVector(flat, far * Math.cos(pitch)).add(new THREE.Vector3(0, far * Math.sin(pitch), 0));
    this.camera.lookAt(look);
    const side = new THREE.Vector3().crossVectors(Y, flat);
    this.key.target.position.copy(look);
    this.key.position.copy(look).addScaledVector(flat, 120).addScaledVector(side, -70).add(new THREE.Vector3(0, 420, 0));
  }
  shot() {
    this.renderer.render(this.scene, this.camera);
    const c = document.createElement('canvas'); c.width = c.height = this.size;
    const g = c.getContext('2d'); g.imageSmoothingQuality = 'high'; g.drawImage(this.renderer.domElement, 0, 0, this.size, this.size);
    return c;
  }
}
export { fromApp, rad, deg, quat, X, Y, Z, THREE };

const paint = (color, extra) => new THREE.MeshStandardMaterial({ color, roughness: 0.9, ...extra });
const block = (group, color, [w, h, d], [x, y, z], round = 1.2, extra) => {
  const m = new THREE.Mesh(new RoundedBoxGeometry(w, h, d, 4, Math.min(round, w / 2.01, h / 2.01, d / 2.01)), paint(color, extra));
  m.position.set(x, y, z); m.castShadow = m.receiveShadow = true; group.add(m); return m;
};
const WOOD = 0xc9a27a, SAGE = 0x5f9c86, PALE = 0xe9efec;
/** The things he sits on, lies on, holds or leans against. Sizes in centimetres. */
export const props = {
  mat: (g, z = 0, length = 200, width = 72, x = 0) => block(g, SAGE, [width, 2, length], [x, 1, z], 0.9),
  /** The back of the chair is [turn] degrees round from behind the sitter. */
  chair(g, seat, x = 0, z = 0, turn = 0, depth = 44) {
    const c = new THREE.Group(); c.position.set(x, 0, z); c.rotation.y = rad(turn); g.add(c);
    block(c, SAGE, [46, 5, depth], [0, seat - 2.5, 0], 2.2);
    for (const a of [-1, 1]) {
      block(c, WOOD, [3.6, seat - 4, 3.6], [a * 20, (seat - 4) / 2, depth / 2 - 3]);
      block(c, WOOD, [3.6, seat + 46, 3.6], [a * 20, (seat + 46) / 2, -depth / 2]);
    }
    block(c, WOOD, [43, 12, 2.6], [0, seat + 38, -depth / 2]); block(c, WOOD, [43, 7, 2.6], [0, seat + 20, -depth / 2]);
  },
  wall: (g, z, width = 170, height = 205) => { const w = block(g, PALE, [width, height, 5], [0, height / 2, z + 2.5], 0.5); w.castShadow = false; },
  step: (g, height, z, depth = 42) => block(g, WOOD, [64, height, depth], [0, height / 2, z], 1.5),
  pillow: (g, x, y, z, w = 40, d = 28, h = 8) => block(g, 0xf4f1ea, [w, h, d], [x, y, z], h / 2.1),
  roll: (g, x, z, r = 6, w = 50) => { const m = new THREE.Mesh(new THREE.CylinderGeometry(r, r, w, 28), paint(0xf4f1ea)); m.rotation.z = Math.PI / 2; m.position.set(x, 2 + r, z); m.castShadow = m.receiveShadow = true; g.add(m); },
  rod(g, a, b, r, color) {
    const A = new THREE.Vector3(...a), B = new THREE.Vector3(...b), m = new THREE.Mesh(new THREE.CylinderGeometry(r, r, A.distanceTo(B), 14), paint(color));
    m.position.copy(A).lerp(B, 0.5); m.quaternion.setFromUnitVectors(Y, B.sub(A).normalize()); m.castShadow = true; g.add(m); return m;
  },
};
