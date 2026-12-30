"""Shared building blocks of the motions: feet, stances, lying and hanging positions, and the registry of clips."""
import math

import body as B
from kit import *

ANK, HIP = B.ANKLE, B.HIP_H
ARM = B.UPPER + B.FORE + B.HAND
EX = {}


def ex(slug, view=(55, 8), time=None, margin=None):
    """Registers the clip of a catalog slug."""
    def deco(fn):
        assert slug not in EX, slug
        EX[slug] = dict(fn=fn, view=view, time=time or REP, margin=margin)
        return fn
    return deco


def sind(a):
    return math.sin(math.radians(a))


def cosd(a):
    return math.cos(math.radians(a))


def foot(x, y=0.0, out=12, z=0.0):
    """A foot flat on the floor (or on a surface at height z)."""
    return dict(to=V(x, y, ANK + z), pole=V(sind(out + 6), cosd(out + 6), 0.05), foot=dict(toe=V(sind(out), cosd(out), 0)))


def on_ball(x, y, heel, out=4, z=0.0):
    """A foot on its ball at (x, y), the heel raised by `heel` degrees (negative: dropped below the ball)."""
    toe = rz(-out) @ V(0, cosd(heel), -sind(heel)); up = rz(-out) @ V(0, sind(heel), cosd(heel))
    Q = frame(y=toe, x=np.cross(toe, up))
    return dict(to=V(x, y, z) - Q @ V(0, 0.12, -B.SOLE), pole=V(0.12, 1, 0), foot=dict(toe=toe, up=up, bend=max(heel, 0)))


def on_heel(x, y, lift, out=4, z=0.0):
    """A foot on its heel with the toes lifted by `lift` degrees."""
    toe = rz(-out) @ V(0, cosd(lift), sind(lift)); up = rz(-out) @ V(0, -sind(lift), cosd(lift))
    Q = frame(y=toe, x=np.cross(toe, up))
    return dict(to=V(x, y, z) - Q @ V(0, -0.045, -B.SOLE), pole=V(0.1, 1, 0.1), foot=dict(toe=toe, up=up))


def stand(w=0.11, out=10, y=0.0, lean=0.0, soft=0.004, z=0.0):
    """Upright stance: the feet at x = +-w."""
    h = math.sqrt((B.THIGH + B.SHANK - soft) ** 2 - (w - B.HIP_X) ** 2)
    return dict(pelvis=V(0, y - 0.012, ANK + h + z), pitch=lean, legs=foot(w, y, out, z))


def squat(shank, thigh, w=0.18, out=18, y=0.0, z=0.0):
    """Squat position from the shank's and the thigh's angle to the vertical; the lean of the trunk is added by the caller."""
    k = 1 - (1 - cosd(out + 6)) * sind(min(thigh, 90)); j = 1 - (1 - cosd(out)) * sind(shank)
    ky, kz = B.SHANK * j * sind(shank), B.SHANK * cosd(shank)
    P = V(0, y + ky - B.THIGH * k * sind(thigh), z + ANK + kz + B.THIGH * cosd(thigh))
    return dict(pelvis=P, legs=foot(w, y, out, z))


def trunk(p, v):
    """World position of trunk point v (rest coordinates, pelvis at the origin) for a straight trunk."""
    return V(p["pelvis"]) + rz(p.get("yaw", 0)) @ ry(p.get("roll", 0)) @ rx(-p.get("pitch", 0)) @ V(v)


def lean_over(P, v, y):
    """The pitch that brings trunk point v above y."""
    lo, hi = -25.0, 88.0
    for _ in range(40):
        m = (lo + hi) / 2
        lo, hi = (m, hi) if (V(P) + rx(-m) @ V(v))[1] < y else (lo, m)
    return lo


def hinge(bar_y, bar_z, shank, d=0.02, w=0.12, out=8, gx=0.25, arm=ARM - 0.012, z=0.0):
    """Hip hinge with straight hanging arms that hold a load at (bar_y, bar_z): the shoulders stay over the load by d."""
    drop = math.sqrt(max(arm ** 2 - (gx - B.SHOULDER[0]) ** 2 - d ** 2, 0.01))
    knee = V(0, B.SHANK * sind(shank), ANK + z + B.SHANK * cosd(shank))
    S = V(0, bar_y + d, bar_z + drop)
    # The shoulder joint lies a little behind the trunk's axis.
    hip, miss = B.two_bone(knee, S, B.THIGH, float(B.SHOULDER[2]), V(0, -1, 0.0))
    t = S - hip
    lean = math.degrees(math.atan2(t[1], t[2]))
    p = dict(pelvis=hip, pitch=lean, legs=foot(w, 0, out, z), neck=-lean * 0.35)
    return p


def lie(alpha, at, off=0.10, thick=0.115):
    """On a bench whose back pad leans by alpha (0 = flat) around the hinge `at` = (x, y, z): the pelvis and the pitch."""
    d, n = V(0, -cosd(alpha), sind(alpha)), V(0, sind(alpha), cosd(alpha))
    return dict(pelvis=V(at) + d * off + n * thick, pitch=-(90 - alpha))


def sit(h=0.44, y=0.0, lean=0.0, w=0.15, reach=0.44, out=10):
    """Seated with the feet on the floor."""
    return dict(pelvis=V(0, y, h + 0.105), pitch=lean, legs=dict(foot(w, y + reach, out), pole=V(0.15, 0.6, 1)))


