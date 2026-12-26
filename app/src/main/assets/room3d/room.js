import * as THREE from "three";
import { RoundedBoxGeometry } from "./lib/RoundedBoxGeometry.js";
import { makeCrab, RUN, PLAY } from "./crab.js";

// ?level=1..5  &night=1  &scale=0.75 (drawing size)  &bare=1 (no buttons)  &measure=20 (seconds, then report)  &app=1 (inside Echo Muse, see RoomLive.kt)
const q = new URLSearchParams(location.search), num = (k, d) => +(q.get(k) ?? d);
const LEVELS = [
  { name: "1 影なし", shadow: 0, fur: 0 },
  { name: "2 影あり", shadow: 1024, fur: 0 },
  { name: "3 毛 8枚", shadow: 1024, fur: 8 },
  { name: "4 毛 16枚", shadow: 1024, fur: 16 },
  { name: "5 全部入り", shadow: 2048, fur: 28, fine: true },
  { name: "Echo用", shadow: 1024, fur: 4, light: true }, // the room's shadows are drawn once, the fur has fewer triangles
];
const pc = !/Android/.test(navigator.userAgent);
const level = Math.min(LEVELS.length, Math.max(1, num("level", pc ? 4 : 6))), L = { ...LEVELS[level - 1] };
L.fur = num("fur", L.fur);
const LONG = num("long", 12) / 1000; // the fur, in thousandths of Muse's height
const night = num("night", 0) === 1, scale = num("scale", 1), measure = num("measure", 0);
const { floor, PI, sin, cos, max, min, abs, exp, hypot, random } = Math, V = (x, y, z) => new THREE.Vector3(x, y, z);
const step = (a, b, x) => { const t = min(1, max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
let seed = 4; const rnd = (a, b) => { seed = (seed * 16807) % 2147483647; return a + (b - a) * seed / 2147483647; };

const renderer = new THREE.WebGLRenderer({ antialias: num("aa", 1) === 1, powerPreference: "high-performance" });
const width = pc && !q.has("scale") ? min(1920, innerWidth * devicePixelRatio) : 960 * scale;
const shape = num("shape", 2); document.documentElement.style.setProperty("--shape", shape); // width by height: 2 on the Echo
const FOV = 2 * Math.atan(Math.tan(14.5 * Math.PI / 180) * 2 / shape) * 180 / Math.PI; // a taller picture shows more above and below
renderer.setSize(width, Math.round(width / shape), false);
document.getElementById("stage").append(renderer.domElement);
const scene = new THREE.Scene(); scene.background = new THREE.Color(night ? "#1C2340" : "#F1EADF");
const camera = new THREE.PerspectiveCamera(24, shape, .3, 30); camera.up.set(0, 0, 1);

// ------------------------------------------------ the room: one mesh, one draw call. z is up, as in room.py
const room3 = [0, 1, 2].map(() => ({ p: [], n: [], c: [], i: [] })); // everything else, the left wall, the back wall
function put(g, color, m, both) {
  g.applyMatrix4(m ?? new THREE.Matrix4());
  const c = new THREE.Color(color), P = g.attributes.position, N = g.attributes.normal;
  g.computeBoundingBox(); const { min: lo, max: hi } = g.boundingBox;
  const acc = room3[color === LEAF ? 0 : hi.x <= .22 && (hi.z > .2 || hi.y - lo.y > 3) ? 1 : lo.y >= 3.84 && (hi.z > .2 || hi.x - lo.x > 3) ? 2 : 0];
  for (const side of both ? [1, -1] : [1]) {
    const base = acc.p.length / 3;
    for (let k = 0; k < P.count; k++) {
      acc.p.push(P.getX(k), P.getY(k), P.getZ(k)); acc.n.push(side * N.getX(k), side * N.getY(k), side * N.getZ(k)); acc.c.push(c.r, c.g, c.b);
    }
    const ix = g.index ? [...g.index.array] : [...Array(P.count).keys()];
    for (let k = 0; k < ix.length; k += 3) acc.i.push(base + ix[k], base + ix[k + (side > 0 ? 1 : 2)], base + ix[k + (side > 0 ? 2 : 1)]);
  }
}
const at = (loc, rot = [0, 0, 0]) => new THREE.Matrix4().makeRotationFromEuler(new THREE.Euler(...rot, "ZYX")).setPosition(...loc);
const boxGeo = (s, r) => r < .009 ? new THREE.BoxGeometry(...s) : new RoundedBoxGeometry(...s, 3, min(r, min(...s) * .48));
const box = (s, loc, c, r = .004, rot) => put(boxGeo(s, r), c, at(loc, rot));
const latheGeo = (profile, n = 28) => {
  const pts = [new THREE.Vector2(0, profile[0][1]), ...profile.flatMap(([r, z]) => [new THREE.Vector2(r, z), new THREE.Vector2(r, z)]), new THREE.Vector2(0, profile.at(-1)[1])];
  return new THREE.LatheGeometry(pts, n).rotateX(PI / 2);
};
const lathe = (p, loc, c, n, rot) => put(latheGeo(p, n), c, at(loc, rot));
const rod = (a, b, r, c) => {
  const d = V(...b).sub(V(...a)), g = new THREE.CylinderGeometry(r, r, d.length(), 10).rotateX(PI / 2);
  put(g, c, new THREE.Matrix4().compose(V(...a).addScaledVector(d, .5), new THREE.Quaternion().setFromUnitVectors(V(0, 0, 1), d.clone().normalize()), V(1, 1, 1)));
};
function ballGeo(r, s = [1, 1, 1], power = 2, w = 28, h = 18) {
  const g = new THREE.SphereGeometry(1, w, h).rotateX(PI / 2), P = g.attributes.position, f = (x, e) => Math.sign(x) * abs(x) ** (2 / e);
  for (let k = 0; k < P.count; k++) {
    let x = P.getX(k), y = P.getY(k), z = P.getZ(k);
    if (power !== 2) { const d = hypot(x, y) || 1; x = f(d, power) * f(x / d, power); y = f(d, power) * f(y / d, power); z = f(z, power); }
    P.setXYZ(k, x * r * s[0], y * r * s[1], z * r * s[2]);
  }
  g.computeVertexNormals(); return g;
}
const ball = (r, loc, c, s) => put(ballGeo(r, s), c, at(loc));
const cushion = (s, loc, c, rot) => put(ballGeo(.5, s, 4.2), c, at(loc, rot));

const OAK = "#B5855A", WALNUT = "#74503A", WALL = "#A9B8AE", TRIM = "#F3EEE4", LINEN = "#F0E8DA", BLANKET = "#D98F6C", SOFA = "#4F7A70", MUSTARD = "#D9A441",
  RUG = "#EADFCB", LINE = "#C77F5E", BLACK = "#2A2A2E", STEEL = "#8D9097", CERAMIC = "#F7F3EA", TERRA = "#BF7350", LEAF = "#4E7A4C", W = 6, D = 4, H = 2.35;
box([W + .2, D + .2, .16], [W / 2 - .1, D / 2, -.09], TRIM);
box([.16, D + .16, H], [-.08, D / 2 + .08, H / 2], WALL);
for (const [a, b, c, d] of [[0, 3.75, 0, H], [5.35, W, 0, H], [3.75, 5.35, 0, .95], [3.75, 5.35, 1.95, H]]) box([b - a, .16, d - c], [(a + b) / 2, D + .08, (c + d) / 2], WALL, 0);
box([W, .02, .09], [W / 2, D - .01, .055], TRIM); box([.02, D, .09], [.01, D / 2, .055], TRIM);
for (const x of [3.75, 4.55, 5.35]) box([.05, .1, 1.05], [x, D + .04, 1.45], TRIM);
for (const z of [.95, 1.55, 1.95]) box([1.64, .09, .046], [4.55, D + .04, z], TRIM);
box([1.8, .2, .035], [4.55, D - .05, .915], TRIM);
for (const [a, b] of [[3.42, 3.82], [5.28, 5.68]]) {
  const g = new THREE.PlaneGeometry(b - a, 1.35, 60, 1).rotateX(PI / 2), P = g.attributes.position;
  for (let k = 0; k < P.count; k++) P.setY(k, .028 * sin((k % 61) * 1.15));
  g.computeVertexNormals(); put(g, LINEN, at([(a + b) / 2, D - .09, 1.445]), true);
}
rod([3.35, D - .09, 2.13], [5.75, D - .09, 2.13], .013, OAK);
const DESK = .47;
box([.62, 1.25, .035], [1.42, 3.1, DESK], OAK, .012);
for (const x of [1.17, 1.67]) for (const y of [2.54, 3.66]) rod([x, y, 0], [x, y, DESK], .018, OAK);
box([.24, .34, .014], [1.30, 3.1, DESK + .026], STEEL); box([.15, .28, .002], [1.28, 3.1, DESK + .034], BLACK);
box([.012, .34, .23], [1.455, 3.1, DESK + .137], STEEL, 0, [0, .244, 0]);
lathe([[.036, 0], [.04, .075], [.034, .075], [.032, .01]], [1.6, 3.33, DESK + .018], TERRA);
rod([1.55, 3.52, DESK], [1.60, 3.52, DESK + .3], .008, BLACK); rod([1.60, 3.52, DESK + .3], [1.42, 3.42, DESK + .42], .008, BLACK);
lathe([[.06, 0], [.06, .015]], [1.55, 3.52, DESK + .018], BLACK); lathe([[.065, 0], [.03, .08], [.012, .09]], [1.40, 3.41, DESK + .36], MUSTARD, 24, [0, .35, 0]);
[[.03, MUSTARD], [.024, SOFA], [.03, TERRA]].forEach(([h, c], i) => box([.16, .22, h], [1.25, 3.53, DESK + .035 + i * .029], c, 0, [0, 0, .1 * i]));
box([.40, .42, .06], [.70, 3.1, .235], MUSTARD, .03); box([.05, .40, .34], [.455, 3.1, .47], MUSTARD, .025, [0, -.12, 0]);
for (const a of [-1, 1]) for (const b of [-1, 1]) rod([.70 + a * .15, 3.1 + b * .16, .22], [.70 + a * .19, 3.1 + b * .2, .01], .014, OAK);
for (const [y, z, w, h, c] of [[3.25, 1.55, .5, .62, TERRA], [2.62, 1.68, .36, .36, SOFA], [2.62, 1.27, .36, .28, MUSTARD]]) {
  box([.025, w, h], [.015, y, z], OAK); box([.01, w - .05, h - .05], [.026, y, z], CERAMIC); lathe([[min(w, h) * .27, 0], [min(w, h) * .27, .004]], [.031, y + .02, z - .03], c, 32, [0, PI / 2, 0]);
}
box([.2, 1.1, .03], [.1, 1.3, 1.42], OAK);
for (let y = .86; y < 1.42;) { const t = rnd(.025, .05), h = rnd(.17, .25); box([.14, t, h], [.1, y + t / 2, 1.435 + h / 2], [TERRA, SOFA, MUSTARD, LINEN, WALNUT][rnd(0, 5) | 0]); y += t + .003; }
lathe([[.04, 0], [.06, .06], [.045, .14], [.025, .17], [.03, .19]], [.1, 1.68, 1.435], CERAMIC);
function plant(x, y, s, leaves, pot) {
  lathe([[.1 * s, 0], [.14 * s, .2 * s], [.125 * s, .2 * s], [.12 * s, .17 * s]], [x, y, 0], pot); lathe([[.12 * s, 0], [.12 * s, .005]], [x, y, .165 * s], "#3B2A20");
  for (let i = 0; i < leaves; i++) {
    const a = i * 2.399 + rnd(-.2, .2), h = rnd(.45, 1) * s, reach = rnd(.15, .38) * s, root = V(x, y, .16 * s), tip = V(x + reach * cos(a), y + reach * sin(a), .17 * s + h);
    const mid = root.clone().lerp(tip, .5).add(V(0, 0, .08 * s));
    put(new THREE.TubeGeometry(new THREE.QuadraticBezierCurve3(root, mid, tip), 6, .005 * s, 5), LEAF);
    const g = new THREE.PlaneGeometry(1, 1, 2, 8), P = g.attributes.position;
    for (let k = 0; k <= 8; k++) for (let e = -1; e <= 1; e++) { const u = k / 8, half = .085 * s * sin(PI * u ** .8) * (1 - .25 * u); P.setXYZ(k * 3 + e + 1, .3 * s * u, e * half, .05 * s * sin(PI * u) - .13 * s * u * u + abs(e) * .018 * s); }
    g.computeVertexNormals(); put(g, LEAF, at(tip.toArray(), [rnd(-.3, .3), rnd(-.2, .3), a]), true);
  }
}
plant(.36, 2.12, 1, 15, CERAMIC); plant(5.72, 3.72, 1.15, 13, TERRA);
box([.74, 1.66, .16], [.46, 1.3, .13], SOFA, .05); box([.2, 1.66, .5], [.17, 1.3, .32], SOFA, .08);
for (const y of [.51, 2.09]) box([.72, .16, .34], [.47, y, .22], SOFA, .07);
for (const y of [.95, 1.65]) cushion([.56, .70, .14], [.52, y, .235], SOFA);
cushion([.13, .34, .32], [.38, 1.86, .42], MUSTARD, [0, -.25, .1]); cushion([.12, .32, .30], [.38, .74, .41], LINEN, [0, -.25, -.12]);
lathe([[1, 0], [1, .014]], [1.75, 1.35, .01], RUG, 64);
for (const r of [.62, .86]) put(new THREE.TorusGeometry(r, .009, 5, 64), LINE, at([1.75, 1.35, .021]));
lathe([[.33, 0], [.33, .028]], [1.62, 1.35, .26], OAK, 48);
for (let a = 0; a < 3; a++) { const c = cos(a * 2.1 + .4), s = sin(a * 2.1 + .4); rod([1.62 + .2 * c, 1.35 + .2 * s, .27], [1.62 + .28 * c, 1.35 + .28 * s, .02], .014, OAK); }
lathe([[.09, 0], [.125, .014], [.12, .018], [.085, .006]], [1.55, 1.18, .29], CERAMIC);
for (const a of [0, 2.2, 4.1]) ball(.028, [1.55 + .042 * cos(a), 1.18 + .042 * sin(a), .315], TERRA, [1, 1, .6]);
lathe([[.12, 0], [.12, .018]], [.32, .22, .01], BLACK); rod([.32, .22, .02], [.32, .22, 1.12], .009, BLACK);
box([1.25, .4, .36], [2.62, 3.76, .30], WALNUT, .012);
for (let i = 0; i < 3; i++) { box([.395, .012, .31], [2.21 + i * .41, 3.556, .30], WALNUT); ball(.012, [2.35 + i * .41, 3.545, .33], STEEL); }
for (const x of [2.1, 3.14]) for (const y of [3.62, 3.9]) rod([x, y, 0], [x, y, .13], .015, BLACK);
box([.42, .33, .06], [2.62, 3.76, .515], OAK, .012); rod([2.78, 3.86, .575], [2.68, 3.70, .568], .005, STEEL);
for (const x of [2.16, 3.08]) { box([.17, .17, .27], [x, 3.78, .615], WALNUT, .01); for (const [r, z] of [[.055, .59], [.025, .69]]) lathe([[r, 0], [r * .5, .008]], [x, 3.694, z], BLACK, 24, [PI / 2, 0, 0]); }
lathe([[.22, 0], [.22, .02]], [2.62, 3.985, 1.62], OAK, 48, [PI / 2, 0, 0]); lathe([[.2, 0], [.2, .004]], [2.62, 3.964, 1.62], CERAMIC, 48, [PI / 2, 0, 0]);
rod([2.62, 3.955, 1.62], [2.62, 3.955, 1.76], .006, BLACK); rod([2.62, 3.955, 1.62], [2.53, 3.955, 1.58], .008, BLACK);
box([1.75, .72, .012], [4.05, 1.25, .016], "#7E8FB8", .004); box([1.62, .012, .002], [4.05, 1.53, .0235], "#A9B6D6"); box([1.62, .012, .002], [4.05, .97, .0235], "#A9B6D6");
lathe([[.032, 0], [.034, .13], [.02, .15], [.02, .175]], [5.05, 1.5, .01], TERRA, 20);
const BED = .34;
box([1.75, .98, .16], [4.62, 3.36, .15], OAK, .02); box([.06, 1.04, .62], [5.50, 3.36, .33], OAK, .025);
cushion([1.68, .94, .19], [4.62, 3.36, BED - .095], LINEN); cushion([.40, .66, .15], [5.20, 3.36, BED + .04], LINEN, [0, .12, 0]);
for (const x of [3.85, 5.42]) for (const y of [2.95, 3.77]) rod([x, y, 0], [x, y, .1], .025, OAK);

const M = L.fine ? (o) => new THREE.MeshStandardMaterial({ roughness: .8, ...o }) : (o) => new THREE.MeshLambertMaterial(o);
const mesh = (g, m, cast = true) => { const o = new THREE.Mesh(g, m); o.castShadow = cast; o.receiveShadow = true; scene.add(o); return o; };
const [, leftWall, backWall] = room3.map((acc) => {
  const g = new THREE.BufferGeometry(); for (const [k, a] of [["position", acc.p], ["normal", acc.n], ["color", acc.c]]) g.setAttribute(k, new THREE.Float32BufferAttribute(a, 3));
  g.setIndex(acc.i); return mesh(g, M({ vertexColors: true }));
});

const canvas = (w, h, draw) => { const c = document.createElement("canvas"); c.width = w; c.height = h; draw(c.getContext("2d")); const t = new THREE.CanvasTexture(c); t.wrapS = t.wrapT = THREE.RepeatWrapping; return t; };
const planks = canvas(1024, 1024, (x) => {
  x.fillStyle = "#8a6848"; x.fillRect(0, 0, 1024, 1024);
  for (let r = 0; r < 24; r++) for (let k = -1; k < 5; k++) {
    const v = rnd(.86, 1.06), px = k * 222 + (r % 2) * 111, py = r * 42.7; x.fillStyle = `rgb(${190 * v},${151 * v},${111 * v})`; x.fillRect(px, py, 220, 41.5);
    x.globalAlpha = .1; x.fillStyle = "#5a3a20"; for (let l = 0; l < 9; l++) x.fillRect(px, py + rnd(0, 40), 220, rnd(.5, 2)); x.globalAlpha = 1;
  }
});
planks.colorSpace = THREE.SRGBColorSpace; planks.anisotropy = 4;
mesh(new THREE.PlaneGeometry(W, D), M({ map: planks }), false).position.set(W / 2, D / 2, .004);
const glow = (g, c, p) => { const o = new THREE.Mesh(g, new THREE.MeshBasicMaterial({ color: c })); o.position.set(...p); scene.add(o); return o; };
const lampBall = glow(new THREE.SphereGeometry(.125, 24, 16), night ? "#FFF0D0" : "#FFF6E6", [.32, .22, 1.22]);
const pane = glow(new THREE.PlaneGeometry(1.6, 1).rotateX(PI / 2), night ? "#18214A" : "#CDE6E8", [4.55, D + .12, 1.45]);
glow(new THREE.BoxGeometry(.003, .315, .2).rotateY(.244), "#CFE4FF", [1.447, 3.1, DESK + .137]);

const record = new THREE.Group(); record.position.set(2.58, 3.76, .55); scene.add(record);
for (const [g, c] of [[latheGeo([[.14, 0], [.14, .006]], 40), "#1d1d20"], [latheGeo([[.045, .006], [.045, .008]], 24), TERRA], [new THREE.BoxGeometry(.015, .11, .001).translate(0, .085, .0068), "#55555c"]]) record.add(new THREE.Mesh(g, M({ color: c })));

// the blanket: flat, or (morph) over a sleeping Muse
const cover = (asleep) => {
  const n = 40, g = new THREE.PlaneGeometry(1, 1, n, n), P = g.attributes.position;
  for (let j = 0; j <= n; j++) for (let i = 0; i <= n; i++) {
    const x = 3.80 + i / n * 1.02, y = (1 - 2 * j / n) * .62, over = max(0, abs(y) - .47); let z = BED + .05 - over * 1.6 - 6 * over * over;
    if (asleep) z += .52 / (1 + exp(-(x - 4.12) * 22)) * max(0, 1 - (y / .56) ** 2) ** .6;
    P.setXYZ(j * (n + 1) + i, x, 3.36 + Math.sign(y) * min(abs(y), .49 + over * .25), z + .008 * sin(x * 21 + y * 9) * sin(y * 17));
  }
  g.computeVertexNormals(); return g;
};
const flat = cover(false), up = cover(true);
flat.morphAttributes.position = [up.attributes.position]; flat.morphAttributes.normal = [up.attributes.normal];
const blanket = mesh(flat, M({ color: BLANKET, side: THREE.DoubleSide })); blanket.morphTargetInfluences = [0]; blanket.frustumCulled = false;

// ------------------------------------------------ Muse: 1 tall, faces -y
const BODY = [[.0, .06], [.05, .17], [.09, .235], [.17, .285], [.28, .312], [.38, .313], [.48, .295], [.57, .275], [.66, .272], [.76, .278], [.84, .262], [.91, .218], [.96, .155], [.99, .085], [1.0, .001]];
const SHOULDER = V(.235, 0, .54), HAND = V(.52, -.02, .33), HIP = V(.115, -.01, .13), SOLE = V(.118, -.03, .035), FACE = V(0, -.150, .765), SIZE = V(.188, .105, .138), POWER = 2.7;
const wideAt = (z) => { let sum = 0; for (let k = -3; k <= 3; k++) { const q = min(1, max(0, z + k * .012)), i = max(1, BODY.findIndex(([h]) => h >= q)), [a, b] = [BODY[i - 1], BODY[i]]; sum += b[1] + (a[1] - b[1]) * (b[0] - q) / (b[0] - a[0]); } return sum / 7; };
const front = (x, z) => -.84 * Math.sqrt(max(0, wideAt(z) ** 2 - x * x));
const muse = new THREE.Group(); scene.add(muse);
const bone = (p, parent, from = V(0, 0, 0)) => { const b = new THREE.Bone(); b.position.copy(p).sub(from); parent.add(b); return b; };
const root = new THREE.Bone(), body = bone(V(0, 0, .1), root), head = bone(V(0, 0, .55), body, V(0, 0, .1)), arms = [], fore = [], legs = [], feet = [], ARM = HAND.distanceTo(SHOULDER);
const REST = V(0, 0, .1), Z = V(0, 0, 1);
for (const s of [1, -1]) {
  const f = V(s, 1, 1), a = bone(SHOULDER.clone().multiply(f), body, REST);
  a.quaternion.setFromUnitVectors(Z, HAND.clone().sub(SHOULDER).multiply(f).normalize()); arms.push(a);
  fore.push(bone(V(0, 0, ARM / 2), a)); legs.push(bone(HIP.clone().multiply(f), body, REST)); feet.push(bone(SOLE.clone().multiply(f), legs.at(-1), HIP.clone().multiply(f)));
}
const all = [body, head, ...arms, ...legs, ...fore, ...feet];
const skin = { p: [], n: [], uv: [], si: [], sw: [], len: [] };
function flesh(g, weigh, foot) {
  g = g.index ? g.toNonIndexed() : g; const P = g.attributes.position, N = g.attributes.normal, uvs = [];
  for (let k = 0; k < P.count; k += 3) {
    // The hairs' picture is laid flat on whichever side the triangle faces. The seams do not show in fur.
    const n = V(0, 0, 0); for (let e = 0; e < 3; e++) n.add(V(N.getX(k + e), N.getY(k + e), N.getZ(k + e)));
    const a = [abs(n.x), abs(n.y), abs(n.z)], m = a.indexOf(max(...a));
    for (let e = k; e < k + 3; e++) {
      const p = V(P.getX(e), P.getY(e), P.getZ(e)), [i, w] = weigh(p);
      skin.p.push(p.x, p.y, p.z); skin.n.push(N.getX(e), N.getY(e), N.getZ(e)); skin.si.push(...i, 0, 0); skin.sw.push(...w, 0, 0);
      skin.uv.push((m === 0 ? p.y : p.x) / .55, (m === 2 ? p.y : p.z) / .55);
      const f = p.y > -.05 ? 9 : (abs(p.x / SIZE.x) ** POWER + abs((p.z - FACE.z) / SIZE.z) ** POWER) ** (1 / POWER);
      skin.len.push(!foot && p.z < .012 ? 0 : .55 + .45 * step(1, 1.3, f));
    }
  }
}
const prof = new THREE.SplineCurve(BODY.map(([z, r]) => new THREE.Vector2(r, z))).getPoints(L.light ? 16 : 38); prof[0].x = 0; prof.at(-1).x = 0;
const lg = new THREE.LatheGeometry(prof, L.light ? 22 : 44).rotateX(PI / 2); { const P = lg.attributes.position; for (let k = 0; k < P.count; k++) P.setY(k, P.getY(k) * .84); }
flesh(lg, (p) => { const h = step(.24, .62, p.z); return [[0, 1], [1 - h, h]]; });
const limb = (a, b, ra, rb) => { // a capsule that thickens from a to b
  const d = b.clone().sub(a), l = d.length(), c = [];
  const e = L.light ? 3 : 6; for (let k = 0; k <= e; k++) c.push(new THREE.Vector2(ra * sin(k / e * PI / 2), -ra * cos(k / e * PI / 2)));
  for (let k = 1; k < 7; k++) c.push(new THREE.Vector2(ra + (rb - ra) * k / 7, l * k / 7));
  for (let k = 0; k <= e; k++) c.push(new THREE.Vector2(rb * cos(k / e * PI / 2), l + rb * sin(k / e * PI / 2)));
  return new THREE.LatheGeometry(c, L.light ? 10 : 20).rotateX(PI / 2).applyQuaternion(new THREE.Quaternion().setFromUnitVectors(Z, d.normalize())).translate(a.x, a.y, a.z);
};
[1, -1].forEach((s, k) => {
  const f = V(s, 1, 1), m = (v) => v.clone().multiply(f);
  const from = m(SHOULDER), along = m(HAND).sub(from).normalize(); flesh(limb(from, m(HAND), .075, .083), (p) => { const h = step(.22, .78, p.clone().sub(from).dot(along) / ARM); return [[2 + k, 6 + k], [1 - h, h]]; });
  const hip = m(HIP), down = m(SOLE).sub(hip).normalize(); flesh(limb(hip, m(SOLE), .10, .08), (p) => { const h = step(.1, .9, p.clone().sub(hip).dot(down) / HIP.distanceTo(SOLE)); return [[4 + k, 8 + k], [1 - h, h]]; });
  flesh(ballGeo(.098, [1, 1, 1], 2, L.light ? 14 : 28, L.light ? 10 : 18).translate(s * SOLE.x, SOLE.y, SOLE.z), () => [[8 + k, 0], [1, 0]], true);
});
const coat = (g) => { for (const [k, a, n] of [["position", skin.p, 3], ["normal", skin.n, 3], ["uv", skin.uv, 2], ["skinWeight", skin.sw, 4], ["len", skin.len, 1]]) g.setAttribute(k, new THREE.Float32BufferAttribute(a, n)); g.setAttribute("skinIndex", new THREE.Uint16BufferAttribute(skin.si, 4)); return g; };
muse.add(root); muse.updateMatrixWorld(true);
const skeleton = new THREE.Skeleton(all), wear = (g, m, cast) => { const o = new THREE.SkinnedMesh(g, m); o.castShadow = cast; o.receiveShadow = true; o.frustumCulled = false; muse.add(o); o.bind(skeleton, new THREE.Matrix4()); return o; };
wear(coat(new THREE.BufferGeometry()), M({ color: L.fur ? "#DDC3A0" : "#EAD9C2" }), !L.light);
if (L.fur) {
  const g = coat(new THREE.InstancedBufferGeometry()); g.instanceCount = L.fur;
  g.setAttribute("shell", new THREE.InstancedBufferAttribute(Float32Array.from({ length: L.fur }, (_, k) => (k + 1) / L.fur), 1));
  const size = 256, data = new Uint8Array(size * size); // each hair: a cone, seen from above
  for (let k = 0; k < 7500; k++) {
    const x = random() * size, y = random() * size, h = 130 + random() * 125, r = 2.2;
    for (let j = -3; j <= 3; j++) for (let i = -3; i <= 3; i++) { const u = (Math.floor(x) + i + size) % size, v = (Math.floor(y) + j + size) % size, d = hypot(Math.floor(x) + i - x, Math.floor(y) + j - y); data[v * size + u] = max(data[v * size + u], h * max(0, 1 - d / r) ** .7); }
  }
  const hairs = new THREE.DataTexture(data, size, size, THREE.RedFormat); hairs.wrapS = hairs.wrapT = THREE.RepeatWrapping; hairs.magFilter = hairs.minFilter = THREE.LinearFilter; hairs.needsUpdate = true;
  const m = M({ color: "#ffffff" });
  m.onBeforeCompile = (s) => {
    s.uniforms.hairs = { value: hairs };
    s.vertexShader = "attribute float shell, len; varying float vShell, vLen; varying vec2 vHair; varying vec3 vRest;\n" + s.vertexShader.replace("#include <skinning_vertex>",
      `#include <skinning_vertex>\n vRest = position; transformed += normalize(objectNormal) * ${LONG.toFixed(4)} * len * shell; transformed.z -= ${(LONG * .3).toFixed(4)} * len * shell * shell; vShell = shell; vLen = len; vHair = uv + vec2(${(LONG * .35).toFixed(4)}, ${(-LONG * .6).toFixed(4)}) * shell * shell;`);
    s.fragmentShader = "uniform sampler2D hairs; varying float vShell, vLen; varying vec2 vHair; varying vec3 vRest;\n" + s.fragmentShader.replace("#include <color_fragment>",
      "vec2 q = abs(vRest.xz - vec2(0., .765)) / vec2(.186, .136); q *= q * sqrt(q); if ((vRest.y < 0. && q.x + q.y < 1.) || vLen < .05 || texture2D(hairs, vHair).r < vShell * .92) discard; diffuseColor.rgb = mix(vec3(.58,.44,.30), vec3(.93,.83,.70), .3 + .7 * vShell);");
  };
  wear(g, m, false);
}
// the face
const onFace = (x, z) => front(x, z) - .009;
const face = new THREE.Group(); face.position.z = -.55; head.add(face);
{
  const R = 12, N = 56, v = [], c = [], ix = [], a = new THREE.Color("#F8DDBE"), b = new THREE.Color("#EE8F80"), f = (x) => Math.sign(x) * abs(x) ** (2 / POWER);
  for (let j = 0; j <= R; j++) for (let i = 0; i < N; i++) {
    const u = j / R, x = SIZE.x * u * f(cos(2 * PI * i / N)), z = FACE.z + SIZE.z * u * f(sin(2 * PI * i / N)), d = hypot((abs(x) - .125) / .042, (z - FACE.z + .032) / .032);
    v.push(x, front(x, z) - .009 + .013 * u ** 8, z); a.clone().lerp(b, .75 * exp(-d * d)).toArray(c, c.length);
    if (j) { const o = (j - 1) * N, m = (i + 1) % N; ix.push(o + i, o + N + i, o + N + m, o + i, o + N + m, o + m); }
  }
  const g = new THREE.BufferGeometry(); g.setAttribute("position", new THREE.Float32BufferAttribute(v, 3)); g.setAttribute("color", new THREE.Float32BufferAttribute(c, 3)); g.setIndex(ix); g.computeVertexNormals();
  const o = new THREE.Mesh(g, M({ vertexColors: true, side: THREE.DoubleSide })); face.add(o);
}
const eyes = [1, -1].map((s) => {
  const e = new THREE.Mesh(ballGeo(.0195, [.92, .38, 1.1]), new THREE.MeshBasicMaterial({ color: "#141212" })); e.position.set(s * .083, onFace(.083, .782) - .001, .782); face.add(e);
  const w = new THREE.Mesh(ballGeo(.005), new THREE.MeshBasicMaterial({ color: "#fff" })); w.position.set(-.006, -.0068, .0085); e.add(w); return e;
});
face.add(new THREE.Mesh(new THREE.TubeGeometry(new THREE.CatmullRomCurve3([-.027, -.014, 0, .014, .027].map((x) => V(x, onFace(x, .738) - .001, .738 - .011 * (1 - (x / .027) ** 2)))), 12, .0032, 6), new THREE.MeshBasicMaterial({ color: "#141212" })));
// what it holds
const held = (parts) => { const h = new THREE.Group(); for (const [g, c] of parts) { const o = new THREE.Mesh(g, M({ color: c, side: THREE.DoubleSide })); o.castShadow = true; h.add(o); } h.visible = false; muse.add(h); return h; };
const book = held([1, -1].flatMap((s) => [[new THREE.BoxGeometry(.20, .008, .25).translate(s * .1, 0, 0).rotateZ(s * .3), TERRA], [new THREE.BoxGeometry(.187, .012, .235).translate(s * .096, .01, 0).rotateZ(s * .3), CERAMIC]]));
const leaf = new THREE.Mesh(new THREE.BoxGeometry(.18, .002, .228).translate(.092, 0, 0), M({ color: "#FFFDF6" })); leaf.position.y = .018; book.add(leaf);
const mug = held([[latheGeo([[.050, 0], [.058, .115], [.051, .115], [.046, .014]]), TERRA], [latheGeo([[.047, .088], [.047, .09]]), "#8A5A2E"], [new THREE.TorusGeometry(.032, .008, 6, 16).rotateX(PI / 2).translate(.062, 0, .06), TERRA]]);
const blob = new THREE.Mesh(new THREE.PlaneGeometry(1.1, 1.1), new THREE.MeshBasicMaterial({ transparent: true, depthWrite: false, map: canvas(64, 64, (x) => { const r = x.createRadialGradient(32, 32, 4, 32, 32, 32); r.addColorStop(0, "#3a251888"); r.addColorStop(1, "#3a251800"); x.fillStyle = r; x.fillRect(0, 0, 64, 64); }) })); scene.add(blob);

// ------------------------------------------------ light
scene.add(new THREE.HemisphereLight(night ? "#A9B0D8" : "#F2F6FF", night ? "#8A6A50" : "#D8BFA0", night ? 1.05 : 1.9));
const sun = new THREE.DirectionalLight(night ? "#8FA8FF" : "#FFE6C4", night ? .3 : 2.2); sun.position.set(6.6, 8.5, 5.6).sub(V(3, 2.4, 0)).multiplyScalar(1).add(V(3, 2, 0)); sun.target.position.set(3, 2, 0); scene.add(sun, sun.target);
const fill = new THREE.DirectionalLight(night ? "#FFD2A0" : "#FFF4EA", night ? 1.6 : 1.35); fill.position.set(5.5, -3.5, 4); fill.target.position.set(3, 2, 0); scene.add(fill, fill.target);
let lampLight = null;
if (night) { const p = new THREE.PointLight("#FFC98A", 1.8, 6, 1.4); p.position.set(.45, .3, 1.25); scene.add(p); lampLight = p; const d = new THREE.PointLight("#FFC98A", 1, 2.5, 1.6); d.position.set(1.4, 3.35, DESK + .33); scene.add(d); }
if (L.shadow) {
  renderer.shadowMap.enabled = true; renderer.shadowMap.type = L.light ? THREE.BasicShadowMap : THREE.PCFShadowMap;
  if (L.light) { renderer.shadowMap.autoUpdate = false; renderer.shadowMap.needsUpdate = true; }
  const s = night ? fill : sun; s.castShadow = true; s.shadow.mapSize.set(L.shadow, L.shadow); Object.assign(s.shadow.camera, { left: -4, right: 4, top: 3.6, bottom: -3.6, near: .5, far: 16 }); s.shadow.bias = -.0006; s.shadow.normalBias = .02;
}

// ------------------------------------------------ what Muse does
const SPOTS = {
  work: { seat: [.73, 3.1, .17], face: PI / 2, way: [.86, 2.33], words: "仕事をしています", eye: [4.1, 1.9, 1.5], to: [1.4, 2.85, .46] },
  read: { seat: [.55, 1.48, .20], face: PI / 2, way: [1.08, 1.48], words: "本を読んでいます", eye: [3.25, .5, 1.05], to: [.7, 1.27, .54] },
  tea: { seat: [.55, 1.48, .20], face: PI / 2, way: [1.08, 1.48], words: "お茶を飲んでいます", eye: [3.2, 2.2, 1.05], to: [.7, 1.22, .54] },
  doze: { seat: [.55, 1.48, .20], face: PI / 2, way: [1.08, 1.48], words: "ソファーでうとうとしています", eye: [3.25, .85, 1.05], to: [.7, 1.24, .53] },
  music: { seat: [2.33, 2.98, .012], face: .24, first: PI, stand: true, words: "ノリノリで音楽を聴いています", eye: [3.55, .05, 1.35], to: [2.52, 3.25, .58] },
  stretch: { seat: [4.05, 1.25, .024], face: -.12, stand: true, words: "ストレッチをしています", eye: [3.45, -1.6, .95], to: [4.0, 1.25, .5] },
  play: { seat: [2.95, 1.8, .012], face: .95, stand: true, words: "カニロボと遊んでいます", eye: [2.75, -1.25, 1.15], to: [3.15, 1.75, .3] },
  floor: { seat: [2.6, 1.4, .012], face: 0, stand: true, words: "こっちを見ています", eye: [3, -2, 1.2], to: [2.6, 1.4, .5] },
  sleep: { seat: [4.32, 3.4, BED + .22], face: 0, way: [4.1, 2.45], lie: true, words: "寝ています", eye: [4.2, .1, 1.8], to: [4.58, 3.16, .2] },
};
const ORDER = night ? ["read", "play", "music", "tea", "stretch", "doze", "sleep"] : ["work", "play", "stretch", "music", "read", "doze", "tea", "sleep"];
const LIE = new THREE.Quaternion().setFromRotationMatrix(new THREE.Matrix4().makeRotationX(58 * PI / 180).multiply(new THREE.Matrix4().makeRotationFromEuler(new THREE.Euler(-PI / 2, 0, -PI / 2, "ZYX"))));
let spot = q.get("at") ?? ORDER[0], turnNo = ORDER.indexOf(spot), mode = "do", since = 0, path = [], heading = SPOTS[spot].face, jump = null, wave = -9, t = 0, stay = num("stay", 14);
const pos = V(...SPOTS[spot].seat), quat = new THREE.Quaternion(), upright = (a) => new THREE.Quaternion().setFromAxisAngle(Z, a);
quat.copy(SPOTS[spot].lie ? LIE : upright(heading));
let poked = -99, kind = "", look = [0, 0], lampOn = true;
let settled = 1; // 0 walking .. 1 sitting or lying
const turnTo = (b, x, y, z) => b.rotation.set(x * PI / 180, -z * PI / 180, y * PI / 180, "ZXY");
const hand = (k, x, y, z) => { // in Muse's own space, as if the body stood still; the elbow goes outwards and down
  const s = k ? -1 : 1, d = V(x - s * SHOULDER.x, y, z - SHOULDER.z), l = max(.12, d.length()), n = d.clone().normalize(), half = ARM / 2, out = V(s, .25, -.55); out.addScaledVector(n, -out.dot(n)).normalize();
  const elbow = n.clone().multiplyScalar(l / 2).addScaledVector(out, Math.sqrt(max(0, half * half - l * l / 4)) * .85), up = new THREE.Quaternion().setFromUnitVectors(Z, elbow.clone().normalize()), low = new THREE.Quaternion().setFromUnitVectors(Z, d.clone().sub(elbow).normalize());
  arms[k].quaternion.copy(up); fore[k].quaternion.copy(up.invert().multiply(low)); arms[k].scale.z = min(1.4, max(1, l / ARM));
};
// Everything hangs on springs: it starts late, overshoots a little and settles, which makes Muse soft.
const springs = {}; let snap = true;
function soft(name, goal, speed = 10, damp = .75, dt = 1 / 60) {
  const o = springs[name] ??= { x: goal, v: 0 }; if (snap) { o.x = goal; o.v = 0; return goal; }
  for (let left = dt; left > 1e-5; left -= 1 / 60) { const h = min(left, 1 / 60); o.v += (speed * speed * (goal - o.x) - 2 * damp * speed * o.v) * h; o.x += o.v * h; } return o.x;
}
const bump = (v) => { if (springs.squash) springs.squash.v += v; };
const pulse = (x, a, b, s) => step(a, a + s, x) * (1 - step(b - s, b, x));
const BLOCKS = [[0, .85, .4, 2.2], [1.1, 1.75, 2.45, 3.75], [1.3, 1.95, 1.02, 1.68], [1.98, 3.27, 3.5, 4], [3.7, 5.6, 2.85, 4], [5.45, 6, 3.4, 4], [.1, .55, 0, .45], [.1, .62, 1.9, 2.4]];
const free = (x, y, r = .1) => x > .3 && x < 5.7 && y > .3 && y < 3.7 && !BLOCKS.some(([a, b, c, d]) => x > a - r && x < b + r && y > c - r && y < d + r);
const NODES = [[1.98, 2.3], [.86, 2.33], [1.08, 2.32], [1.08, .7], [2.2, .75], [2.25, 1.9], [1.15, 1.9], [3.4, 2.3], [2.62, 2.6]];
const open = (a, b) => { const l = hypot(b[0] - a[0], b[1] - a[1]); for (let d = .12; d < l - .12; d += .05) if (!free(a[0] + (b[0] - a[0]) * d / l, a[1] + (b[1] - a[1]) * d / l)) return false; return true; };
function route(a, b) {
  const all = [a, ...NODES, b], far = all.map(() => 1e9), from = [], done = new Set(); far[0] = 0;
  while (done.size < all.length) {
    let i = -1; all.forEach((_, k) => { if (!done.has(k) && (i < 0 || far[k] < far[i])) i = k; }); done.add(i); if (i === all.length - 1 || far[i] > 1e8) break;
    all.forEach((q, k) => { const l = far[i] + hypot(q[0] - all[i][0], q[1] - all[i][1]) + .01; if (!done.has(k) && l < far[k] && open(all[i], q)) { far[k] = l; from[k] = i; } });
  }
  const way = []; for (let k = all.length - 1; k > 0; k = from[k] ?? 0) way.unshift(all[k]); return way;
}
let after = null;
function goTo(name, point) {
  if (mode === "jump") { after = [name, point]; return; }
  const from = SPOTS[spot], to = SPOTS[name];
  if (name === spot && !point && mode === "do") { since = t; return; }
  if (point) { // or, if something stands there, the nearest place towards the middle of the room
    let [x, y] = point; for (let k = 0; k < 60 && !free(x, y, .24); k++) { x += (2.6 - x) * .05; y += (2.1 - y) * .05; }
    to.seat = [x, y, .012]; to.eye = [x * .6 + 1.2, y - 3.2, 1.15]; to.to = [x, y, .5]; to.face = Math.atan2(to.eye[0] - x, -(to.eye[1] - y));
  }
  if (ORDER.includes(name)) turnNo = ORDER.indexOf(name);
  const same = mode === "do" && name !== "floor" && from.seat.join() === to.seat.join(); spot = name; if (same) { since = t; return; }
  const seated = mode === "do" && !from.stand, start = seated ? from.way : [pos.x, pos.y];
  path = route(start, to.stand ? to.seat.slice(0, 2) : to.way).map(([x, y]) => V(x, y, .012));
  if (seated) { jump = { at: t, from: pos.clone(), q: quat.clone(), to: V(...start, .012), sit: false, seat: !from.lie, face: from.face, time: from.lie ? .9 : 1.25 }; mode = "jump"; } else { mode = "walk"; settled = 0; }
}
// In the app the time of day (RoomLife.kt) says what Muse does. Sent elsewhere by a touch, it goes back after a while.
let home = q.has("app") ? spot : null;
function setHome(name, whole) { home = name; if (whole !== wide) { wide = whole; az = el = 0; } if (spot !== name && t - poked > 30) goTo(name); }
const next = () => goTo(ORDER[(turnNo + 1) % ORDER.length]);
let noteAt = 0, told = "", pace = 0, turning = 0, turnGoal = 0;
function act(dt) {
  turnGoal = 0;
  const S = SPOTS[spot];
  if (home) { if (mode === "do" && spot !== home && t - since > 90 && t - poked > 30) goTo(home); } else if (mode === "do" && t - since > (spot === "stretch" ? max(stay, 17) : spot === "play" ? max(stay, PLAY + 3) : stay) && t - poked > 5) next();
  if (mode === "jump") { // on or off a seat: bend forwards, move, let go
    const u = min(1, (t - jump.at) / jump.time), e = jump.seat ? step(.22, .74, u) : step(.16, 1, u); pos.lerpVectors(jump.from, jump.to, e); pos.z += (jump.seat ? .05 : .16) * sin(PI * e); settled = jump.sit ? e : 1 - e;
    const goal = jump.sit ? (S.lie ? LIE : upright(S.face)) : upright(heading = jump.seat ? jump.face : path.length ? Math.atan2(path[0].x - jump.to.x, -(path[0].y - jump.to.y)) : S.face); quat.slerpQuaternions(jump.q, goal, e);
    if (jump.sit && jump.seat && u > .7 && !jump.landed) { jump.landed = true; bump(2.4); }
    if (u === 1) { if (!jump.seat) bump(1.5); if (jump.sit) { mode = "do"; since = t; heading = S.face; } else mode = "walk"; if (after) { const a = after; after = null; goTo(...a); } }
  } else if (mode === "walk") {
    if (!path.length && !S.lie) { // turns to where it will look, with its back to the seat
      const want = S.first ?? S.face; let a = (want - heading) % (2 * PI); if (a > PI) a -= 2 * PI; if (a < -PI) a += 2 * PI; turnGoal = max(-1, min(1, a)); heading += a * min(1, dt * 6); quat.copy(upright(heading));
      if (abs(a) < .06) { if (S.stand) { mode = "do"; since = t; settled = 1; } else { jump = { at: t, from: pos.clone(), q: quat.clone(), to: V(...S.seat), sit: true, seat: true, time: 1.25 }; mode = "jump"; } }
    }
    else if (!path.length) { jump = { at: t, from: pos.clone(), q: quat.clone(), to: V(...S.seat), sit: true, time: .9 }; mode = "jump"; }
    else {
      const d = path[0].clone().sub(pos), want = Math.atan2(d.x, -d.y); let a = (want - heading) % (2 * PI); if (a > PI) a -= 2 * PI; if (a < -PI) a += 2 * PI;
      turnGoal = max(-1, min(1, a * 1.5)); heading += a * min(1, dt * 4.5); pace += (.62 * max(.12, cos(a)) * min(1, .35 + d.length() * (path.length > 1 ? 9 : 2)) - pace) * min(1, dt * 5); const go = pace * dt; if (d.length() <= go + .02) path.shift(); else pos.addScaledVector(d.normalize(), go); quat.copy(upright(heading));
    }
  }
  if (mode !== "walk") pace = 0; turning += (turnGoal - turning) * min(1, dt * 5);
  const crouch = mode === "jump" && !jump.seat && t - jump.at < .22 ? .13 : 0;
  const T = t - since, w = (hz, p = 0) => sin(2 * PI * (hz * t + p)), doing = mode === "do" ? min(1, T / .6) : 0;
  muse.position.copy(pos); muse.quaternion.copy(quat);
  const moving = mode === "walk" && path.length ? 1 : 0, g = t * 9, sitting = mode === "jump" ? (jump.seat ? settled : 0) : mode !== "do" ? 0 : !S.stand && !S.lie ? 1 : spot === "stretch" ? pulse(T % 17, 9, 15, .9) : 0;
  const leave = sitting, rising = mode === "jump" && jump.seat ? pulse((t - jump.at) / jump.time, 0, .85, .3) : 0;
  legs.forEach((l, k) => l.rotation.set(-76 * PI / 180 * leave + moving * .55 * sin(g + k * PI), 0, 0));
  if (moving) { muse.position.z += .024 * abs(sin(g)); if (floor(g / PI) !== floor((g - dt * 9) / PI)) bump(.45); }
  let nod = 2 + w(.3), yaw = 0, lean = moving * 4 * sin(g), bx = 0, by = 0, bz = moving * 3 * sin(g), blinkNow = (t % 3.7) < .13 ? .1 : 1, lh = [.44, -.05 - .13 * moving * sin(g), .31], rh = [-.44, -.05 + .13 * moving * sin(g), .31];
  const mix = (a, b) => a.map((v, k) => v + (b[k] - v) * doing);
  if (doing) {
    if (spot === "work") { const look = pulse(T % 10, 5.4, 8.2, .6), tap = (p) => (1 - look) * max(0, w(2.2, p)); bx = 5; nod = 7 - 9 * look; yaw = -34 * look; lh = mix(lh, [.10, -.43, .385 + .035 * tap(0)]); rh = mix(rh, [-.10, -.43, .385 + .035 * tap(.5)]); }
    if (spot === "read") { const l = .008 * w(.25), f = pulse(T % 8, 4, 5.8, .5); nod = 13; yaw = 5 * w(.33); const over = step(4.4, 5.4, T % 8); lh = mix(lh, [.20 - .22 * f * over, -.35 - .02 * f, .36 + l + .13 * f]); rh = mix(rh, [-.20, -.35, .36 + l]); book.position.set(0, -.37, .41 + l); book.rotation.x = .72; leaf.rotation.z = .3 + (PI - .6) * over; }
    if (spot === "tea") { const s = pulse(T % 6, 1.4, 4.2, .9), y = -.40 + .008 * s, z = .40 + .265 * s; nod = 5 - 7 * s; mug.position.set(0, y, z); mug.rotation.x = -.85 * s; lh = mix(lh, [.145, y + .05 + .03 * s, z + .03 - .09 * s]); rh = mix(rh, [-.135, y + .05 + .03 * s, z + .03 - .09 * s]); if (s > .8) blinkNow = .12; }
    if (spot === "music") { // puts the needle on the record, turns round and dances
      const on = pulse(T, .1, 1.9, .5), dance = step(2, 2.8, T), u = max(0, T - 2.6) % 9.6, b = sin(t * 5.8), up = pulse(u, 3.8, 6.2, .5), spin = step(6.6, 8, u), hop = abs(cos(t * 5.8));
      quat.copy(upright(PI + (S.face - PI) * step(1.7, 2.7, T) + 2 * PI * spin)); muse.quaternion.copy(quat); heading = S.face;
      muse.position.z += (.045 * hop + .10 * sin(PI * spin)) * dance; muse.position.x += .05 * b * dance; by = 13 * b * dance; bz = 10 * b * dance; bx = 4 * hop * dance; yaw = -6 * b * dance; lean = 13 * sin(t * 5.8 - .7) * dance; nod = 4 + 9 * hop * dance + 10 * on;
      const pump = (q) => [.40, -.16, .42 + .30 * max(0, q)], l = pump(b), z = pump(-b), over = (q) => [.34 + .05 * b, -.06, .86 + .05 * q];
      lh = [.44, -.05, .31].map((v, k) => v + ((l[k] + (over(b)[k] - l[k]) * up) - v) * dance); rh = [.44, -.05, .31].map((v, k) => v + ((z[k] + (over(-b)[k] - z[k]) * up) - v) * dance); rh[0] = -rh[0] + (up * dance ? .10 * b * up : 0);
      rh = rh.map((v, k) => v + ([-.24, -.46, .56][k] - v) * on); if (up > .5 || spin * (1 - spin) > .02) blinkNow = .13;
      record.rotation.z = -t * 3.4 * step(1.2, 2, T); if (dance > .9 && t > noteAt) { noteAt = t + .55; drift(notes, V(2.75 + (random() - .5) * .9, 3.5, .8)); }
    }
    if (spot === "doze") { // nods off, wakes with a start, nods off again
      const u = T % 11, down = step(.5, 6.4, u) * (1 - step(6.9, 7.2, u)), back = pulse(u, 7, 9.4, .25); bx = -3 + 5 * down + w(.2); bz = 5 * down; nod = 4 + 27 * down - 7 * back + 2 * w(.2) * down; lean = 13 * down; yaw = 14 * back * sin((u - 7) * 3);
      lh = mix(lh, [.15, -.31, .26]); rh = mix(rh, [-.15, -.31, .26]); blinkNow = back > .3 ? (u % .5 < .1 ? .13 : 1.05) : max(.13, .75 - 1.1 * down); if (down > .55 && t > noteAt) { noteAt = t + 1.3; drift(zeds, muse.localToWorld(V(.2, -.1, 1.02))); }
    }
    if (spot === "sleep") { nod = 5 + w(.25); lh = [.12, -.20, .30]; rh = [-.12, -.20, .30]; blinkNow = .13; }
  }
  if (doing && spot === "stretch") { // sideways, twist, then down to the toes
    const u = T % 17, side = pulse(u, .4, 5, .7), twist = pulse(u, 5, 9, .7), down = pulse(u, 9, 15, .9), reach = down * (.55 - .45 * cos((u - 9.9) * 2.1)), b = sin((u - .4) * 1.37);
    const up = max(side, pulse(u, 14.6, 17, .7)); lh = [.44 - .16 * up, -.05, .31 + .60 * up]; rh = [-.44 + .16 * up, -.05, .31 + .60 * up];
    lh = lh.map((v, k) => v + ([.60, -.02, .55][k] - v) * twist + ([.17, -.42 - .04 * reach, .40 - .1 * reach][k] - v) * down); rh = rh.map((v, k) => v + ([-.60, -.02, .55][k] - v) * twist + ([-.17, -.42 - .04 * reach, .40 - .1 * reach][k] - v) * down);
    bz = 17 * side * b; by = 32 * twist * sin((u - 5) * 1.57); bx = 34 * reach; nod = 2 + 8 * reach; lean = 7 * side * b; yaw = 0; if (reach > .6 || up > .9) blinkNow = .14; muse.position.z += .03 * down;
  }
  if (doing && spot === "play") { // waves, bends down to pat the crab, two high fives, turns with it as it runs round, dances
    const P = crab.game(t), greet = P < 0 ? .6 * pulse(T % 5, .4, 3.4, .4) : pulse(P, .1, 3, .4), pat = pulse(P, 3, 8.2, .7), five = max(pulse(P, 9, 10, .22), pulse(P, 10.5, 11.5, .22)), run = pulse(P, RUN[0], RUN[1], .5), end = pulse(P, RUN[1] + .3, PLAY, .5), b = sin(t * 5.8), hop = abs(cos(t * 5.8)), to = (h, p, k) => h.map((v, i) => v + (p[i] - v) * k);
    const aside = pulse(P, 3, 12.2, .7); // turned a little away, so that the arm goes straight to the crab and not across the face
    const round = P < 0 ? 0 : 2 * PI * step(RUN[0] + .25, RUN[1] + .25, P); quat.copy(upright(S.face + round - PI / 4 * aside)); muse.quaternion.copy(quat); heading = S.face;
    nod = 17 - 6 * pat; yaw += 14 * aside; lean += 8 * aside; lh = to(lh, [.45 + .06 * w(2), -.14, .80], greet); lean += 7 * greet; bx = 14 * pat + 9 * five;
    if (pat) { // the palm lies on the crab's back, wherever that is; the other hand rests on the knee
      const off = 1 - step(3.5, 4.7, P) * (1 - step(7.3, 8, P)), palm = body.worldToLocal(crab.back(.015 + .035 * w(1.1), .02 * w(.55)).add(V(0, 0, .094 + .010 * w(2.2) + .07 * off))); lh = to(lh, [palm.x + .30 * off, palm.y + .10 * off, palm.z + .1], pat); /* reaches out from the side, not past the face */ rh = to(rh, [-.25, -.17, .30], pat);
    } lh = to(lh, [.47, -.20, .525], five);
    lh = to(lh, [.36, -.30, .58 + .06 * w(3)], run); rh = to(rh, [-.36, -.30, .58 - .06 * w(3)], run); muse.position.z += .03 * run * abs(w(1.7)) + .05 * hop * end;
    by += 12 * b * end; bz += 9 * b * end; lh = to(lh, [.38, -.08, .84 + .05 * b], end); rh = to(rh, [-.38, -.08, .84 - .05 * b], end); lean += 11 * sin(t * 5.8 - .7) * end; if (end > .5 || (pat > .5 && t % 3 < 1.6)) blinkNow = .13;
    if (((pat > .8 && P > 4.6) || five > .8) && t > noteAt) { noteAt = t + 2.4; hearts(crab.top()); } if (end > .9 && t > noteAt) { noteAt = t + .6; drift(notes, muse.localToWorld(V((random() - .5) * 1.2, 0, .9))); }
  }
  // the crab waves: Muse looks at it
  const hello = crab.hello * (doing && spot !== "sleep" && spot !== "play" && spot !== "doze" && spot !== "music" ? 1 : 0) * (t - poked > 3 ? 1 : 0);
  if (hello) { const c = muse.worldToLocal(V(...crab.at, .3)), side = max(-52, min(52, Math.atan2(c.x, -c.y) * 180 / PI)); yaw += (side - yaw) * hello * .85; nod += (15 - nod) * hello * .6; }
  // somebody touches or looks
  const seen = max(0, 1 - max(0, t - poked - 2.5) / .8) * (t - poked < 0 ? 0 : 1), carrying = doing && (spot === "read" || spot === "tea"), p = t - poked;
  if (seen && spot !== "sleep") {
    const c = muse.worldToLocal(camera.position.clone()), side = max(-48, min(48, Math.atan2(c.x, -c.y) * 180 / PI + look[0] * 22)); yaw += (side - by - yaw) * seen * .9; nod += (-7 + look[1] * 12 - nod) * seen * .8;
    const e = pulse(p, 0, 2.4, .3);
    if (kind === "pat") { lean = 8 * sin(p * 5) * e; blinkNow = e > .3 ? .13 : blinkNow; if (!carrying && !S.lie) { lh = lh.map((v, k) => v + ([.17, -.27, .66][k] - v) * e); rh = rh.map((v, k) => v + ([-.17, -.27, .66][k] - v) * e); } }
    if (kind === "tickle") { bz += 5 * sin(p * 22) * e; by += 6 * sin(p * 17) * e; muse.position.z += .015 * abs(sin(p * 14)) * e; blinkNow = e > .3 && sin(p * 5) > -.3 ? .13 : blinkNow; if (!carrying) { lh = lh.map((v, k) => v + ([.14, -.36, .38][k] - v) * e); rh = rh.map((v, k) => v + ([-.14, -.36, .38][k] - v) * e); } }
    if (kind === "jump" && S.stand && !moving) { const h = abs(sin(p * 5.2)) * (p < 1.8 ? 1 : 0); muse.position.z += .16 * h; lh = [.40, -.05, .62 + .22 * h]; rh = [-.40, -.05, .62 + .22 * h]; }
  } else if (seen && spot === "sleep" && mode === "do") { blinkNow = pulse(p, .3, 2.2, .4) * .4 + .13; nod -= 6 * pulse(p, 0, 2.4, .4); }
  if (t - wave < 2.4 && spot !== "sleep") { const e = pulse(t - wave, 0, 2.4, .3); lh = lh.map((v, k) => v + ([.47 + .06 * w(2), -.12, .80][k] - v) * e); nod *= 1 - e; lean = 10 * e; yaw *= 1 - e; }
  bx += 26 * rising; nod -= 14 * rising; if (rising) { const k = rising * .8; lh = lh.map((v, i) => v + ([.34, -.24, .30][i] - v) * k); rh = rh.map((v, i) => v + ([-.34, -.24, .30][i] - v) * k); }
  book.visible = spot === "read" && doing > .5; mug.visible = spot === "tea" && doing > .5;
  const f = (n, g, k, d) => soft(n, g, k, d, dt), breath = .010 * w(spot === "sleep" ? .22 : .3);
  turnTo(body, f("bx", bx, 8, .7), f("by", by, 8, .7), f("bz", bz + turning * 5, 8, .6)); turnTo(head, f("nod", nod, 7.5, .62), f("yaw", yaw, 7, .75), f("lean", lean - turning * 6, 6.5, .5));
  hand(0, ...lh.map((v, k) => f("l" + k, v, 13, .72))); hand(1, ...rh.map((v, k) => f("r" + k, v, 13, .72))); const lap = f("lap", sitting, 12, .7); // seated: the legs come out in front, the body sinks and widens
  legs.forEach((l, k) => { const s = k ? -1 : 1; l.rotation.set(f("leg" + k, l.rotation.x, 16, .7), 0, s * .16 * lap); l.position.set(s * (.115 + .02 * lap), -.01 - .15 * lap, .03 + .015 * lap); feet[k].position.set(s * .003, -.02 - .035 * (1 - lap), -.095 - .075 * lap); feet[k].scale.set(1, 1 + .1 * (1 - lap), .5 + .5 * lap); });
  const q = min(.16, max(-.16, f("squash", crouch, 13, .32))) - breath + .075 * lap; body.scale.set(1 + q * .55, 1 + q * .55, 1 - q); // it keeps its volume
  const lid = f("lid", blinkNow, 34, 1); for (const e of eyes) e.scale.z = min(1.05, max(.1, lid)); snap = false;
  blanket.morphTargetInfluences[0] += ((spot === "sleep" && mode === "do" ? 1 + .03 * w(.25) : 0) - blanket.morphTargetInfluences[0]) * min(1, dt * 4);
  blob.position.set(pos.x, pos.y, .03); blob.visible = (!L.shadow || L.light) && pos.z < .3;
  const words = mode === "do" ? S.words : "歩いています"; if (words !== told) { told = words; document.getElementById("doing").textContent = words; if (app) window.Echo.words(words); }
}
// ------------------------------------------------ camera: follows; drag to look around, touch Muse to be waved at
const eye = V(...SPOTS[spot].eye), aim = V(...SPOTS[spot].to); let az = 0, el = 0, press = null; let wide = num("wide", 0), letGo = -99;
const el0 = renderer.domElement;
el0.addEventListener("pointerdown", (e) => { press = [e.clientX, e.clientY, 0]; el0.setPointerCapture(e.pointerId); });
el0.addEventListener("pointermove", (e) => { if (!press) return; az -= (e.clientX - press[0]) * .005; el = min(.6, max(-.2, el + (e.clientY - press[1]) * .004)); press = [e.clientX, e.clientY, press[2] + 1 + abs(e.movementX) + abs(e.movementY)]; });
el0.addEventListener("pointerup", (e) => { if (press && press[2] < 8) touch(e); press = null; letGo = t; });
el0.addEventListener("pointercancel", () => { press = null; });
const HOT = [["work", [.4, 2.45, 0], [1.8, 3.75, .95]], ["sofa", [0, .4, 0], [.85, 2.2, .65]], ["music", [1.95, 3.5, 0], [3.3, 4, .95]], ["sleep", [3.7, 2.8, 0], [5.6, 3.9, .7]], ["stretch", [3.15, .88, 0], [4.95, 1.62, .06]], ["sofa", [1.28, 1.0, 0], [1.96, 1.7, .4]], ["lamp", [.15, .05, 0], [.5, .4, 1.4]]].map(([n, a, b]) => [n, new THREE.Box3(V(...a), V(...b))]);
const PARTS = [["pat", new THREE.Box3(V(-.31, -.3, .58), V(.31, .28, 1.05))], ["tickle", new THREE.Box3(V(-.36, -.34, -.02), V(.36, .3, .58))]], ray = new THREE.Raycaster(), hit = V(0, 0, 0);
const SAY = { pat: ["えへへ", "うれしいなあ", "もっとなでて"], tickle: ["くすぐったい！", "きゃはは", "おなかはだめ〜"], jump: ["わーい！", "ぴょん！"], doze: ["はっ！ ねてないよ", "うとうと…", "いいきもち…"], sleep: ["むにゃむにゃ…", "あと5分…", "すう…すう…"], wave: ["やっほー", "なあに？", "いっしょにいてくれるの？"] };
let said = 0, streak = 0, crabs = 0, crabbed = -99;
function touch(e) {
  const b = el0.getBoundingClientRect(); look = [(e.clientX - b.left) / b.width * 2 - 1, (e.clientY - b.top) / b.height * 2 - 1]; ray.setFromCamera(new THREE.Vector2(look[0], -look[1]), camera);
  let near = 1e9, what = null; const own = ray.ray.clone().applyMatrix4(muse.matrixWorld.clone().invert());
  for (const [n, x] of PARTS) if (own.intersectBox(x, hit) && hit.distanceTo(own.origin) < near) { near = hit.distanceTo(own.origin); what = n; }
  if (what && near < crab.touched(ray.ray)) {
    streak = t - poked < 3 ? streak + 1 : 1; poked = t; kind = (spot === "sleep" || spot === "doze") && mode === "do" ? spot : streak % 4 === 0 && SPOTS[spot].stand ? "jump" : what === "tickle" && streak === 1 && mode !== "do" ? "wave" : what; if (kind === "wave") wave = t; bump(kind === "tickle" ? 1.3 : .7); if (kind === "doze") since = t - 7;
    say(SAY[kind][said++ % SAY[kind].length]); if (kind === "pat" || kind === "jump") hearts(); return;
  }
  if (crab.touched(ray.ray) < near) { // it does not speak; touched often enough, it gets Muse to play
    crabs = t - crabbed < 6 ? crabs + 1 : 1; crabbed = t; crab.tap(t); hearts(crab.top()); poked = t - 3; kind = "";
    if (crabs >= 4 && spot !== "play") { crabs = 0; say("あそぼう！"); goTo("play"); } return;
  }
  for (const [n, x] of HOT) if (ray.ray.intersectBox(x, hit) && hit.distanceTo(camera.position) < near) { near = hit.distanceTo(camera.position); what = n; }
  const ground = V(0, 0, 0); if (!ray.ray.intersectPlane(new THREE.Plane(Z, -.012), ground)) ground.x = -9;
  if (what === "lamp") { lampOn = !lampOn; lampBall.material.color.set(lampOn ? (night ? "#FFF0D0" : "#FFE9A8") : "#8d8a84"); if (lampLight) lampLight.intensity = lampOn ? 1.8 : 0; say(lampOn ? "ついた！" : "きえた！"); poked = t; kind = "look"; }
  else if (what) { goTo(what === "sofa" ? { tea: "read", read: "doze" }[spot] ?? "tea" : what); say("いま行くね"); }
  else if (ground.x > 0 && ground.x < W && ground.y > 0 && ground.y < D) { goTo("floor", [ground.x, ground.y]); ring.position.set(ground.x, ground.y, .03); ringAt = t; }
}
const ring = new THREE.Mesh(new THREE.RingGeometry(.09, .12, 32), new THREE.MeshBasicMaterial({ color: "#fff", transparent: true, depthWrite: false })); let ringAt = -9; scene.add(ring);
const heart = canvas(64, 64, (x) => { x.fillStyle = "#EE6F78"; x.beginPath(); x.moveTo(32, 56); x.bezierCurveTo(-8, 28, 10, 2, 32, 20); x.bezierCurveTo(54, 2, 72, 28, 32, 56); x.fill(); }); heart.colorSpace = THREE.SRGBColorSpace;
const pool = Array.from({ length: 6 }, () => { const o = new THREE.Sprite(new THREE.SpriteMaterial({ map: heart, transparent: true, depthWrite: false })); o.visible = false; o.at = -9; scene.add(o); return o; });
const hearts = (from) => pool.forEach((o, k) => { o.at = t + k * .16; o.home = from ? from.clone().add(V((random() - .5) * .3, 0, 0)) : muse.localToWorld(V((random() - .5) * .6, -.1, .95)); });
const glyph = (text, color, n) => { const map = canvas(64, 64, (x) => { x.fillStyle = color; x.font = "bold 52px sans-serif"; x.textAlign = "center"; x.textBaseline = "middle"; x.fillText(text, 32, 34); }); map.colorSpace = THREE.SRGBColorSpace; return Array.from({ length: n }, () => { const o = new THREE.Sprite(new THREE.SpriteMaterial({ map, transparent: true, depthWrite: false })); o.visible = false; o.at = -9; o.home = V(0, 0, 0); scene.add(o); return o; }); };
const notes = glyph("♪", night ? "#FFD98A" : "#C7603F", 5), zeds = glyph("z", night ? "#DDE4FF" : "#5B6B9A", 3), drift = (p, from) => { const o = p.reduce((a, b) => (a.at < b.at ? a : b)); o.at = t; o.home.copy(from); };
const bubble = document.getElementById("say"); let sayUntil = 0; const say = (x) => { bubble.textContent = x; sayUntil = t + 2.4; };
function fx() {
  for (const o of pool) { const u = (t - o.at) / 1.5; o.visible = u > 0 && u < 1; if (o.visible) { o.position.copy(o.home); o.position.z += .4 * u; o.position.x += .04 * sin(u * 9); o.scale.setScalar(.1 * min(1, u * 5)); o.material.opacity = 1 - u * u; } }
  const u = (t - ringAt) / .8; ring.visible = u > 0 && u < 1; ring.scale.setScalar(.6 + u); ring.material.opacity = 1 - u;
  for (const p of [notes, zeds]) for (const o of p) { const u = (t - o.at) / 2.4; o.visible = u > 0 && u < 1; if (o.visible) { o.position.copy(o.home); o.position.z += .55 * u; o.position.x += .07 * sin(u * 7 + o.home.x * 9); o.scale.setScalar((p === notes ? .15 : .12) * min(1, u * 5) * (1 + .4 * u)); o.material.opacity = min(1, 3 - 3 * u); } }
  const on = t < sayUntil; bubble.style.opacity = on ? 1 : 0;
  if (on) { // beside the head, on the side with more room, never over the face
    const b = el0.getBoundingClientRect(), at = (v) => { const c = v.project(camera); return [b.left + (c.x + 1) / 2 * b.width, b.top + (1 - c.y) / 2 * b.height]; };
    const h = head.localToWorld(V(0, 0, .24)), [x, y] = at(h.clone()), side = V(0, 0, 0).setFromMatrixColumn(camera.matrixWorld, 0), wide = abs(at(h.clone().addScaledVector(side, .36))[0] - x), w = bubble.offsetWidth;
    const right = x + wide + w + 10 < b.right || x < b.left + b.width / 2; bubble.style.left = max(b.left + 8, min(b.right - w - 8, right ? x + wide : x - wide - w)) + "px"; bubble.style.top = max(b.top + (right ? 74 : 12), min(b.top + b.height * .7, y - bubble.offsetHeight / 2)) + "px"; bubble.className = right ? "right" : "left";
  }
}
if (pc) el0.addEventListener("pointermove", (e) => { const b = el0.getBoundingClientRect(); look = [(e.clientX - b.left) / b.width * 2 - 1, (e.clientY - b.top) / b.height * 2 - 1]; });
function film(dt) {
  const S = SPOTS[spot], far = mode !== "do", k = min(1, dt * 1.6);
  eye.lerp(wide ? V(8.4, -5, 4.9) : far ? V(pos.x * .5 + 2.6, -1.6, 2) : V(...S.eye), k); aim.lerp(wide ? V(3, 2.1, .6) : far ? pos.clone().add(V(0, 0, .5)) : V(...S.to), k);
  if (!press && t - letGo > (wide ? 40 : 10)) { az = Math.atan2(sin(az), cos(az)); az *= 1 - min(1, dt * .4); el *= 1 - min(1, dt * .4); }
  const d = eye.clone().sub(aim).applyAxisAngle(Z, az + .04 * sin(t * .3)); d.z += el * d.length(); camera.position.copy(aim).add(d); camera.position.z = max(.15, camera.position.z); camera.fov = FOV; camera.updateProjectionMatrix(); camera.lookAt(aim);
  for (const [w, behind] of [[leftWall, camera.position.x < -.02], [backWall, camera.position.y > D - .02]]) if (w.material.transparent !== behind) { w.material.transparent = behind; w.material.opacity = behind ? .16 : 1; w.material.depthWrite = !behind; w.renderOrder = behind ? 5 : 0; w.material.needsUpdate = true; if (w === backWall) pane.visible = !behind; }
}
// ------------------------------------------------ its pet
const nobody = { update() {}, at: [-9, -9], z: 0, what: "leap", hello: 0, game: () => -1, touched: () => 1e9 }; // ?crab=0: it does not live here
const crab = num("crab", 1) ? makeCrab({ scene, night, shadow: !L.light, free, route, start: [2.4, 2.2], puff: (what, from) => drift(zeds, from) }) : nobody, under = blob.clone(); under.scale.setScalar(.62); scene.add(under);
function pet(dt) {
  crab.update(t, dt, { spot, mode, T: t - since, pos, face: SPOTS[spot].face, goal: SPOTS[spot].seat, camera: camera.position }); under.position.set(...crab.at, crab.z + .02); under.visible = (!L.shadow || !!L.light) && crab.what !== "leap";
}
// ------------------------------------------------ buttons, clock, frames per second
const go = (k, v) => { const u = new URLSearchParams(location.search); u.set(k, v); location.search = u; };
const button = (name, on, f) => { const b = document.createElement("button"); b.textContent = name; b.ariaPressed = on; b.onclick = f; document.getElementById("bar").append(b); return b; };
LEVELS.forEach((l, k) => button(l.name, k + 1 === level, () => go("level", k + 1))); button(night ? "昼にする" : "夜にする", false, () => go("night", night ? 0 : 1)); const view = button(wide ? "近くで見る" : "部屋全体", false, () => { wide = wide ? 0 : 1; az = el = 0; view.textContent = wide ? "近くで見る" : "部屋全体"; }); button("次の動き", false, next);
const app = q.has("app") && window.Echo; if (app) document.body.classList.add("app");
if (q.has("bare")) document.body.classList.add("bare");
const clock = () => { const d = new Date(); document.getElementById("time").textContent = d.getHours() + ":" + String(d.getMinutes()).padStart(2, "0"); }; clock(); setInterval(clock, 1000);
let last = 0, n = 0, mark = 0, gaps = [], began = 0, sent = false;
let drawn = 0, checked = 0, from = 0;
renderer.setAnimationLoop((now) => {
  if (app) { // 30 pictures a second are enough; 20 when nobody has touched Muse for five minutes, for the Echo gets warm
    if (now - last < (t - max(poked, 0) > 300 ? 46 : 30)) return;
    if (++drawn === 5) window.Echo.ready();
    if (now - checked > 15000) { if (checked) window.Echo.speed((drawn - from) * 1000 / (now - checked)); checked = now; from = drawn; }
  }
  const real = last ? (now - last) / 1000 : .016, dt = min(.1, real); last = now; t += dt; act(dt); pet(dt); film(dt); fx(); renderer.render(scene, camera);
  n++; if (now - mark > 1000) { document.getElementById("fps").textContent = `${Math.round(n * 1000 / (now - mark))} コマ/秒`; n = 0; mark = now; }
  if (!began && now > 6000) began = now; if (began && !sent) gaps.push(real * 1000);
  if (measure && began && !sent && now - began > measure * 1000) {
    sent = true; gaps.sort((a, b) => a - b); const gl = renderer.getContext(), x = gl.getExtension("WEBGL_debug_renderer_info");
    report({ level, scale, fps: +(gaps.length / measure).toFixed(1), slow5: Math.round(gaps[Math.floor(gaps.length * .95)]), tris: renderer.info.render.triangles, calls: renderer.info.render.calls, gpu: x && gl.getParameter(x.UNMASKED_RENDERER_WEBGL), glError: gl.getError() });
  }
});
window.room = { get at() { return [pos.x, pos.y]; }, get mode() { return mode; }, setHome, setWide(x) { wide = x ? 1 : 0; az = el = 0; }, skip(x) { for (let k = 0; k < x * 30; k++) { t += 1 / 30; act(1 / 30); pet(1 / 30); film(1 / 30); } }, screen(x, y, z) { const c = V(x, y, z).project(camera), b = el0.getBoundingClientRect(); return [b.left + (c.x + 1) / 2 * b.width, b.top + (1 - c.y) / 2 * b.height]; }, part(z) { const v = muse.localToWorld(V(0, -.2, z)); return this.screen(v.x, v.y, v.z); }, next, goTo, touch, get spot() { return spot; }, crab, muse, limbs: () => [0, 1].map((k) => [arms[k], fore[k]].map((b) => b.getWorldPosition(V(0, 0, 0))).concat([fore[k].localToWorld(V(0, 0, ARM / 2))])) };
