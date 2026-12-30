"""The shape of the figure at rest: trunk, head, arm, leg, hands and foot, and which muscle each vertex belongs to.

The trunk and the face are lofts through horizontal cross-sections; ellipsoids and capsules are joined to them with a voxel
remesh, and a soft relief models the muscles and the features of the face. `rest` builds the meshes once and caches them;
the cache is rebuilt by itself when this file changes. Muscle zones carry the catalog's region ids.
"""
import hashlib
import math
import os

import bpy
import numpy as np

from vec import *

# The trunk and the neck: horizontal cross-sections (height, half width, front, back, squareness of the outline).
TORSO_LOFT = [
    (-0.115, 0.060, 0.030, -0.056, 2.0), (-0.070, 0.118, 0.066, -0.084, 2.1), (-0.020, 0.160, 0.088, -0.096, 2.3),
    (0.040, 0.165, 0.096, -0.092, 2.4), (0.090, 0.153, 0.097, -0.082, 2.4), (0.140, 0.139, 0.095, -0.075, 2.3),
    (0.190, 0.134, 0.096, -0.075, 2.3), (0.240, 0.140, 0.101, -0.081, 2.3), (0.300, 0.152, 0.108, -0.092, 2.4),
    (0.360, 0.164, 0.113, -0.102, 2.5), (0.410, 0.172, 0.110, -0.106, 2.6), (0.450, 0.180, 0.098, -0.102, 2.5),
    (0.485, 0.184, 0.074, -0.092, 2.3), (0.508, 0.172, 0.054, -0.080, 2.1), (0.528, 0.128, 0.045, -0.076, 2.0),
    (0.550, 0.086, 0.043, -0.071, 2.0), (0.575, 0.064, 0.044, -0.067, 2.0), (0.610, 0.056, 0.046, -0.065, 2.0),
    (0.640, 0.055, 0.046, -0.066, 2.0), (0.668, 0.053, 0.040, -0.068, 2.0), (0.690, 0.046, 0.024, -0.062, 2.0),
]
GLUTES = [((0.080, -0.038, -0.010), (0.086, 0.072, 0.098), 0, 0, 0)]
# Soft relief on top of that: (centre, radii, rx, ry, rz, height in metres); mirrored.
TORSO_RELIEF = [
    ((0.078, 0.108, 0.412), (0.096, 0.070, 0.066), 0, -10, 0, 0.0130),     # chest
    ((0.000, 0.112, 0.410), (0.013, 0.050, 0.070), 0, 0, 0, -0.0035),      # breastbone
    ((0.092, 0.046, 0.503), (0.085, 0.030, 0.011), 0, -10, 0, 0.0035),     # collarbone
    ((0.140, -0.045, 0.360), (0.055, 0.080, 0.110), 0, 8, 0, 0.0090),      # lats
    ((0.085, -0.104, 0.430), (0.060, 0.045, 0.062), 0, -14, 0, 0.0060),    # shoulder blade
    ((0.000, -0.095, 0.270), (0.016, 0.050, 0.210), 0, 0, 0, -0.0075),     # spine
    ((0.037, -0.082, 0.170), (0.034, 0.050, 0.130), 0, 0, 0, 0.0050),      # erectors
    ((0.030, 0.098, 0.190), (0.038, 0.050, 0.140), 0, 0, 0, 0.0035),       # abdominals
    ((0.000, 0.098, 0.200), (0.009, 0.040, 0.130), 0, 0, 0, -0.0030),
    ((0.032, 0.100, 0.168), (0.040, 0.040, 0.009), 0, 0, 0, -0.0018),
    ((0.032, 0.100, 0.216), (0.040, 0.040, 0.009), 0, 0, 0, -0.0018),
    ((0.032, 0.104, 0.262), (0.040, 0.040, 0.009), 0, 0, 0, -0.0018),
    ((0.100, 0.060, 0.110), (0.050, 0.050, 0.022), 0, 24, 0, 0.0030),      # iliac crest
]
# region id -> (centre, radii, rx, ry, rz) of its colour zone in rest coordinates; mirrored.
TORSO_MUSCLES = [
    ("chest_clavicular", (0.074, 0.095, 0.462), (0.086, 0.070, 0.027), 0, -10, 0),
    ("chest_sternal", (0.078, 0.110, 0.402), (0.080, 0.070, 0.042), 0, -6, 0),
    ("lats", (0.126, -0.060, 0.335), (0.056, 0.066, 0.112), 0, 10, 0),
    ("traps_upper", (0.078, -0.028, 0.530), (0.086, 0.062, 0.034), 0, 20, 0),
    ("traps_mid", (0.058, -0.100, 0.470), (0.062, 0.050, 0.028), 0, 0, 0),
    ("rhomboids", (0.046, -0.105, 0.413), (0.042, 0.050, 0.034), 0, 0, 0),
    ("traps_lower", (0.022, -0.098, 0.348), (0.024, 0.050, 0.050), 0, 0, 0),
    ("rotator_cuff_er", (0.122, -0.092, 0.432), (0.040, 0.050, 0.032), 0, 0, 0),
    ("serratus_anterior", (0.148, 0.045, 0.335), (0.045, 0.040, 0.052), 0, 0, 0),
    ("erectors", (0.036, -0.085, 0.180), (0.030, 0.050, 0.118), 0, 0, 0),
    ("rectus_abdominis", (0.031, 0.100, 0.188), (0.034, 0.050, 0.138), 0, 0, 0),
    ("obliques", (0.108, 0.052, 0.182), (0.044, 0.062, 0.090), 0, 0, 0),
    ("glute_max", (0.080, -0.090, 0.000), (0.080, 0.076, 0.080), 0, 0, 0),
    ("glute_med_min", (0.140, -0.012, 0.072), (0.042, 0.060, 0.046), 0, 0, 0),
]
# The face from the chin up, as cross-sections; the skull, the nose and the ears are added, then the relief.
HEAD_LOFT = [
    (0.592, 0.018, 0.076, 0.040, 2.0), (0.598, 0.030, 0.087, 0.018, 2.1), (0.608, 0.041, 0.092, 0.000, 2.2),
    (0.622, 0.050, 0.092, -0.020, 2.2), (0.638, 0.056, 0.093, -0.040, 2.2), (0.656, 0.061, 0.093, -0.060, 2.2),
    (0.676, 0.065, 0.092, -0.074, 2.2), (0.698, 0.068, 0.091, -0.084, 2.3), (0.716, 0.070, 0.092, -0.090, 2.3),
    (0.740, 0.071, 0.090, -0.092, 2.2), (0.760, 0.066, 0.080, -0.086, 2.1),
]
SKULL = [((0, -0.004, 0.736), (0.0755, 0.0940, 0.0800), 0, 0, 0)]
NOSE = [((0, 0.086, 0.712), (0, 0.099, 0.679), 0.0070, 0.0085), ((-0.007, 0.093, 0.674), (0.007, 0.093, 0.674), 0.0075, 0.0075)]
EARS = [((0.0735, -0.010, 0.692), (0.0070, 0.0165, 0.0280), 12, 0, -14)]
HEAD_RELIEF = [
    ((0.031, 0.088, 0.701), (0.026, 0.040, 0.0170), 0, 0, 0, -0.0060),     # eye sockets
    ((0.030, 0.090, 0.720), (0.036, 0.040, 0.0120), 0, 0, 0, 0.0025),      # brows
    ((0.000, 0.090, 0.6450), (0.040, 0.040, 0.0150), 0, 0, 0, 0.0018),     # lips
    ((0.000, 0.092, 0.6260), (0.030, 0.030, 0.0080), 0, 0, 0, -0.0012),
    ((0.000, 0.092, 0.6070), (0.024, 0.030, 0.0110), 0, 0, 0, 0.0025),     # chin
]
# The hairline: its height over y (back to front). The hair lies a little outside the skull.
HAIRLINE = ((-0.10, -0.045, -0.022, 0.002, 0.018, 0.045, 0.065, 0.100), (0.652, 0.660, 0.688, 0.706, 0.733, 0.752, 0.764, 0.768))
HAIR = 0.0035
FACE_DARK = [((0.0315, 0.090, 0.7215), (0.0170, 0.050, 0.0038), 0, 7, 0), ((0.0310, 0.088, 0.7035), (0.0100, 0.050, 0.0036), 0, 0, 0),
             ((0.0070, 0.090, 0.6445), (0.0135, 0.050, 0.0016), 0, 0, 0)]     # brows, eyes, mouth
