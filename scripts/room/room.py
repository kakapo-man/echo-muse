"""Muse's room, built and rendered with Blender. See render.sh.

blender -b --factory-startup -P room.py -- --shot work --out DIR [--night] [--still T] [--samples N] [--width W]
"""
import argparse
import math
import os
import random
import sys

import bpy
from mathutils import Matrix, Vector, noise

FPS = 15
SECONDS = {"work": 10, "read": 12, "music": 8, "tea": 10, "sleep": 8, "room": 10}

ap = argparse.ArgumentParser()
ap.add_argument("--shot", choices=SECONDS, default="work")
ap.add_argument("--out", required=True)
ap.add_argument("--night", action="store_true")
ap.add_argument("--still", type=float, help="render one picture at this second")
ap.add_argument("--samples", type=int, default=48)
ap.add_argument("--width", type=int, default=960)
ap.add_argument("--height", type=int, default=480)
ap.add_argument("--part", default="0/1", help="i/n: every n-th frame from i, to share the work")
args = ap.parse_args(sys.argv[sys.argv.index("--") + 1:])

random.seed(4)
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
pi, sin, cos = math.pi, math.sin, math.cos
LENGTH = SECONDS[args.shot]


# ---------------------------------------------------------------- materials
def rgb(h):
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return tuple(x / 12.92 if x <= .04045 else ((x + .055) / 1.055) ** 2.4 for x in c) + (1,)


def mat(name, color, rough=.6, metal=0, glow=0, sheen=0, bump=0, scale=40, clear=0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    n = m.node_tree.nodes
    p = n["Principled BSDF"]
    p.inputs["Base Color"].default_value = rgb(color)
    p.inputs["Roughness"].default_value = rough
    p.inputs["Metallic"].default_value = metal
    p.inputs["Sheen Weight"].default_value = sheen
    p.inputs["Transmission Weight"].default_value = clear
    if glow:
        p.inputs["Emission Color"].default_value = rgb(color)
        p.inputs["Emission Strength"].default_value = glow
    if bump:
        t, b = n.new("ShaderNodeTexNoise"), n.new("ShaderNodeBump")
        t.inputs["Scale"].default_value = scale
        t.inputs["Detail"].default_value = 6
        b.inputs["Strength"].default_value = bump
        b.inputs["Distance"].default_value = .01
        m.node_tree.links.new(t.outputs[0], b.inputs["Height"])
        m.node_tree.links.new(b.outputs[0], p.inputs["Normal"])
    return m


def wood(name, dark, light, stretch=(1, 12, 12), planks=False):
    m = mat(name, light, .5)
    n, l = m.node_tree.nodes, m.node_tree.links
    p = n["Principled BSDF"]
    co, mp, t, r = (n.new("ShaderNode" + k) for k in ("TexCoord", "Mapping", "TexNoise", "ValToRGB"))
    mp.inputs["Scale"].default_value = stretch
    t.inputs["Scale"].default_value = 2.2
    t.inputs["Detail"].default_value = 8
    t.inputs["Distortion"].default_value = .6
    r.color_ramp.elements[0].position, r.color_ramp.elements[1].position = .3, .72
    r.color_ramp.elements[0].color, r.color_ramp.elements[1].color = rgb(dark), rgb(light)
    l.new(co.outputs["Object"], mp.inputs[0])
    l.new(mp.outputs[0], t.inputs["Vector"])
    l.new(t.outputs[0], r.inputs[0])
    out = r.outputs[0]
    if planks:
        b, mix = n.new("ShaderNodeTexBrick"), n.new("ShaderNodeMix")
        b.inputs["Color1"].default_value = (1, 1, 1, 1)
        b.inputs["Color2"].default_value = (.78, .76, .74, 1)
        b.inputs["Mortar"].default_value = (.35, .3, .26, 1)
        b.inputs["Scale"].default_value = 1
        b.inputs["Mortar Size"].default_value = .003
        b.inputs["Brick Width"].default_value = 1.3
        b.inputs["Row Height"].default_value = .17
        mix.data_type, mix.blend_type = "RGBA", "MULTIPLY"
        mix.inputs[0].default_value = 1
        l.new(co.outputs["Object"], b.inputs["Vector"])
        l.new(out, mix.inputs[6])
        l.new(b.outputs[0], mix.inputs[7])
        out = mix.outputs[2]
    l.new(out, p.inputs["Base Color"])
    return m


FLOOR = wood("floor", "A8845F", "CDAA82", (1, 9, 1), planks=True)
OAK = wood("oak", "9A6B42", "BD8C5E")
WALNUT = wood("walnut", "5B3B27", "7E573B")
WALL = mat("wall", "A9B8AE", .9, bump=.25, scale=60)
TRIM = mat("trim", "F3EEE4", .5)
LINEN = mat("linen", "F0E8DA", .95, sheen=.3, bump=.4, scale=180)
BLANKET = mat("blanket", "D98F6C", .95, sheen=.5, bump=.5, scale=160)
SOFA = mat("sofa", "4F6F68", .9, sheen=.5, bump=.4, scale=200)
MUSTARD = mat("mustard", "D9A441", .9, sheen=.4, bump=.4, scale=200)
RUG = mat("rug", "EADFCB", 1, sheen=.5, bump=1, scale=220)
RUGLINE = mat("rugline", "C77F5E", 1, bump=1, scale=220)
BLACK = mat("black", "232326", .4)
STEEL = mat("steel", "9A9DA3", .28, metal=1)
CERAMIC = mat("ceramic", "F7F3EA", .25)
TERRA = mat("terra", "BF7350", .8)
LEAF = mat("leaf", "4E7A4C", .5)
BUSH = mat("bush", "9DB48E", 1)
SOIL = mat("soil", "3B2A20", 1, bump=1)
BULB = mat("bulb", "FFE3B8", .4, glow=9 if args.night else 1.2)
SCREEN = mat("screen", "CFE4FF", .4, glow=2.2 if args.night else 1)


# ---------------------------------------------------------------- shapes
def link(name, mesh, material=None, loc=(0, 0, 0), rot=(0, 0, 0), smooth=True, parent=None):
    o = bpy.data.objects.new(name, mesh)
    scene.collection.objects.link(o)
    o.location, o.rotation_euler, o.parent = loc, rot, parent
    if material:
        mesh.materials.append(material)
    if smooth and hasattr(mesh, "shade_smooth"):
        mesh.shade_smooth()
    return o


def soften(o, width, segments=4):
    b = o.modifiers.new("b", "BEVEL")
    b.width, b.segments, b.limit_method = width, segments, "ANGLE"
    o.modifiers.new("n", "WEIGHTED_NORMAL")
    return o


def box(size, loc, material, bevel=.012, rot=(0, 0, 0), parent=None):
    x, y, z = (s / 2 for s in size)
    v = [(a * x, b * y, c * z) for a in (-1, 1) for b in (-1, 1) for c in (-1, 1)]
    f = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]
    m = bpy.data.meshes.new("box")
    m.from_pydata(v, [], f)
    return soften(link("box", m, material, loc, rot, parent=parent), min(bevel, *(s * .48 for s in size)))


