"""Chest, shoulders and dips."""
from moves import *

FLOOR_FEET = dict(foot(0.24, 0.40, 14), pole=V(0.35, 1, 0.5))


def press(alpha, gx, low, tuck=0.45, gx1=None, h=0.46, feet=FLOOR_FEET, vertical=False, top_y=0.0, reach=0.605):
    """Bench press on a pad that leans by alpha. low = where the load touches, in trunk coordinates (y, z)."""
    base = lie(alpha, V(0, 0, h))
    S = trunk(base, V(0, -0.012, 0.485))
    B0 = trunk(base, V(0, low[0], low[1]))
    g1 = gx if gx1 is None else gx1
    T = V(0, S[1] + top_y, S[2] + math.sqrt(reach ** 2 - (g1 - 0.17) ** 2))
    if vertical:
        T[1] = B0[1] = (T[1] + B0[1]) / 2
        T[2] = S[2] + math.sqrt(reach ** 2 - (g1 - 0.17) ** 2 - (T[1] - S[1]) ** 2)
    down = rx(-base["pitch"]) @ Z                         # towards the head
    def at(u):
        return lerp(T, B0, u)
    def pose(u):
        g = lerp(g1, gx, u)
        return dict(base, legs=feet, neck=6, arms=dict(to=at(u) + X * g, pole=V(1, 0, -1.0) - down * tuck * 1.4, grip="over"))
    return pose, lambda J, u: at(u) if not callable(u) else at(u)


def with_bar(st, f, at, smith=False, bench=None, **k):
    st.pose = f
    if smith:
        y = float(at(None, 0)[1])
        st.smith(y); st.smith_bar(at, **k)
    else:
        st.barbell(at, **k)


def flat_bench(st, h=0.46):
    st.bench((0, -0.36), length=1.25, h=h)


def lean_bench(st, alpha, h=0.46, seat=0.34, seat_angle=8):
    st.bench((0, 0), alpha, 0.84, 0.30, seat, h, seat_angle)


HOOK = lambda alpha, h: dict(thigh=V(0.05, 1, 0.10), shank=V(0.0, 0.25, -1), pole=Z, foot=dict(plantar=5))


def decline_bench(st, alpha, h):
    st.bench((0, 0.02), alpha, 0.90, 0.30, 0.22, h, 2)
    for z, y in ((h + 0.0, 0.48), (h - 0.32, 0.60)):
        st.rod(V(-0.20, y, z - 0.0), V(0.20, y, z - 0.0), 0.045, "pad")
    st.rod(V(0, 0.22, h - 0.08), V(0, 0.52, h - 0.04), 0.022, "frame"); st.rod(V(0, 0.50, h - 0.02), V(0, 0.60, h - 0.32), 0.022, "frame")


@ex("bench_press_barbell", (38, 24))
def _(st):
    f, at = press(0, 0.41, (0.128, 0.385)); flat_bench(st); with_bar(st, f, at)


@ex("close_grip_bench", (30, 26))
def _(st):
    f, at = press(0, 0.20, (0.128, 0.375), tuck=1.5); flat_bench(st); with_bar(st, f, at)


@ex("smith_bench_press", (38, 24))
def _(st):
    f, at = press(0, 0.41, (0.128, 0.40), vertical=True); flat_bench(st); with_bar(st, f, at, True)


@ex("incline_bench_barbell", (50, 16))
def _(st):
    f, at = press(33, 0.40, (0.115, 0.455)); lean_bench(st, 33); with_bar(st, f, at)


@ex("smith_incline_press", (50, 16))
def _(st):
    f, at = press(33, 0.40, (0.115, 0.455), vertical=True); lean_bench(st, 33); with_bar(st, f, at, True)


def decline(st, smith):
    h = 0.66
    f, at = press(-17, 0.40, (0.128, 0.36), h=h, feet=HOOK(-17, h), vertical=smith)
    decline_bench(st, -17, h); with_bar(st, f, at, smith)


@ex("decline_bench_barbell", (52, 16))
def _(st):
    decline(st, False)


