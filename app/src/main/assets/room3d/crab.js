// The pet of the room: Jumper, the crab robot of KingKong Robotics (see crab-model.js), with its real joints.
// It keeps its feet where they stand until the body has moved on, so it can sway, bow and dance on the spot, and it walks sideways.
import * as THREE from "three";
import { BONES, COLORS, INDEX, VERTS } from "./crab-model.js";

const { PI, sin, cos, max, min, abs, hypot, atan2, acos, sqrt, floor, random } = Math;
const step = (a, b, x) => { const t = min(1, max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
const pulse = (x, a, b, s) => step(a, a + s, x) * (1 - step(b - s, b, x));
const mix = (a, b, k) => a.map((v, i) => v + (b[i] - v) * k);
const near = (a) => atan2(sin(a), cos(a));
export const SIZE = 1.45; // the robot is a hand high, Muse's room wants a pet that can be seen

// The left claw: shoulder, roll, elbow, wrist. The right one is its mirror image.
const POSE = { rest: [-.57, -1.25, -.74, -1], clap: [-.74, -1.69, -.97, -.97], up: [-.4, -2.99, -1.04, -.34], out: [-.42, -2.16, -.1, -.25], low: [-.95, -.95, -.59, -.19], face: [-1.14, -2.55, .14, -1.64], tuck: [-.22, -1.17, -1.22, -1.19] };
const FEET = [["LM", .012, .2, 0], ["RR", -.125, -.172, 0], ["RM", .012, -.2, 1], ["LR", -.125, .172, 1]]; // the two of a pair step together
const TALL = .104, THIGH = .05, CALF = hypot(.1209, .0062), SLANT = atan2(.0062, .1209);

const bytes = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0)).buffer;
function model(night, shadow) {
  const v = new DataView(bytes(VERTS)), n = v.byteLength / 12, p = new Float32Array(n * 3), q = new Int8Array(n * 4), c = new Float32Array(n * 3), si = new Uint8Array(n * 4), sw = new Uint8Array(n * 4), color = COLORS.map((x) => new THREE.Color(x));
  for (let k = 0; k < n; k++) {
    for (let e = 0; e < 3; e++) { p[k * 3 + e] = v.getInt16(k * 12 + e * 2, true) / 1e5; q[k * 4 + e] = v.getInt8(k * 12 + 6 + e); }
    color[v.getUint8(k * 12 + 9)].toArray(c, k * 3); si[k * 4] = v.getUint8(k * 12 + 10); sw[k * 4] = 255;
  }
  const g = new THREE.BufferGeometry();
  // the file has every part around its own joint
  const at = []; BONES.forEach((b, k) => at.push(b.parent < 0 ? [0, 0, 0] : at[b.parent].map((x, e) => x + b.at[e])));
  for (let k = 0; k < n; k++) for (let e = 0; e < 3; e++) p[k * 3 + e] += at[si[k * 4]][e];
  g.setAttribute("position", new THREE.BufferAttribute(p, 3)); g.setAttribute("normal", new THREE.BufferAttribute(q, 4, true)); g.setAttribute("color", new THREE.BufferAttribute(c, 3));
  g.setAttribute("skinIndex", new THREE.BufferAttribute(si, 4)); g.setAttribute("skinWeight", new THREE.BufferAttribute(sw, 4, true)); g.setIndex(new THREE.BufferAttribute(new Uint16Array(bytes(INDEX)), 1));
  const bones = BONES.map((b) => { const o = new THREE.Bone(); o.position.set(...(b.parent < 0 ? [0, 0, 0] : b.at)); o.name = b.name; return o; });
  BONES.forEach((b, k) => { if (b.parent >= 0) bones[b.parent].add(bones[k]); });
  const mesh = new THREE.SkinnedMesh(g, new THREE.MeshPhongMaterial({ vertexColors: true, shininess: 45, specular: night ? "#4a3a30" : "#4c4c4c" }));
  mesh.frustumCulled = false; mesh.castShadow = shadow; mesh.add(bones[0]); mesh.updateMatrixWorld(true); mesh.bind(new THREE.Skeleton(bones), new THREE.Matrix4());
  return { mesh, bones: Object.fromEntries(bones.map((b) => [b.name, b])) };
}