WAIST, HEM = 0.085, 0.185      # the shorts: from this height on the trunk to this depth down the thigh
DELTOID = [((0.004, 0.000, -0.048), (0.060, 0.058, 0.074), 0, 8, 0)]      # fills the grooves between its three heads
ARM_CAPS = [((-0.010, 0, -0.040), (0, 0, -0.29), 0.048, 0.038), ((0, 0, -0.29), (0, 0, -0.555), 0.040, 0.027)]
ARM_MUSCLES = [
    ("delt_lateral", (0.022, 0.000, -0.066), (0.037, 0.042, 0.080), 0, 8, 0),
    ("delt_anterior", (0.000, 0.027, -0.062), (0.040, 0.034, 0.076), -6, 0, 0),
    ("delt_posterior", (0.000, -0.027, -0.062), (0.040, 0.034, 0.076), 6, 0, 0),
    ("biceps_brachii", (-0.004, 0.026, -0.182), (0.036, 0.032, 0.088), 0, 0, 0),
    ("brachialis", (0.024, 0.012, -0.222), (0.018, 0.022, 0.056), 0, 0, 0),
    ("triceps_long", (-0.014, -0.028, -0.150), (0.028, 0.028, 0.096), 0, 0, 0),
    ("triceps_lat_med", (0.018, -0.024, -0.170), (0.026, 0.028, 0.092), 0, 0, 0),
    ("brachioradialis", (0.022, 0.014, -0.345), (0.022, 0.024, 0.078), 0, 0, 0),
    ("pronators_supinators", (0.000, 0.026, -0.335), (0.017, 0.016, 0.046), 0, 0, 0),
    ("wrist_flexors_grip", (-0.014, 0.010, -0.375), (0.026, 0.026, 0.094), 0, 0, 0),
    ("wrist_extensors", (0.010, -0.018, -0.380), (0.026, 0.022, 0.092), 0, 0, 0),
]
LEG_CAPS = [((0, 0, 0.0), (0, 0, -0.43), 0.084, 0.055), ((0, 0, -0.43), (0, -0.004, -0.85), 0.053, 0.034)]
LEG_MUSCLES = [
    ("rectus_femoris", (0.004, 0.046, -0.200), (0.040, 0.040, 0.170), 2, 0, 0),
    ("vasti", (0.046, 0.022, -0.245), (0.040, 0.050, 0.155), 0, -3, 0),
    ("vasti", (-0.032, 0.034, -0.325), (0.030, 0.030, 0.078), 0, 0, 0),
    ("hams_biarticular", (-0.022, -0.042, -0.220), (0.042, 0.044, 0.175), 0, 0, 0),
    ("bf_short_head", (0.028, -0.038, -0.250), (0.036, 0.040, 0.145), 0, 0, 0),
    ("adductors", (-0.048, 0.000, -0.130), (0.034, 0.050, 0.140), 0, 6, 0),
    ("gastrocnemius", (-0.022, -0.036, -0.545), (0.028, 0.034, 0.088), 0, 0, 0),
    ("gastrocnemius", (0.022, -0.034, -0.535), (0.026, 0.032, 0.080), 0, 0, 0),
    ("soleus", (0.0, -0.026, -0.655), (0.032, 0.026, 0.090), 0, 0, 0),
    ("tibialis_anterior", (0.012, 0.022, -0.580), (0.024, 0.022, 0.115), 0, 0, 0),
]
KNEECAP = [((0, 0.036, -0.425), (0.030, 0.022, 0.036), 0, 0, 0)]
FIST_CAPS = [
    ((0.022, -0.026, 0.020), (0.022, 0.028, 0.022), 0.025, 0.025),
    ((0.012, -0.030, -0.018), (0.012, 0.030, -0.018), 0.021, 0.021),
    ((-0.016, -0.030, -0.014), (-0.016, 0.028, -0.014), 0.020, 0.020),
    ((-0.022, -0.028, 0.012), (-0.022, 0.026, 0.012), 0.016, 0.016),
    ((0.004, 0.0, 0.090), (0.016, 0.0, 0.020), 0.029, 0.031),
    ((0.010, 0.030, 0.040), (-0.014, 0.046, 0.014), 0.017, 0.015),
    ((-0.014, 0.046, 0.014), (-0.034, 0.024, -0.004), 0.015, 0.013),
]
FLAT_CAPS = [
    ((0.0, 0, 0.0), (0.002, 0, -0.04), 0.025, 0.022),
    ((0.0, -0.024, -0.035), (0.0, -0.028, -0.085), 0.016, 0.014),
    ((0.0, 0.0, -0.035), (0.0, 0.0, -0.09), 0.017, 0.015),
    ((0.0, 0.022, -0.035), (0.0, 0.026, -0.085), 0.016, 0.014),
    ((0.0, -0.032, -0.085), (0.0, -0.040, -0.145), 0.010, 0.008),
    ((0.0, -0.011, -0.09), (0.0, -0.013, -0.168), 0.010, 0.008),
    ((0.0, 0.011, -0.09), (0.0, 0.013, -0.170), 0.010, 0.008),
    ((0.0, 0.031, -0.085), (0.0, 0.038, -0.155), 0.010, 0.008),
    ((0.0, 0.028, -0.030), (-0.004, 0.062, -0.075), 0.013, 0.010),
]
FOOT = [
    ((0, -0.014, -0.036), (0.036, 0.046, 0.046), 0, 0, 0),
    ((0, 0.045, -0.040), (0.042, 0.095, 0.042), 12, 0, 0),
    ((0.002, 0.125, -0.056), (0.047, 0.078, 0.030), 0, 0, 0),
    ((0, 0.0, 0.004), (0.040, 0.044, 0.044), 0, 0, 0),
]
SOLE = 0.078