def line(ankle, sz, forward=1):
    """A straight body from the ankles up to a shoulder height sz, face down (forward = 1) or face up (-1)."""
    A = V(ankle)
    L = B.THIGH + B.SHANK - 0.002 + float(B.SHOULDER[2])
    a = math.degrees(math.acos(min(1, (sz - A[2]) / L)))
    d = V(0, sind(a) * forward, cosd(a))
    return dict(pelvis=A * V(0, 1, 1) + d * (B.THIGH + B.SHANK - 0.002), pitch=a * forward)


def mid(J, u):
    return (J["GR"] + J["GL"]) / 2


def hang(gx, top, u, lean=-8, back=0.115, low=None, legs=None, bar=2.25):
    """Two-arm hang (u = 0) to chin over the bar (u = 1); the bar runs along x at y = 0."""
    s = math.sqrt((ARM - 0.006) ** 2 - (gx - 0.165) ** 2)
    z0 = bar - s - float(B.SHOULDER[2]) - 0.045 if low is None else low
    z1 = bar - top
    p = dict(pelvis=V(0, 0.012 - back * float(sstep(u, 0, 0.5)), z0 + (z1 - z0) * u), pitch=lean * float(sstep(u, 0, 0.6)), neck=-6 * u)
    p["legs"] = legs or dict(thigh=pol(6, x=0.02), shank=pol(-26, x=-0.05), foot=dict(plantar=28))
    return p


def mirror(p):
    """The same pose with left and right exchanged."""
    q = dict(p)
    for a, b in (("armR", "armL"), ("legR", "legL")):
        q.pop(a, None); q.pop(b, None)
        if b in p: q[a] = B.mirror_limb(p[b])
        if a in p: q[b] = B.mirror_limb(p[a])
    q["pelvis"] = mir(p["pelvis"])
    for k in ("yaw", "roll", "side", "twist", "turn"):
        if k in p: q[k] = -p[k]
    return q


def keys(u, *kv):
    """Piecewise smooth interpolation through (u, value) pairs."""
    if u <= kv[0][0]:
        return kv[0][1]
    for (a, x), (b, y) in zip(kv, kv[1:]):
        if u <= b:
            t = 0.5 - 0.5 * math.cos(math.pi * (u - a) / (b - a))
            return lerp(x, y, t)
    return kv[-1][1]


RELAX = dict(upper=V(0.13, 0.03, -1), fore=V(0.06, 0.14, -1), grip="neutral")          # arm at the side
ON_HIP = dict(on="chest", to=V(0.17, 0.02, 0.09), pole=V(1, -0.5, 0), grip=V(0, 1, 0.3))   # hand on the hip
CROSS = dict(on="chest", to=V(-0.10, 0.135, 0.44), pole=V(0.7, 0.5, -1), grip=V(0, 0.2, 1))  # arms crossed on the chest


# ---------------------------------------------------------------------------------------------- attachments

def straight_bar(st, half=0.30, r=0.013, at=mid, mat="steel"):
    st.rod(lambda J, u: at(J, u) - X * half, lambda J, u: at(J, u) + X * half, r, mat)


def ez_bar(st, half=0.55, plates=1, r=0.012, rad=0.12):
    """A curl bar through both hands, with small plates."""
    o = lambda dx, dz: (lambda J, u: mid(J, u) + X * dx + norm(np.cross(X, J["fR"])) * dz)
    st.path([o(-half, 0), o(-0.26, 0), o(-0.17, 0.028), o(-0.07, 0), o(0.07, 0), o(0.17, 0.028), o(0.26, 0), o(half, 0)], r, "steel")
    for s in (-1, 1):
        for i in range(plates):
            st.disc(o(s * (half - 0.12 + 0.045 * i), 0), X, rad, 0.04, "plate"); st.disc(o(s * (half - 0.12 + 0.045 * i), 0), X, rad * 0.35, 0.047, "rim")
        st.fit(lambda J, u, s=s: o(s * half, 0)(J, u) + Z * rad, lambda J, u, s=s: o(s * half, 0)(J, u) - Z * rad)


def rope(st, pulley, knot=None, tail=0.055):
    """A rope with two ends, one in each hand, on a cable from the pulley."""
    k = knot or (lambda J, u: mid(J, u) + norm(V(_c(pulley, J, u)) - mid(J, u)) * 0.13)
    st.cable(pulley, k)
    st.ball(k, 0.016, "steel")
    for s in "RL":
        end = lambda J, u, s=s: J["G" + s] - norm(k(J, u) - J["G" + s]) * tail
        st.rod(k, end, 0.012, "grip"); st.ball(end, 0.02, "grip")


def _c(v, J, u):
    return v(J, u) if callable(v) else v


def d_handle(st, side, pulley, gap=0.085):
    """A single cable handle in one hand."""
    G = lambda J, u: J["G" + side]
    n = lambda J, u: norm(V(_c(pulley, J, u)) - G(J, u))
    ax = lambda J, u: perp(J["thumb" + side], n(J, u))
    st.rod(lambda J, u: G(J, u) - ax(J, u) * 0.055, lambda J, u: G(J, u) + ax(J, u) * 0.055, 0.014, "grip")
    top = lambda J, u: G(J, u) + n(J, u) * gap
    for s in (-1, 1):
        st.rod(lambda J, u, s=s: G(J, u) + ax(J, u) * 0.055 * s, top, 0.006, "steel")
    st.cable(top, pulley)


def cuff(st, side, pulley):
    """An ankle cuff on a cable."""
    a = lambda J, u: J["A" + side] - J["k" + side] * 0.05
    st.rod(lambda J, u: J["A" + side] - J["k" + side] * 0.075, lambda J, u: J["A" + side] - J["k" + side] * 0.02, 0.046, "belt")
    st.cable(a, pulley)


def bar_cable(st, pulley, half=0.30, mat="steel"):
    straight_bar(st, half, mat=mat)
    st.cable(pulley, mid)
