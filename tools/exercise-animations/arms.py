"""Curls, triceps, forearms and the rotator cuff."""
from moves import *
from push import upright_seat

SUP_TURN = lambda u: lerp(V(0.0, 1, 0.15), V(1, 0.0, 0.0), float(sstep(u, 0.0, 0.55)))


# ------------------------------------------------------------------------------------------------ curls

def curl_arm(u, grip="sup", low=7, high=140, up=(0, 12), x=0.10, fx=0.07):
    return dict(upper=pol(lerp(*up, u), x=x), fore=pol(lerp(low, high, u), x=fx), pole=V(0.2, -1, 0), grip=grip)


def standing_curl(st, grip, **k):
    st.pose = lambda u: dict(stand(0.12), pitch=2, arms=curl_arm(u, grip(u) if callable(grip) else grip, **k))


@ex("barbell_curl", (48, 8))
def _(st):
    standing_curl(st, "sup", x=0.12); st.barbell(mid, half=0.86, plate=0.16, plates=1, inner=0.56)


@ex("ez_bar_curl", (40, 8))
def _(st):
    standing_curl(st, "sup", x=0.08, fx=0.02); ez_bar(st)


@ex("reverse_curl_ez", (36, 8))
def _(st):
    standing_curl(st, "pron", x=0.10, fx=0.03, high=132); ez_bar(st)


@ex("db_curl", (44, 8))
def _(st):
    standing_curl(st, SUP_TURN, x=0.16); st.dumbbells(r=0.06, half=0.085)


@ex("hammer_curl_db", (50, 8))
def _(st):
    standing_curl(st, "neutral", x=0.16, high=134); st.dumbbells(r=0.06, half=0.085)


@ex("cable_curl", (58, 8))
def _(st):
    p = st.tower(0, 0.92, 1.6, 0.20, V(0, -1, 0))
    standing_curl(st, "sup", x=0.10); bar_cable(st, p, 0.32)


@ex("incline_db_curl", (68, 10))
def _(st):
    base = lie(58, V(0, 0, 0.46), 0.08)
    st.bench((0, 0), 58, 0.84, 0.28, 0.36, 0.46, 6)
    st.pose = lambda u: dict(base, neck=14, legs=dict(foot(0.17, 0.46, 10), pole=V(0.2, 0.6, 1)),
                             arms=dict(upper=pol(lerp(-3, 4, u), x=0.16), fore=pol(lerp(4, 132, u), x=0.10), pole=V(0.2, -1, 0), grip=SUP_TURN(u)))
    st.dumbbells(r=0.06, half=0.085)


@ex("bayesian_cable_curl", (76, 8))
def _(st):
    p = st.tower(0.24, -1.05, 1.9, 0.50, V(0, 1, 0))
    def pose(u):
        q = dict(pelvis=V(0, 0, HIP - 0.045), pitch=8, neck=-4, legL=dict(foot(-0.11, 0.26, 5), pole=V(-0.05, 1, 0)), legR=dict(on_ball(0.11, -0.10, 24, 5), pole=V(0.05, 1, 0)))
        q["armR"] = dict(upper=pol(lerp(-30, -14, u), x=0.10), fore=pol(lerp(-22, 118, u), x=0.03), pole=V(0.2, -1, 0), grip="sup"); q["armL"] = B.mirror_limb(ON_HIP)
        return q
    st.pose = pose
    d_handle(st, "R", p)


def arm_pad_seat(st, h=0.46, x=0.0, up=52, y0=0.0):
    """A seat with an arm pad in front of the chest; up = angle of the upper arms on the pad."""
    p = sit(h, y0, 8, 0.17, 0.42)
    st.box((0.38, 0.38, 0.08), V(0, y0 + 0.03, h - 0.04), None, "pad", 0.035); st.rod(V(0, y0 + 0.03, 0.02), V(0, y0 + 0.03, h - 0.08), 0.03, "frame")
    st.box((0.08, 1.15, 0.05), V(0, y0 + 0.28, 0.025), None, "frame")
    J = st.body.solve(dict(p, arms=dict(upper=pol(up, x=0.0), fore=pol(up + 8, x=0), pole=V(0, -1, 0))))
    S, E = J["SR"], J["ER"]
    d = norm(E - S); n = perp(-Z, d)
    c = (S * 0.30 + E * 0.70) * V(0, 1, 1) + n * 0.088
    st.box((0.56, 0.07, 0.30), c, np.column_stack([X, n, np.cross(X, n)]), "pad", 0.03)
    st.rod(c + n * 0.04, V(0, c[1] + 0.05, 0.03), 0.03, "frame")
    return p, E * V(0, 1, 1)


