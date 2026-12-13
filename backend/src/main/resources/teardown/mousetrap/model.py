"""Spring mousetrap (William C. Hooker, US patent 528,671, 1894), built from code for a 9:16 structure video.

Template contract (Media Studio teardown library): blender -b -P model.py -- <shot> <outdir> [still_frame]
writes the shot's frames as <outdir>/<shot>/f0001.png ... at 1080x1920, 30 fps. The object sits in the upper
two thirds of the frame: the bottom third is kept for captions.
Shots: hero, explode, set, trigger, snap

Parts follow the patent: a wooden base (1), a jaw bent from the same wire as the transverse spring (2, 4), a
locking bar hinged at the back (9) and a hinged trigger whose catch (10) holds the bar's tip.
Axes: x runs along the board (front, where the bait is, is +x), y is up, z across the board.
"""
import bpy, math, sys
from mathutils import Vector, Matrix

argv = sys.argv[sys.argv.index("--") + 1:]
SHOT, OUT = argv[0], argv[1]
STILL = int(argv[2]) if len(argv) > 2 else None
FPS = 30

# ---------------------------------------------------------------- dimensions (cm-ish)
BASE = (-4.5, 4.5, -2.1, 2.1, -0.5, 0.0)        # x0 x1 z0 z1 y0 y1
PIV = Vector((0.0, 0.28, 0.0))                   # the spring's axis (along z)
COIL_R, COIL_Z, WIRE = 0.24, 1.35, 0.045
JAW_HALF, JAW_LEN = 1.45, 3.8
JAW_SET = 187.0                                  # degrees: flipped over onto the back half
STAPLE = Vector((-4.1, 0.1, -0.9))               # the locking bar's hinge
BAR_Z = STAPLE.z
TRIG_PIV = Vector((0.6, 0.12, 0.0))              # the trigger's hinge
TRIG_REST, TRIG_PRESSED = 5.0, -3.0              # degrees: front raised a little / pushed down
SHOULDER = (0.30, 0.42, 0.70, 0.75)              # the catch's shoulder: x0 x1 y0 y1 (trigger at 0 degrees)
BAR_R = 0.035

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


def mat(name, rgb, metal=0.7, rough=0.32, emit=0.0, emit_rgb=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    p = m.node_tree.nodes["Principled BSDF"]
    p.inputs["Base Color"].default_value = (*rgb, 1)
    p.inputs["Metallic"].default_value = metal
    p.inputs["Roughness"].default_value = rough
    p.inputs["Emission Color"].default_value = (*(emit_rgb or rgb), 1)
    p.inputs["Emission Strength"].default_value = emit
    return m


def wood():
    m = bpy.data.materials.new("wood"); m.use_nodes = True
    nt = m.node_tree; p = nt.nodes["Principled BSDF"]
    p.inputs["Metallic"].default_value = 0.0; p.inputs["Roughness"].default_value = 0.6
    tc = nt.nodes.new("ShaderNodeTexCoord")
    mp = nt.nodes.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = (0.25, 1.0, 1.0)
    wv = nt.nodes.new("ShaderNodeTexWave"); wv.wave_type = "RINGS"
    wv.inputs["Scale"].default_value = 0.9; wv.inputs["Distortion"].default_value = 6.0
    wv.inputs["Detail"].default_value = 3.0
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].color = (0.30, 0.15, 0.06, 1)
    ramp.color_ramp.elements[1].color = (0.50, 0.30, 0.13, 1)
    nt.links.new(tc.outputs["Object"], mp.inputs["Vector"])
    nt.links.new(mp.outputs["Vector"], wv.inputs["Vector"])
    nt.links.new(wv.outputs["Fac"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], p.inputs["Base Color"])
    return m