def lathe(profile, loc, material, steps=48, parent=None, rot=(0, 0, 0)):
    """A turned shape from (radius, height) pairs."""
    v, f = [], []
    for r, z in profile:
        v += [(r * cos(2 * pi * i / steps), r * sin(2 * pi * i / steps), z) for i in range(steps)]
    for k in range(len(profile) - 1):
        for i in range(steps):
            j = (i + 1) % steps
            f.append((k * steps + i, k * steps + j, (k + 1) * steps + j, (k + 1) * steps + i))
    f += [tuple(reversed(range(steps))), tuple(range(len(v) - steps, len(v)))]
    m = bpy.data.meshes.new("lathe")
    m.from_pydata(v, [], f)
    return soften(link("lathe", m, material, loc, rot, parent=parent), .004, 2)


def rod(a, b, r, material, parent=None):
    a, b = Vector(a), Vector(b)
    o = lathe([(r, 0), (r, (b - a).length)], a, material, 16, parent)
    o.rotation_euler = (b - a).to_track_quat("Z", "Y").to_euler()
    return o


def ball(r, loc, material, scale=(1, 1, 1), parent=None, power=2.0):
    n, k = 48, 24
    f = lambda x: math.copysign(abs(x) ** (2 / power), x)
    v = [(r * scale[0] * f(sin(pi * a / k)) * f(cos(2 * pi * b / n)),
          r * scale[1] * f(sin(pi * a / k)) * f(sin(2 * pi * b / n)),
          r * scale[2] * f(cos(pi * a / k))) for a in range(k + 1) for b in range(n)]
    q = [(a * n + b, a * n + (b + 1) % n, (a + 1) * n + (b + 1) % n, (a + 1) * n + b)
         for a in range(k) for b in range(n)]
    m = bpy.data.meshes.new("ball")
    m.from_pydata(v, [], [t[::-1] for t in q])
    m.validate()
    return link("ball", m, material, loc, parent=parent)


def cushion(size, loc, material, rot=(0, 0, 0), parent=None):
    o = ball(.5, loc, material, size, parent, power=4.2)
    o.rotation_euler = rot
    return o


def curve(points, r, material, parent=None, loc=(0, 0, 0)):
    c = bpy.data.curves.new("curve", "CURVE")
    c.dimensions, c.bevel_depth, c.bevel_resolution, c.use_fill_caps = "3D", r, 4, True
    s = c.splines.new("BEZIER")
    s.bezier_points.add(len(points) - 1)
    for p, q in zip(s.bezier_points, points):
        p.co, p.handle_left_type, p.handle_right_type = q, "AUTO", "AUTO"
    return link("curve", c, material, loc, parent=parent)


# ---------------------------------------------------------------- the room: back wall y=4, left wall x=0
W, D, H = 6.0, 4.0, 2.35
WIN = (3.75, 5.35, .95, 1.95)
box((W + .2, D + .2, .16), (W / 2 - .1, D / 2, -.08), TRIM, .02)
box((W, D, .02), (W / 2, D / 2, 0), FLOOR, .001)
box((.16, D + .16, H), (-.08, D / 2 + .08, H / 2), WALL, .01)
for x0, x1, z0, z1 in ((0, WIN[0], 0, H), (WIN[1], W, 0, H), (WIN[0], WIN[1], 0, WIN[2]), (WIN[0], WIN[1], WIN[3], H)):
    box((x1 - x0, .16, z1 - z0), ((x0 + x1) / 2, D + .08, (z0 + z1) / 2), WALL, .0005)
box((W, .02, .09), (W / 2, D - .01, .055), TRIM)
box((.02, D, .09), (.01, D / 2, .055), TRIM)
wx, wz, ww, wh = (WIN[0] + WIN[1]) / 2, (WIN[2] + WIN[3]) / 2, WIN[1] - WIN[0], WIN[3] - WIN[2]
for x in (WIN[0], wx, WIN[1]):
    box((.05, .1, wh + .05), (x, D + .04, wz), TRIM)
for z in (WIN[2], wz + .1, WIN[3]):
    box((ww + .04, .09, .046), (wx, D + .04, z), TRIM)
box((ww + .2, .2, .035), (wx, D - .05, WIN[2] - .035), TRIM)


