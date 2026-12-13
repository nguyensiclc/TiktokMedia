"""Pin tumbler lock (Linus Yale Jr., US patent 48,475, 1865), built from code for a 9:16 structure video.

Template contract (Media Studio teardown library): blender -b -P model.py -- <shot> <outdir> [still_frame]
writes the shot's frames as <outdir>/<shot>/f0001.png ... at 1080x1920, 30 fps. The object sits in the upper
two thirds of the frame: the bottom third is kept for captions.
Shots: explode, nokey, keyin, turn, wrong
"""
import bpy, bmesh, math, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
SHOT, OUT = argv[0], argv[1]
STILL = int(argv[2]) if len(argv) > 2 else None
FPS = 30

# ---------------------------------------------------------------- dimensions (cm-ish)
PLUG_R, PLUG_LEN = 0.6, 3.4
PIN_X = [0.6, 1.2, 1.8, 2.4, 3.0]
PIN_R = 0.15
SHEAR = PLUG_R                      # the gap between plug and housing, at the top of the plug
REST = -0.2                         # a key pin's bottom with no key
TOWER_TOP = 1.75
DRIVER_LEN = 0.45
GOOD = [-0.05, 0.15, -0.15, 0.1, 0.0]          # height of the key's top edge under each pin
WRONG = [-0.05, 0.15, 0.17, 0.1, 0.0]          # third cut too shallow: that pin sticks up
KEY_PIN_LEN = [SHEAR - h for h in GOOD]        # each key pin ends exactly at the shear line on the right key
TIP_IN = 3.3                                   # key tip x when fully in

# ---------------------------------------------------------------- scene
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
sc.render.resolution_x, sc.render.resolution_y = 1080, 1920
sc.render.fps = FPS
for eng in ("BLENDER_EEVEE", "BLENDER_EEVEE_NEXT"):
    try:
        sc.render.engine = eng
        break
    except TypeError:
        pass
try:
    sc.eevee.taa_render_samples = 32
except AttributeError:
    pass
sc.view_settings.view_transform = "AgX" if "AgX" in [i.identifier for i in sc.view_settings.bl_rna.properties["view_transform"].enum_items] else "Filmic"
sc.view_settings.look = "None"

world = bpy.data.worlds.new("W"); sc.world = world
world.use_nodes = True
bg = world.node_tree.nodes["Background"]
bg.inputs[0].default_value = (0.035, 0.045, 0.075, 1); bg.inputs[1].default_value = 1.0


def mat(name, rgb, metal=0.7, rough=0.32, emit=0.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes["Principled BSDF"]
    p.inputs["Base Color"].default_value = (*rgb, 1)
    p.inputs["Metallic"].default_value = metal
    p.inputs["Roughness"].default_value = rough
    if emit:
        p.inputs["Emission Color"].default_value = (*rgb, 1)
        p.inputs["Emission Strength"].default_value = emit
    return m


M_HOUSING = mat("housing", (0.78, 0.56, 0.22))
M_PLUG = mat("plug", (0.62, 0.38, 0.16))
M_KEYPIN = mat("keypin", (0.9, 0.25, 0.12), 0.5, 0.3)
M_DRIVER = mat("driver", (0.35, 0.55, 0.9), 0.55, 0.28)
M_SPRING = mat("spring", (0.75, 0.75, 0.78), 0.9, 0.25)
M_KEY = mat("key", (0.82, 0.83, 0.86), 0.85, 0.22)
M_SHEAR = mat("shear", (1.0, 0.85, 0.2), 0.0, 0.5, emit=6.0)


def cyl_x(r, x0, x1, name, verts=64):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=x1 - x0,
                                        location=((x0 + x1) / 2, 0, 0), rotation=(0, math.pi / 2, 0))
    o = bpy.context.object; o.name = name; return o


def cyl_y(r, y0, y1, x, name, verts=40):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=y1 - y0,
                                        location=(x, (y0 + y1) / 2, 0), rotation=(math.pi / 2, 0, 0))
    o = bpy.context.object; o.name = name; return o