/** [free] and [route] know the furniture; [puff] lets a z, a note or a heart rise. */
export function makeCrab({ scene, night, shadow, free, route, puff, start }) {
  const { mesh, bones: B } = model(night, shadow), group = new THREE.Group(), body = B.base; group.scale.setScalar(SIZE); group.add(mesh); scene.add(group);
  // the eyes on its screen: two bars, or two arches when it is glad
  const glow = new THREE.MeshBasicMaterial({ color: "#7DFBE0" }), eyes = new THREE.Group(), bars = new THREE.Group(), arches = new THREE.Group(); body.add(eyes); eyes.add(bars, arches);
  eyes.position.set(.0835, 0, .047); eyes.rotation.y = -.56;
  for (const y of [-.021, .021]) {
    const b = new THREE.Mesh(new THREE.CapsuleGeometry(.0036, .009, 3, 8).rotateX(PI / 2).scale(.3, 1, 1), glow); b.position.y = y; bars.add(b);
    const a = new THREE.Mesh(new THREE.TorusGeometry(.0075, .0022, 5, 12, PI).rotateX(PI / 2).rotateZ(PI / 2).scale(.4, 1, 1), glow); a.position.set(0, y, -.003); arches.add(a);
  }
  const cookie = new THREE.Mesh(new THREE.SphereGeometry(.026, 12, 8).scale(1, 1, .5), new THREE.MeshLambertMaterial({ color: "#C77A4A" })); cookie.visible = false; body.add(cookie);

  const pos = new THREE.Vector2(...start), was = pos.clone(), speed = new THREE.Vector2(), quat = new THREE.Quaternion(), tmp = new THREE.Vector3(), euler = new THREE.Euler(0, 0, 0, "ZYX");
  let a = 0, path = [], goal = null, what = "idle", since = 0, seen = "", seenAt = 0, tapped = -99, trick = 0, playAt = -1, puffAt = 0, blinkAt = 2, hello = 0, snap = true, awake = -99, errand = null, errands = 0, apart = false, lastErrand = -1, perch = null, leap = null, ground = 0, tight = 1, gameNow = -1;
  const world = (x, y) => [pos.x + SIZE * (x * cos(a) - y * sin(a)), pos.y + SIZE * (x * sin(a) + y * cos(a))];
  const feet = FEET.map(([leg, x, y, pair]) => ({ leg, x, y, pair, s: y > 0 ? 1 : -1, p: world(x, y), from: [0, 0], to: [0, 0], u: 1 }));
  const springs = {}, soft = (name, goal, dt, w = 11, d = .7) => { const o = springs[name] ??= { x: goal, v: 0 }; if (snap) { o.x = goal; o.v = 0; } for (let l = dt; l > 1e-5; l -= 1 / 60) { const h = min(l, 1 / 60); o.v += (w * w * (goal - o.x) - 2 * d * w * o.v) * h; o.x += o.v * h; } return o.x; };

  function legs(dt) {
    if (air) for (const f of feet) { f.p = world(f.x, f.y * tight); f.u = 1; }
    const lead = .1, busy = [0, 1].map((p) => feet.some((f) => f.pair === p && f.u < 1)), pace = speed.length();
    for (const pair of [0, 1]) {
      if (busy[0] || busy[1]) break;
      const two = feet.filter((f) => f.pair === pair), off = max(...two.map((f) => { const h = world(f.x, f.y * tight); return hypot(h[0] - f.p[0], h[1] - f.p[1]); }));
      const other = max(...feet.filter((f) => f.pair !== pair).map((f) => { const h = world(f.x, f.y * tight); return hypot(h[0] - f.p[0], h[1] - f.p[1]); }));
      if (off > (pace > .05 ? .055 : .03) * SIZE && off >= other) { for (const f of two) { const h = world(f.x, f.y * tight); f.u = off > .5 ? .99 : 0; f.from = f.p; f.to = [h[0] + speed.x * lead, h[1] + speed.y * lead]; } busy[pair] = true; }
    }
    body.updateMatrix(); quat.copy(body.quaternion).invert();
    for (const f of feet) {
      let lift = 0;
      if (f.u < 1) { f.u = min(1, f.u + dt / (pace > .5 ? .1 : .14)); const e = step(0, 1, f.u); f.p = [f.from[0] + (f.to[0] - f.from[0]) * e, f.from[1] + (f.to[1] - f.from[1]) * e]; lift = .034 * sin(PI * f.u); }
      const dx = (f.p[0] - pos.x) / SIZE, dy = (f.p[1] - pos.y) / SIZE;
      tmp.set(dx * cos(a) + dy * sin(a), -dx * sin(a) + dy * cos(a), .008 + lift).sub(body.position).applyQuaternion(quat);
      const hip = B[f.leg + "_J0"].position, x = tmp.x - hip.x, y = f.s * (tmp.y - hip.y), yaw = atan2(-x, y), r = max(.012, hypot(x, y) - .0561), h = tmp.z - hip.z + .0249, d = min(THIGH + CALF - .001, max(CALF - THIGH + .002, hypot(r, h)));
      const up = min(1.5, atan2(h, r) + acos((THIGH * THIGH + d * d - CALF * CALF) / (2 * THIGH * d))), low = atan2(h - THIGH * sin(up), r - THIGH * cos(up)) - SLANT;
      B[f.leg + "_J0"].rotation.z = f.s * yaw; B[f.leg + "_J1"].rotation.x = f.s * up; B[f.leg + "_J2"].rotation.x = f.s * near(low - up);
    }
  }
  let air = 0;
  function claws(l, r, openL, openR, dt, quick) {
    [["LF", l, openL, 1], ["RF", r, openR, -1]].forEach(([c, p, open, s]) => {
      const v = p.map((x, k) => soft(c + k, x, dt, quick ? 20 : 11, .72)); B[c + "_J0"].rotation.z = s * v[0]; B[c + "_J1"].rotation.y = v[1]; B[c + "_J2"].rotation.x = s * v[2]; B[c + "_J3"].rotation.x = s * v[3]; B[c + "_J4"].rotation.x = -s * soft(c + "o", open, dt, 26, .8);
    });
  }
  function go(x, y) {
    if (goal && hypot(goal[0] - x, goal[1] - y) < .03) return;
    goal = [x, y]; path = route([pos.x, pos.y], [x, y]);
  }
  const turn = (want, dt, k = 5) => { const d = near(want - a); a += d * min(1, dt * k); return abs(d); };

  // Where it likes to be while Muse is at a spot, what it does there, and what it looks at: between Muse and the camera.
  // [up]: it hops from there onto the furniture. [face]: where its eyes point then.
  const SOFA = { at: [1.06, .92], up: [.62, .92, .30], face: .1 };
  const PLACES = {
    work: { at: [2.0, 2.68], up: [1.35, 2.70, .488], face: -.2, what: "type" }, read: { ...SOFA, what: "watch" }, tea: { ...SOFA, what: "eat" }, doze: { ...SOFA, what: "sleep" },
    music: { at: [3.08, 2.95], what: "dance" }, stretch: { at: [3.15, 1.72], what: "stretch" }, sleep: { at: [4.62, 2.42], what: "sleep" },
  };
  const ERRANDS = [
    { at: [2.3, 2.85], what: "dance" }, { at: [2.7, 2.2], what: "wave" }, { at: [2.45, 1.0], what: "sleep" }, { at: [4.5, 2.3], what: "watch" }, { at: [3.4, 1.9], what: "dance" }, { at: [2.4, 1.7], what: "eat" },
    { at: [3.3, .6], what: "watch" }, { ...PLACES.work }, { ...SOFA, what: "sleep" },
    { at: [2.2, .72], loop: [[2.2, .72], [2.28, 1.95], [1.16, 1.95], [1.16, .72]], n: 0, what: "watch" }, { at: [3.6, 2.4], loop: [[3.6, 2.4], [5.2, 2.4], [5.2, 1.9], [3.6, 1.9]], n: 0, what: "watch" }, // laps
    { at: [4.9, 2.1], what: "drum" }, { at: [3.3, 2.8], what: "drum" },
  ];
  const ALONE = { work: 0, read: 32, tea: 32, doze: 45 }; // seconds beside Muse before it goes its own way

  // in front of Muse for the game; a little aside when Muse stands and looks at the camera
  const beside = (c) => { const p = (d) => [c.goal[0] + NEAR * sin(c.face + d), c.goal[1] - NEAR * cos(c.face + d)]; return c.spot === "play" ? p(0) : [1.1, -1.1, 1.9, -1.9].map(p).find((x) => free(...x, .15)) ?? p(1.1); };

  /** [c]: spot and mode of Muse, T since when, pos, face (its heading at the spot), camera. */
  function update(t, dt, c) {
    const play = c.spot === "play", key = c.spot + (play || c.spot === "floor" ? c.goal.map((x) => x.toFixed(2)) : "");
    if (key !== seen) { seen = key; seenAt = t; playAt = -1; errand = null; apart = random() < .5; }
    let place = play || c.spot === "floor" ? { at: beside(c), what: "watch" } : PLACES[c.spot];
    // It has a mind of its own: all the time while Muse works and in half of the other scenes, now and then in the rest. When Muse goes to bed, it sleeps too.
    const own = c.mode !== "do" ? undefined : apart && !play && c.spot !== "floor" && c.spot !== "sleep" ? 0 : ALONE[c.spot];
    if (own === undefined || t - seenAt < own) errand = null;
    else if (!errand || t > errand.until) {
      if (errand && own && ++errands % 2 === 0) { seenAt = t; errand = null; } // back to Muse
      else { let k; do k = floor(random() * ERRANDS.length); while (k === lastErrand); lastErrand = k; errand = { ...ERRANDS[k], until: 1e9 }; }
    }
    if (errand?.loop && !leap && !perch && hypot(pos.x - errand.at[0], pos.y - errand.at[1]) < .12) errand = { ...errand, n: errand.n + 1, at: errand.loop[(errand.n + 1) % errand.loop.length], until: min(errand.until, t + 20) };
    if (errand) { place = errand; if (errand.until === 1e9 && !errand.loop && !leap && hypot(pos.x - (place.up ?? place.at)[0], pos.y - (place.up ?? place.at)[1]) < .07) errand.until = t + 9 + 9 * random(); }
    let [gx, gy] = place.at, now = t - tapped < 3.2 ? "trick" : "", P = -1; gameNow = playAt < 0 ? -1 : (t - playAt) % PLAY;
    if (play && c.mode === "do") { if (playAt < 0 && hypot(pos.x - gx, pos.y - gy) < .06) playAt = t; if (playAt >= 0) P = (t - playAt) % PLAY; }
    const quick = .62; let look;
    if (P >= RUN[0] && P < RUN[1]) { // round Muse, sideways, always looking at it
      const w = c.face + 2 * PI * step(RUN[0], RUN[1], P); pos.set(c.pos.x + NEAR * 1.12 * sin(w), c.pos.y - NEAR * 1.12 * cos(w)); a = atan2(c.pos.y - pos.y, c.pos.x - pos.x); path = []; goal = [gx, gy]; now = "run";
    } else if (P >= 0 && P < RUN[0]) { // comes a step closer to be patted
      const d = NEAR - .11 * pulse(P, 2.2, 8.9, .8), k = min(1, dt * 8); pos.x += (c.goal[0] + d * sin(c.face) - pos.x) * k; pos.y += (c.goal[1] - d * cos(c.face) - pos.y) * k; path = []; goal = [gx, gy];
    } else if (perch && place.up !== perch.up && !leap && t - seenAt > .7) { leap = { at: t, from: [pos.x, pos.y, ground], to: [...perch.at, 0] }; perch = null; goal = null; path = []; }
    else if (!perch && !leap && (t - seenAt > .7 || play) && (now !== "trick" || play)) go(gx, gy);
    if (!perch && !leap && place.up && c.mode === "do" && !path.length && hypot(pos.x - place.at[0], pos.y - place.at[1]) < .06) { perch = place; leap = { at: t + .25, from: [pos.x, pos.y, 0], to: place.up }; }
    if (leap) { const u = min(1, max(0, (t - leap.at) / .55)), e = step(0, 1, u), m = (k) => leap.from[k] + (leap.to[k] - leap.from[k]) * e; pos.set(m(0), m(1)); ground = m(2) + .24 * sin(PI * u); if (u === 1) { leap = null; springs.h.v -= .5; } if (u > 0) now = "leap"; }
    const walking = path.length > 0 && now !== "trick" && !leap;
    if (walking) {
      const dx = path[0][0] - pos.x, dy = path[0][1] - pos.y, l = hypot(dx, dy), w = atan2(dy, dx), side = abs(near(w + PI / 2 - a)) < abs(near(w - PI / 2 - a)) ? w + PI / 2 : w - PI / 2;
      const off = turn(side, dt, 7), v = quick * max(.15, cos(min(1.5, off))) * min(1, .25 + l * (path.length > 1 ? 9 : 3)); if (l < v * dt + .015) path.shift(); else pos.set(pos.x + dx / l * v * dt, pos.y + dy / l * v * dt);
    }
    if (c.mode === "walk" && !perch && !leap) { const dx = pos.x - c.pos.x, dy = pos.y - c.pos.y, l = hypot(dx, dy) || 1, far = .56; if (l < far) { const x = pos.x + dx / l * (far - l) * min(1, dt * 6), y = pos.y + dy / l * (far - l) * min(1, dt * 6); if (free(x, y, .1)) { pos.set(x, y); goal = null; } } }
    if (!now) now = walking ? "walk" : P >= 0 ? "play" : play || c.spot === "floor" ? "wave" : c.mode === "do" && t - awake > 6 ? place.what : "watch";
    if (now !== what) { what = now; since = t; }
    const T = t - since, w = (hz, p = 0) => sin(2 * PI * (hz * t + p));
    if (!walking && now !== "run") {
      const m = atan2(c.pos.y - pos.y, c.pos.x - pos.x), v = atan2(c.camera.y - pos.y, c.camera.x - pos.x); look = perch ? perch.face + (what === "watch" ? .3 * sin(t * .5) : 0) : P >= 3 && P < RUN[0] ? m + near(v - m) * .16 : what === "trick" || what === "dance" || what === "stretch" || errand ? v : m + near(v - m) * (what === "sleep" ? .8 : .55);
      if (what !== "trick" || trick % 4 !== 1 || T > 1.6) turn(look, dt);
    }

    let h = TALL + .002 * w(.35), pitch = 0, roll = 0, yaw = 0, sx = 0, sy = 0, hop = 0, L = [...POSE.rest], R = [...POSE.rest], ol = .12, or = .12, glad = 0, lid = 1, fast = false; hello = 0; cookie.visible = false;
    const both = (n, k = 1) => { L = mix(L, POSE[n], k); R = mix(R, POSE[n], k); };
    const dance = (e = 1) => { // as the real one does it: a claw up and the other flapping, claps before the face, then turn by turn
      const b = t * 5.8 / PI, beat = .5 - .5 * cos(2 * PI * b), alt = sin(PI * b), bar = floor(b / 4) % 4, flap = mix(POSE.out, POSE.low, beat); fast = true;
      if (bar === 0) { L = mix(L, POSE.up, e); R = mix(R, flap, e); or = .12 + .5 * beat; } else if (bar === 2) { R = mix(R, POSE.up, e); L = mix(L, flap, e); ol = .12 + .5 * beat; }
      else if (bar === 1) { const k = mix(POSE.rest, POSE.clap, beat); L = mix(L, k, e); R = mix(R, k, e); ol = or = .5 * (1 - beat); }
      else { L = mix(L, mix(POSE.face, POSE.low, .5 + .5 * alt), e); R = mix(R, mix(POSE.face, POSE.low, .5 - .5 * alt), e); }
      h += .022 * (beat - .5) * e; roll += .15 * alt * e; sy += .018 * alt * e; pitch -= .07 * beat * e; yaw += .16 * sin(PI * b / 2) * e; glad = floor(b / 8) % 2;
    };
    const wave = (e, k = 1) => { const up = mix(POSE.up, POSE.out, .5 + .5 * w(1.6)); if (k > 0) L = mix(L, up, e); else R = mix(R, up, e); if (k > 0) ol = .12 + .45 * max(0, w(3.2)) * e; else or = .12 + .45 * max(0, w(3.2)) * e; roll += .1 * e * k * w(1.6); pitch -= .1 * e; hello = max(hello, e); };
    if (what === "walk" || what === "run") { both("tuck", .5); h += .006 * abs(w(3)); roll = .05 * w(3); L[2] += .1 * w(3); R[2] -= .1 * w(3); ol = or = .1 + .25 * max(0, w(1.5)); if (what === "run") glad = 1; }
    if (what === "leap") { both("up", .8); glad = 1; pitch = -.2; }
    if (what === "idle" || what === "watch") { pitch = -.17; sy = .008 * w(.4); const s = pulse(T % 9, 5, 6.6, .3); wave(pulse(T % 19, 11, 14, .4)); ol = max(ol, .12 + .5 * s * max(0, w(2.6))); or = max(or, .12 + .5 * s * max(0, w(2.6, .5))); }
    if (what === "wave") wave(pulse(T % 7, .2, 4.6, .4));
    if (what === "type") { const on = pulse(T % 12, .6, 8, .5), l = max(0, w(2.2)), r = max(0, w(2.2, .5)); pitch = .05 * on; L = mix(POSE.tuck, POSE.clap, .75 * l * on); R = mix(POSE.tuck, POSE.clap, .75 * r * on); wave(pulse(T % 12, 8.6, 11.6, .4)); }
    if (what === "drum") { const b = t * 2.6, l = max(0, sin(2 * PI * b)), r = max(0, -sin(2 * PI * b)), fill = floor(b / 4) % 3 === 2 ? 1 : 0; fast = true; L = mix(POSE.tuck, POSE.face, .7 * (fill ? l : max(0, sin(PI * b)))); R = mix(POSE.tuck, POSE.face, .7 * (fill ? r : max(0, -sin(PI * b)))); roll = .05 * sin(PI * b); h += .007 * abs(sin(PI * b)); glad = fill; }
    if (what === "eat") { // the cookie gets smaller
      const u = T % 16, left = 1 - floor(min(u, 9.9) / 2.5) * .22, bite = .5 + .5 * w(1.6), on = pulse(u, .2, 10.4, .5); both("clap", on * (.72 + .2 * bite)); ol = or = .22 * on + .1; pitch = -.04 + .05 * bite * on; cookie.visible = on > .4 && u < 10; cookie.position.set(.188, 0, .018 + .014 * bite); cookie.scale.setScalar(left); if (u > 10.4) wave(pulse(u, 11, 14.6, .4)); glad = u > 2 && u < 10 ? 1 : 0;
    }
    if (what === "dance") dance(step(0, 1, T));
    if (what === "stretch") { const u = c.T % 17, side = pulse(u, .6, 5.2, .7), twist = pulse(u, 5.2, 9.2, .7), down = pulse(u, 9.2, 15.2, .9), b = sin((u - .6) * 1.37); both("up", side); both("out", twist); both("low", down); roll = -.28 * side * b; yaw = .5 * twist * sin((u - 5.2) * 1.57); pitch = .26 * down * (.55 - .45 * cos((u - 10) * 2.1)); h += .02 * side - .02 * down; if (side > .7) glad = 1; }
    if (what === "sleep") { const e = step(.4, 2.2, T), start = pulse(T % 23, 15, 17.5, .25); h += (.052 - TALL + .005 * w(.22)) * (e - .5 * start); both("tuck", e); pitch = .03 * e; ol = or = .05; lid = max(.12, 1 - e + .8 * start); if (T > 3 && start < .1 && t > puffAt) { puffAt = t + 2.6; puff("z", group.localToWorld(new THREE.Vector3(.03, 0, .22))); } }
    if (what === "play") {
      const greet = pulse(P, .1, 3, .3), pat = pulse(P, 3, 8.2, .5), five = max(pulse(P, 9, 10, .22), pulse(P, 10.5, 11.5, .22)), end = pulse(P, RUN[1], PLAY, .4);
      wave(greet); h -= .022 * pat; both("tuck", pat); if (pat > .2) { roll += .07 * w(1.9) * pat; glad = 1; } R = mix(R, POSE.up, five); pitch -= .16 * five; or = .12 + .1 * five; if (end > 0) dance(end);
    }
    if (what === "trick") { // touched
      const k = trick % 4, e = pulse(T, 0, 3.1, .2); glad = 1; hello = 0;
      if (k === 0) { both("up", e); hop = abs(sin(T * 6.5)) * (T < 1.9 ? .07 : 0); ol = or = .12 + .5 * max(0, w(4)); }
      if (k === 1) { yaw = 0; a += dt * 2 * PI * (T < 1.6 ? 1.25 : 0); both("out", e); }
      if (k === 2) dance(e); if (k === 3) { wave(e); wave(e, -1); }
    }
    if (errand) hello = 0; // busy with its own things
    // fold it all into joints
    air = hop > 0 || what === "leap" ? 1 : 0; tight = soft("tight", perch ? .74 : 1, dt); group.position.set(pos.x, pos.y, ground + hop * SIZE); group.rotation.z = a;
    body.position.set(soft("sx", sx, dt), soft("sy", sy, dt, 16, .6), soft("h", h, dt, fast ? 24 : 11, .6)); body.quaternion.setFromEuler(euler.set(soft("roll", roll, dt, 14, .55), soft("pitch", pitch, dt, 11, .6), soft("yaw", yaw, dt, 10, .7), "ZYX"));
    if (dt > 0) { const k = min(1, dt * 12); speed.x += ((pos.x - was.x) / dt - speed.x) * k; speed.y += ((pos.y - was.y) / dt - speed.y) * k; was.copy(pos); }
    legs(dt); claws(L, R, ol, or, dt, fast); snap = false;
    if (t > blinkAt + .13) blinkAt = t + 2 + random() * 3; const open = soft("lid", t > blinkAt ? .1 : lid, dt, 34, 1); arches.visible = glad > 0 && lid > .5; bars.visible = !arches.visible; bars.scale.z = min(1.1, max(.12, open));
  }
  const box = new THREE.Box3(new THREE.Vector3(-.2, -.2, -.01), new THREE.Vector3(.22, .2, .2)), hit = new THREE.Vector3();
  return {
    group, update, get at() { return [pos.x, pos.y]; }, get z() { return ground; }, get what() { return what; }, get alone() { return !!errand; }, set apart(x) { apart = x; }, get hello() { return hello; },
    /** Seconds into the game with Muse, or -1. */
    game(t) { return playAt < 0 ? -1 : (t - playAt) % PLAY; },
    touched(ray) { const own = ray.clone().applyMatrix4(group.matrixWorld.clone().invert()), p = own.intersectBox(box, hit); return p ? group.localToWorld(p.clone()).distanceTo(ray.origin) : 1e9; },
    gameAt: () => gameNow,
    tap(t) { tapped = t; awake = t; trick++; what = ""; },
    /** The highest place of its shell, wherever it leans. */
    back: (x = 0, y = 0) => body.localToWorld(new THREE.Vector3(x, y, .079)),
    top: () => group.localToWorld(new THREE.Vector3(.04, 0, .17)),
  };
}
/** How far apart they stand, the length of the game, and when the crab runs round Muse. */
export const NEAR = .66, PLAY = 27, RUN = [12.5, 19];