def drape(x0, x1):
    n, k = 60, 12
    v = [(x0 + (x1 - x0) * i / n, D - .09 + .028 * sin(i * 1.15 + .25 * sin(j)), 2.12 - 1.35 * j / k)
         for j in range(k + 1) for i in range(n + 1)]
    f = [(j * (n + 1) + i, j * (n + 1) + i + 1, (j + 1) * (n + 1) + i + 1, (j + 1) * (n + 1) + i)
         for j in range(k) for i in range(n)]
    m = bpy.data.meshes.new("drape")
    m.from_pydata(v, [], f)
    link("drape", m, LINEN)


drape(3.42, 3.82)
drape(5.28, 5.68)
rod((3.35, D - .09, 2.13), (5.75, D - .09, 2.13), .013, OAK)

# desk; Muse sits at x=.72 and faces +x
DESK = .47
box((.62, 1.25, .035), (1.42, 3.1, DESK), OAK, .012)
for x in (1.17, 1.67):
    for y in (2.54, 3.66):
        rod((x, y, 0), (x, y, DESK), .018, OAK)
laptop = box((.24, .34, .014), (1.30, 3.1, DESK + .026), STEEL, .006)
lid = box((.012, .34, .23), (1.455, 3.1, DESK + .137), STEEL, .005, (0, math.radians(14), 0))
box((.003, .315, .2), (-.0075, 0, 0), SCREEN, .001, parent=lid)
box((.15, .28, .002), (-.02, 0, .008), BLACK, .001, parent=laptop)
lathe([(.036, 0), (.04, .075), (.034, .075), (.032, .01)], (1.38, 2.72, DESK + .018), TERRA)
rod((1.55, 3.52, DESK), (1.60, 3.52, DESK + .3), .008, BLACK)
rod((1.60, 3.52, DESK + .3), (1.42, 3.42, DESK + .42), .008, BLACK)
lathe([(.06, 0), (.06, .015)], (1.55, 3.52, DESK + .018), BLACK)
lathe([(.065, 0), (.03, .08), (.012, .09)], (1.40, 3.41, DESK + .36), MUSTARD, rot=(0, .35, 0))
ball(.026, (1.40, 3.41, DESK + .375), BULB)
for i, (h, c) in enumerate(((.03, MUSTARD), (.024, SOFA), (.03, TERRA))):
    box((.16, .22, h), (1.60, 2.72, DESK + .035 + i * .029), c, .003, (0, 0, .1 * i))
# chair
box((.40, .42, .06), (.70, 3.1, .235), MUSTARD, .03)
box((.05, .40, .34), (.455, 3.1, .47), MUSTARD, .025, (0, -.12, 0))
for a in (-1, 1):
    for b in (-1, 1):
        rod((.70 + a * .15, 3.1 + b * .16, .22), (.70 + a * .19, 3.1 + b * .2, .01), .014, OAK)

# pictures and a shelf on the left wall
for y, z, w, h, c in ((3.25, 1.55, .5, .62, TERRA), (2.62, 1.68, .36, .36, SOFA), (2.62, 1.27, .36, .28, MUSTARD)):
    box((.025, w, h), (.015, y, z), OAK, .004)
    box((.01, w - .05, h - .05), (.026, y, z), CERAMIC, .002)
    lathe([(min(w, h) * .27, 0), (min(w, h) * .27, .004)], (.031, y + .02, z - .03), c, rot=(0, pi / 2, 0))
box((.2, 1.1, .03), (.1, 1.3, 1.42), OAK)
y = .86
while y < 1.42:
    t, h = random.uniform(.025, .05), random.uniform(.17, .25)
    box((.14, t, h), (.1, y + t / 2, 1.435 + h / 2), random.choice((TERRA, SOFA, MUSTARD, LINEN, WALNUT)), .003)
    y += t + .003
lathe([(.04, 0), (.06, .06), (.045, .14), (.025, .17), (.03, .19)], (.1, 1.68, 1.435), CERAMIC)


def plant(at, size, leaves, pot=TERRA):
    x, y, z = at
    lathe([(.1 * size, 0), (.14 * size, .2 * size), (.125 * size, .2 * size), (.12 * size, .17 * size)], at, pot)
    lathe([(.12 * size, 0), (.12 * size, .005)], (x, y, z + .165 * size), SOIL)
    for i in range(leaves):
        a = i * 2.399 + random.uniform(-.2, .2)
        h, reach = random.uniform(.45, 1.0) * size, random.uniform(.15, .38) * size
        tip = Vector((x + reach * cos(a), y + reach * sin(a), z + .17 * size + h))
        root = Vector((x, y, z + .16 * size))
        curve([(0, 0, 0), (tip - root) * .5 + Vector((0, 0, .08 * size)), tip - root], .005 * size, LEAF, loc=root)
        n, long, wide = 10, .30 * size, .085 * size
        v, f = [], []
        for k in range(n + 1):
            u = k / n
            half = wide * sin(pi * u ** .8) * (1 - .25 * u)
            v += [(long * u, s * half, .05 * size * sin(pi * u) - .13 * size * u * u + abs(s) * .018 * size) for s in (-1, 0, 1)]
        for k in range(n):
            f += [(k * 3 + s, k * 3 + s + 1, k * 3 + s + 4, k * 3 + s + 3) for s in (0, 1)]
        m = bpy.data.meshes.new("leaf")
        m.from_pydata(v, [], f)
        o = link("leaf", m, LEAF, tip, (random.uniform(-.3, .3), random.uniform(-.2, .3), a))
        o.modifiers.new("s", "SUBSURF").render_levels = 2


plant((.36, 2.12, 0), 1.0, 15, CERAMIC)
plant((5.72, 3.72, 0), 1.15, 13)

# sofa along the left wall, Muse sits at y=1.3 and faces +x
box((.74, 1.66, .16), (.46, 1.3, .13), SOFA, .05)
box((.2, 1.66, .5), (.17, 1.3, .32), SOFA, .08)
for y in (.51, 2.09 - .0):
    box((.72, .16, .34), (.47, y, .22), SOFA, .07)