def lever_grip(st, piv, half=0.34, plate=True):
    """Two lever arms that turn around the elbows' axis and carry a bar with both hands."""
    for s in (-1, 1):
        P = piv + X * half * s
        st.disc(P, X, 0.055, 0.05, "rim")
        st.rod(P, lambda J, u, s=s: mid(J, u) + X * half * s, 0.015, "steel")
        st.ball(lambda J, u, s=s: mid(J, u) + X * half * s, 0.016, "steel")
        st.rod(P, V(P[0], P[1] + 0.02, 0.03), 0.02, "frame")
    st.rod(lambda J, u: mid(J, u) - X * half, lambda J, u: mid(J, u) + X * half, 0.015, "steel")
    st.rod(V(-half, piv[1] + 0.02, 0.03), V(half, piv[1] + 0.02, 0.03), 0.024, "frame")


@ex("preacher_curl_machine", (58, 12))
def _(st):
    up = 50
    p, E = arm_pad_seat(st, up=up)
    st.pose = lambda u: dict(p, neck=6, arms=dict(upper=pol(up, x=0.0), fore=pol(lerp(up + 8, 172, u), x=0.0), pole=V(0, -1, 0), grip="sup"))
    lever_grip(st, E)
    st.weight_stack(0, 1.02, lift=lambda J, u: 0.28 * u)


@ex("triceps_extension_machine", (58, 12))
def _(st):
    up = 62
    p, E = arm_pad_seat(st, up=up)
    st.pose = lambda u: dict(p, neck=6, arms=dict(upper=pol(up, x=0.0), fore=pol(lerp(178, up + 6, u), x=0.0), pole=V(0, -1, 0), grip="pron"))
    lever_grip(st, E)
    st.weight_stack(0, 1.02, lift=lambda J, u: 0.28 * u)


# ------------------------------------------------------------------------------------------------ triceps

def pushdown(st, grip, x=0.02, fx=0.0, fx1=None, low=12, lean=10):
    p = st.tower(0, 0.86, 2.15, None, V(0, -1, 0))
    st.pose = lambda u: dict(stand(0.12, 8), pitch=lean, neck=-2, arms=dict(upper=pol(lerp(10, 6, u), x=x), fore=pol(lerp(118, low, u), x=lerp(fx, fx if fx1 is None else fx1, float(sstep(u, 0.4, 1)))),
                                                                       pole=V(0.2, -1, 0), grip=grip))
    st.fit(p)
    return p


@ex("triceps_pushdown_bar", (62, 8))
def _(st):
    p = pushdown(st, "pron", 0.06, 0.0); bar_cable(st, p, 0.26)


@ex("triceps_pushdown_vbar", (54, 8))
def _(st):
    p = pushdown(st, V(-0.75, 0.0, 0.65), 0.04, -0.14)
    top = lambda J, u: mid(J, u) + norm(p - mid(J, u)) * 0.09
    for s in "RL":
        g = lambda J, u, s=s: norm(J["thumb" + s])
        st.rod(top, lambda J, u, s=s, g=g: J["G" + s] - g(J, u) * 0.06, 0.013, "steel")
        st.rod(lambda J, u, s=s, g=g: J["G" + s] + g(J, u) * 0.05, lambda J, u, s=s, g=g: J["G" + s] - g(J, u) * 0.06, 0.016, "grip")
        st.rod(lambda J, u, s=s, g=g: J["G" + s] + g(J, u) * 0.05, top, 0.013, "steel")
    st.cable(top, p)


@ex("triceps_pushdown_rope", (46, 8))
def _(st):
    p = pushdown(st, "neutral", 0.03, -0.36, 0.10); rope(st, p, tail=0.05)


@ex("single_arm_cable_pushdown", (62, 8))
def _(st):
    p = st.tower(0.18, 0.86, 2.15, None, V(0, -1, 0))
    def pose(u):
        q = dict(stand(0.12, 8), pitch=8, neck=-2)
        q["armR"] = dict(upper=pol(lerp(10, 5, u), x=0.05), fore=pol(lerp(118, 10, u), x=0.0), pole=V(0.2, -1, 0), grip="pron"); q["armL"] = B.mirror_limb(ON_HIP)
        return q
    st.pose = pose
    d_handle(st, "R", p); st.fit(p)


