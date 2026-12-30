"""The stage: materials, light, equipment, camera and timing for one exercise clip.

An exercise is a function that receives a Stage, sets `st.pose` (a function u -> pose dict) and adds equipment. u runs over
the timeline (0 = start of the rep, 1 = the far end; more for longer stories). Positions of equipment may be functions of
(J, u), where J holds the solved joints, so a bar follows the hands and a cable follows the bar.

Pose keys (metres, degrees): pelvis (middle of the hips), pitch (+ leans forward), roll, yaw, lumbar, thor (+ rounds),
side, twist, neck (+ nods), turn, scap (out, forward, up), arms / armR / armL, legs / legR / legL. `arms` and `legs`
describe the right side and are mirrored. A limb is either {to, pole} (reach a point) or directions (upper, fore / thigh, shank).
"""
import math

import bpy
import numpy as np
from mathutils import Matrix

import body as B
from vec import *

W, H, FPS = 640, 480, 30


def lin(h):
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return np.array([u / 12.92 if u <= 0.04045 else ((u + 0.055) / 1.055) ** 2.4 for u in c])


PANEL = "1E2330"      # Fit.Raised, the panel behind the clip
SKIN, HAIR, SHORTS, LIT = "8D95AA", "39415A", "4A5474", "7A6BFF"
SHOE, STEEL, IRON, PAD, FRAME, CABLE, BAND, WOOD = "D9DDE8", "C3CAD9", "2B3142", "39415A", "4B5470", "D5DAE6", "F5B85C", "8A7258"


def material(name, hexcol, rough=0.55, metal=0.0, emit=0.0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*lin(hexcol), 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    if emit:
        b.inputs["Emission Color"].default_value = (*lin(hexcol), 1)
        b.inputs["Emission Strength"].default_value = emit
    return m


def skin_material():
    m = material("skin", SKIN, 0.5)
    nt = m.node_tree
    b = nt.nodes["Principled BSDF"]
    a = nt.nodes.new("ShaderNodeVertexColor"); a.layer_name = "Col"
    nt.links.new(a.outputs["Color"], b.inputs["Base Color"])
    nt.links.new(a.outputs["Color"], b.inputs["Emission Color"])
    mul = nt.nodes.new("ShaderNodeMath"); mul.operation = "MULTIPLY"; mul.inputs[1].default_value = 0.42
    nt.links.new(a.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs[0], b.inputs["Emission Strength"])
    return m


def floor_material():
    m = bpy.data.materials.new("floor")
    m.use_nodes = True
    m.surface_render_method = "BLENDED"
    nt = m.node_tree
    out = nt.nodes["Material Output"]; b = nt.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*lin("333A4E"), 1); b.inputs["Roughness"].default_value = 0.9
    tc = nt.nodes.new("ShaderNodeTexCoord"); ln = nt.nodes.new("ShaderNodeVectorMath"); ln.operation = "LENGTH"
    rp = nt.nodes.new("ShaderNodeMapRange"); rp.interpolation_type = "SMOOTHSTEP"
    rp.inputs["From Min"].default_value = 0.2; rp.inputs["From Max"].default_value = 1.0
    rp.inputs["To Min"].default_value = 0.75; rp.inputs["To Max"].default_value = 0.0
    tr = nt.nodes.new("ShaderNodeBsdfTransparent"); mx = nt.nodes.new("ShaderNodeMixShader")
    nt.links.new(tc.outputs["Object"], ln.inputs[0]); nt.links.new(ln.outputs["Value"], rp.inputs["Value"])
    nt.links.new(rp.outputs["Result"], mx.inputs["Fac"]); nt.links.new(tr.outputs[0], mx.inputs[1]); nt.links.new(b.outputs[0], mx.inputs[2])
    nt.links.new(mx.outputs[0], out.inputs["Surface"])
    return m


def _call(v, J, u):
    return v(J, u) if callable(v) else v


CLOSE = 20          # u offset of the close-up rep
REP = [(0.45, 0, 0), (1.15, 0, 1), (0.35, 1, 1), (1.15, 1, 0)]


def HOLD(enter=1.1, hold=2.4):
    """Get into position, hold (u 1 -> 2 is slow breathing), come out."""
    return [(0.35, 0, 0), (enter, 0, 1), (hold, 1, 2, "lin"), (0.9, 1, 0)]


def CYCLE(sec):
    return [(sec, 0, 1, "lin")]