for y in (.95, 1.65):
    cushion((.56, .70, .14), (.52, y, .235), SOFA)
cushion((.13, .34, .32), (.38, 1.86, .42), MUSTARD, (0, -.25, .1))
cushion((.12, .32, .30), (.38, .74, .41), LINEN, (0, -.25, -.12))
for x in (.16, .76):
    for y in (.55, 2.05):
        rod((x, y, 0), (x, y, .07), .018, OAK)
# rug, table, lamp
lathe([(1.0, 0), (1.0, .014)], (1.75, 1.35, .01), RUG, 96)
for r in (.62, .86):
    c = curve([(r * cos(a * pi / 8), r * sin(a * pi / 8), 0) for a in range(16)], .009, RUGLINE, loc=(1.75, 1.35, .021))
    c.data.splines[0].use_cyclic_u = True
lathe([(.33, 0), (.33, .028)], (1.62, 1.35, .26), OAK, 72)
for a in range(3):
    rod((1.62 + .2 * cos(a * 2.1 + .4), 1.35 + .2 * sin(a * 2.1 + .4), .27),
        (1.62 + .28 * cos(a * 2.1 + .4), 1.35 + .28 * sin(a * 2.1 + .4), .02), .014, OAK)
lathe([(.09, 0), (.125, .014), (.12, .018), (.085, .006)], (1.55, 1.18, .29), CERAMIC)
for a in (0, 2.2, 4.1):
    ball(.028, (1.55 + .042 * cos(a), 1.18 + .042 * sin(a), .315), TERRA, (1, 1, .6))
box((.2, .15, .028), (1.70, 1.50, .303), TERRA, .003, (0, 0, .4))
lathe([(.12, 0), (.12, .018)], (.32, .22, .01), BLACK)
rod((.32, .22, .02), (.32, .22, 1.12), .009, BLACK)
ball(.125, (.32, .22, 1.22), BULB)

# sideboard with a record player
box((1.25, .4, .36), (2.62, 3.76, .30), WALNUT, .012)
for i in range(3):
    box((.395, .012, .31), (2.21 + i * .41, 3.556, .30), WALNUT, .005)
    ball(.012, (2.35 + i * .41, 3.545, .33), STEEL)
for x in (2.1, 3.14):
    for y in (3.62, 3.9):
        rod((x, y, 0), (x, y, .13), .015, BLACK)
box((.42, .33, .06), (2.62, 3.76, .515), OAK, .012)
record = lathe([(.14, 0), (.14, .006)], (2.58, 3.76, .55), BLACK, 72)
lathe([(.045, 0), (.045, .002)], (0, 0, .006), TERRA, parent=record)
box((.012, .03, .001), (.02, .012, .0085), CERAMIC, .0002, parent=record)
curve([(2.78, 3.86, .57), (2.77, 3.74, .575), (2.69, 3.68, .565)], .005, STEEL)
for x in (2.16, 3.08):
    box((.17, .17, .27), (x, 3.78, .615), WALNUT, .01)
    lathe([(.055, 0), (.03, .008), (.012, .004)], (x, 3.694, .59), BLACK, rot=(pi / 2, 0, 0))
    lathe([(.025, 0), (.012, .006)], (x, 3.694, .69), BLACK, rot=(pi / 2, 0, 0))
lathe([(.22, 0), (.22, .02)], (2.62, 3.985, 1.62), OAK, 72, rot=(pi / 2, 0, 0))
lathe([(.2, 0), (.2, .004)], (2.62, 3.964, 1.62), CERAMIC, 72, rot=(pi / 2, 0, 0))
rod((2.62, 3.955, 1.62), (2.62, 3.955, 1.76), .006, BLACK)
rod((2.62, 3.955, 1.62), (2.53, 3.955, 1.58), .008, BLACK)

# bed under the window; the pillow is on the right
BED = .34
box((1.75, .98, .16), (4.62, 3.36, .15), OAK, .02)
box((.06, 1.04, .62), (5.50, 3.36, .33), OAK, .025)
cushion((1.68, .94, .19), (4.62, 3.36, BED - .095), LINEN)
cushion((.40, .66, .15), (5.20, 3.36, BED + .04), LINEN, (0, .12, 0))
for x in (3.85, 5.42):
    for y in (2.95, 3.77):
        rod((x, y, 0), (x, y, .1), .025, OAK)
SLEEPING = args.shot == "sleep"


def cover(rise):
    """The blanket: flat, or over a sleeping Muse, which [rise] lifts a little."""
    n, k = 70, 70
    v = []
    for j in range(k + 1):
        for i in range(n + 1):
            u, s = i / n, 2 * j / k - 1
            x, y = 3.80 + u * 1.02, s * .62
            over = max(0, abs(y) - .47)
            z = BED + .035 - (over * 1.6 + 6 * over * over)
            if SLEEPING:
                length = 1 / (1 + math.exp(-(x - 4.12) * 22))
                z += (.52 + .02 * rise) * length * max(0, 1 - (y / .56) ** 2) ** .6
            z += .012 * noise.noise((x * 7, y * 7, 1)) + .006 * noise.noise((x * 16, y * 16, 3))
            v.append((x, 3.36 + math.copysign(min(abs(y), .49 + over * .25), y), z))
    f = [(j * (n + 1) + i, j * (n + 1) + i + 1, (j + 1) * (n + 1) + i + 1, (j + 1) * (n + 1) + i)
         for j in range(k) for i in range(n)]
    return v, f