def _ellipsoid(c, r, ax=0, ay=0, az=0, n=20):
    vs, fs = [], []
    R = rz(az) @ ry(ay) @ rx(ax)
    for i in range(n + 1):
        th = math.pi * i / n
        for j in range(2 * n):
            ph = math.pi * j / n
            p = V(math.sin(th) * math.cos(ph), math.sin(th) * math.sin(ph), math.cos(th)) * V(*r)
            vs.append(R @ p + V(*c))
    m = 2 * n
    for i in range(n):
        for j in range(m):
            fs.append((i * m + j, i * m + (j + 1) % m, (i + 1) * m + (j + 1) % m, (i + 1) * m + j))
    return vs, fs


def _capsule(a, b, ra, rb, n=20):
    a, b = V(*a), V(*b)
    F = frame(z=b - a, x=X if abs(norm(b - a)[0]) < 0.9 else Y)
    L = np.linalg.norm(b - a)
    rings = [(-ra * math.cos(t), ra * math.sin(t)) for t in np.linspace(0.02, math.pi / 2, 9)]
    rings += [(L * k / 6, ra + (rb - ra) * k / 6) for k in range(1, 6)]
    rings += [(L + rb * math.sin(t), rb * math.cos(t)) for t in np.linspace(0, math.pi / 2 - 0.02, 9)]
    vs, fs = [], []
    m = 2 * n
    for z, r in rings:
        for j in range(m):
            ph = math.pi * j / n
            vs.append(a + F @ V(r * math.cos(ph), r * math.sin(ph), z))
    for i in range(len(rings) - 1):
        for j in range(m):
            fs.append((i * m + j, i * m + (j + 1) % m, (i + 1) * m + (j + 1) % m, (i + 1) * m + j))
    fs.append(tuple(reversed(range(m))))
    fs.append(tuple(range((len(rings) - 1) * m, len(rings) * m)))
    return vs, fs