def box(x0, x1, y0, y1, z0, z1, name):
    bpy.ops.mesh.primitive_cube_add(size=1, location=((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2))
    o = bpy.context.object; o.name = name; o.scale = (x1 - x0, y1 - y0, z1 - z0)
    bpy.ops.object.transform_apply(scale=True); return o


def boolean(target, cutter, op, apply=True):
    m = target.modifiers.new(cutter.name, "BOOLEAN"); m.operation = op; m.object = cutter
    m.solver = "EXACT"
    if apply:
        bpy.context.view_layer.objects.active = target
        bpy.ops.object.modifier_apply(modifier=m.name)
        bpy.data.objects.remove(cutter)
    return m


def origin_bottom(o):
    """Moves the object's origin to the bottom centre of its mesh (pins grow up from there)."""
    ys = [v.co.y for v in o.data.vertices]
    # cylinders made along y are rotated; apply rotation first
    bpy.context.view_layer.objects.active = o; o.select_set(True)
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    ys = [v.co.y for v in o.data.vertices]
    lo = min(ys)
    for v in o.data.vertices:
        v.co.y -= lo
    o.location.y += lo
    o.select_set(False)


def paint(o, m):
    """One material on every face (booleans can leave extra empty slots that render white)."""
    o.data.materials.clear(); o.data.materials.append(m)
    for poly in o.data.polygons:
        poly.material_index = 0


def smooth(o, angle=40):
    bpy.context.view_layer.objects.active = o
    try:
        bpy.ops.object.shade_auto_smooth(angle=math.radians(angle))
    except Exception:
        bpy.ops.object.shade_smooth()


# housing: round shell around the plug + a tower that holds the pin chambers
housing = cyl_x(0.88, 0.0, PLUG_LEN, "housing")
boolean(housing, box(0.0, PLUG_LEN, 0.0, TOWER_TOP, -0.42, 0.42, "tower"), "UNION")
boolean(housing, cyl_x(PLUG_R + 0.015, -0.1, PLUG_LEN + 0.1, "bore"), "DIFFERENCE")
for i, x in enumerate(PIN_X):
    boolean(housing, cyl_y(PIN_R + 0.02, 0.2, TOWER_TOP - 0.08, x, f"ch{i}"), "DIFFERENCE")
paint(housing, M_HOUSING); smooth(housing)

# plug: the turning cylinder, with a face flange, a keyway and the lower pin holes
plug = cyl_x(PLUG_R, 0.0, PLUG_LEN, "plug")
boolean(plug, cyl_x(0.78, -0.16, 0.0, "flange"), "UNION")
boolean(plug, box(-0.3, PLUG_LEN + 0.1, -0.5, 0.33, -0.075, 0.075, "keyway"), "DIFFERENCE")
for i, x in enumerate(PIN_X):
    boolean(plug, cyl_y(PIN_R + 0.02, -0.3, 0.8, x, f"ph{i}"), "DIFFERENCE")
paint(plug, M_PLUG); smooth(plug)

# pins and springs
key_pins, drivers, springs = [], [], []
for i, x in enumerate(PIN_X):
    kp = cyl_y(PIN_R, 0, KEY_PIN_LEN[i], x, f"keypin{i}", 32)
    origin_bottom(kp); kp.data.materials.append(M_KEYPIN); smooth(kp); key_pins.append(kp)
    dp = cyl_y(PIN_R, 0, DRIVER_LEN, x, f"driver{i}", 32)
    origin_bottom(dp); dp.data.materials.append(M_DRIVER); smooth(dp); drivers.append(dp)
    # spring: a helix 1 unit long hanging down from its origin; scaled in y to fill the gap
    cu = bpy.data.curves.new(f"spring{i}", "CURVE"); cu.dimensions = "3D"
    sp = cu.splines.new("POLY"); turns, n = 9, 9 * 24
    sp.points.add(n)
    for k in range(n + 1):
        t = k / n; a = t * turns * 2 * math.pi
        sp.points[k].co = (0.11 * math.cos(a), -t, 0.11 * math.sin(a), 1)
    cu.bevel_depth = 0.022; cu.bevel_resolution = 3
    so = bpy.data.objects.new(f"spring{i}", cu); sc.collection.objects.link(so)
    so.location = (x, TOWER_TOP - 0.08, 0); so.data.materials.append(M_SPRING); springs.append(so)


def key_profile(cuts):
    """Top edge of the key blade as a function of u = distance back from the tip."""
    us = [TIP_IN - x for x in PIN_X]          # where each pin sits on the key when fully in
    pts = [(0.0, REST - 0.05)]
    order = sorted(range(5), key=lambda i: us[i])
    prev = None
    for i in order:
        u, h = us[i], cuts[i]
        if prev is not None:
            mid = (prev[0] + u) / 2
            pts.append((mid, max(prev[1], h) + 0.12))
        pts += [(u - 0.07, h), (u + 0.07, h)]
        prev = (u + 0.07, h)
    pts += [(us[order[-1]] + 0.35, 0.28), (TIP_IN + 0.05, 0.28)]
    return pts


def f_at(pts, u):
    if u < 0:
        return None
    for (u0, y0), (u1, y1) in zip(pts, pts[1:]):
        if u0 <= u <= u1:
            return y0 + (y1 - y0) * (u - u0) / max(u1 - u0, 1e-9)
    return pts[-1][1]


def make_key(cuts, name):
    pts = key_profile(cuts)
    bm = bmesh.new()
    outline = [(-u, y) for u, y in pts]                       # key tip at local x = 0, blade toward -x
    outline += [(-(TIP_IN + 0.05), 0.75), (-(TIP_IN + 1.25), 0.75), (-(TIP_IN + 1.25), -1.0),
                (-(TIP_IN + 0.05), -1.0), (-(TIP_IN + 0.05), -0.45), (0.0, -0.45)]
    vs = [bm.verts.new((x, y, -0.06)) for x, y in outline]
    face = bm.faces.new(vs)
    ext = bmesh.ops.extrude_face_region(bm, geom=[face])
    for v in ext["geom"]:
        if isinstance(v, bmesh.types.BMVert):
            v.co.z += 0.12
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); sc.collection.objects.link(o)
    o.data.materials.append(M_KEY)
    return o, pts


