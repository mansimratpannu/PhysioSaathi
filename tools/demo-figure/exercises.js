import { fromApp, rad, deg, quat, X, Y, Z, THREE } from './core.js';

const FEET = /Foot|Toe/, SEAT = /Pelvis|Thigh/, ALL = /./, HAND = s => new RegExp(`_${s}_(Hand|Finger)`), FOOT = s => new RegExp(`_${s}_(Foot|Toe)`);
const lerp = (a, b, t) => a + (b - a) * t, bump = t => Math.sin(Math.PI * t);
const both = p => ({ L: { ...p }, R: { ...p } });
const bone = (s, n) => `Bip01_${s}_${n}`;
const ANKLE = 10.2, HANG = { arm: 3, forearm: 9, hand: 12 };
/** How far apart two joints are when the one between them is at [angle]. */
const span = (a, b, angle) => Math.sqrt(a * a + b * b - 2 * a * b * Math.cos(rad(angle)));
const armLength = f => [f.at('Bip01_R_UpperArm').distanceTo(f.at('Bip01_R_Forearm')), f.at('Bip01_R_Forearm').distanceTo(f.at('Bip01_R_Hand'))];

/** The angles the app itself measures, read from its own pose. */
function appAngles(frame, front) {
  const a = fromApp(frame, front);
  return { ...a, knee: 180 - Math.abs(a.L.thigh - a.L.shin), elbow: 180 - Math.abs(a.L.arm - a.L.forearm), ankle: 99 - a.L.foot + a.L.shin };
}
const see = {
  knee: (f, s = 'R') => f.seenAngle(bone(s, 'Thigh'), bone(s, 'Calf'), bone(s, 'Foot'), false),
  elbow: (f, s = 'R') => f.seenAngle(bone(s, 'UpperArm'), bone(s, 'Forearm'), bone(s, 'Hand'), false),
  fromDown: (f, a, b, front) => { const p = f.at(a), q = f.at(b); return deg(Math.atan2(front ? Math.abs(q.x - p.x) : q.z - p.z, p.y - q.y)); },
  hip: f => f.seenAngle(bone('R', 'UpperArm'), bone('R', 'Thigh'), bone('R', 'Calf'), false),
};
const stand = (f, p, z = 0) => { f.place(0, 0, 0); f.pose(p); f.move(0, -f.lowest(FEET), 0); if (z != null) f.put('Bip01_R_Foot', null, z); };
/** Hands resting on the thighs, palms down. */
const handsOnThighs = (f, far = 27) => { for (const s of ['L', 'R']) {
  const out = s === 'L' ? 1 : -1, h = f.at(bone(s, 'Thigh')), k = f.at(bone(s, 'Calf')), t = h.clone().lerp(k, far / 40);
  const up = new THREE.Vector3(0, k.z - h.z, h.y - k.y).normalize();
  f.reach(s, 'arm', [t.x + out * 1, t.y + up.y * 10.5, t.z + up.z * 10.5], [out * 0.35, 0, -1], { lower: -45 });
  const a = deg(Math.atan2(k.z - h.z, h.y - k.y));
  f.turn(s, 'Hand', quat(X, -a - 4).multiply(quat(Y, out * -80))); f.apply();
} };
/** One hand on the back of a chair beside him. */
const hold = (f, s, target, roll = -80) => { const out = s === 'L' ? 1 : -1;
  f.reach(s, 'arm', target, [out * 0.5, -0.3, -1], { lower: roll / 2 }); f.turn(s, 'Hand', quat(X, -72).multiply(quat(Y, out * roll))); f.curl(s, 0.25); f.apply(); };
const CHAIR = 45, TOP = CHAIR + 44;

