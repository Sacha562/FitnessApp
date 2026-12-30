"""The figure in motion: the solver from a pose to joints, and the skin that follows them.

Every frame moves the vertices of the rest meshes (shape.py) with numpy, so a pose is plain data and a re-render gives the
same picture.
"""
import math

import bpy
import numpy as np

from shape import ARM_MUSCLES, HEM, LEG_MUSCLES, SOLE, TORSO_MUSCLES, WAIST, rest
from vec import *

UPPER, FORE, HAND = 0.29, 0.25, 0.078
THIGH, SHANK, ANKLE = 0.43, 0.42, 0.078
HIP_X = 0.092
LUMBAR = V(0, -0.012, 0.10)
THOR = V(0, 0.0, 0.25)
SHOULDER = V(0.182, -0.012, 0.485)
NECK = V(0, -0.012, 0.565)
HIP_H = THIGH + SHANK + ANKLE

BALL = np.array([0, 0.12, -0.066])


def two_bone(s, t, a, b, pole):
    """The middle joint between s and t, and how far t is out of reach."""
    d = t - s
    L = float(np.linalg.norm(d))
    miss = max(0.0, L - (a + b)) + max(0.0, abs(a - b) - L)
    L2 = min(max(L, abs(a - b) + 1e-4), a + b - 1e-5)
    n = norm(d)
    p = perp(pole, n)
    k = (a * a - b * b + L2 * L2) / (2 * L2)
    h = math.sqrt(max(a * a - k * k, 0.0))
    return s + n * k + p * h, miss