@ex("decline_smith_press", (52, 16))
def _(st):
    decline(st, True)


def db_press(st, alpha, low, h=0.46, feet=FLOOR_FEET, wide=0.36):
    f, at = press(alpha, wide, low, gx1=0.20, h=h, feet=feet, tuck=0.6)
    def pose(u):
        p = f(u)
        p["arms"]["grip"] = norm(V(-1, 0, 0) + rx(-p["pitch"]) @ V(0, 0, 0.35) * u)
        return p
    st.pose = pose
    st.dumbbells(r=0.072, half=0.10)


@ex("db_bench_press", (36, 24))
def _(st):
    db_press(st, 0, (0.10, 0.385)); flat_bench(st)


@ex("incline_db_press", (48, 16))
def _(st):
    db_press(st, 33, (0.09, 0.45)); lean_bench(st, 33)


@ex("decline_db_press", (52, 16))
def _(st):
    db_press(st, -17, (0.10, 0.365), 0.66, HOOK(-17, 0.66)); decline_bench(st, -17, 0.66)


# ------------------------------------------------------------------------------------------------ push-ups

def push_ups(st, high, low, foot_z=0.0, w=0.30, ahead=0.0):
    """Push-ups with fixed hands and feet; high and low = height of the shoulders, ahead = shoulders in front of the hands at the top."""
    f = dict(on_ball(0.07, 0.0, 78, 0, foot_z), pole=V(0, 0.2, -1))
    y0 = float(trunk(line(f["to"], high), B.SHOULDER)[1]) - ahead
    hand = V(w, y0 + 0.02 + B.HAND, 0.030)
    def pose(u):
        return dict(line(f["to"], lerp(high, low, u)), legs=f, neck=-8,
                    arms=dict(to=hand, hd=V(0.12, 1, 0), grip="over", pole=V(1, -1.1, 0.2), open=True))
    st.pose = pose
    return f


@ex("push_up", (64, 12))
def _(st):
    push_ups(st, 0.55, 0.215, ahead=0.03)


@ex("push_up_feet_raised", (64, 10))
def _(st):
    push_ups(st, 0.535, 0.235, 0.46, ahead=0.13)
    st.bench((0, 0.0), length=0.40, width=1.0, h=0.46)


@ex("scap_push_up", (72, 10))
def _(st):
    push_ups(st, 0.575, 0.515, w=0.21, ahead=0.02)
    f = st.pose
    def pose(u):
        p = f(u)
        return dict(p, scap=(0, lerp(0.028, -0.032, u), 0), thor=lerp(8, -4, u), pitch=p["pitch"] - lerp(4, -2, u))
    st.pose = pose
    st.close = ("SR", "SL", "ER", "GR", "GL", lambda J, u: J["head"], lambda J, u: J["T"] + J["Rt"] @ V(0, -0.12, 0.1))


# ------------------------------------------------------------------------------------------------ chest machines and flies

def upright_seat(st, h=0.50, back=8, y=0.0, w=0.14, reach=0.42):
    p = sit(h, y, -back, w, reach)
    st.box((0.40, 0.44, 0.08), V(0, y + 0.08, h - 0.04), None, "pad", 0.035)
    t = V(0, -sind(back), cosd(back)); n = V(0, cosd(back), sind(back))
    st.box((0.34, 0.08, 0.74), p["pelvis"] + t * 0.33 - n * 0.16, np.column_stack([X, n, t]), "pad", 0.035)
    st.rod(V(0, y + 0.05, 0.03), V(0, y + 0.05, h - 0.08), 0.03, "frame")
    st.box((0.08, 1.05, 0.05), V(0, y - 0.05, 0.025), None, "frame")
    st.rod(V(0, y - 0.44, 0.03), V(0, y - 0.44, 1.55), 0.032, "frame")
    st.rod(p["pelvis"] + t * 0.45 - n * 0.2, V(0, y - 0.44, h + 0.50), 0.022, "frame")
    return p