/** Each one poses him for the app's frame at [t] (0 = resting, 1 = at the target) and says what was measured. */
export const EXERCISES = {
  mini_squat: { scene: { yaw: 24, look: [0, 88, 6], height: 200 }, pose(f, frame) {
    const p = appAngles(frame, false); p.head = p.trunk * 0.35;
    for (const s of ['L', 'R']) Object.assign(p[s], { foot: 0, armSplay: 5, forearm: p[s].arm + 14, hand: p[s].arm + 14 });
    stand(f, p); return [p.knee, see.knee(f)];
  } },
  seated_knee_extension: { scene: { yaw: 24, look: [0, 66, 18], height: 182, props: (g, k) => k.chair(g, 39, 0, 0) }, pose(f, frame) {
    const a = appAngles(frame, false), p = { trunk: 0, head: 0, ...both({ thigh: 90, shin: 0, foot: 0 }) };
    p.R.shin = p.R.thigh - (180 - a.knee); p.R.foot = Math.max(0, p.R.shin) * 0.95;
    f.place(0, 0, 0); f.pose(p); f.move(0, -f.lowest(FOOT('L')), 0); f.put('Bip01_Pelvis', null, 0); handsOnThighs(f);
    return [a.knee, see.knee(f)];
  } },
  shoulder_abduction: { scene: { front: true, yaw: 0, look: [12, 88, 0], height: 200 }, pose(f, frame) {
    const a = appAngles(frame, true);
    stand(f, { front: true, trunk: 0, L: { thigh: 2, shin: 1, arm: a.L.arm, forearm: a.L.forearm, hand: a.L.forearm + 14 }, R: { thigh: 2, shin: 1, arm: 9, forearm: 6, hand: 4 } });
    return [a.L.arm, see.fromDown(f, 'Bip01_L_UpperArm', 'Bip01_L_Forearm', true)];
  } },
  hip_abduction: { scene: { front: true, yaw: 0, look: [-6, 90, 0], height: 212, props: (g, k) => k.chair(g, CHAIR, -57, 8, -90) }, pose(f, frame, t) {
    const end = 27; const go = lerp(3, end, t);
    stand(f, { front: true, trunk: 0, L: { thigh: go, shin: go, arm: 14, forearm: 9, hand: 8 }, R: { thigh: 1, shin: 1 } });
    f.put('Bip01_R_Foot', null, null, -9); hold(f, 'R', [-35, TOP + 6, 10]);
    return [t === 1 ? appAngles(frame, true).L.thigh : null, see.fromDown(f, 'Bip01_L_Thigh', 'Bip01_L_Calf', true)];
  } },
  heel_slide: { scene: { yaw: 24, look: [0, 40, 22], height: 214, props: (g, k) => k.mat(g, 20) }, pose(f, frame) {
    const a = appAngles(frame, false); longSit(f, { R: a.knee, L: 174 }, { R: 84 - (174 - a.knee) * 0.72, L: 84 }); return [a.knee, see.knee(f)];
  } },
  sit_to_stand: { scene: { yaw: 24, look: [0, 90, -14], height: 212, props: (g, k) => k.chair(g, 45.5, 0, -40) }, pose(f, frame, t) {
    const a = appAngles(frame, false), bend = 180 - a.knee, shin = -13 * bump(Math.min(1, t * 1.15)) * (1 - t * 0.4) - 3 * (1 - t);
    const trunk = 6 * (1 - t) + 36 * bump(t) ** 0.9 + 2;
    stand(f, { trunk, head: trunk * 0.3, ...both({ thigh: bend + shin, shin, foot: 0 }) }); handsOnThighs(f, 27);
    return [a.knee, see.knee(f)];
  } },
  ankle_pump: { scene: { yaw: 24, look: [0, 40, 22], height: 214, props: (g, k) => { k.mat(g, 20); k.roll(g, 0, 62, 5.5, 52); } }, pose(f, frame, t) {
    const a = appAngles(frame, false), foot = 186 - a.ankle - 26 * (1 - t); longSit(f, { R: 172, L: 172 }, { R: foot, L: 76 }, 11);
    return [null, null];
  } },
  calf_raise: { scene: { yaw: 24, look: [0, 92, 26], height: 214, props: (g, k) => k.chair(g, CHAIR, 0, 66, 0) }, pose(f, frame) {
    const a = appAngles(frame, false), lift = Math.max(0, a.ankle - 100);
    f.place(0, 0, 0); f.pose({ trunk: 2, head: 0, ...both({ thigh: 0, shin: -2, foot: -lift, toe: 0 }) });
    f.move(0, -f.lowest(FEET), 0); f.put('Bip01_R_Toe0', null, 13); for (const s of ['L', 'R']) hold(f, s, [s === 'L' ? 14 : -14, TOP + 6, 37]);
    return [null, null];
  } },
  shoulder_flexion: { scene: { yaw: 24, look: [0, 88, 14], height: 200 }, pose(f, frame) {
    const a = appAngles(frame, false);
    stand(f, { trunk: 0, L: { ...HANG, thigh: 2, shin: 1 }, R: { arm: a.R.arm, forearm: a.R.arm + 4, hand: a.R.arm + 5, armSplay: 4, thigh: 2, shin: 1 } });
    return [a.R.arm, see.fromDown(f, 'Bip01_R_UpperArm', 'Bip01_R_Forearm', false)];
  } },
  neck_side_bend: { scene: { front: true, yaw: 0, look: [0, 140, 0], height: 100, fade: true }, pose(f, frame, t) {
    const bend = 27 * t; stand(f, { front: true, trunk: 0, head: bend, ...both({ thigh: 2, shin: 1, arm: 8, forearm: 6, hand: 5 }) });
    return [null, bend];
  } },
  straight_leg_raise: { scene: { yaw: 20, pitch: 9, look: [0, 34, 0], height: 240, props: (g, k) => { k.mat(g, 0, 210); k.pillow(g, 0, 5.5, -76); } }, pose(f, frame, t) {
    const target = Math.abs(fromApp(frame, false).L.thigh) - 90;
    let flat = 0; const p = supine(); const up = () => (p.R.thigh = p.R.shin = 90 + lerp(flat, Math.max(target, flat), t), p.R.foot = p.R.shin - 6);
    for (let n = 0; n < 5; n++) { p.R.thigh = p.R.shin = 90 + flat; p.R.foot = p.R.shin - 6; lie(f, p); flat -= deg((f.lowest(FOOT('R')) - 2) / 80); }
    up(); lie(f, p); bentLeg(f, 'L', 62);
    return [t === 1 ? target : null, see.fromDown(f, 'Bip01_R_Thigh', 'Bip01_R_Calf', false) - 90];
  } },
  prone_knee_bend: { scene: { yaw: 20, pitch: 10, look: [0, 30, 0], height: 242, props: (g, k) => k.mat(g, 0, 214) }, pose(f, frame, t) {
    const end = appAngles(frame, false).knee, a = t === 1 ? end : lerp(177, 98.4, t), bend = 180 - a;
    let flat = -88; const p = { trunk: 90, head: 74, ...both({ arm: 90, thigh: 0, shin: 0, foot: 0 }) };
    for (let n = 0; n < 5; n++) {
      for (const q of ['L', 'R']) Object.assign(p[q], { thigh: flat, shin: flat, foot: flat - 52 });
      p.R.shin = flat - bend; p.R.foot = p.R.shin - lerp(52, 10, Math.min(1, bend / 70));
      f.place(0, 0, 0); f.pose(p); f.move(0, 1.2 - f.lowest(/Pelvis|Spine/), 0); f.put('Bip01_Pelvis', null, -4);
      flat += deg((f.lowest(FOOT('L')) - 2) / 95);
    }
    const head = f.at('Bip01_Head');
    for (const q of ['L', 'R']) { const out = q === 'L' ? 1 : -1; f.reach(q, 'arm', [out * 11, 5.5, head.z + 11], [out, -0.35, 0.1], { lower: 30 });
      f.aim(q, 'Hand', new THREE.Vector3(-out, -0.05, 0.25), 90); f.apply(); }
    return [t === 1 ? end : null, see.knee(f)];
  } },
  step_up: { scene: { yaw: 24, look: [0, 98, -2], height: 236, props: (g, k) => k.step(g, STEP, 12) }, pose(f, frame, t) {
    const a = appAngles(frame, false), d = span(f.segment.thigh, f.segment.shin, a.knee), back = lerp(30, 3, t);
    const hipY = STEP + ANKLE + Math.sqrt(d * d - back * back), trunk = lerp(16, 2, t) + 8 * bump(t);
    f.place(0, 0, 0); f.pose({ trunk, head: trunk * 0.3, L: { ...HANG, arm: lerp(24, 4, t), forearm: lerp(50, 14, t) }, R: { ...HANG, arm: lerp(-14, 3, t), forearm: lerp(8, 10, t) } });
    f.put('Bip01_R_Thigh', hipY, -back);
    const x = f.at('Bip01_R_Thigh').x, off = Math.max(0, (t - 0.25) / 0.75), e = off * off * (3 - 2 * off);
    const floorZ = -36, ly = lerp(ANKLE + 5, STEP + ANKLE, e) + 9 * bump(e), lz = lerp(floorZ, 0, e);
    f.reach('R', 'leg', [x - 1, STEP + ANKLE, 0], [0, 0, 1]); f.reach('L', 'leg', [-x + 1, ly, lz], [0, 0, 1]);
    f.turn('L', 'Foot', quat(X, lerp(22, 0, e) + 18 * bump(e))); f.apply();
    return [a.knee, see.knee(f)];
  } },
  wall_push_up: { scene: { yaw: -14, look: [0, 96, 26], height: 226, props: (g, k) => k.wall(g, WALL, 130, 196) }, pose(f, frame) {
    const a = appAngles(frame, false), d = span(...armLength(f), a.elbow), wrist = [WALL - 5.5, 127];
    let lo = 0, hi = 35;
    const at = lean => { f.place(0, 0, 0); f.pose({ trunk: lean, head: lean * 0.7, ...both({ thigh: -lean, shin: -lean, foot: 0 }) }); f.move(0, -f.lowest(FEET), 0); f.put('Bip01_R_Foot', null, 0); return f.at('Bip01_R_UpperArm'); };
    for (let n = 0; n < 16; n++) { const m = (lo + hi) / 2, s = at(m); if (Math.hypot(wrist[0] - s.z, wrist[1] - s.y) > d) lo = m; else hi = m; }
    at(lo);
    for (const s of ['L', 'R']) { const out = s === 'L' ? 1 : -1; f.reach(s, 'arm', [out * 21, wrist[1], wrist[0]], [0, -1, -0.3], { lower: -45 });
      f.turn(s, 'Hand', quat(X, -176).multiply(quat(Y, out * -90))); f.apply(); }
    return [a.elbow, see.elbow(f)];
  } },
  marching_high_knees: { scene: { yaw: 24, look: [0, 88, 6], height: 200 }, pose(f, frame, t) {
    const a = appAngles(frame, false), go = Math.max(0, a.L.thigh);
    stand(f, { trunk: 0, L: { thigh: 0, shin: 0, arm: lerp(4, 38, t), forearm: lerp(20, 104, t) }, R: { thigh: go, shin: -2 * t, foot: -8 * t, arm: lerp(4, -26, t), forearm: lerp(20, 58, t) } }, null);
    f.put('Bip01_L_Foot', null, 0); return [a.L.thigh, see.fromDown(f, 'Bip01_R_Thigh', 'Bip01_R_Calf', false)];
  } },
  glute_bridge: { scene: { yaw: 20, pitch: 8, look: [0, 34, 0], height: 206, props: (g, k) => { k.mat(g, 0, 190); k.pillow(g, 0, 4.5, -66, 40, 26, 6); } }, pose(f, frame) {
    const a = fromApp(frame, false), hip = 180 - Math.abs(a.trunk + a.L.thigh);
    const at = (tilt, z) => { const p = supine(); p.trunk = -90 - tilt; p.head = -86; f.place(0, 0, 0); f.pose(p); f.put('Bip01_Neck', NECK, -44); 
      for (const s of ['L', 'R']) f.reach(s, 'leg', [s === 'L' ? 11 : -11, ANKLE + 2, z], [0, 1, 0]);
      for (const s of ['L', 'R']) { f.turn(s, 'Foot', quat(X, 0)); const h = f.at(bone(s, 'UpperArm')); f.reach(s, 'arm', [s === 'L' ? 36 : -36, 5, h.z + 53], [s === 'L' ? 1 : -1, 0, 0], { lower: -45 }); }
      return see.hip(f); };
    if (!this.foot) { const q = supine(); f.place(0, 0, 0); f.pose(q); f.move(0, 2.5 - f.lowest(/Pelvis|Spine/), 0); this.neck = f.at('Bip01_Neck').y; }
    const NECK = this.neck;
    if (!this.foot) { let lo = 20, hi = 75; for (let n = 0; n < 16; n++) { const m = (lo + hi) / 2; if (at(0, m) < REST_HIP) lo = m; else hi = m; } this.foot = lo; }
    let lo = 0, hi = 45; for (let n = 0; n < 14; n++) { const m = (lo + hi) / 2; if (at(m, this.foot) < hip) lo = m; else hi = m; }
    const seen = at(lo, this.foot); return [hip, seen];
  } },
  tandem_balance: { scene: { front: true, yaw: 38, look: [0, 88, 6], height: 200 }, pose(f, frame, t) {
    f.place(0, 0, 0); f.pose({ front: true, trunk: 0, ...both({ arm: lerp(14, 46, t), forearm: lerp(12, 50, t), hand: lerp(10, 62, t) }) });
    f.put('Bip01_Pelvis', 88.2, lerp(0, 14, t), lerp(9, 0, t));
    f.reach('R', 'leg', [0, ANKLE, 0], [0, 0, 1]); f.reach('L', 'leg', [lerp(18, 0, t), ANKLE + 7 * bump(t), lerp(0, 29, t)], [0, 0, 1]);
    f.turn('R', 'Foot', quat(Y, 13)); f.turn('L', 'Foot', quat(Y, -13)); f.apply(); f.move(0, -f.lowest(FOOT('R')), 0);
    return [null, Math.abs(f.at('Bip01_L_Foot').x - f.at('Bip01_R_Foot').x) / 42 * 100];
  } },
  resistance_band_row: { scene: { yaw: 24, look: [0, 92, 44], height: 226, props: (g, k) => { k.rod(g, [0, 0, 118], [0, 178, 118], 3, 0x9aa8a3); k.rod(g, [0, 0, 118], [0, 2.5, 118], 17, 0x9aa8a3); } }, pose(f, frame, t, g, k) {
    const a = appAngles(frame, false), level = { hand: 90, handRoll: -35, forearmRoll: -15, curl: 0.92, armSplay: 6, forearmSplay: 0, handSplay: 0 };
    stand(f, { trunk: 0, ...both({ thigh: 8, shin: -6, foot: 0, arm: a.L.arm, forearm: 90, ...level }) });
    for (const s of ['L', 'R']) { const h = f.at(bone(s, 'Finger2')); k.rod(g, [h.x, h.y - 1, h.z - 3], [0, 118, 115], 0.9, 0xe0a030); }
    return [a.elbow, see.elbow(f)];
  } },
  side_lying_leg_raise: { scene: { front: true, yaw: 0, pitch: 15, look: [2, 36, 0], height: 244, props: (g, k) => { k.mat(g, 0, 84, 216); k.pillow(g, -64, 7.5, 2, 30, 42, 11); } }, pose(f, frame, t) {
    const target = 38, go = lerp(0, target, t);
    f.place(0, 0, 0);
    f.pose({ front: true, trunk: 0, head: 4, whole: quat(Z, 90), L: { thigh: go, shin: go, arm: 7, forearm: 3 }, R: { thigh: -3, shin: -3, arm: 60, forearm: 60 } });
    f.move(0, 1.2 - f.lowest(/Pelvis|Spine|R_Thigh|R_Calf/), 0); f.put('Bip01_Pelvis', null, 0, 8);
    const low = f.at('Bip01_R_UpperArm'), high = f.at('Bip01_L_UpperArm');
    f.reach('R', 'arm', [low.x - 14, 5, 38], [1, 0.1, 0.6], { lower: 0 }); f.aim('R', 'Hand', new THREE.Vector3(-1, -0.06, 0.5), 0);
    f.reach('L', 'arm', [high.x + 26, 7, 30], [0.6, 0.5, 1], { lower: 0 }); f.aim('L', 'Hand', new THREE.Vector3(-0.5, -0.12, 0.9), 0); f.apply();
    const h = f.at('Bip01_L_Thigh'), k2 = f.at('Bip01_L_Calf');
    return [t === 1 ? target : null, deg(Math.atan2(k2.y - h.y, k2.x - h.x))];
  } },
  wall_arm_slides: { scene: { back: true, yaw: 26, look: [0, 106, 6], height: 246, props: (g, k) => k.wall(g, 17, 170, 222) }, pose(f, frame) {
    const a = appAngles(frame, true), go = a.L.arm, t = (go - 52) / 81;
    f.place(0, 0, 0); f.pose({ front: true, trunk: 0, ...both({ thigh: 2, shin: 1 }) }); f.move(0, -f.lowest(FEET), 0);
    for (const s of ['L', 'R']) { const out = s === 'L' ? 1 : -1, fore = rad(lerp(166, 171, t)), up = rad(go);
      f.aim(s, 'UpperArm', new THREE.Vector3(out * Math.sin(up), -Math.cos(up), 0.22), 25); f.aim(s, 'Forearm', new THREE.Vector3(out * Math.sin(fore), -Math.cos(fore), 0.24), 60);
      f.turn(s, 'Hand', quat(Z, out * 174).multiply(quat(Y, out * 90))); }
    f.apply();
    return [go, see.fromDown(f, 'Bip01_L_UpperArm', 'Bip01_L_Forearm', true)];
  } },
  standing_knee_lifts: { scene: { yaw: 24, look: [0, 88, 10], height: 200, props: (g, k) => k.chair(g, CHAIR, 58, 14, 90) }, pose(f, frame, t) {
    const a = appAngles(frame, false), go = Math.max(0, a.L.thigh);
    stand(f, { trunk: 0, L: { thigh: 0, shin: 0 }, R: { ...HANG, thigh: go, shin: -2 * t, foot: -6 * t } }, null);
    f.put('Bip01_L_Foot', null, 0); hold(f, 'L', [36, TOP + 6, 14]); return [a.L.thigh, see.fromDown(f, 'Bip01_R_Thigh', 'Bip01_R_Calf', false)];
  } },
  single_leg_balance: { scene: { front: true, yaw: 32, look: [0, 88, 4], height: 200 }, pose(f, frame, t) {
    f.place(0, 0, 0); f.pose({ front: true, trunk: 0, ...both({ arm: lerp(12, 42, t), forearm: lerp(9, 46, t), hand: lerp(8, 58, t) }) });
    f.put('Bip01_Pelvis', 89.2, 0, lerp(0, -5, t)); const th = rad(64 * t), sh = rad(-20 * t), h = f.at('Bip01_L_Thigh'), { thigh, shin } = f.segment;
    f.reach('R', 'leg', [-9.5, ANKLE, 0], [0, 0, 1]);
    f.reach('L', 'leg', [lerp(9.5, 7, t), h.y - thigh * Math.cos(th) - shin * Math.cos(sh), thigh * Math.sin(th) + shin * Math.sin(sh)], [0, 0, 1]);
    f.turn('L', 'Foot', quat(X, 20 * t)); f.apply(); f.move(0, -f.lowest(FOOT('R')), 0);
    return [null, (f.at('Bip01_L_Foot').y - f.at('Bip01_R_Foot').y) / shin * 100];
  } },
  mini_lunge: { scene: { yaw: 24, look: [0, 90, 0], height: 208, props: (g, k) => k.chair(g, CHAIR, 58, 6, 90) }, pose(f, frame) {
    const a = appAngles(frame, false), d = span(f.segment.thigh, f.segment.shin, a.knee), fwd = 25, y = Math.sqrt(d * d - fwd * fwd) + ANKLE;
    f.place(0, 0, 0); f.pose({ trunk: 4, head: 0, L: { ...HANG }, R: { ...HANG } }); f.put('Bip01_R_Thigh', y, 0);
    const x = f.at('Bip01_L_Thigh').x; f.reach('R', 'leg', [-x, ANKLE, fwd], [0, 0, 1]);
    const drop = (83 - y) / 14, lift = lerp(28, 46, Math.max(0, Math.min(1, drop)));
    // The back foot stays on its toes: the ankle goes round the ball of the foot.
    const r = 16.8, base = 36.7, ball = -31, ang = rad(base + lift);
    f.reach('L', 'leg', [x, 0.8 + r * Math.sin(ang), ball - r * Math.cos(ang)], [0, 0, 1]);
    f.turn('L', 'Foot', quat(X, lift)); f.want.Bip01_L_Toe0 = f.bind.Bip01_L_Toe0.clone(); f.apply(); hold(f, 'L', [36, TOP + 6, 8]);
    return [a.knee, see.knee(f)];
  } },
  chair_dips: { scene: { yaw: 24, look: [0, 64, 8], height: 184, props: (g, k) => k.chair(g, CHAIR, 0, -26, 0, 46) }, pose(f, frame) {
    const a = appAngles(frame, false), d = span(...armLength(f), a.elbow), wristY = CHAIR + 5, wristZ = -7, shZ = 5;
    f.place(0, 0, 0); f.pose({ trunk: -4, head: 2, ...both({}) }); f.put('Bip01_R_UpperArm', wristY + Math.sqrt(d * d - (shZ - wristZ) ** 2), shZ);
    for (const s of ['L', 'R']) { const out = s === 'L' ? 1 : -1; f.reach(s, 'leg', [out * 11, ANKLE, 56], [0, 1, 0.4]);
      f.reach(s, 'arm', [out * 21, wristY, wristZ], [0, 0, -1], { lower: -45 }); f.turn(s, 'Hand', quat(X, -84).multiply(quat(Y, out * -90))); f.curl(s, 0.2); f.apply(); }
    return [a.elbow, see.elbow(f)];
  } },
  hip_hinge: { scene: { yaw: 24, look: [0, 88, 4], height: 200 }, pose(f, frame, t) {
    const a = appAngles(frame, false);
    stand(f, { trunk: a.trunk, head: a.trunk * 0.72, ...both({ thigh: lerp(3, 19, t), shin: lerp(-2, 2, t), foot: 0, arm: lerp(3, 10, t), forearm: lerp(9, 14, t), hand: lerp(12, 14, t) }) });
    const h = f.at('Bip01_Pelvis'), n = f.at('Bip01_Neck'); return [a.trunk, deg(Math.atan2(n.z - h.z, n.y - h.y))];
  } },
  plank_hold: { scene: { yaw: 20, pitch: 8, look: [0, 34, 0], height: 242, props: (g, k) => k.mat(g, 0, 214) }, pose(f, frame) {
    const a = fromApp(frame, false), bend = 180 - (180 - Math.abs(a.trunk + a.L.thigh)); let slope = 82;
    for (let n = 0; n < 10; n++) {
      const trunk = slope + 0.62 * bend, thigh = -slope + 0.38 * bend;
      f.place(0, 0, 0); f.pose({ trunk, head: 80, ...both({ arm: 2, forearm: 90, hand: 90, armSplay: 3, forearmSplay: -8, handSplay: -8, forearmRoll: -45, handRoll: -85, curl: 0.3, thigh, shin: thigh, foot: thigh + 8, toe: 0 }) });
      f.move(0, 2 - f.lowest(/Forearm/), 0); slope += deg((f.lowest(FEET) - 2) / 135) * -1;
    }
    f.put('Bip01_R_Forearm', null, 52); return [180 - bend, see.hip(f)];
  } },
  step_jack: { scene: { front: true, yaw: 0, look: [0, 104, 0], height: 262 }, pose: (f, frame, t) => jack(f, frame, t, false) },
  step_jack_right: { of: 'step_jack', scene: { front: true, yaw: 0, look: [0, 104, 0], height: 262 }, pose: (f, frame, t) => jack(f, frame, t, false, true) },
  jumping_jack: { scene: { front: true, yaw: 0, look: [0, 104, 0], height: 262 }, pose: (f, frame, t) => jack(f, frame, t, true) },
};
const STEP = 20, WALL = 70, REST_HIP = 126;