def breath(u):
    """0 while entering; a slow swell during the hold part (u 1..2) of HOLD."""
    return 0.5 - 0.5 * math.cos(2 * math.pi * (u - 1)) if u > 1 else 0.0


class Stage:
    def __init__(self, cache):
        for o in list(bpy.data.objects):
            bpy.data.objects.remove(o, do_unlink=True)
        sc = bpy.context.scene
        self.sc = sc
        r = sc.render
        r.engine = "BLENDER_EEVEE"
        r.resolution_x, r.resolution_y, r.resolution_percentage = W, H, 100
        r.fps = FPS
        r.film_transparent = False
        r.image_settings.file_format = "PNG"
        r.image_settings.compression = 15
        sc.view_settings.view_transform = "Standard"
        sc.eevee.taa_render_samples = 24
        sc.eevee.use_shadows = True
        sc.eevee.use_raytracing = False
        sc.eevee.use_fast_gi = True
        w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True
        nt = w.node_tree
        bg = nt.nodes["Background"]; bg.inputs[0].default_value = (*lin("9AA6C8"), 1); bg.inputs[1].default_value = 0.42
        flat = nt.nodes.new("ShaderNodeBackground"); flat.inputs[0].default_value = (*lin(PANEL), 1)
        lp = nt.nodes.new("ShaderNodeLightPath"); mx = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(lp.outputs["Is Camera Ray"], mx.inputs[0]); nt.links.new(bg.outputs[0], mx.inputs[1]); nt.links.new(flat.outputs[0], mx.inputs[2])
        nt.links.new(mx.outputs[0], nt.nodes["World Output"].inputs[0])
        self.fixed = bpy.data.collections.new("fixed"); self.props = bpy.data.collections.new("props")
        sc.collection.children.link(self.fixed); sc.collection.children.link(self.props)
        self.mat = dict(steel=material("steel", STEEL, 0.32, 0.6), iron=material("iron", IRON, 0.6), pad=material("pad", PAD, 0.7),
                        frame=material("frame", FRAME, 0.5, 0.2), cable=material("cable", CABLE, 0.5, 0, 0.25), band=material("band", BAND, 0.6, 0, 0.15),
                        plate=material("plate", "3A4258", 0.55), rim=material("rim", "8890A6", 0.5), belt=material("belt", "2F3650", 0.8),
                        wood=material("wood", WOOD, 0.7), grip=material("grip", "20242F", 0.8))
        self.body = B.Body(cache, skin_material(), material("shoe", SHOE, 0.6), self.fixed)
        me = bpy.data.meshes.new("floor"); n = 64
        me.from_pydata([(0, 0, 0)] + [(math.cos(2 * math.pi * i / n), math.sin(2 * math.pi * i / n), 0) for i in range(n)], [],
                       [(0, 1 + i, 1 + (i + 1) % n) for i in range(n)])
        me.materials.append(floor_material())
        self.floor = bpy.data.objects.new("floor", me); self.fixed.objects.link(self.floor)
        self.lights = []
        for power, size, col in ((210, 2.2, "FFF4E6"), (60, 3.0, "BFC8FF"), (190, 1.6, "C9CCFF"), (120, 1.4, "FFFFFF")):
            l = bpy.data.lights.new("l", "AREA"); l.energy = power; l.size = size; l.color = tuple(lin(col))
            o = bpy.data.objects.new("l", l); self.fixed.objects.link(o); self.lights.append(o)
        cam = bpy.data.cameras.new("cam"); cam.lens = 70; cam.sensor_width = 36
        self.cam = bpy.data.objects.new("cam", cam); self.fixed.objects.link(self.cam); sc.camera = self.cam
        self.shapes = {}
        self.reset()

    def reset(self):
        for o in list(self.props.objects):
            bpy.data.objects.remove(o, do_unlink=True)
        self.dyn, self.points = [], []
        self.pose = lambda u: {}
        self.time = REP
        self.view = (55, 8)
        self.margin = 1.07
        self.ground = 0.0
        self.close = None          # joints for a close-up: shown in a second rep after the whole figure
        self.close_view = None     # the view of that second rep, when it differs
        self.only = None           # joints to frame instead of the whole figure
        self.body.log = []

    # ------------------------------------------------------------------------------------------ shapes

    def _mesh(self, key):
        if key in self.shapes:
            return self.shapes[key]
        kind = key[0]
        if kind == "rod":
            n = 20
            v = [(math.cos(2 * math.pi * i / n), math.sin(2 * math.pi * i / n), z) for z in (0, 1) for i in range(n)]
            f = [(i, (i + 1) % n, n + (i + 1) % n, n + i) for i in range(n)] + [tuple(reversed(range(n))), tuple(range(n, 2 * n))]
            sm = [True] * n + [False] * 2
        elif kind == "ball":
            v, f = B._ellipsoid((0, 0, 0), (1, 1, 1), n=12); v = [tuple(p) for p in v]; sm = [True] * len(f)
        elif kind == "disc":                # a plate with rounded edges: unit radius, thickness ratio t, axis z
            t, n = key[1], 48
            prof = [(0.0, t / 2 * 0.55), (0.62, t / 2 * 0.55), (0.68, t / 2), (0.93, t / 2), (0.985, t / 2 * 0.75), (1.0, 0.0)]
            prof = prof + [(r, -z) for r, z in reversed(prof[:-1])]
            v = [(r * math.cos(2 * math.pi * i / n), r * math.sin(2 * math.pi * i / n), z) for r, z in prof for i in range(n)]
            f = [(k * n + i, k * n + (i + 1) % n, (k + 1) * n + (i + 1) % n, (k + 1) * n + i) for k in range(len(prof) - 1) for i in range(n)]
            f = [tuple(reversed(q)) for q in f]
            sm = [False] * len(f)
        elif kind == "box":                 # rounded box of the given size
            sx, sy, sz, r = key[1:]
            v, f = [], []
            n = 5
            m = 4 * n
            layers = [(-sz / 2 + r - r * math.cos(a), r - r * math.sin(a)) for a in np.linspace(0, math.pi / 2, n)]
            layers = layers + [(-z, i) for z, i in reversed(layers)]
            for z, inset in layers:
                for q, (cx, cy) in enumerate(((1, 1), (-1, 1), (-1, -1), (1, -1))):
                    for a in np.linspace(q * math.pi / 2, (q + 1) * math.pi / 2, n):
                        rr = r - inset
                        v.append((cx * (sx / 2 - r) + rr * math.cos(a), cy * (sy / 2 - r) + rr * math.sin(a), z))
            for k in range(len(layers) - 1):
                f += [(k * m + i, k * m + (i + 1) % m, (k + 1) * m + (i + 1) % m, (k + 1) * m + i) for i in range(m)]
            f += [tuple(reversed(range(m))), tuple(range((len(layers) - 1) * m, len(layers) * m))]
            sm = [True] * (len(f) - 2) + [False] * 2
        me = bpy.data.meshes.new(str(key))
        me.from_pydata(v, [], f)
        me.polygons.foreach_set("use_smooth", sm)
        self.shapes[key] = me
        return me

    def _add(self, key, mat, place):
        me = self._mesh(key)
        if not me.materials:
            me.materials.append(None)
        o = bpy.data.objects.new("p", me)
        o.material_slots[0].link = "OBJECT"; o.material_slots[0].material = self.mat[mat]
        self.props.objects.link(o)
        self.dyn.append((o, place))
        return o

    def rod(self, a, b, r=0.014, mat="steel"):
        """A cylinder from a to b."""
        def place(J, u):
            p, q = V(_call(a, J, u)), V(_call(b, J, u))
            L = max(np.linalg.norm(q - p), 1e-4)
            F = frame(z=q - p, x=X if abs(norm(q - p)[0]) < 0.9 else Y)
            return p, F @ np.diag([r, r, L])
        return self._add(("rod",), mat, place)

    def ball(self, c, r, mat="iron"):
        return self._add(("ball",), mat, lambda J, u: (V(_call(c, J, u)), np.eye(3) * r))

    def disc(self, c, axis, r, t=0.04, mat="plate"):
        """A plate: centre, axis, radius, thickness."""
        def place(J, u):
            ax = norm(_call(axis, J, u))
            return V(_call(c, J, u)), frame(z=ax, x=X if abs(ax[0]) < 0.9 else Y) * r
        return self._add(("disc", round(t / r, 3)), mat, place)

    def box(self, size, c, rot=None, mat="frame", r=0.012):
        """A rounded box: size, centre, rotation matrix."""
        r = min(r, min(size) / 2 * 0.98)
        return self._add(("box", *[round(float(s), 4) for s in size], round(r, 4)), mat,
                         lambda J, u: (V(_call(c, J, u)), np.eye(3) if rot is None else _call(rot, J, u)))

    def path(self, pts, r=0.014, mat="steel"):
        """Rods through the points, with round joints."""
        for i in range(len(pts) - 1):
            self.rod(pts[i], pts[i + 1], r, mat)
        for p in pts[1:-1]:
            self.ball(p, r, mat)

    def fit(self, *pts):
        """Extra points (or functions) the camera must keep in view."""
        self.points += list(pts)

    # ------------------------------------------------------------------------------------------ equipment

    def barbell(self, c, axis=X, half=1.02, plate=0.215, plates=2, r=0.014, inner=0.66, fit=True):
        """An Olympic bar with its middle at c."""
        ax = lambda J, u: norm(_call(axis, J, u))
        at = lambda k: (lambda J, u: V(_call(c, J, u)) + ax(J, u) * k)
        self.rod(at(-half), at(half), r, "steel")
        for s in (-1, 1):
            self.rod(at(s * (inner - 0.03)), at(s * half), 0.024, "steel")
            for i in range(plates):
                rr = plate * (1 if i == 0 else 0.82)
                self.disc(at(s * (inner + 0.03 + i * 0.05)), axis, rr, 0.045, "plate")
                self.disc(at(s * (inner + 0.03 + i * 0.05)), axis, rr * 0.30, 0.052, "rim")
        if fit:
            self.fit(at(-inner - 0.1), at(inner + 0.1), *[lambda J, u, s=s, d=d: at(inner * s + 0.05 * s)(J, u) + d * plate for s in (-1, 1) for d in (Y, -Y, Z, -Z)])

    def dumbbell(self, side, r=0.062, half=0.088, axis=None, at=None):
        """A dumbbell in the hand of that side."""
        ax = axis or (lambda J, u: J["thumb" + side])
        c = at or (lambda J, u: J["G" + side])
        p = lambda k: (lambda J, u: V(_call(c, J, u)) + norm(_call(ax, J, u)) * k)
        self.rod(p(-half), p(half), 0.014, "steel")
        for s in (-1, 1):
            self.disc(p(s * (half - 0.012)), ax, r, 0.052, "plate")
            self.disc(p(s * (half + 0.018)), ax, r * 0.72, 0.034, "rim")
            self.fit(lambda J, u, s=s: p(s * half)(J, u) + Z * r, lambda J, u, s=s: p(s * half)(J, u) - Z * r)

    def dumbbells(self, **k):
        self.dumbbell("R", **k); self.dumbbell("L", **k)

    def cable(self, a, b, r=0.0055):
        self.rod(a, b, r, "cable")

    def tower(self, x, y, height, pulley=None, face=V(0, 1, 0), stack=True):
        """A cable column at (x, y) whose pulley sits at `pulley` height, turned to `face`. Returns the pulley point."""
        f = norm(face); side = np.cross(f, Z)
        c = V(x, y, 0)
        for s in (-1, 1):
            self.rod(c + side * 0.11 * s, c + side * 0.11 * s + Z * height, 0.02, "frame")
        F = np.column_stack([side, f, Z])
        self.box((0.34, 0.46, 0.05), c + Z * 0.025, F, "frame")
        self.box((0.27, 0.07, 0.06), c + Z * height, F, "frame")
        if stack:
            for i in range(7):
                self.box((0.16, 0.07, 0.045), c - f * 0.02 + Z * (0.09 + i * 0.052), F, "iron", 0.006)
        h = height - 0.06 if pulley is None else pulley
        p = c + f * 0.09 + Z * h
        self.box((0.24, 0.05, 0.09), c + Z * h, F, "iron")
        self.disc(p, side, 0.042, 0.022, "rim")
        return p + f * 0.03

    def bench(self, c, angle=0, length=1.22, width=0.28, seat=None, h=0.44, seat_angle=0, legs=True):
        """A bench. Flat: c = middle of the pad's top (x, y). With `seat` the back pad leans by `angle` (0 = flat, 90 = upright)
        around the hinge at c, the pad runs to -y and the seat of that length runs to +y."""
        c = V(c[0], c[1], h)
        if seat is None:
            self.box((width, length, 0.075), c - Z * 0.0375, None, "pad", 0.03)
            ends = (c + Y * (length / 2 - 0.14), c - Y * (length / 2 - 0.14))
        else:
            d = V(0, -math.cos(math.radians(angle)), math.sin(math.radians(angle)))
            n = V(0, math.sin(math.radians(angle)), math.cos(math.radians(angle)))
            F = np.column_stack([X, -d, n])
            self.box((width, length, 0.075), c + d * length / 2 - n * 0.0375, F, "pad", 0.03)
            sd = V(0, math.cos(math.radians(seat_angle)), math.sin(math.radians(seat_angle)))
            sn = V(0, -math.sin(math.radians(seat_angle)), math.cos(math.radians(seat_angle)))
            self.box((width, seat, 0.075), c + sd * (seat / 2 + 0.01) - sn * 0.0375, np.column_stack([X, sd, sn]), "pad", 0.03)
            ends = (c + Y * (seat * 0.6), c - Y * 0.42)
            if angle > 5:
                self.rod(ends[1] * V(1, 1, 0) + Z * (h - 0.12), c + d * length * 0.55 - n * 0.08, 0.018, "frame")
        if legs:
            a, b = (V(e[0], e[1], h - 0.12) for e in ends)
            self.rod(a, b, 0.026, "frame")
            for e in (a, b):
                self.rod(V(e[0], e[1], 0.02), e, 0.024, "frame")
                self.rod(V(e[0] - 0.2, e[1], 0.022), V(e[0] + 0.2, e[1], 0.022), 0.022, "frame")

    def pullup_bar(self, z=2.25, half=0.62, y=0.0, neutral=False, posts=True, bar=True):
        if bar:
            self.rod(V(-half, y, z), V(half, y, z), 0.016, "steel")
        if posts:
            for s in (-1, 1):
                self.rod(V(s * half, y, 0), V(s * half, y, z + 0.06), 0.028, "frame")
                self.box((0.07, 0.7, 0.05), V(s * half, y, 0.025), None, "frame")

    def smith(self, y=0.0, half=0.62, height=2.15):
        for s in (-1, 1):
            self.rod(V(s * half, y, 0), V(s * half, y, height), 0.017, "frame")
            self.box((0.07, 0.8, 0.05), V(s * half, y, 0.025), None, "frame")
        self.rod(V(-half, y, height), V(half, y, height), 0.022, "frame")

    def smith_bar(self, c, half=0.86, plate=0.2, fit=True):
        self.barbell(c, X, half, plate, 1, inner=0.70, fit=fit)
        for s in (-1, 1):
            self.box((0.05, 0.07, 0.10), lambda J, u, s=s: V(_call(c, J, u)) + X * 0.62 * s, None, "iron")

    def weight_stack(self, x, y, n=8, lift=None):
        """A weight stack; `lift` (J, u) -> metres raises its upper half."""
        for i in range(n):
            up = i >= n // 2
            self.box((0.20, 0.10, 0.045), (lambda J, u, i=i, up=up: V(x, y, 0.10 + i * 0.052 + (_call(lift, J, u) if up and lift else 0))), None, "iron", 0.006)
        for s in (-1, 1):
            self.rod(V(x + 0.07 * s, y, 0.05), V(x + 0.07 * s, y, 1.35), 0.009, "steel")
            self.rod(V(x + 0.14 * s, y, 0.0), V(x + 0.14 * s, y, 1.40), 0.02, "frame")
        self.box((0.34, 0.12, 0.05), V(x, y, 1.40), None, "frame"); self.box((0.34, 0.30, 0.05), V(x, y, 0.025), None, "frame")

    def dip_belt(self, plates=1, r=0.13):
        """A dip belt with a plate that hangs between the legs."""
        hip = lambda J, u: J["P"] + J["Rp"] @ V(0, 0.03, 0.035)
        low = lambda J, u: J["P"] + J["Rp"] @ V(0, 0.09, 0) - Z * 0.36
        for s in (-1, 1):
            self.rod(lambda J, u, s=s: J["P"] + J["Rp"] @ V(0.125 * s, 0.055, 0.045), lambda J, u: low(J, u) + Z * r, 0.006, "cable")
        for i in range(plates):
            self.disc(lambda J, u, i=i: low(J, u) + J["Rp"] @ V(0, 0.045 * i, 0), lambda J, u: J["Rp"] @ Y, r, 0.04, "plate")
            self.disc(lambda J, u, i=i: low(J, u) + J["Rp"] @ V(0, 0.045 * i, 0), lambda J, u: J["Rp"] @ Y, r * 0.3, 0.05, "rim")

    # ------------------------------------------------------------------------------------------ frames

    def us(self):
        """The u of every video frame."""
        one = self._us()
        return one + [round(u + CLOSE, 4) for u in one] if self.close else one

    def _us(self):
        out = []
        for seg in self.time:
            d, a, b = seg[:3]
            n = max(1, round(d * FPS))
            for i in range(n):
                t = i / n
                if len(seg) < 4:
                    t = 0.5 - 0.5 * math.cos(math.pi * t)
                out.append(round(a + (b - a) * t, 4))
        return out

    def _look(self, us, only=None, view=None):
        pts = []
        for u in us:
            J = self.body.solve(self.pose(u))
            if only:
                pts += [J[k] for k in only if isinstance(k, str)] + [V(k(J, u)) for k in only if callable(k)]
                continue
            for k in ("SR", "SL", "ER", "EL", "GR", "GL", "KR", "KL", "AR", "AL", "toeR", "toeL", "heelR", "heelL"):
                pts.append(J[k])
            pts += [J["head"] + J["Rh"] @ V(*d) for d in ((0, 0, 0.12), (0, 0.10, 0), (0, -0.10, 0), (0.08, 0, 0), (-0.08, 0, 0))]
            pts += [J["P"] + J["Rp"] @ V(*d) for d in ((0.15, 0, 0), (-0.15, 0, 0), (0, -0.13, 0), (0, 0.1, 0))]
            pts += [V(_call(p, J, u)) for p in self.points]
        pts = np.array(pts)
        az, el = (math.radians(a) for a in view or self.view)
        fwd = -V(math.sin(az) * math.cos(el), math.cos(az) * math.cos(el), math.sin(el))   # from the camera into the scene
        right = norm(np.cross(fwd, Z)); up = np.cross(right, fwd)
        R = np.column_stack([right, up, -fwd])
        tx = 18 / 70; ty = tx * H / W
        # Smallest distance that keeps every point inside: solve per axis with perspective.
        q = pts @ R
        dist = 0
        ctr = [(q[:, 0].min() + q[:, 0].max()) / 2, (q[:, 1].min() + q[:, 1].max()) / 2]
        for _ in range(12):
            dist = max(((np.abs(q[:, i] - ctr[i]) + 0.035) * self.margin / t + q[:, 2]).max() for i, t in ((0, tx), (1, ty)))
            for i, t in ((0, tx), (1, ty)):
                s = (q[:, i] - ctr[i]) / (dist - q[:, 2])
                ctr[i] += (s.max() + s.min()) / 2 * (dist - q[:, 2].mean())
        pos = R @ V(ctr[0], ctr[1], dist)
        if only and not view:
            return pos, R, self.cams[0][2]
        mid = pts.mean(axis=0)
        if not only:
            self.floor.location = (mid[0], mid[1], self.ground); self.floor.scale = (1.7, 1.7, 1)
        # The lights stand relative to the camera, so every clip is lit alike.
        back = -V(fwd[0], fwd[1], 0); back = norm(back); rt = V(right[0], right[1], 0)
        lights = []
        for off in (back * 2.0 - rt * 1.9 + Z * 2.6, back * 2.4 + rt * 2.2 + Z * 0.9, -back * 2.2 + rt * 1.4 + Z * 2.3, -back * 1.8 - rt * 2.2 + Z * 1.7):
            p = mid * V(1, 1, 0) + Z * max(mid[2], 0.5) + off
            lights.append((p, frame(z=off, x=np.cross(Z, off))))
        return pos, R, lights

    def _shoot(self, i):
        """Puts the camera and the lights in place for the whole figure (0) or the second rep (1)."""
        pos, R, lights = self.cams[i]
        self._matrix(self.cam, pos, R)
        for o, (p, L) in zip(self.lights, lights):
            self._matrix(o, p, L)

    @staticmethod
    def _matrix(o, pos, R):
        M = np.eye(4); M[:3, :3] = R; M[:3, 3] = pos
        o.matrix_world = Matrix(M.tolist())

    def setup(self, shade, one=False):
        self.body.color(shade, lin(SKIN), lin(HAIR), lin(SHORTS), lin(LIT), one)
        us = self._us()
        some = sorted(set(us))[:: max(1, len(set(us)) // 8)] + [max(us), min(us)]
        whole = self._look(some)
        self.cams = (whole, whole)
        near = self._look(some, self.close or self.only, self.close_view) if self.close or self.only else whole
        self.cams = (near if self.only else whole, near)
        self._shoot(0)
        return self.us()

    def draw(self, u, path):
        self._shoot(int(u >= CLOSE - 5))
        u = u - CLOSE if u >= CLOSE - 5 else u
        J = self.body.apply(self.pose(u))
        for o, place in self.dyn:
            p, R = place(J, u)
            self._matrix(o, p, R)
        self.sc.render.filepath = path
        bpy.ops.render.render(write_still=True)
        return J