@ex("overhead_cable_triceps_ext", (70, 8))
def _(st):
    p = st.tower(0, -1.15, 2.0, 1.35, V(0, 1, 0))
    def pose(u):
        q = dict(pelvis=V(0, 0.02, HIP - 0.06), pitch=24, neck=-6, legL=dict(foot(-0.11, 0.32, 5), pole=V(-0.05, 1, 0)), legR=dict(on_ball(0.11, -0.16, 28, 5), pole=V(0.05, 1, 0)))
        q["arms"] = dict(upper=pol(lerp(146, 140, u), x=0.02), fore=pol(lerp(262, 146, u), x=lerp(-0.34, -0.10, u)), pole=V(0.1, 1, 0.3), grip="neutral")
        return q
    st.pose = pose
    rope(st, p, tail=0.05)


@ex("overhead_db_triceps_ext", (128, 8))
def _(st):
    p0 = dict(lie(82, V(0, 0, 0.46), 0.03), legs=dict(foot(0.18, 0.44, 12), pole=V(0.25, 0.6, 1)), neck=4)
    st.bench((0, 0), 82, 0.52, 0.30, 0.36, 0.46, 0)
    def pose(u):
        q = dict(p0)
        q["armR"] = dict(upper=pol(lerp(176, 180, u), x=0.06), fore=pol(lerp(306, 184, u), x=lerp(-0.22, 0.0, u)), pole=V(0.2, 1, 0), grip=V(-1, 0.2, 0))
        q["armL"] = dict(on="chest", to=V(-0.06, 0.13, 0.22), pole=V(-1, 0.1, -0.6), grip=V(0, 0.2, 1))
        return q
    st.pose = pose
    st.dumbbell("R", r=0.06, half=0.085)


@ex("skull_crusher_ez", (58, 16))
def _(st):
    base = lie(0, V(0, 0, 0.46)); st.bench((0, -0.36), length=1.25, h=0.46)
    leg = dict(foot(0.24, 0.40, 14), pole=V(0.35, 1, 0.5))
    def pose(u):
        a = lerp(10, 18, u); b = lerp(10, 122, u)
        return dict(base, legs=leg, neck=6, arms=dict(upper=V(-0.02, -sind(a), cosd(a)), fore=V(-0.06, -sind(b), cosd(b)), pole=V(0.1, 1, 0), grip="over"))
    st.pose = pose
    ez_bar(st)


# ------------------------------------------------------------------------------------------------ forearms

WRIST = [(0.3, 0, 0), (0.9, 0, 1), (0.25, 1, 1), (0.9, 1, 0)]
NEAR = ("GR", "GL", "WR", "WL", "ER", "KR", "KL", lambda J, u: J["GR"] + Z * 0.08, lambda J, u: J["GR"] - Z * 0.09)


def forearms_on_thighs(st):
    st.bench((0, -0.05), length=0.95, h=0.46)
    p = dict(sit(0.46, 0.0, 38, 0.13, 0.42, 4), neck=-8)
    J = st.body.solve(dict(p, arms=RELAX))
    return p, J["KR"] + V(0.0, 0.045, 0.092)


def wrist_curl(st, palm_up):
    p, w = forearms_on_thighs(st)
    def pose(u):
        a = lerp(-52, 52, u) if palm_up else lerp(-58, 38, u)
        hd = V(0, cosd(a), sind(a))
        return dict(p, arms=dict(to=w + hd * B.HAND, hd=hd, pole=V(0.25, -1, -0.8), grip="under" if palm_up else "over"))
    st.pose = pose
    st.dumbbells(r=0.05, half=0.075)
    st.close = NEAR


@ex("wrist_curl_db", (52, 18), WRIST)
def _(st):
    wrist_curl(st, True)


@ex("reverse_wrist_curl_db", (44, 20), WRIST)
def _(st):
    wrist_curl(st, False)


@ex("db_pronation_supination", (30, 16), [(0.3, 0, 0), (0.9, 0, 1), (0.25, 1, 1), (1.7, 1, -1), (0.25, -1, -1), (0.9, -1, 0)])
def _(st):
    p, w = forearms_on_thighs(st)
    def pose(u):
        a = 82 * u; hd = V(0, 1, 0.05)
        q = dict(p, armR=dict(to=w + hd * B.HAND, hd=hd, pole=V(0.3, -1, -0.8), grip=V(sind(a), 0, cosd(a))))
        q["armL"] = dict(to=w * V(-1, 1, 1) + V(0, -0.06, -0.03), pole=V(-0.6, -1, 0), grip=V(0.5, 1, 0))
        return q
    st.pose = pose
    st.dumbbell("R", r=0.055, half=0.10)
    st.close = ("GR", "WR", "ER", "KR", lambda J, u: J["GR"] + V(0.12, 0, 0.10), lambda J, u: J["GR"] - V(0.12, 0, 0.10))