class Body:
    """The Blender objects of the figure and the solver from a pose (a dict, see kit.py) to vertices."""

    def __init__(self, cache, mat_skin, mat_shoe, coll):
        self.rest = rest(cache)
        self.ob = {}
        for name, src in (("torso", "torso"), ("head", "head"), ("armR", "arm"), ("armL", "arm"), ("legR", "leg"), ("legL", "leg"),
                          ("fistR", "fist"), ("fistL", "fist"), ("flatR", "flat"), ("flatL", "flat"), ("footR", "foot"), ("footL", "foot")):
            co, fa = self.rest[src + "_co"], self.rest[src + "_fa"]
            left = name.endswith("L")
            if left:
                co = co * V(-1, 1, 1); fa = fa[:, ::-1]
            me = bpy.data.meshes.new(name)
            me.from_pydata(co.tolist(), [], fa.tolist())
            me.polygons.foreach_set("use_smooth", [True] * len(me.polygons))
            me.color_attributes.new("Col", "FLOAT_COLOR", "POINT")
            me.materials.append(mat_shoe if src == "foot" else mat_skin)
            o = bpy.data.objects.new(name, me)
            coll.objects.link(o)
            self.ob[name] = (o, src, co)
        self.log = []

    MIDLINE = ("rectus_abdominis", "obliques", "erectors")

    def color(self, shade, skin, hair, shorts, lit, one=False):
        """shade: region id -> 0..1 share of the highlight colour. one = a one-sided exercise: only the working (right) side
        lights up, and the trunk muscles that work on both sides."""
        half = {k: v for k, v in shade.items() if k in self.MIDLINE}
        for name, (o, src, co) in self.ob.items():
            base, share = np.tile(skin, (len(co), 1)), np.zeros((len(co), 1))
            if src == "head":
                w = self.rest["head_w"][:, None]
                base = base * (1 - w) + hair * w
            if src in ("torso", "leg"):
                w = (1 - sstep(co[:, 2], WAIST - 0.003, WAIST + 0.003) if src == "torso" else sstep(co[:, 2], -HEM - 0.003, -HEM + 0.003))[:, None]
                base = base * (1 - w) + shorts * w
            ms = {"torso": TORSO_MUSCLES, "arm": ARM_MUSCLES, "leg": LEG_MUSCLES}.get(src)
            if ms:
                of = lambda d: self.rest[src + "_w"] @ np.array([d.get(m[0], 0.0) for m in ms])
                s = of(half if one and name.endswith("L") else shade)
                if one and src == "torso":
                    k = sstep(co[:, 0], -0.012, 0.012)
                    s = s * k + of(half) * (1 - k)
                share = s[:, None]
            col = np.column_stack([base * (1 - share) + lit * share, share])
            o.data.color_attributes["Col"].data.foreach_set("color", col.ravel().astype(np.float32))

    def _put(self, name, co):
        o = self.ob[name][0]
        o.data.vertices.foreach_set("co", co.ravel().astype(np.float32))
        o.data.update()
        o.hide_render = False

    def solve(self, p):
        """Solves pose p into joint positions and frames (J) without touching the meshes."""
        J = {}
        P = V(p.get("pelvis", (0, 0, HIP_H)))
        Rp = rz(p.get("yaw", 0)) @ ry(p.get("roll", 0)) @ rx(-p.get("pitch", 0))
        if "Rp" in p:
            Rp = p["Rp"]
        Rl = Rp @ rx(-p.get("lumbar", 0)) @ ry(p.get("side", 0) / 2) @ rz(p.get("twist", 0) / 2)
        Rt = Rl @ rx(-p.get("thor", 0)) @ ry(p.get("side", 0) / 2) @ rz(p.get("twist", 0) / 2)
        L = P + Rp @ LUMBAR
        T = L + Rl @ (THOR - LUMBAR)
        N = T + Rt @ (NECK - THOR)
        Rh = Rt @ rz(p.get("turn", 0)) @ rx(-p.get("neck", 0))
        J.update(P=P, L=L, T=T, N=N, Rp=Rp, Rl=Rl, Rt=Rt, Rh=Rh, head=N + Rh @ V(0, 0.02, 0.16), miss=0.0)
        for s, sg in (("R", 1), ("L", -1)):
            a = p.get("arm" + s)
            if a is None:
                a = p["arms"] if s == "R" else mirror_limb(p["arms"])
            sc = V(p.get("scap" + s, p.get("scap", (0, 0, 0))))
            base = SHOULDER * V(sg, 1, 1)
            off = V(0, 0, 0)
            for _ in range(3):
                S = T + Rt @ (base - THOR + off)
                E, G, u, f, hinge, miss = self._arm(a, S, Rt, sg, T)
                up = float((Rt.T @ u)[2])          # -1 hanging, +1 overhead
                k = float(sstep(up, -0.35, 1.0))
                off = V(-0.020 * sg * k + sg * sc[0], sc[1], 0.050 * k + sc[2])
            J["miss"] = max(J["miss"], miss)
            if miss > 0.012:
                self.log.append(f"arm{s} out of reach by {miss * 100:.1f} cm")
            z = -u
            F = np.column_stack([hinge, np.cross(z, hinge), z])
            bend = math.degrees(math.acos(max(-1, min(1, float(u @ f)))))
            chest = Rt if a.get("on") == "chest" else np.eye(3)
            hd = norm(chest @ V(a["hd"])) if "hd" in a else f
            g = a.get("grip", "neutral")
            g = g if isinstance(g, str) else chest @ V(g)
            if isinstance(g, str):
                g = {"over": V(-sg, 0, 0), "under": V(sg, 0, 0), "neutral": np.cross(-f, hinge),
                     "sup": hinge * sg, "pron": -hinge * sg}[g]
            g = perp(g, hd)
            back = np.cross(hd, g)
            H = np.column_stack([back, g, -hd])
            W = E + f * FORE
            J.update({"S" + s: S, "E" + s: E, "W" + s: W, "G" + s: W + hd * HAND, "F" + s: F, "bend" + s: bend, "H" + s: H, "u" + s: u,
                      "f" + s: f, "off" + s: off, "open" + s: a.get("open", False), "palm" + s: -back * sg, "thumb" + s: g})
        for s, sg in (("R", 1), ("L", -1)):
            g = p.get("leg" + s)
            if g is None:
                g = p["legs"] if s == "R" else mirror_limb(p["legs"])
            Hp = P + Rp @ V(HIP_X * sg, 0, 0)
            if "to" in g:
                A = V(g["to"])
                pole = V(g.get("pole", (0.25 * sg, 1, 0)))
                K, miss = two_bone(Hp, A, THIGH, SHANK, pole)
                J["miss"] = max(J["miss"], miss)
                if miss > 0.012:
                    self.log.append(f"leg{s} out of reach by {miss * 100:.1f} cm")
                t, k = norm(K - Hp), norm(A - K)
                if miss > 0:
                    A = K + k * SHANK
            else:
                t, k = norm(g["thigh"]), norm(g["shank"])
                if g.get("local"):
                    t, k = Rp @ t, Rp @ k
                pole = V(g["pole"]) if "pole" in g else Rp @ Y
                K = Hp + t * THIGH; A = K + k * SHANK
            hinge = np.cross(k, t)
            if np.linalg.norm(hinge) < 0.2:
                hinge = np.cross(norm(A - Hp), perp(pole, norm(A - Hp)))
            hinge = perp(hinge, t)
            z = -t
            F = np.column_stack([hinge, np.cross(z, hinge), z])
            bend = math.degrees(math.acos(max(-1, min(1, float(t @ k)))))
            fo = g.get("foot", {})
            if "toe" in fo:                          # world direction of the toes and the sole's up side
                Q = frame(y=V(fo["toe"]), x=np.cross(V(fo["toe"]), V(fo.get("up", (0, 0, 1)))))
            else:                                    # relative to the shank: plantar flexion in degrees
                Q = np.column_stack([hinge, np.cross(-k, hinge), -k]) @ rx(-fo.get("plantar", 0)) @ rz(-sg * fo.get("out", 6))
            J.update({"H" + s + "p": Hp, "K" + s: K, "A" + s: A, "T" + s + "f": F, "kbend" + s: bend, "Q" + s: Q, "tb" + s: fo.get("bend", 0), "t" + s: t, "k" + s: k,
                      "toe" + s: A + Q @ (BALL + rx(fo.get("bend", 0)) @ (V(0, 0.16, -0.06) - BALL)), "ball" + s: A + Q @ V(0, 0.12, -SOLE), "heel" + s: A + Q @ V(0, -0.045, -SOLE)})
        return J

    @staticmethod
    def _arm(a, S, Rt, sg, T):
        if a.get("on") == "chest":          # the spec is written in rest coordinates of the chest and moves with it
            a = dict(a)
            if "to" in a:
                a["to"] = T + Rt @ (V(a["to"]) - THOR)
            for k in ("pole", "hd", "grip", "upper", "fore"):
                if k in a and not isinstance(a[k], str):
                    a[k] = Rt @ V(a[k])
        if "to" in a:
            t = V(a["to"])
            pole = V(a.get("pole", (0.3 * sg, -1, 0)))
            fl = FORE + HAND
            if "hd" in a:
                t = t - norm(a["hd"]) * HAND; fl = FORE
            E, miss = two_bone(S, t, UPPER, fl, pole)
            u, f = norm(E - S), norm(t - E)
        else:
            u, f = norm(a["upper"]), norm(a["fore"])
            E, miss = S + u * UPPER, 0.0
            pole = V(a["pole"]) if "pole" in a else None
        hinge = np.cross(u, f)
        if np.linalg.norm(hinge) < 0.2 or a.get("usepole"):
            d = norm(u + f)
            hinge = np.cross(perp(pole if pole is not None else Rt @ V(0.3 * sg, -1, 0), d), d)
        return E, None, u, f, perp(hinge, u), miss

    def apply(self, p):
        J = self.solve(p)
        r = self.rest
        co = r["torso_co"].copy()
        for s, sg in (("R", 1), ("L", -1)):
            w = np.exp(-np.sum((r["torso_co"] - SHOULDER * V(sg, 1, 1)) ** 2, axis=1) / (2 * 0.075 ** 2))[:, None]
            co += w * J["off" + s]
        z = r["torso_co"][:, 2]
        w1 = sstep(z, 0.03, 0.17)[:, None]; w2 = sstep(z, 0.18, 0.32)[:, None]
        a = J["P"] + co @ J["Rp"].T
        b = J["L"] + (co - LUMBAR) @ J["Rl"].T
        c = J["T"] + (co - THOR) @ J["Rt"].T
        h = J["N"] + (co - NECK) @ J["Rh"].T         # the neck bends along with the head
        w3 = sstep(z, 0.545, 0.635)[:, None]
        self._put("torso", ((a * (1 - w1) + b * w1) * (1 - w2) + c * w2) * (1 - w3) + h * w3)
        self._put("head", J["N"] + (r["head_co"] - NECK) @ J["Rh"].T)
        for s, sg in (("R", 1), ("L", -1)):
            ref = J["Rt"] @ norm(V(0.5 * sg, 0.15, -0.85))
            rf = swing(J["Rt"] @ -Z, ref) @ J["Rt"]
            self._put("arm" + s, self._limb("arm" + s, J["S" + s], J["F" + s], J["u" + s], ref, rf, UPPER, J["bend" + s], 0.05, np.cross(J["u" + s], J["f" + s])))
            t = J["t" + s]
            rf = J["Rp"]
            self._put("leg" + s, self._limb("leg" + s, J["H" + s + "p"], J["T" + s + "f"], t, J["Rp"] @ -Z, rf, THIGH, J["kbend" + s], 0.062, np.cross(J["t" + s], J["k" + s])))
            hand, other = ("flat", "fist") if J["open" + s] else ("fist", "flat")
            at = J["W" + s] if J["open" + s] else J["G" + s]
            self._put(hand + s, at + self.ob[hand + s][2] @ J["H" + s].T)
            self.ob[other + s][0].hide_render = True
            fc = self.ob["foot" + s][2]
            if J["tb" + s]:                          # the toes stay on the floor when the heel lifts
                w = sstep(fc[:, 1], BALL[1] - 0.035, BALL[1] + 0.025) * math.radians(J["tb" + s])
                y, z = fc[:, 1] - BALL[1], fc[:, 2] - BALL[2]
                fc = np.column_stack([fc[:, 0], BALL[1] + y * np.cos(w) - z * np.sin(w), BALL[2] + y * np.sin(w) + z * np.cos(w)])
            self._put("foot" + s, J["A" + s] + fc @ J["Q" + s].T)
        return J

    def _limb(self, name, at, F, d, ref, Rref, joint, bend, soft, axis):
        co = self.ob[name][2].copy()
        depth = -co[:, 2]
        # The skin near the root joint keeps the trunk's roll; the far end follows the hinge.
        sw = swing(ref, d) @ Rref
        tau = math.atan2(float(np.dot(np.cross(sw[:, 0], F[:, 0]), F[:, 2])), float(sw[:, 0] @ F[:, 0]))
        t = -(1 - sstep(depth, 0.0, joint * 0.8)) * tau
        c, s = np.cos(t), np.sin(t)
        co[:, 0], co[:, 1] = co[:, 0] * c - co[:, 1] * s, co[:, 0] * s + co[:, 1] * c
        if bend > 0.05:
            ax = norm(F.T @ axis)
            th = (sstep(depth, joint - soft, joint + soft) * math.radians(bend))[:, None]
            q = co + V(0, 0, joint)
            co = q * np.cos(th) + np.cross(ax, q) * np.sin(th) + ax * (q @ ax)[:, None] * (1 - np.cos(th)) - V(0, 0, joint)
        return at + co @ F.T


def mirror_limb(l):
    out = {}
    for k, v in l.items():
        if k in ("to", "pole", "upper", "fore", "hd", "thigh", "shank") or (k == "grip" and not isinstance(v, str)):
            out[k] = mir(v)
        elif k == "foot":
            out[k] = {a: (mir(b) if a in ("toe", "up") else b) for a, b in v.items()}
        else:
            out[k] = v
    return out