M_WOOD = wood()
M_SPRING = mat("spring", (0.78, 0.78, 0.8), 0.9, 0.25, 0.0, (1.0, 0.28, 0.04))
M_JAW = mat("jaw", (0.8, 0.8, 0.82), 0.9, 0.22)
M_BAR = mat("bar", (0.35, 0.55, 0.9), 0.6, 0.28)
M_TRIG = mat("trigger", (0.9, 0.3, 0.14), 0.5, 0.35)
M_CHEESE = mat("cheese", (1.0, 0.78, 0.22), 0.0, 0.55)
M_GLOW = mat("glow", (1.0, 0.85, 0.2), 0.0, 0.5, 0.0)
M_STEEL = mat("steel", (0.55, 0.55, 0.58), 0.9, 0.35)


def box(x0, x1, y0, y1, z0, z1, name, m):
    bpy.ops.mesh.primitive_cube_add(size=1, location=((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2))
    o = bpy.context.object; o.name = name; o.scale = (x1 - x0, y1 - y0, z1 - z0)
    bpy.ops.object.transform_apply(scale=True)
    o.data.materials.append(m); return o


def bevel(o, w=0.03):
    b = o.modifiers.new("bevel", "BEVEL"); b.width = w; b.segments = 3


def wire(points, r, name, m, closed=False):
    cu = bpy.data.curves.new(name, "CURVE"); cu.dimensions = "3D"
    sp = cu.splines.new("POLY"); sp.points.add(len(points) - 1)
    for k, p in enumerate(points):
        sp.points[k].co = (*p, 1)
    sp.use_cyclic_u = closed
    cu.bevel_depth = r; cu.bevel_resolution = 4; cu.use_fill_caps = True
    o = bpy.data.objects.new(name, cu); sc.collection.objects.link(o)
    o.data.materials.append(m); return o


def empty(name, loc):
    e = bpy.data.objects.new(name, None); sc.collection.objects.link(e); e.location = loc; return e


def rounded(path, r=0.12, n=6):
    """Rounds the corners of a polyline (wire is bent, not folded)."""
    out = [path[0]]
    for a, b, c in zip(path, path[1:], path[2:]):
        a, b, c = Vector(a), Vector(b), Vector(c)
        p0 = b + (a - b).normalized() * min(r, (a - b).length / 2)
        p1 = b + (c - b).normalized() * min(r, (c - b).length / 2)
        for k in range(n + 1):
            t = k / n
            out.append(tuple((1 - t) ** 2 * p0 + 2 * (1 - t) * t * b + t * t * p1))
    out.append(path[-1]); return out


# base board
base = box(BASE[0], BASE[1], BASE[4], BASE[5], BASE[2], BASE[3], "base", M_WOOD); bevel(base, 0.05)

# spring: one wire coiled across the board, with an arm pressing on the base (3)
coil_pts, turns, steps = [], 15, 15 * 28
for k in range(steps + 1):
    t = k / steps; a = t * turns * 2 * math.pi
    coil_pts.append((COIL_R * math.cos(a), COIL_R * math.sin(a), -COIL_Z + 2 * COIL_Z * t))
spring_grp = empty("spring_grp", PIV)
coil = wire(coil_pts, WIRE, "coil", M_SPRING); coil.parent = spring_grp
arm = wire(rounded([(COIL_R, 0, COIL_Z), (0.2, -0.24, COIL_Z + 0.1), (-1.2, -0.25, COIL_Z + 0.1)]), WIRE, "arm", M_SPRING)
arm.parent = spring_grp
axle = wire([(0, 0, -1.55), (0, 0, 1.55)], 0.03, "axle", M_STEEL); axle.parent = spring_grp
ears = []
for zs in (-1.55, 1.55):
    ear = box(-0.12, 0.12, -0.28, 0.08, zs - 0.05, zs + 0.05, "ear", M_STEEL); ear.parent = spring_grp
    ears.append(ear)

# jaw (2): a wire loop hinged on the spring's axis, V-shaped grip (8) at the end; local x along the loop
J = JAW_HALF
jaw_path = rounded([(0, 0, -J), (0.4, -0.2, -J), (JAW_LEN - 0.45, -0.22, -J), (JAW_LEN, -0.26, 0),
                    (JAW_LEN - 0.45, -0.22, J), (0.4, -0.2, J), (0, 0, J)], 0.15)
jaw_pivot = empty("jaw_pivot", PIV)
jaw = wire(jaw_path, 0.05, "jaw", M_JAW); jaw.parent = jaw_pivot

# trigger (11) with its catch (10): plate hinged at the front of the spring, bait on top
trig_pivot = empty("trig_pivot", TRIG_PIV)
plate = box(0.0, 2.7, -0.02, 0.04, -0.65, 0.65, "plate", M_TRIG); bevel(plate, 0.015); plate.parent = trig_pivot
post = box(0.44 - TRIG_PIV.x, 0.56 - TRIG_PIV.x, -0.02, 0.85 - TRIG_PIV.y, -0.1, 0.1, "post", M_STEEL)
post.parent = trig_pivot
sx0, sx1, sy0, sy1 = SHOULDER
shoulder = box(sx0 - TRIG_PIV.x, sx1 - TRIG_PIV.x, sy0 - TRIG_PIV.y, sy1 - TRIG_PIV.y, BAR_Z - 0.15, 0.0,
               "shoulder", M_STEEL)
shoulder.parent = trig_pivot
glow = box(sx0 - TRIG_PIV.x, sx1 - TRIG_PIV.x, sy1 - TRIG_PIV.y, sy1 - TRIG_PIV.y + 0.012, BAR_Z - 0.06,
           BAR_Z + 0.06, "glow", M_GLOW)
glow.parent = trig_pivot
# cheese wedge
bpy.ops.mesh.primitive_cylinder_add(vertices=3, radius=0.5, depth=0.32, location=(2.0, 0.2, 0.0))
cheese = bpy.context.object; cheese.name = "cheese"; cheese.rotation_euler = (math.pi / 2, 0, 0.0)
bevel(cheese, 0.03)
cheese.data.materials.append(M_CHEESE); cheese.parent = trig_pivot
cheese.location = (1.9, 0.2, 0.0)


def rot_z(p, center, deg):
    a = math.radians(deg); d = Vector(p) - Vector(center)
    return Vector(center) + Vector((d.x * math.cos(a) - d.y * math.sin(a), d.x * math.sin(a) + d.y * math.cos(a), d.z))


# locking bar (9): hinged at the back staple; when set, its tip rests on the catch's shoulder
tip_rest = rot_z(((sx0 + sx1) / 2, sy1 + BAR_R, BAR_Z), TRIG_PIV, TRIG_REST)
BAR_LEN = (tip_rest.xy - STAPLE.xy).length
BAR_SET = math.degrees(math.atan2(tip_rest.y - STAPLE.y, tip_rest.x - STAPLE.x))
BAR_FREE = 180 + math.degrees(math.atan2(STAPLE.y - BASE[4], BAR_LEN))     # resting on the table behind the trap
bar_pivot = empty("bar_pivot", STAPLE)
bar = wire(rounded([(0, 0, 0), (BAR_LEN, 0, 0), (BAR_LEN + 0.06, -0.1, 0)], 0.05), BAR_R, "bar", M_BAR)
bar.parent = bar_pivot
eye = wire([(0.09 * math.cos(a), 0.09 * math.sin(a), 0) for a in [i * math.pi / 12 for i in range(25)]],
           0.025, "staple", M_STEEL)
eye.location = STAPLE; eye.rotation_euler = (0, math.pi / 2, 0)

# lights
def light(kind, loc, energy, size, color=(1, 1, 1)):
    d = bpy.data.lights.new(kind + str(loc), kind); d.energy = energy; d.color = color
    if kind == "AREA":
        d.size = size
    o = bpy.data.objects.new(d.name, d); sc.collection.objects.link(o); o.location = loc
    o.rotation_euler = (Vector((0, 0, 0)) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()


light("AREA", (6, 9, 6), 1500, 7, (1.0, 0.93, 0.82))
light("AREA", (-6, 5, -6), 600, 6, (0.7, 0.8, 1.0))
light("AREA", (3, 2, -8), 350, 6, (1.0, 0.85, 0.7))

cam_d = bpy.data.cameras.new("cam"); cam = bpy.data.objects.new("cam", cam_d)
sc.collection.objects.link(cam); sc.camera = cam
cam_d.sensor_fit = "VERTICAL"; cam_d.lens = 50


def aim(loc, target, f=None):
    fwd = (Vector(target) - Vector(loc)).normalized()
    right = fwd.cross(Vector((0, 1, 0))).normalized()
    up = right.cross(fwd)
    cam.location = loc
    cam.rotation_euler = Matrix((right, up, -fwd)).transposed().to_euler()
    if f is not None:
        cam.keyframe_insert("location", frame=f); cam.keyframe_insert("rotation_euler", frame=f)


def ease(t):
    t = max(0.0, min(1.0, t)); return t * t * (3 - 2 * t)


def ease_in(t):
    t = max(0.0, min(1.0, t)); return t * t * t


def pose(f, jaw_deg, bar_deg, trig_deg, spring_glow=None, catch_glow=None):
    jaw_pivot.rotation_euler = (0, 0, math.radians(jaw_deg)); jaw_pivot.keyframe_insert("rotation_euler", frame=f)
    bar_pivot.rotation_euler = (0, 0, math.radians(bar_deg)); bar_pivot.keyframe_insert("rotation_euler", frame=f)
    trig_pivot.rotation_euler = (0, 0, math.radians(trig_deg)); trig_pivot.keyframe_insert("rotation_euler", frame=f)
    if spring_glow is not None:
        e = M_SPRING.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"]
        e.default_value = spring_glow; e.keyframe_insert("default_value", frame=f)
    if catch_glow is not None:
        e = M_GLOW.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"]
        e.default_value = catch_glow; e.keyframe_insert("default_value", frame=f)


def set_pose(f, spring_glow=0.0, catch_glow=0.0):
    pose(f, JAW_SET, BAR_SET, TRIG_REST, spring_glow, catch_glow)


def jaw_snap(t):
    """Jaw angle while snapping shut: falls fast, bounces once on the base."""
    if t < 0.62:
        return JAW_SET * (1 - ease_in(t / 0.62) ** 0.7)
    b = (t - 0.62) / 0.38
    return 14 * math.sin(math.pi * min(b * 1.6, 1.0)) * (1 - b) if b < 1 else 0.0


# ---------------------------------------------------------------- shots
# three-quarter view from the front: the board's length runs up the frame
VIEW = ((14.5, 8.5, 4.5), (-0.8, -2.3, 0.0))
if SHOT == "hero":
    n = 150
    for f in range(1, n + 1):
        a = math.radians(10 + 18 * (f - 1) / n)
        d = 16.0 - 1.5 * (f - 1) / n
        aim((d * math.cos(a), 8.0, d * math.sin(a)), (-0.8, -2.4, 0), f)
        set_pose(f)
elif SHOT == "explode":
    n = 180
    for f in range(1, n + 1):
        t = ease((f - 40) / 70)
        a = math.radians(12 + 18 * (f - 1) / n)
        d = 16 + 4 * t
        aim((d * math.cos(a), 8.0 + 1.5 * t, d * math.sin(a)), (-0.8, -2.4 + 1.2 * t, 0), f)
        set_pose(f, 0.0)
        base.location = (0, -1.4 * t, 0); base.keyframe_insert("location", frame=f)
        trig_pivot.location = TRIG_PIV + Vector((0.6 * t, 0.9 * t, 0)); trig_pivot.keyframe_insert("location", frame=f)
        spring_grp.location = PIV + Vector((0, 1.9 * t, 0)); spring_grp.keyframe_insert("location", frame=f)
        jaw_pivot.location = PIV + Vector((-0.4 * t, 1.9 * t + 0.5 * t, 0)); jaw_pivot.keyframe_insert("location", frame=f)
        bar_pivot.location = STAPLE + Vector((0, 3.4 * t, -0.6 * t)); bar_pivot.keyframe_insert("location", frame=f)
        eye.location = STAPLE + Vector((0, 3.4 * t, -0.6 * t)); eye.keyframe_insert("location", frame=f)
        cheese.location = (1.9 + 0.4 * t, 0.2 + 1.6 * t, 0); cheese.keyframe_insert("location", frame=f)
elif SHOT == "set":
    n = 180
    aim(*VIEW, 1)
    for f in range(1, n + 1):
        tj = ease((f - 15) / 70)
        tb = ease((f - 95) / 40)
        bar_deg = BAR_FREE + (BAR_SET + 360 - BAR_FREE) * tb if tb > 0 else BAR_FREE
        pose(f, JAW_SET * tj, bar_deg, TRIG_REST, 1.0 * tj,
             (4 + 4 * math.sin((f - 135) / 4.0)) if f > 135 else 0.0)
elif SHOT == "trigger":
    n = 150
    cam_d.lens = 85
    ears[0].hide_render = True            # the near ear would fill the close-up
    for f in range(1, n + 1):
        aim((0.25, 0.65, BAR_Z - 5.6 + 0.6 * (f - 1) / n), (0.2, 0.3, BAR_Z), f)
        tt = ease((f - 50) / 45)
        trig = TRIG_REST + (TRIG_PRESSED - TRIG_REST) * tt
        pose(f, JAW_SET, BAR_SET, trig, 0.0, 6.0 if f < 50 else max(0.0, 6.0 * (1 - tt)))
    # once the shoulder has slid from under the tip, the bar starts to lift and the jaw starts to rise
    f_free = next(f for f in range(1, n + 1)
                  if rot_z(((sx0 + sx1) / 2, sy1, BAR_Z), TRIG_PIV,
                           TRIG_REST + (TRIG_PRESSED - TRIG_REST) * ease((f - 50) / 45)).x - tip_rest.x
                  > (sx1 - sx0) / 2 + 0.01)
    for f in range(f_free, n + 1):
        s = (f - f_free) / max(n - f_free, 1)
        pose(f, JAW_SET - 14 * s * s, BAR_SET + 18 * s, TRIG_PRESSED, 0.0, 0.0)
elif SHOT == "snap":
    n = 150
    aim(*VIEW, 1)
    F0, F1 = 35, 105                      # the snap, slowed right down
    for f in range(1, n + 1):
        if f < 25:
            set_pose(f, 1.0)
        elif f < F0:
            t = (f - 25) / (F0 - 25)
            pose(f, JAW_SET, BAR_SET, TRIG_REST + (TRIG_PRESSED - TRIG_REST) * ease(t), 1.0, 0.0)
        else:
            t = min(1.0, (f - F0) / (F1 - F0))
            bt = ease(min(1.0, (f - F0) / 45))
            pose(f, jaw_snap(t), BAR_SET + (BAR_FREE - BAR_SET) * bt, TRIG_PRESSED, 1.0 * (1 - ease(t * 1.4)), 0.0)

else:
    raise SystemExit(f"unknown shot {SHOT}")

for o in bpy.data.objects:
    ad = o.animation_data
    if ad and ad.action:
        try:
            for fc in ad.action.fcurves:
                for kp in fc.keyframe_points:
                    kp.interpolation = "LINEAR"
        except AttributeError:
            pass
sc.frame_start, sc.frame_end = 1, n
sc.render.image_settings.file_format = "PNG"
if STILL:
    sc.frame_set(STILL)
    sc.render.filepath = f"{OUT}/{SHOT}-still.png"
    bpy.ops.render.render(write_still=True)
else:
    sc.render.filepath = f"{OUT}/{SHOT}/f"
    bpy.ops.render.render(animation=True)