m = bpy.data.meshes.new("cover")
m.from_pydata(*[cover(0)[0], [], cover(0)[1]])
blanket = link("cover", m, BLANKET)
blanket.shape_key_add(name="Basis")
breath = blanket.shape_key_add(name="breath")
for p, co in zip(breath.data, cover(1)[0]):
    p.co = co
solid = blanket.modifiers.new("t", "SOLIDIFY")
solid.thickness, solid.offset = .035, 1
blanket.modifiers.new("s", "SUBSURF").render_levels = 1


# ---------------------------------------------------------------- Muse: 1 tall, faces -y
BODY = [(.05, .17), (.09, .235), (.17, .285), (.28, .312), (.38, .313), (.48, .295), (.57, .275), (.66, .272),
        (.76, .278), (.84, .262), (.91, .218), (.96, .155), (.99, .085), (1.0, .02)]
SHOULDER, HAND = Vector((.235, 0, .54)), Vector((.52, -.02, .33))  # clear of the body, or the two would melt together
HIP, SOLE = Vector((.115, -.01, .13)), Vector((.118, -.03, .035))


def tube(a, b, ra, rb):
    n = 12
    parts = []
    for i in range(n + 1):
        t = i / n
        parts.append(ball(ra + (rb - ra) * t, a.lerp(b, t), None))
    return parts


pieces = [lathe([(r, z) for z, r in BODY], (0, 0, 0), None)]
pieces[0].modifiers.clear()
pieces[0].scale = (1, .84, 1)
for s in (1, -1):
    flip = Vector((s, 1, 1))
    pieces += tube(SHOULDER * flip, HAND * flip, .075, .083)
    pieces += tube(HIP * flip, SOLE * flip, .10, .088)
    pieces.append(ball(.09, SOLE * flip + Vector((0, -.03, -.0)), None, (1, 1.1, .45)))
bpy.ops.object.select_all(action="DESELECT")
for o in pieces:
    o.select_set(True)
bpy.context.view_layer.objects.active = pieces[0]
bpy.ops.object.transform_apply(location=False)
bpy.ops.object.join()
muse = bpy.context.object
r = muse.modifiers.new("r", "REMESH")
r.mode, r.voxel_size = "VOXEL", .014
s = muse.modifiers.new("s", "SMOOTH")
s.factor, s.iterations = .5, 9
for k in ("r", "s"):
    bpy.ops.object.modifier_apply(modifier=k)
muse.data.shade_smooth()

FACE, FACE_SIZE, POWER = Vector((0, -.150, .765)), Vector((.188, .105, .138)), 2.7


def front(x, z):
    """The front of the body, on which the face lies."""
    total = 0
    for k in range(-3, 4):
        q = min(1, max(BODY[0][0], z + k * .012))
        total += next(r0 + (r1 - r0) * (q - z0) / (z1 - z0) for (z0, r0), (z1, r1) in zip(BODY, BODY[1:]) if z0 <= q <= z1)
    return -.84 * math.sqrt(max(0, (total / 7) ** 2 - x * x))


def on_face(x, z):
    return front(x, z) - .008


step = lambda a, b, x: (lambda t: t * t * (3 - 2 * t))(min(1, max(0, (x - a) / (b - a))))
groups = {k: muse.vertex_groups.new(name=k) for k in ("body", "head", "arm.L", "arm.R", "leg.L", "leg.R", "fur", "short")}
for v in muse.data.vertices:
    p = v.co
    side = "L" if p.x > 0 else "R"
    q = Vector((abs(p.x), p.y, p.z))
    axis = HAND - SHOULDER
    t = min(1.2, max(-.1, (q - SHOULDER).dot(axis) / axis.length_squared))
    near = (q - SHOULDER - axis * t).length
    arm = step(.125, .095, near) * step(.0, .35, t) * step(.24, .31, q.x)
    # The side of the body below the arm stays with the body.
    wide = next((r0 + (r1 - r0) * (p.z - z0) / (z1 - z0) for (z0, r0), (z1, r1) in zip(BODY, BODY[1:]) if z0 <= p.z <= z1), .17)
    arm *= step(-.004, .035, math.hypot(q.x, q.y / .84) - wide)
    if q.x > .40:
        arm = 1
    leg = step(.12, .07, p.z) if q.x < .3 else 0
    head = step(.52, .66, p.z)
    groups["arm." + side].add([v.index], arm, "REPLACE")
    groups["leg." + side].add([v.index], leg * (1 - arm), "REPLACE")
    groups["head"].add([v.index], head * (1 - arm), "REPLACE")
    groups["body"].add([v.index], (1 - head) * (1 - arm) * (1 - leg), "REPLACE")
    f = 9 if p.y > -.05 else (abs(p.x / FACE_SIZE.x) ** POWER + abs((p.z - FACE.z) / FACE_SIZE.z) ** POWER) ** (1 / POWER)
    groups["fur"].add([v.index], 0 if f < .97 or p.z < .012 else 1, "REPLACE")
    groups["short"].add([v.index], .45 + .55 * step(.95, 1.35, f), "REPLACE")

arm_data = bpy.data.armatures.new("rig")
rig = link("rig", arm_data)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode="EDIT")
for name, a, b, parent in (("body", (0, 0, .1), (0, 0, .55), None), ("head", (0, 0, .55), (0, 0, 1), "body")) + tuple(
        (f"{k}.{n}", a * Vector((s, 1, 1)), b * Vector((s, 1, 1)), "body")
        for k, a, b in (("arm", SHOULDER, HAND), ("leg", HIP, SOLE)) for n, s in (("L", 1), ("R", -1))):
    e = arm_data.edit_bones.new(name)
    e.head, e.tail = a, b
    if parent:
        e.parent = arm_data.edit_bones[parent]