@ex("wrist_roller", (34, 8), [(0.3, 0, 0), (4.0, 0, 1, "lin"), (0.3, 1, 1), (2.6, 1, 0, "lin")])
def _(st):
    n = 4
    def pose(u):
        q = stand(0.13)
        S = q["pelvis"][2] + 0.485
        def arm(sg, ph):
            a = 30 * math.sin(2 * math.pi * (n * u + ph))
            return dict(to=V(0.12 * sg, 0.545, S - 0.02), hd=V(0, cosd(a), sind(a)), pole=V(0.4 * sg, -0.6, -1), grip=V(-sg, 0, 0))
        return dict(q, pitch=-3, armR=arm(1, 0), armL=arm(-1, 0.5))
    st.pose = pose
    st.rod(lambda J, u: mid(J, u) - X * 0.24, lambda J, u: mid(J, u) + X * 0.24, 0.019, "wood")
    st.rod(lambda J, u: mid(J, u) - X * 0.022, lambda J, u: mid(J, u) + X * 0.022, 0.028, "cable")
    c = lambda J, u: V(0, 0.565, lerp(0.42, 1.12, u))
    st.cable(lambda J, u: mid(J, u) + V(0, 0.026, 0), lambda J, u: c(J, u) + Z * 0.10)
    st.disc(c, X, 0.115, 0.045, "plate"); st.disc(c, X, 0.036, 0.052, "rim")


@ex("plate_pinch", (30, 8), HOLD())
def _(st):
    def pose(u):
        k = min(u, 1)
        p = squat(lerp(20, 0.8, k), lerp(40, 0.8, k), 0.11, 10)
        p["pelvis"] = p["pelvis"] + V(0, 0, -0.002)
        lean = lerp(22, 0, k)
        return dict(p, pitch=lean, neck=-lean * 0.4, arms=dict(upper=V(0.20, 0.02, -1), fore=V(0.10, 0.05, -1), pole=V(0.4, -1, 0), grip=V(0, 1, 0), open=True))
    st.pose = pose
    r = 0.15
    c = lambda s: (lambda J, u: J["G" + s] + norm(J["f" + s]) * (r - 0.005) + J["palm" + s] * 0.022)
    ax = lambda s: (lambda J, u: J["palm" + s])
    J0 = st.body.solve(pose(0))
    for s in "RL":
        st.disc(c(s), ax(s), r, 0.035, "plate"); st.disc(c(s), ax(s), 0.045, 0.040, "rim")
        q = c(s)(J0, 0); z = q[2] - r
        st.box((0.30, 0.36, z), V(q[0] * 1.12, q[1], z / 2), None, "frame", 0.02)
    st.close = ("WR", "ER", "GR", lambda J, u: c("R")(J, u) - Z * r, lambda J, u: c("R")(J, u) + Y * r, lambda J, u: c("R")(J, u) - Y * r)


# ------------------------------------------------------------------------------------------------ rotator cuff

def external_rotation(st):
    st.close = ("SR", "SL", "ER", lambda J, u: J["head"] + Z * 0.10, lambda J, u: J["GR"] * V(0.9, 1, 1), lambda J, u: J["P"] + Z * 0.05); st.close_view = (152, 20)
    def pose(u):
        a = lerp(-52, 48, u)
        q = stand(0.13)
        q["armR"] = dict(upper=V(0.10, 0.02, -1), fore=V(sind(a), cosd(a), 0.02), pole=V(0.2, -1, 0), grip=Z); q["armL"] = B.mirror_limb(ON_HIP)
        return q
    st.pose = pose
    return float(st.body.solve(pose(0))["GR"][2])


@ex("cable_external_rotation", (12, 22))
def _(st):
    z = external_rotation(st)
    p = st.tower(-0.95, 0.24, 1.9, z, V(1, 0, 0)); d_handle(st, "R", p)


@ex("band_external_rotation", (12, 22))
def _(st):
    z = external_rotation(st)
    st.rod(V(-0.85, 0.26, 0), V(-0.85, 0.26, 1.7), 0.032, "frame"); st.box((0.4, 0.4, 0.04), V(-0.85, 0.26, 0.02), None, "frame")
    for d in (-0.035, 0.035):
        st.rod(V(-0.85, 0.26, z + d * 0.5), lambda J, u, d=d: J["GR"] + Z * d, 0.008, "band")
    st.rod(lambda J, u: J["GR"] - Z * 0.055, lambda J, u: J["GR"] + Z * 0.055, 0.012, "band"); st.rod(V(-0.85, 0.26, z - 0.035), V(-0.85, 0.26, z + 0.035), 0.037, "band")