key, key_pts = make_key(GOOD if SHOT != "wrong" else WRONG, "key")

# the plug, key and key pins turn together around the x axis
pivot = bpy.data.objects.new("pivot", None); sc.collection.objects.link(pivot)
for o in [plug, key] + (key_pins if SHOT != "explode" else []):
    o.parent = pivot

# glowing line where plug meets housing (the shear line), seen in the cutaway
shear = box(0.0, PLUG_LEN, SHEAR - 0.012, SHEAR + 0.012, 0.0, 0.02, "shear")
shear.data.materials.append(M_SHEAR)

# cutaway: remove the front half (z > 0) of housing and plug
cut = box(-2, PLUG_LEN + 2, -3, 4, 0.0, 3, "cutter")
cut.hide_render = True; cut.hide_viewport = True
CUTAWAY = SHOT != "explode"
if CUTAWAY:
    boolean(housing, cut, "DIFFERENCE", apply=False)
    boolean(plug, cut, "DIFFERENCE", apply=False)
else:
    shear.hide_render = True

# lights
def light(kind, loc, energy, size, rot=None, color=(1, 1, 1)):
    d = bpy.data.lights.new(kind + str(loc), kind); d.energy = energy; d.color = color
    if kind == "AREA":
        d.size = size
    o = bpy.data.objects.new(d.name, d); sc.collection.objects.link(o); o.location = loc
    tgt = Vector((1.7, 0.4, 0)); o.rotation_euler = (tgt - Vector(loc)).to_track_quat("-Z", "Y").to_euler()


light("AREA", (6, 6, 9), 2500, 6)
light("AREA", (-5, 3, 6), 900, 5, color=(0.7, 0.8, 1.0))
light("AREA", (2, -6, -6), 700, 6, color=(1.0, 0.85, 0.7))

cam_d = bpy.data.cameras.new("cam"); cam = bpy.data.objects.new("cam", cam_d)
sc.collection.objects.link(cam); sc.camera = cam
cam_d.sensor_fit = "VERTICAL"; cam_d.lens = 85


def aim(loc, target):
    """Points the camera at target with world +Y as up (the lock stands along y)."""
    from mathutils import Matrix
    fwd = (Vector(target) - Vector(loc)).normalized()
    right = fwd.cross(Vector((0, 1, 0))).normalized()
    up = right.cross(fwd)
    m = Matrix((right, up, -fwd)).transposed()
    cam.location = loc
    cam.rotation_euler = m.to_euler()


def key_frame(o, f, **props):
    for k, v in props.items():
        setattr(o, k, v); o.keyframe_insert(k, frame=f)


# ---------------------------------------------------------------- pin physics for a key position
def place_pins(f, tip_x, cuts_pts, lift_extra=None):
    for i, x in enumerate(PIN_X):
        h = f_at(cuts_pts, tip_x - x)
        bottom = REST if h is None else max(REST, h)
        kp, dp, sp = key_pins[i], drivers[i], springs[i]
        kp.location = (x, bottom, 0); kp.keyframe_insert("location", frame=f)
        top = bottom + KEY_PIN_LEN[i]
        dp.location = (x, top, 0); dp.keyframe_insert("location", frame=f)
        gap = (TOWER_TOP - 0.08) - (top + DRIVER_LEN)
        sp.scale = (1, max(gap, 0.05), 1); sp.keyframe_insert("scale", frame=f)