bpy.ops.object.mode_set(mode="OBJECT")
muse.parent = rig
muse.modifiers.new("rig", "ARMATURE").object = rig
hands = {}
for n, s in (("L", 1), ("R", -1)):
    e = bpy.data.objects.new("hand." + n, None)
    scene.collection.objects.link(e)
    e.parent, e.location = rig, HAND * Vector((s, 1, 1))
    hands[n] = e
    c = rig.pose.bones["arm." + n].constraints.new("STRETCH_TO")
    c.target, c.volume, c.rest_length = e, "NO_VOLUME", (HAND - SHOULDER).length
for b in rig.pose.bones:
    b.rotation_mode = "XYZ"

FUR = mat("fur", "DCC3A3", .75, sheen=.3)
n, l = FUR.node_tree.nodes, FUR.node_tree.links
info, ramp = n.new("ShaderNodeHairInfo"), n.new("ShaderNodeValToRGB")
ramp.color_ramp.elements[0].color, ramp.color_ramp.elements[1].color = rgb("DCBB92"), rgb("FFEFD8")
l.new(info.outputs["Intercept"], ramp.inputs[0])
l.new(ramp.outputs[0], n["Principled BSDF"].inputs["Base Color"])
UNDER = mat("under", "EED6B4", 1, sheen=.6, bump=1, scale=90)
muse.data.materials.clear()
muse.data.materials.append(UNDER)
muse.data.materials.append(FUR)
muse.modifiers.new("fur", "PARTICLE_SYSTEM")
ps = muse.particle_systems[0]
h = ps.settings
h.type, h.count, h.hair_length, h.hair_step = "HAIR", 16000, .02, 3
h.material = 2
h.child_type, h.rendered_child_count, h.child_length = "INTERPOLATED", 7, 1
h.roughness_1, h.roughness_1_size, h.roughness_2, h.roughness_endpoint = .002, .3, .002, .003
h.clump_factor = .25
h.normal_factor = .0052  # this, not hair_length, sets how long the fur is
h.object_align_factor = (0, 0, -.0028)
h.factor_random = .0012
h.render_step = 1
h.root_radius, h.tip_radius, h.radius_scale = 1, .3, .0016
h.use_modifier_stack = False
ps.vertex_group_density, ps.vertex_group_length = "fur", "short"

# the face
head = bpy.data.objects.new("face", None)
scene.collection.objects.link(head)
head.parent, head.parent_type, head.parent_bone = rig, "BONE", "head"
head.location = (0, -.45, 0)  # a bone's children hang from its tip
head.rotation_euler = (-pi / 2, 0, 0)
bpy.context.view_layer.update()
head.matrix_world = rig.matrix_world.copy()
skin = mat("skin", "F6D9B8", .55)
skin.node_tree.nodes["Principled BSDF"].inputs["Subsurface Weight"].default_value = .15
skin.node_tree.nodes["Principled BSDF"].inputs["Subsurface Radius"].default_value = (.04, .02, .01)
a = skin.node_tree.nodes.new("ShaderNodeVertexColor")
a.layer_name = "Col"
skin.node_tree.links.new(a.outputs[0], skin.node_tree.nodes["Principled BSDF"].inputs["Base Color"])
plate = ball(1, FACE, skin, FACE_SIZE, head, POWER)
for v in plate.data.vertices:  # laid on the curve of the body, its rim inside the fur
    u = min(1, abs(v.co.x / FACE_SIZE.x) ** POWER + abs(v.co.z / FACE_SIZE.z) ** POWER)
    v.co.y = front(v.co.x, v.co.z + FACE.z) - FACE.y + (-.008 + .012 * u ** 3 if v.co.y < 0 else .03)
col = plate.data.color_attributes.new("Col", "FLOAT_COLOR", "POINT")
base, blush = Vector(rgb("F6D9B8")), Vector(rgb("EE8F80"))
for v, c in zip(plate.data.vertices, col.data):
    d = math.hypot((abs(v.co.x) - .125) / .042, (v.co.z + .032) / .032)
    c.color = base.lerp(blush, .75 * math.exp(-d * d))
INK = mat("ink", "0B0A0A", .12)
GLINT = mat("glint", "FFFFFF", .3, glow=1)
eyes = []
for s in (1, -1):
    e = ball(.0195, (s * .083, on_face(.083, .782) - .001, .782), INK, (.92, .38, 1.1), head)
    e["glint"] = ball(.0048, (-.006, -.0064, .0085), GLINT, parent=e)
    eyes.append(e)
mz = .738
curve([(x, on_face(x, mz) - .001, mz - .011 * (1 - (x / .027) ** 2)) for x in (-.027, -.014, 0, .014, .027)], .0032, INK, head)


# ---------------------------------------------------------------- what Muse does
def wave(t, times, phase=0.0):
    """Goes round a whole number of times in the clip, so the clip can repeat."""
    return sin(2 * pi * (times * t / LENGTH + phase))


def blink(t, at):
    return 1 - .9 * max(math.exp(-((t - b) / .07) ** 2) for b in at)


def pulse(t, a, b, soft=.5):
    return step(a, a + soft, t) * (1 - step(b - soft, b, t))


bones = rig.pose.bones
props = []


def turn(bone, x=0.0, y=0.0, z=0.0):
    """Nod forward (x), turn to its left (y), lean (z), in degrees."""
    bones[bone].rotation_euler = [math.radians(k) for k in (x, y, z)]


def sit():
    for n in "LR":
        bones["leg." + n].rotation_euler = (math.radians(-78), 0, 0)


def book():
    root = bpy.data.objects.new("book", None)
    scene.collection.objects.link(root)
    root.parent = rig
    for s in (1, -1):
        box((.20, .008, .25), (s * .097, 0, 0), TERRA, .002, (0, 0, s * .30), root)
        box((.187, .012, .235), (s * .093, .010, 0), CERAMIC, .002, (0, 0, s * .30), root)
    hinge = bpy.data.objects.new("hinge", None)
    scene.collection.objects.link(hinge)
    hinge.parent, hinge.location = root, (0, .016, 0)
    box((.18, .0015, .228), (.092, 0, 0), CERAMIC, .0005, parent=hinge)
    return root, hinge