def lever_press(st, slug_low, slug_high, back=8, h=0.50, piv=V(0, -0.44, 1.52), pole=V(1, -0.6, -0.5), grip="over", plates=True):
    """A seated press whose two handles hang on arms from a pivot behind the head."""
    p0 = upright_seat(st, h, back)
    def pose(u):
        return dict(p0, neck=4, arms=dict(on="chest", to=lerp(V(slug_low), V(slug_high), u), pole=pole, grip=grip))
    st.pose = pose
    for s, g in (("R", 1), ("L", -1)):
        G = lambda J, u, s=s: J["G" + s]
        P = piv + X * 0.20 * g
        e = lambda J, u, s=s, g=g: J["G" + s] + X * 0.13 * g
        st.rod(lambda J, u, s=s, g=g: J["G" + s] - X * 0.055 * g, e, 0.015, "grip")
        elbow = lambda J, u, s=s, g=g, P=P: V(0.46 * g, P[1] + 0.02, max(P[2] - 0.05, e(J, u)[2] + 0.02))
        st.rod(e, lambda J, u, s=s, g=g, P=P: lerp(P + X * 0.20 * g, e(J, u), 0.0), 0.018, "steel")
        st.ball(e, 0.02, "steel"); st.disc(P + X * 0.20 * g, X, 0.05, 0.05, "rim")
        if plates:
            c = lambda J, u, s=s, g=g, P=P: lerp(P + X * 0.20 * g, e(J, u), 0.55) + X * 0.05 * g
            st.disc(c, X, 0.13, 0.04, "plate"); st.disc(c, X, 0.04, 0.05, "rim")
    st.rod(piv - X * 0.42, piv + X * 0.42, 0.028, "frame")
    st.fit(piv)


@ex("machine_chest_press", (52, 10))
def _(st):
    lever_press(st, (0.33, 0.13, 0.385), (0.24, 0.60, 0.40))


@ex("incline_machine_press", (52, 8))
def _(st):
    lever_press(st, (0.32, 0.13, 0.45), (0.23, 0.51, 0.76), back=22, piv=V(0, -0.44, 1.30))


@ex("machine_shoulder_press", (48, 8))
def _(st):
    lever_press(st, (0.33, 0.08, 0.55), (0.25, 0.07, 1.06), back=10, piv=V(0, -0.44, 1.30), pole=V(1, 0.25, -0.8))


def fly_arms(open_, close_, u, bend0=22, bend1=16, dip=0.0, pole=None):
    """Hugging arc in the plane of the chest: angles from straight ahead (0) to the side (90)."""
    a = lerp(open_, close_, u); b = lerp(bend0, bend1, u)
    up = V(sind(a), cosd(a), dip)
    fo = V(sind(a - b), cosd(a - b), dip)
    return up, fo


@ex("db_fly", (22, 30))
def _(st):
    base = lie(0, V(0, 0, 0.46)); flat_bench(st)
    def pose(u):
        a = lerp(6, 86, u)
        up = V(sind(a), -0.10 * u, cosd(a)); fo = V(sind(a - lerp(10, 26, u)), -0.02, cosd(a - lerp(10, 26, u)))
        return dict(base, legs=FLOOR_FEET, neck=6, arms=dict(upper=up, fore=fo, pole=V(1, 0, -1), grip=V(0, -1, 0)))
    st.pose = pose
    st.dumbbells(r=0.066, half=0.09)


@ex("pec_deck", (26, 14))
def _(st):
    p0 = upright_seat(st, 0.50, 4)
    def pose(u):
        up, fo = fly_arms(84, 14, u, 22, 24, -0.10)
        return dict(p0, arms=dict(on="chest", upper=up, fore=fo, pole=V(1, -1, -0.3), grip=V(0, 0, 1)))
    st.pose = pose
    pec_arms(st)