def _loft(rows, n=36, per=8):
    """A closed surface through horizontal cross-sections (z, half width, front, back, squareness)."""
    r = np.array(rows, float)
    t = np.linspace(0, len(r) - 1, (len(r) - 1) * per + 1)
    q = np.column_stack([np.interp(t, np.arange(len(r)), r[:, c]) for c in range(5)])
    for _ in range(per * 3):                     # rounds the corners between the given sections
        q[1:-1] = 0.25 * q[:-2] + 0.5 * q[1:-1] + 0.25 * q[2:]
    m = 2 * n
    vs, fs = [], []
    for z, a, f, b, e in q:
        mid, h = (f + b) / 2, (f - b) / 2
        for j in range(m):
            c, s = math.cos(math.pi * j / n), math.sin(math.pi * j / n)
            vs.append(V(a * math.copysign(abs(c) ** (2 / e), c), mid + h * math.copysign(abs(s) ** (2 / e), s), z))
    for i in range(len(q) - 1):
        for j in range(m):
            fs.append((i * m + j, i * m + (j + 1) % m, (i + 1) * m + (j + 1) % m, (i + 1) * m + j))
    fs.append(tuple(reversed(range(m))))
    fs.append(tuple(range((len(q) - 1) * m, len(q) * m)))
    return vs, fs