def cup():
    c = lathe([(.050, 0), (.058, .115), (.051, .115), (.046, .014)], (0, 0, 0), TERRA, parent=rig)
    curve([(.055, 0, .092), (.092, 0, .078), (.090, 0, .042), (.052, 0, .028)], .008, TERRA, c)
    return c


shot = args.shot
if shot in ("work", "room"):
    rig.location, rig.rotation_euler = (.73, 3.1, .20), (0, 0, pi / 2)
    sit()

    def act(t):
        look = pulse(t, 5.4, 8.2, .6)
        turn("body", 5 + 1.0 * wave(t, 3), 0, 1.2 * wave(t, 2))
        turn("head", 7 - 9 * look + 1.6 * wave(t, 5), -34 * look, 7 * look + 1.5 * wave(t, 2, .2))
        for n, s, p in (("L", 1, 0), ("R", -1, .5)):
            tap = (1 - look) * max(0, wave(t, 22, p)) * (.6 + .4 * wave(t, 3, p))
            hands[n].location = (s * (.10 + .02 * wave(t, 4, p)), -.43 - .02 * wave(t, 3, p), .385 + .035 * tap)
        for e in eyes:
            e.scale.z = blink(t, (1.6, 4.9, 6.9, 9.2))
        record.rotation_euler.z = -2 * pi * 5 * t / LENGTH
elif shot == "read":
    rig.location, rig.rotation_euler = (.56, 1.3, .235), (0, 0, pi / 2)
    sit()
    pages, leaf = book()

    def act(t):
        flip = step(6.0, 7.1, t)
        scan = wave(t, 4)
        glance = pulse(t, 8.6, 11.2, .6)
        turn("body", 2 + 1.0 * wave(t, 3), 0, .8 * wave(t, 2))
        turn("head", 13 - 13 * glance, 5 * scan * (1 - glance) - 25 * glance, 5 * glance)
        lift = .008 * wave(t, 3)
        pages.location = (0, -.36, .40 + lift)
        pages.rotation_euler = (math.radians(41), 0, 0)  # open towards Muse's eyes
        leaf.rotation_euler.z = .30 + (pi - .60) * flip if t < 11.9 else .30
        reach = pulse(t, 5.3, 7.4, .6)
        hands["L"].location = (.20 - .25 * step(6, 7.1, t) * reach, -.33 - .04 * reach, .37 + lift + .12 * reach)
        hands["R"].location = (-.20, -.33, .37 + lift)
        for e in eyes:
            e.scale.z = blink(t, (1.9, 5.0, 9.3, 10.2))
elif shot == "music":
    rig.location, rig.rotation_euler = (2.62, 2.92, .012), (0, 0, math.radians(14))

    def act(t):
        beat = wave(t, 4)
        dip = abs(wave(t, 4, .25))
        rig.location.z = .012 + .012 * dip
        turn("body", 0, 6 * beat, 6 * beat)
        turn("head", 3 * wave(t, 8), 8 * wave(t, 2), 9 * wave(t, 4, -.06))
        for n, s in (("L", 1), ("R", -1)):
            hands[n].location = (s * (.41 + .02 * dip), -.08 - .05 * s * beat, .34 + .07 * s * beat + .03 * dip)
            bones["leg." + n].rotation_euler.x = 0
        for e in eyes:
            e.scale.z = blink(t, (1.1, 4.6, 4.9, 7.0))
        record.rotation_euler.z = -2 * pi * 4 * t / LENGTH
elif shot == "tea":
    rig.location, rig.rotation_euler = (.56, 1.3, .235), (0, 0, pi / 2)
    sit()
    mug = cup()

    def act(t):
        sip = max(pulse(t, 1.4, 4.2, .9), pulse(t, 6.4, 8.8, .9))
        turn("body", 1 - 3 * sip + .8 * wave(t, 3), 0, .8 * wave(t, 2))
        turn("head", 5 - 9 * sip, -20 * pulse(t, 4.3, 6.5, .6), 3 * wave(t, 2))
        y, z = -.40 + .008 * sip, .40 + .265 * sip
        mug.location = (0, y, z)
        mug.rotation_euler = (math.radians(-49) * sip, 0, 0)
        for n, s in (("L", 1), ("R", -1)):
            hands[n].location = (s * .135, y + .05 + .03 * sip, z + .02 - .08 * sip)
        for e in eyes:
            e.scale.z = min(blink(t, (.7, 5.2, 9.4)), 1 - .85 * step(.75, .98, sip))
else:
    rig.location, rig.rotation_euler = (4.32, 3.40, BED + .22), (-pi / 2, 0, -pi / 2)
    rig.rotation_euler = (Matrix.Rotation(math.radians(58), 3, "X") @ rig.rotation_euler.to_matrix()).to_euler()

    def act(t):
        b = .5 + .5 * wave(t, 2, -.25)
        breath.value = b * 1.6
        turn("body", 0, 0, 0)
        turn("head", 5 + 1.2 * b, 0, 0)
        for n, s in (("L", 1), ("R", -1)):
            hands[n].location = (s * .10, -.30, .36)
        for e in eyes:
            e.scale.z = .13

# ---------------------------------------------------------------- light and camera
world = bpy.data.worlds.new("w")
scene.world = world
world.use_nodes = True
bg = world.node_tree.nodes["Background"]
bg.inputs[0].default_value = rgb("3A4878" if args.night else "DDE9F6")
bg.inputs[1].default_value = .5 if args.night else .62