def pec_arms(st, top=1.62):
    st.rod(V(-0.30, -0.10, top), V(0.30, -0.10, top), 0.03, "frame"); st.rod(V(0, -0.44, 1.52), V(0, -0.10, top), 0.026, "frame")
    for s, g in (("R", 1), ("L", -1)):
        P = V(0.20 * g, -0.06, top)
        st.disc(P, Z, 0.05, 0.05, "rim")
        o = lambda J, u, s=s, P=P: V(J["G" + s][0], J["G" + s][1], top)
        st.rod(P, o, 0.02, "steel"); st.ball(o, 0.02, "steel")
        st.rod(o, lambda J, u, s=s: J["G" + s] - Z * 0.07, 0.015, "steel")
        st.rod(lambda J, u, s=s: J["G" + s] - Z * 0.065, lambda J, u, s=s: J["G" + s] + Z * 0.065, 0.019, "grip")
    st.fit(V(0, -0.2, top + 0.03))


def two_towers(st, x, z, y=-0.10, height=2.1):
    return st.tower(x, y, height, z, V(-1, 0, 0)), st.tower(-x, y, height, z, V(1, 0, 0))


def cable_fly(st, z, start, end, view=None, lean=10, stag=True):
    """Standing between two cable columns; hands from `start` to `end`, both in trunk coordinates."""
    pr, pl = two_towers(st, 0.92, z)
    def pose(u):
        P = V(0, 0.0, HIP - 0.035)
        p = dict(pelvis=P, pitch=lean, neck=-4)
        p["legR"] = dict(foot(0.11, 0.17, 6), pole=V(0.05, 1, 0)); p["legL"] = dict(on_ball(-0.11, -0.14, 22, 6), pole=V(-0.05, 1, 0))
        q = keys(u, (0, 0.0), (1, 1.0))
        t = lerp(V(start), V(end), q); t = t + V(0.10, 0.10, 0) * math.sin(math.pi * q)
        p["arms"] = dict(on="chest", to=t, pole=V(1, -0.7, 0.25 if z > 1 else -0.5), grip=lerp(V(0, 0.4, 1), V(0, 0.55, 1), u))
        return p
    st.pose = pose
    d_handle(st, "R", pr); d_handle(st, "L", pl)
    st.fit(pr, pl)


@ex("cable_fly_high_low", (18, 8))
def _(st):
    cable_fly(st, 1.85, (0.70, 0.02, 0.60), (0.045, 0.46, 0.10))


@ex("cable_fly_low_high", (18, 8))
def _(st):
    cable_fly(st, 0.30, (0.56, 0.02, 0.10), (0.045, 0.52, 0.56), lean=2)


# ------------------------------------------------------------------------------------------------ overhead

@ex("ohp_barbell", (42, 6))
def _(st):
    def at(u):
        return V(0, lerp(0.115, 0.0, sstep(u, 0.15, 0.7)), lerp(HIP + 0.545, HIP + 1.12, u))
    def pose(u):
        p = stand(0.13)
        k = math.sin(math.pi * min(u * 1.6, 1))
        p.update(pitch=-4 * (1 - u) - 4 * k, neck=-10 * k, arms=dict(to=at(u) + X * 0.27, pole=lerp(V(0.35, 0.55, -1), V(1, 0.45, -0.3), u), grip="over"))
        return p
    st.pose = pose
    st.barbell(lambda J, u: at(u))


def seated_press(st):
    p0 = dict(lie(80, V(0, 0, 0.46), 0.03), legs=dict(foot(0.20, 0.44, 12), pole=V(0.25, 0.6, 1)), neck=2)
    st.bench((0, 0), 80, 0.80, 0.30, 0.36, 0.46, 0)
    return p0


@ex("db_shoulder_press", (36, 8))
def _(st):
    p0 = seated_press(st)
    def pose(u):
        a = lerp(V(0.37, 0.05, 0.60), V(0.17, 0.045, 1.115), u) + V(0.05, 0, 0) * math.sin(math.pi * u)
        return dict(p0, arms=dict(on="chest", to=a, pole=V(1, 0.35, -0.9), grip="over"))
    st.pose = pose
    st.dumbbells(r=0.070, half=0.10)


