"""Makes assets/room3d/crab-model.js from Jumper, the crab robot of KingKong Robotics (Apache-2.0).

https://github.com/KingKongRobotics/jumper-design: robots/jumper/baseline.xml and meshes/visual/*.stl (Git LFS), all in one directory with stl/.
blender -b --factory-startup -P crab.py -- <directory> <crab-model.js>
Each part gets fewer triangles (420,000 -> about 7,000) and a colour, and keeps its joint.
"""
import base64, json, math, struct, sys
import xml.etree.ElementTree as ET
import bmesh, bpy

src, out = sys.argv[sys.argv.index("--") + 1:][:2]
COLORS = ["#DB2A1E", "#B4B8BD", "#3C3E45", "#E4E2DA", "#0B0D12"]  # shell, metal, base, pads, screen
KEEP = {"base": (900, 2), "upper_shell": (900, 0), "display_module": (140, 4), "camera": (40, 4), "tof_sensor": (40, 4), "palm": (340, 0), "finger": (180, 0),
        "finger_tip": (150, 3), "palm_pad_f": (50, 3), "palm_pad_b": (50, 3), "palm_grip_insert": (60, 3), "finger_grip_insert": (50, 3), "shoulder": (180, 0),
        "upper_arm": (170, 0), "forearm": (150, 1), "hip": (190, 0), "thigh": (150, 1), "calf": (260, 0), "foot_tip": (60, 3)}
bones, verts, index, seen = [], [], [], {}

def small(me, size):
    """Drops screws and other loose pieces, which keep the triangles that the shape needs."""
    b = bmesh.new(); b.from_mesh(me); left = set(b.verts); drop = []
    while left:
        piece, todo = set(), [left.pop()]
        while todo:
            v = todo.pop(); piece.add(v)
            for e in v.link_edges:
                w = e.other_vert(v)
                if w in left: left.discard(w); todo.append(w)
        if max(max(v.co[k] for v in piece) - min(v.co[k] for v in piece) for k in range(3)) < size: drop += piece
    if len(drop) < len(b.verts): bmesh.ops.delete(b, geom=drop, context="VERTS")
    b.to_mesh(me); b.free()

def part(link, bone, shift):
    short = link.removesuffix("_link")
    want, color = KEEP[short[3:] if short[:2] in ("LF", "RF", "LM", "RM", "LR", "RR") else short]
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.wm.stl_import(filepath=f"{src}/stl/{link}.stl")
    o = bpy.context.object; me = o.data
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT"); bpy.ops.mesh.remove_doubles(threshold=2e-5); bpy.ops.object.mode_set(mode="OBJECT")
    small(me, .045 if short == "base" else .016 if len(me.polygons) > 3000 else 0)
    if short in ("base", "display_module", "tof_sensor") or short[3:] in ("upper_arm", "forearm", "thigh", "calf"):  # folds and holes that cannot be thinned out: a new skin
        m = o.modifiers.new("r", "REMESH"); m.mode = "VOXEL"; m.voxel_size = .0011 if short != "base" else .0016
        bpy.ops.object.modifier_apply(modifier="r"); small(o.data, .03 if short == "base" else 0)
    while len(o.data.polygons) > want * 1.05:
        before = len(o.data.polygons); m = o.modifiers.new("d", "DECIMATE"); m.ratio = want / before; m.use_collapse_triangulate = True
        bpy.ops.object.modifier_apply(modifier="d")
        if len(o.data.polygons) > before * .97: break
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(38))
    me = o.data; me.calc_loop_triangles(); n = me.corner_normals
    for t in me.loop_triangles:
        for l in t.loops:
            p = me.vertices[me.loops[l].vertex_index].co; q = n[l].vector
            v = struct.pack("<3h3bBBx", *(round((p[k] + shift[k]) * 1e5) for k in range(3)), *(round(q[k] * 127) for k in range(3)), color, bone)
            index.append(seen.setdefault(v, len(seen)))
            if seen[v] == len(verts): verts.append(v)
    print("part", link, len(me.loop_triangles), [round(d, 3) for d in o.dimensions])

def walk(b, bone, shift):
    here = [float(x) for x in (b.get("pos") or "0 0 0").split()]; j = b.find("joint"); shift = [a + c for a, c in zip(shift, here)]
    if j is not None or bone is None:
        bones.append({"name": j.get("name").removesuffix("_joint") if j is not None else "base", "parent": -1 if bone is None else bone, "at": [round(x, 5) for x in shift],
                      "axis": [round(float(x)) for x in j.get("axis").split()] if j is not None else [0, 0, 1], "range": [float(x) for x in j.get("range").split()] if j is not None else [0, 0]})
        bone, shift = len(bones) - 1, [0, 0, 0]
    part(b.get("name"), bone, shift)
    for c in b.findall("body"): walk(c, bone, shift)

walk(ET.parse(src + "/baseline.xml").getroot().find("worldbody").find("body"), None, [0, 0, 0])
assert len(verts) < 65536
data = b"".join(verts)
with open(out, "w") as f:
    f.write("// Jumper, the crab robot. Copyright 2026 KingKong Robotics, Apache License 2.0 (lib/JUMPER-LICENSE, lib/JUMPER-NOTICE).\n"
            "// Changed: fewer triangles, other colours, one mesh. Made by scripts/room3d/crab.py; 12 bytes a corner: position (1/100 mm), normal, colour, bone.\n")
    f.write(f"export const COLORS = {json.dumps(COLORS)}, BONES = {json.dumps(bones)};\n")
    f.write(f'export const VERTS = "{base64.b64encode(data).decode()}", INDEX = "{base64.b64encode(struct.pack(f"<{len(index)}H", *index)).decode()}";\n')
print("triangles", len(index) // 3, "corners", len(verts), "bones", len(bones))