function supine() {
  return { trunk: -90, head: -80, ...both({ thigh: 90, shin: 90, foot: 84, arm: 87, forearm: 90, hand: 92, armSplay: 14, forearmSplay: 10, handSplay: 4, forearmRoll: -45, handRoll: -85 }) };
}
function lie(f, p) { f.place(0, 0, 0); f.pose(p); f.move(0, 1.4 - f.lowest(/Pelvis|Spine/), 0); f.put('Bip01_Pelvis', null, 0); }
function bentLeg(f, s, z) { const h = f.at(bone(s, 'Thigh')); f.reach(s, 'leg', [h.x, ANKLE + 2, h.z + z], [0, 1, 0]); f.turn(s, 'Foot', quat(X, 0)); f.apply(); }

/** Sitting up on the mat with the legs out in front and the hands behind. */
function longSit(f, knee, foot, heel = 0) {
  const { thigh: a, shin: b } = f.segment, raise = { L: 0, R: 0 }, back = { arm: -16, forearm: -10, hand: -90, handRoll: 90, forearmRoll: 0, armSplay: 10, forearmSplay: 6, handSplay: 0 };
  const p = { trunk: -14, head: 4, L: {}, R: {} };
  for (let n = 0; n < 9; n++) {
    for (const s of ['L', 'R']) {
      const d = span(a, b, knee[s]), up = deg(Math.acos((a * a + d * d - b * b) / (2 * a * d))), thigh = 90 + up + raise[s];
      p[s] = { ...back, thigh, shin: thigh - (180 - knee[s]), foot: foot[s], legSplay: 3, reach: d };
    }
    f.place(0, 0, 0); f.pose(p); f.move(0, 1 - f.lowest(SEAT), 0);
    const gap = f.lowest(HAND('R')) - 2; back.arm = Math.max(-60, Math.min(-6, back.arm + gap)); back.forearm = back.arm + 6;
    for (const s of ['L', 'R']) raise[s] -= deg(((heel ? f.at(bone(s, 'Foot')).y - ANKLE + 3 : f.lowest(FOOT(s))) - 2 - heel) / p[s].reach);
  }
}