@ex("smith_shoulder_press", (42, 8))
def _(st):
    p0 = seated_press(st)
    S = trunk(p0, V(0, 0, 0.485))
    y = float(S[1]) + 0.105
    at = lambda J, u: V(0, y, lerp(S[2] + 0.055, S[2] + 0.60, u))
    st.pose = lambda u: dict(p0, neck=lerp(-6, 2, u), arms=dict(to=at(None, u) + X * 0.33, pole=V(1, 0.3, -0.9), grip="over"))
    st.smith(y); st.smith_bar(at)


@ex("landmine_press", (62, 8))
def _(st):
    piv = V(0.10, 1.62, 0.05)
    def tip(u):
        return lerp(V(0.19, 0.20, 1.30), V(0.13, 0.50, 1.74), u)
    def pose(u):
        p = dict(pelvis=V(0, 0, HIP - 0.035), pitch=lerp(5, 13, u), neck=-4, legL=dict(foot(-0.12, 0.20, 5), pole=V(-0.05, 1, 0)), legR=dict(on_ball(0.12, -0.12, 20, 6), pole=V(0.05, 1, 0)))
        p["armR"] = dict(to=tip(u), pole=V(0.45, -0.5, -1), grip=V(-1, 0.1, 0.25), hd=V(0, 0.45, 1))
        p["armL"] = ON_HIP_L
        return p
    st.pose = pose
    n = lambda u: norm(tip(u) - piv)
    st.rod(lambda J, u: tip(u) + n(u) * 0.03, piv, 0.017, "steel"); st.rod(lambda J, u: tip(u) + n(u) * 0.05, lambda J, u: tip(u) - n(u) * 0.30, 0.025, "steel")
    for k, r in ((0.12, 0.19), (0.17, 0.15)):
        st.disc(lambda J, u, k=k: tip(u) - n(u) * k, lambda J, u: n(u), r, 0.042, "plate"); st.disc(lambda J, u, k=k: tip(u) - n(u) * k, lambda J, u: n(u), 0.05, 0.05, "rim")
    st.box((0.36, 0.36, 0.03), V(0.10, 1.62, 0.015), None, "iron"); st.ball(piv, 0.04, "frame")
    st.fit(piv)


ON_HIP_L = B.mirror_limb(ON_HIP)


# ------------------------------------------------------------------------------------------------ dips

def dip_bars(st, z, half=0.27, y0=-0.42, y1=0.36):
    for s in (-1, 1):
        st.rod(V(half * s, y0, z), V(half * s, y1, z), 0.018, "steel")
        for y in (y0 + 0.04,):
            st.rod(V((half + 0.02) * s, y, 0.02), V((half + 0.02) * s, y, z), 0.026, "frame")
        st.rod(V((half + 0.02) * s, y1 - 0.06, z), V((half + 0.02) * s, y0 + 0.04, z - 0.42), 0.02, "frame")
        st.box((0.07, 0.95, 0.05), V((half + 0.02) * s, -0.05, 0.025), None, "frame")
    st.rod(V(-half, y0 + 0.04, 0.05), V(half, y0 + 0.04, 0.05), 0.024, "frame"); st.rod(V(-half, y0 + 0.04, z - 0.42), V(half, y0 + 0.04, z - 0.42), 0.024, "frame")


def dip(st, lean0, lean1, flare, z=1.34, depth=0.30):
    dip_bars(st, z)
    def pose(u):
        a = lerp(lean0, lean1, u)
        Sy = lerp(0.015, 0.085 if lean1 > 25 else 0.055, u); Sz = z + lerp(0.60, depth, u)
        P = V(0, Sy, Sz) - rx(-a) @ V(0, -0.012, 0.485)
        k = lerp(0, 1, u)
        return dict(pelvis=P, pitch=a, neck=-a * 0.4, legs=dict(thigh=rx(-a * 0.8) @ pol(4, x=0.01), shank=rx(-a * 0.8) @ pol(-82, x=-0.02), pole=Y, foot=dict(plantar=25)),
                    arms=dict(to=V(0.27, 0, z), pole=V(flare, -1, 0.2), grip=Y))
    st.pose = pose