# seen directly, around the room, it is a plain colour
n, l = world.node_tree.nodes, world.node_tree.links
path, seen, mixed = n.new("ShaderNodeLightPath"), n.new("ShaderNodeBackground"), n.new("ShaderNodeMixShader")
seen.inputs[0].default_value = rgb("1C2340" if args.night else "F1EADF")
l.new(path.outputs["Is Camera Ray"], mixed.inputs[0])
l.new(bg.outputs[0], mixed.inputs[1])
l.new(seen.outputs[0], mixed.inputs[2])
l.new(mixed.outputs[0], n["World Output"].inputs[0])


def lamp(kind, loc, energy, color, size=.1, aim=None, angle=None):
    d = bpy.data.lights.new("l", kind)
    d.energy, d.color = energy, rgb(color)[:3]
    if kind == "AREA":
        d.size = size
    elif kind == "SUN":
        d.angle = angle
    else:
        d.shadow_soft_size = size
    o = bpy.data.objects.new("l", d)
    scene.collection.objects.link(o)
    o.location = loc
    if aim:
        o.rotation_euler = (Vector(aim) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()


if args.night:
    lamp("POINT", (.32, .22, 1.22), 60, "FFC98A", .125)
    lamp("POINT", (1.40, 3.40, DESK + .30), 9, "FFC98A", .03)
    lamp("SUN", (8, 9, 6), .5, "8FA8FF", aim=(3.4, 2.4, 0), angle=.03)
    lamp("AREA", (5, -3, 4), 190, "FFDDBB", 3, (2, 2.4, .5))
    if shot in ("tea", "read"):
        lamp("AREA", (2.7, 2.2, 1.7), 22, "FFD2A0", .9, (.6, 1.3, .7))
    if shot in ("music", "sleep"):
        lamp("POINT", (3.40, 3.62, .95), 9 if shot == "sleep" else 14, "FFC98A", .06)
else:
    lamp("SUN", (6.6, 8.5, 5.6), 5.5, "FFE2BA", aim=(3.0, 2.4, 0), angle=.02)
    lamp("AREA", (5.5, -3.5, 4), 150, "FFF1E0", 4, (2, 2.4, .5))
# the garden outside the window
sky = mat("sky", "141C3A" if args.night else "CFE6F7", 1, glow=.12 if args.night else 1.6)
box((9, .02, 5), (4.6, 9, 1), sky, .001).visible_shadow = False
for i in range(9):
    x = 2.6 + i * .52 + random.uniform(-.1, .1)
    o = ball(random.uniform(.45, .7), (x, 7.2, random.uniform(.0, .45)), BUSH, (1, .6, 1.2))
    o.visible_shadow = False

VIEWS = {  # from, to, focal length, drift
    "work": ((3.35, 1.40, 1.15), (1.15, 2.96, .66), 36, .16),
    "read": ((3.10, .35, 1.0), (.70, 1.34, .66), 35, .16),
    "tea": ((3.05, 2.45, 1.0), (.70, 1.24, .66), 35, .14),
    "music": ((2.75, -.10, .92), (2.68, 3.3, .62), 38, .16),
    "sleep": ((4.35, 1.30, 1.45), (4.75, 3.36, .58), 34, .10),
    "room": ((8.4, -5.0, 4.9), (3.0, 2.2, .66), 47, .35),
}
eye, target, focal, drift = VIEWS[shot]
cam = bpy.data.cameras.new("cam")
cam.lens = focal
camera = bpy.data.objects.new("cam", cam)
scene.collection.objects.link(camera)
scene.camera = camera
if shot != "room":
    cam.dof.use_dof, cam.dof.aperture_fstop = True, 1.6
    cam.dof.focus_distance = (Vector(eye) - Vector(target)).length


def pose(t):
    act(t)
    for e in eyes:
        e["glint"].hide_render = e.scale.z < .4
    camera.location = Vector(eye) + drift * Vector((wave(t, 1), .6 * wave(t, 1), .35 * wave(t, 1, .25)))
    camera.rotation_euler = (Vector(target) - camera.location).to_track_quat("-Z", "Y").to_euler()


# ---------------------------------------------------------------- render
scene.render.engine = "CYCLES"
cycles = scene.cycles
prefs = bpy.context.preferences.addons["cycles"].preferences
for kind in ("OPTIX", "CUDA"):
    try:
        prefs.compute_device_type = kind
        prefs.get_devices()
        if any(d.type == kind for d in prefs.devices):
            break
    except TypeError:
        continue
for d in prefs.devices:
    d.use = d.type != "CPU"
print("device", prefs.compute_device_type, flush=True)
cycles.device = "GPU"
cycles.samples, cycles.use_adaptive_sampling, cycles.adaptive_threshold = args.samples, True, .03
cycles.use_denoising, cycles.denoiser = True, "OPENIMAGEDENOISE"
cycles.max_bounces, cycles.diffuse_bounces, cycles.glossy_bounces = 5, 3, 2
cycles.sample_clamp_indirect = 4
scene.render.use_persistent_data = True
scene.render.resolution_x, scene.render.resolution_y = args.width, args.height
scene.render.fps = FPS
scene.view_settings.view_transform = "AgX"
scene.view_settings.look = "AgX - Medium High Contrast"
scene.view_settings.exposure = .8 if args.night else .7
scene.render.image_settings.file_format = "PNG"

first, count = (int(k) for k in args.part.split("/"))
frames = [round(args.still * FPS)] if args.still is not None else range(first, LENGTH * FPS, count)
for f in frames:
    name = f"{shot}{'-night' if args.night else ''}" + ("" if args.still is not None else f"-{f:04d}")
    path = f"{args.out}/{name}.png"
    if args.still is None and os.path.exists(path):
        continue  # an interrupted run goes on where it stopped
    pose(f / FPS)
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)