/** Arms up and feet apart. [jumps]: both feet leave the floor; otherwise one steps out and he moves over it. */
function jack(f, frame, t, jumps, right) {
  const a = appAngles(frame, true), arm = a.L.arm, apart = lerp(20, jumps ? 70 : 66, t), y = Math.sqrt(79 ** 2 - ((apart - 17.6) / 2) ** 2) + ANKLE - 0.6;
  const roll = 80 * Math.max(0, Math.min(1, (arm - 50) / 60)), soft = jumps ? 1.6 : 0;
  f.place(0, 0, 0); f.pose({ front: true, trunk: 0, ...both({ arm, forearm: arm + 4 + 8 * t, hand: arm + 6 + 8 * t, armRoll: roll * 0.4, forearmRoll: roll * 0.7, handRoll: roll }) });
  const middle = jumps ? 0 : (apart - 20) / 2 * (right ? -1 : 1), jump = frame.jump * 250;
  f.put('Bip01_Pelvis', y - soft + jump, 0, middle);
  const lift = jumps ? 0 : 5 * bump(t);
  for (const s of ['L', 'R']) { const out = s === 'L' ? 1 : -1, moves = (s === 'R') === !!right;
    f.reach(s, 'leg', [middle + out * apart / 2, ANKLE + jump + (moves ? lift : 0), 0], [out * 0.25, 0, 1]);
    f.turn(s, 'Foot', quat(X, jumps ? 22 * bump(t) : 0)); }
  f.apply(); const low = f.lowest(FEET); f.move(0, (jumps ? jump : 0) - low, 0);
  return [arm, see.fromDown(f, 'Bip01_L_UpperArm', 'Bip01_L_Forearm', true)];
}