def _remesh(parts, voxel, smooth):
    vs, fs = [], []
    for v, f in parts:
        k = len(vs)
        vs += v
        fs += [tuple(i + k for i in q) for q in f]
    me = bpy.data.meshes.new("src")
    me.from_pydata([tuple(v) for v in vs], [], fs)
    ob = bpy.data.objects.new("src", me)
    bpy.context.scene.collection.objects.link(ob)
    m = ob.modifiers.new("r", "REMESH"); m.mode = "VOXEL"; m.voxel_size = voxel; m.adaptivity = 0
    s = ob.modifiers.new("s", "SMOOTH"); s.factor = 0.5; s.iterations = smooth
    ev = ob.evaluated_get(bpy.context.evaluated_depsgraph_get())
    em = ev.to_mesh()
    co = np.empty(len(em.vertices) * 3); em.vertices.foreach_get("co", co)
    faces = [tuple(p.vertices) for p in em.polygons]
    ev.to_mesh_clear()
    bpy.data.objects.remove(ob); bpy.data.meshes.remove(me)
    return co.reshape(-1, 3), np.array(faces, dtype=np.int32)


def _normals(co, fa):
    n = np.zeros_like(co)
    f = np.cross(co[fa[:, 2]] - co[fa[:, 0]], co[fa[:, 3]] - co[fa[:, 1]])
    for k in range(4):
        np.add.at(n, fa[:, k], f)
    return n / np.maximum(np.linalg.norm(n, axis=1), 1e-12)[:, None]


def _relief(co, fa, items):
    """Raises or lowers the surface softly inside each ellipsoid."""
    n = _normals(co, fa)
    h = np.zeros(len(co))
    for c, r, ax, ay, az, height in items:
        R = rz(az) @ ry(ay) @ rx(ax)
        for sgn in ((1,) if c[0] == 0 else (1, -1)):
            q = np.linalg.norm(((co * V(sgn, 1, 1) - V(*c)) @ R) / V(*r), axis=1)
            h += height * (1 - sstep(q, 0.15, 1.0))
    return co + n * h[:, None]