@ex("dip_neutral", (62, 6))
def _(st):
    dip(st, 4, 14, 0.15)


@ex("dip_chest", (56, 6))
def _(st):
    dip(st, 14, 40, 0.85, depth=0.31)


@ex("dip_machine", (56, 8))
def _(st):
    p0 = upright_seat(st, 0.52, 6)
    def pose(u):
        return dict(p0, scap=(0, 0, lerp(0.0, -0.03, u)), arms=dict(on="chest", to=lerp(V(0.29, 0.10, 0.305), V(0.27, 0.12, -0.075), u), pole=V(0.25, -1, 0.2), grip=Y))
    st.pose = pose
    for s, g in (("R", 1), ("L", -1)):
        G = lambda J, u, s=s: J["G" + s]
        st.rod(lambda J, u, s=s: J["G" + s] - Y * 0.07, lambda J, u, s=s: J["G" + s] + Y * 0.10, 0.016, "grip")
        piv = V(0.33 * g, 0.72, 0.62)
        st.rod(lambda J, u, s=s: J["G" + s] + Y * 0.10, lambda J, u, s=s, g=g: J["G" + s] + V(0.06 * g, 0.12, 0), 0.016, "steel")
        st.rod(lambda J, u, s=s, g=g: J["G" + s] + V(0.06 * g, 0.12, 0), piv, 0.02, "steel")
        st.rod(piv * V(1, 1, 0) + Z * 0.02, piv, 0.024, "frame"); st.disc(piv, X, 0.05, 0.05, "rim")
    st.rod(V(-0.33, 0.72, 0.03), V(0.33, 0.72, 0.03), 0.024, "frame"); st.box((0.08, 0.6, 0.05), V(0, 0.45, 0.025), None, "frame")
    st.weight_stack(0, -0.72, lift=lambda J, u: 0.28 * u)


# ------------------------------------------------------------------------------------------------ lateral raises

def raise_arm(a, bend=14, fwd=0.16):
    """Arm raised sideways to a degrees from hanging, in the plane slightly in front of the body."""
    b = lerp(bend, bend * 0.7, a / 90)
    f = lambda q: V(sind(q), fwd * (0.4 + 0.6 * sind(max(q, 0))), -cosd(q))
    return dict(upper=f(a), fore=f(a - b * 0.4) + V(0, 0.16, 0), pole=V(0.2, -1, -0.3), grip=V(-0.05, 1, 0.12))


@ex("db_lateral_raise", (24, 8))
def _(st):
    st.pose = lambda u: dict(stand(0.10), pitch=4, neck=-3, arms=raise_arm(lerp(9, 86, u)))
    st.dumbbells(r=0.055, half=0.075)


def raise_cable_arm(st, x0, a):
    return raise_arm(a, 14, 0.24)


@ex("cable_lateral_raise", (22, 8))
def _(st):
    p = st.tower(-0.74, 0.12, 2.0, 0.26, V(1, 0, 0))
    hold = dict(to=V(-0.66, 0.11, 1.12), pole=V(-0.2, -1, -0.6), grip=Z)
    def pose(u):
        a = raise_arm(lerp(2, 86, u), 14, 0.24)
        if u < 0.5:
            a["upper"] = norm(a["upper"]) + V(-0.10, 0.10, 0) * (1 - 2 * u); a["fore"] = norm(a["fore"]) + V(-0.34, 0.16, 0) * (1 - 2 * u)
        return dict(stand(0.10), roll=2, armR=a, armL=hold)
    st.pose = pose
    d_handle(st, "R", p)