def linear_all():
    for o in bpy.data.objects:
        ad = o.animation_data
        if ad and ad.action:
            try:
                for fc in ad.action.fcurves:
                    for kp in fc.keyframe_points:
                        kp.interpolation = "LINEAR"
            except AttributeError:
                pass


def ease(t):
    t = max(0.0, min(1.0, t)); return t * t * (3 - 2 * t)


# ---------------------------------------------------------------- shots
FRONT = ((1.7, -0.25, 22), (1.7, -0.25, 0))       # straight on the cut face
if SHOT == "explode":
    n = 180
    key.hide_render = True
    for f in range(1, n + 1):
        t = ease((f - 40) / 70)
        a = math.radians(-30 + 60 * (f - 1) / n)
        d = 21 + 8 * t                        # close on the closed lock, backing off as the parts fly apart
        aim((1.7 + d * math.sin(a), 0.2 + 3.8 * t, d * math.cos(a)), (1.7, -0.2 - 0.6 * t, 0))
        cam.keyframe_insert("location", frame=f); cam.keyframe_insert("rotation_euler", frame=f)
        pivot.location = (0, -1.6 * t, 0); pivot.keyframe_insert("location", frame=f)
        for i, x in enumerate(PIN_X):
            key_pins[i].location = (x, REST + 1.8 * t, 0); key_pins[i].keyframe_insert("location", frame=f)
            drivers[i].location = (x, REST + KEY_PIN_LEN[i] + 2.4 * t, 0); drivers[i].keyframe_insert("location", frame=f)
            springs[i].location = (x, TOWER_TOP - 0.08 + 1.8 * t, 0); springs[i].keyframe_insert("location", frame=f)
            springs[i].scale = (1, 0.7, 1); springs[i].keyframe_insert("scale", frame=f)
    cam_d.lens = 70
elif SHOT == "nokey":
    n = 150
    for f in range(1, n + 1):
        z = 22 - 3 * (f - 1) / n
        aim((1.7, -0.25, z), (1.7, -0.25, 0)); cam.keyframe_insert("location", frame=f)
        cam.rotation_euler and cam.keyframe_insert("rotation_euler", frame=f)
        place_pins(f, -10, key_pts)
    key.location = (-10, 0, 0)
    M_SHEAR.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"].default_value = 4
elif SHOT in ("keyin", "wrong"):
    n = 180 if SHOT == "keyin" else 200
    aim(*FRONT)
    for f in range(1, n + 1):
        tip = -1.4 + (TIP_IN + 1.4) * ease((f - 10) / 110)
        key.location = (tip, 0, 0); key.keyframe_insert("location", frame=f)
        place_pins(f, tip, key_pts)
        if SHOT == "wrong":
            w = 0.0
            if f > 135:
                w = math.radians(5) * math.sin((f - 135) / 7.0) * math.exp(-(f - 135) / 40)
            pivot.rotation_euler = (w, 0, 0); pivot.keyframe_insert("rotation_euler", frame=f)
elif SHOT == "turn":
    n = 150
    aim((-13, 3.0, 17), (1.4, -0.5, 0))
    key.location = (TIP_IN, 0, 0)
    place_pins(1, TIP_IN, key_pts)
    for f in range(1, n + 1):
        ang = math.radians(90) * ease((f - 45) / 70)
        pivot.rotation_euler = (ang, 0, 0); pivot.keyframe_insert("rotation_euler", frame=f)
        glow = 3 + 9 * (0.5 + 0.5 * math.sin(f / 5.0)) if f < 50 else 4
        em = M_SHEAR.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"]
        em.default_value = glow; em.keyframe_insert("default_value", frame=f)

linear_all()
sc.frame_start, sc.frame_end = 1, n
sc.render.image_settings.file_format = "PNG"
if STILL:
    sc.frame_set(STILL)
    sc.render.filepath = f"{OUT}/{SHOT}-still.png"
    bpy.ops.render.render(write_still=True)
else:
    sc.render.filepath = f"{OUT}/{SHOT}/f"
    bpy.ops.render.render(animation=True)