def _zones(co, muscles, mirror):
    """How much every vertex belongs to every muscle (vertices x muscles): 0 outside all zones, soft between two neighbours."""
    q = np.empty((len(co), len(muscles)))
    for i, (_, c, r, ax, ay, az) in enumerate(muscles):
        R = rz(az) @ ry(ay) @ rx(ax)
        q[:, i] = np.min([np.linalg.norm(((co * V(sgn, 1, 1) - V(*c)) @ R) / V(*r), axis=1) for sgn in ((1, -1) if mirror else (1,))], axis=0)
    near = q.min(axis=1, keepdims=True)
    w = np.exp((near - q) / 0.05)
    return w / w.sum(axis=1, keepdims=True) * (1 - sstep(near, 1.10, 1.28))


def rest(cache):
    """The rest meshes: name_co (vertices), name_fa (faces), name_w (weight of each muscle, or of the dark parts of the head)."""
    with open(__file__, "rb") as f:
        key = hashlib.sha256(f.read()).hexdigest()
    if os.path.exists(cache):
        z = np.load(cache)
        if "key" in z.files and str(z["key"]) == key:
            return {k: z[k] for k in z.files}
    out = {"key": np.array(key)}

    def put(name, parts, voxel, smooth, muscles=(), mirror=False, relief=()):
        co, fa = _remesh(parts, voxel, smooth)
        w = _zones(co, muscles, mirror) if muscles else np.zeros(len(co))
        if relief:
            co = _relief(co, fa, relief)
        if name == "head":
            hair = sstep(co[:, 2] - np.interp(co[:, 1], *HAIRLINE), -0.004, 0.006)
            hair *= 1 - (np.abs(co[:, 0]) > 0.0725) * (co[:, 2] < 0.716)            # not on the ears
            co = co + _normals(co, fa) * (hair * HAIR)[:, None]
            for c, r, ax, ay, az in FACE_DARK:
                q = np.linalg.norm(((np.abs(co * V(1, 0, 0)) + co * V(0, 1, 1) - V(*c)) @ (rz(az) @ ry(ay) @ rx(ax))) / V(*r), axis=1)
                hair = np.maximum(hair, 0.85 * (1 - sstep(q, 0.7, 1.3)))
            w = hair
        out[name + "_co"], out[name + "_fa"], out[name + "_w"] = co, fa, w

    both = lambda es: [_ellipsoid(*e) for e in es] + [_ellipsoid((-c[0], c[1], c[2]), r, a, -b, -g) for c, r, a, b, g in es]
    put("torso", [_loft(TORSO_LOFT)] + both(GLUTES), 0.0065, 22, TORSO_MUSCLES, True, TORSO_RELIEF)
    put("arm", [_capsule(*c) for c in ARM_CAPS] + [_ellipsoid(*e) for e in DELTOID] + [_ellipsoid(c, r, a, b, g) for _, c, r, a, b, g in ARM_MUSCLES], 0.006, 11, ARM_MUSCLES)
    put("leg", [_capsule(*c) for c in LEG_CAPS] + [_ellipsoid(*e) for e in KNEECAP] + [_ellipsoid(c, r, a, b, g) for _, c, r, a, b, g in LEG_MUSCLES], 0.0075, 13, LEG_MUSCLES)
    put("head", [_loft(HEAD_LOFT)] + both(EARS) + [_ellipsoid(*e) for e in SKULL] + [_capsule(*c) for c in NOSE], 0.0026, 9, relief=HEAD_RELIEF)
    put("fist", [_capsule(*c) for c in FIST_CAPS], 0.004, 9)
    put("flat", [_capsule(*c) for c in FLAT_CAPS], 0.004, 5)
    put("foot", [_ellipsoid(*e) for e in FOOT], 0.005, 12)
    out["foot_co"][:, 2] = np.maximum(out["foot_co"][:, 2], -SOLE)
    tmp = f"{cache}.{os.getpid()}.npz"          # several renders may start at once: write aside, then swap in
    np.savez(tmp, **out)
    try:
        os.replace(tmp, cache)
    except OSError:
        os.remove(tmp)
    return out