@ex("cable_lateral_raise_two_arm", (14, 8))
def _(st):
    pr, pl = st.tower(0.95, 0.12, 2.0, 0.26, V(-1, 0, 0)), st.tower(-0.95, 0.12, 2.0, 0.26, V(1, 0, 0))
    def arm(u, sg):
        a = raise_arm(lerp(2, 86, u), 14, 0.24)
        k = max(0, 1 - 2 * u)
        a["upper"] = norm(a["upper"]) + V(-0.10, 0.10, 0) * k; a["fore"] = norm(a["fore"]) + V(-0.30, 0.16 + 0.10 * sg, 0) * k
        return a
    st.pose = lambda u: dict(stand(0.10), pitch=3, armR=arm(u, 1), armL=B.mirror_limb(arm(u, -1)))
    d_handle(st, "R", pl); d_handle(st, "L", pr)


@ex("cable_upright_row_wide", (36, 8))
def _(st):
    p = st.tower(0, 0.85, 1.6, 0.20, V(0, -1, 0))
    def pose(u):
        hand = V(0.34, lerp(0.175, 0.20, u), HIP + lerp(-0.035, 0.31, u))
        return dict(stand(0.10), pitch=2, neck=-2, arms=dict(to=hand, pole=V(1, -0.25, lerp(-0.2, 0.42, u)), grip="over"))
    st.pose = pose
    bar_cable(st, p, 0.44)


@ex("lean_away_lateral_raise", (14, 8))
def _(st):
    lean = 18
    st.rod(V(-0.62, 0.05, 0), V(-0.62, 0.05, 1.75), 0.03, "frame"); st.box((0.4, 0.4, 0.04), V(-0.62, 0.05, 0.02), None, "frame")
    feet = dict(legR=dict(to=V(-0.26, 0, ANK + 0.004), pole=V(0.05, 1, 0), foot=dict(toe=V(0.05, 1, 0), up=V(0.12, 0, 1))),
                legL=dict(to=V(-0.42, 0.02, ANK + 0.004), pole=V(-0.05, 1, 0), foot=dict(toe=V(-0.05, 1, 0), up=V(0.12, 0, 1))))
    L = B.THIGH + B.SHANK - 0.01
    P = V(-0.34, 0, ANK) + V(sind(lean), 0, cosd(lean)) * L
    def pose(u):
        q = lerp(6, 90, u)
        return dict(pelvis=P, roll=lean, neck=0, armR=raise_arm(q), armL=dict(to=V(-0.62, 0.05, 1.42), pole=V(-0.2, -1, -0.6), grip=Z), **feet)
    st.pose = pose
    st.dumbbell("R", r=0.055, half=0.075)


@ex("machine_lateral_raise", (28, 10))
def _(st):
    p0 = upright_seat(st, 0.52, 4)
    def pose(u):
        a = lerp(12, 88, u)
        up = V(sind(a), 0.10, -cosd(a))
        fo = norm(V(0, 1, 0) + V(0, 0, 0.12))
        return dict(p0, arms=dict(on="chest", upper=up, fore=fo, pole=V(0, -1, 0), grip=norm(V(-sind(a - 90) * 0 + 0.0, 0, 1)) if a > 200 else V(-cosd(a), 0.0, -sind(a)) * -1))
    st.pose = pose
    for s, g in (("R", 1), ("L", -1)):
        piv = lambda J, u, s=s: J["S" + s] * V(1, 0, 1) + Y * -0.30
        el = lambda J, u, s=s, g=g: J["E" + s] + J["Rt"] @ V(0, 0, 0) + norm(np.cross(J["u" + s], Y)) * g * -0.055
        st.rod(lambda J, u, el=el: el(J, u) - Y * 0.06, lambda J, u, el=el: el(J, u) + Y * 0.12, 0.035, "pad")
        st.rod(lambda J, u, el=el: el(J, u) - Y * 0.05, lambda J, u, el=el: el(J, u) * V(1, 0, 1) - Y * 0.30, 0.014, "steel")
        st.rod(lambda J, u, el=el: el(J, u) * V(1, 0, 1) - Y * 0.30, piv, 0.018, "steel")
        st.disc(piv, Y, 0.05, 0.05, "rim")
        st.rod(piv, lambda J, u, s=s: V(0, -0.44, J["S" + s][2]), 0.024, "frame")
