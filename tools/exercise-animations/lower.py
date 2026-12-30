"""Legs, hips and calves."""
from moves import *

BACK = V(0, -0.085, 0.520)        # the bar on the upper back, in trunk coordinates
FRONT = V(0, 0.088, 0.505)        # the bar on the front of the shoulders


def on_back(p, bar, gx=0.36, lean=None):
    a = -(p["pitch"] if lean is None else lean)
    p["arms"] = dict(to=V(bar) + X * gx, pole=rx(a) @ V(0.35, -0.6, -1), grip="over", hd=rx(a + 20) @ V(-0.05, -0.2, 1))
    return p


def add_lean(p, v, y):
    p["pitch"] = lean_over(p["pelvis"], v, y)
    p["neck"] = -p["pitch"] * 0.45
    return p


@ex("back_squat_barbell", (52, 8))
def _(st):
    def pose(u):
        p = add_lean(squat(lerp(3, 36, u), lerp(3, 101, u), 0.19, 20), BACK, 0.05)
        return on_back(p, trunk(p, BACK))
    st.pose = pose
    st.barbell(lambda J, u: trunk(pose(u), BACK))


@ex("front_squat_barbell", (48, 8))
def _(st):
    def pose(u):
        p = add_lean(squat(lerp(3, 40, u), lerp(3, 101, u), 0.18, 20), FRONT, 0.055)
        b = trunk(p, FRONT); R = rx(-p["pitch"])
        p["arms"] = dict(to=b + X * 0.235, pole=R @ V(0.12, 1, 0.12), grip="over", hd=R @ V(0.05, -0.75, 0.7))
        return p
    st.pose = pose
    st.barbell(lambda J, u: trunk(pose(u), FRONT))


@ex("goblet_squat_db", (42, 8))
def _(st):
    c = V(0, 0.185, 0.40)
    def pose(u):
        p = add_lean(squat(lerp(3, 38, u), lerp(3, 103, u), 0.18, 24), V(0, 0.03, 0.42), 0.05)
        R = rx(-p["pitch"])
        p["arms"] = dict(to=trunk(p, c + V(0.062, 0, 0.035)), pole=R @ V(0.3, 0.1, -1), grip=R @ V(0, 1, 0.2), hd=R @ V(-0.15, 0.55, 0.85))
        return p
    st.pose = pose
    st.dumbbell("R", r=0.095, half=0.125, at=lambda J, u: trunk(pose(u), c - Z * 0.03), axis=lambda J, u: rx(-pose(u)["pitch"]) @ Z)


@ex("smith_squat", (50, 8))
def _(st):
    y = -0.10
    def pose(u):
        s, t = lerp(-3, 20, u), lerp(8, 96, u)
        p = squat(s, t, 0.18, 18, y=0.06)
        add_lean(p, BACK, y)
        return on_back(p, trunk(p, BACK))
    st.pose = pose
    st.smith(y)
    st.smith_bar(lambda J, u: trunk(pose(u), BACK))


# ------------------------------------------------------------------------------------------------ hinges

def bar_hinge(top, low, shank, by=(0.105, 0.085), w=0.12, gx=0.27, d=(0.02, 0.02), round_=0):
    def pose(u):
        p = hinge(lerp(by[0], by[1], u), lerp(top, low, u), keys(u, *shank) if isinstance(shank, tuple) else shank, lerp(*d, u), w, gx=gx)
        b = V(0, lerp(by[0], by[1], u), lerp(top, low, u))
        p["arms"] = dict(to=b + X * gx, pole=V(0.4, -1, 0), grip="over")
        if round_:
            p["thor"] = round_ * u; p["pitch"] -= round_ * 0.35 * u
        return p
    return pose, lambda J, u: V(0, lerp(by[0], by[1], u), lerp(top, low, u))


def top_z(gx, lean=2):
    """Bar height when standing tall with straight arms."""
    return HIP - 0.006 + float(B.SHOULDER[2]) - math.sqrt((ARM - 0.012) ** 2 - (gx - B.SHOULDER[0]) ** 2) - 0.004


@ex("deadlift_barbell", (58, 8), [(0.45, 0, 0), (1.15, 0, 1), (0.35, 1, 1), (1.15, 1, 0)])
def _(st):
    f, bar = bar_hinge(top_z(0.24), 0.225, ((0, 2), (0.55, 6), (1, 20)), (0.095, 0.075), gx=0.24)
    st.pose = lambda u: f(1 - u)
    st.barbell(lambda J, u: bar(J, 1 - u))


@ex("rdl_barbell", (62, 8))
def _(st):
    f, bar = bar_hinge(top_z(0.26), 0.36, ((0, 3), (0.35, 2), (1, -5)), (0.10, 0.09), gx=0.26, d=(0.02, 0.10))
    st.pose = f
    st.barbell(bar)


@ex("stiff_leg_deadlift_barbell", (62, 8))
def _(st):
    f, bar = bar_hinge(top_z(0.26), 0.27, ((0, 1), (1, -5)), (0.10, 0.17), gx=0.26, round_=8)
    st.pose = f
    st.barbell(bar)


@ex("rdl_db", (55, 8))
def _(st):
    gx, t = 0.22, top_z(0.22)
    def pose(u):
        z, y = lerp(t, 0.36, u), lerp(0.075, 0.095, u)
        p = hinge(y, z, keys(u, (0, 3), (0.35, 2), (1, -5)), lerp(0.02, 0.10, u), 0.11, gx=gx)
        p["arms"] = dict(to=V(lerp(0.24, 0.17, u), y, z), pole=V(0.4, -1, 0), grip=norm(V(-1, lerp(1.2, 0.25, u), 0)))
        return p
    st.pose = pose
    st.dumbbells()


@ex("single_leg_rdl_db", (66, 8))
def _(st):
    def pose(u):
        a = lerp(3, 84, u)
        hy, k = -0.13 * u, lerp(3, 12, u)
        knee = V(0, B.SHANK * sind(k), ANK + B.SHANK * cosd(k))
        hz = knee[2] + math.sqrt(B.THIGH ** 2 - (hy - knee[1]) ** 2) - 0.004
        p = dict(pelvis=V(-B.HIP_X + 0.01, hy, hz), pitch=a, neck=-a * 0.3, legR=dict(foot(0.0, 0, 5), pole=V(0.05, 1, 0)))
        R = rx(-a)
        sag = lerp(0, 14, u)
        p["legL"] = dict(thigh=R @ rx(sag * 0.5) @ V(0, 0, -1), shank=R @ rx(-lerp(2, 12, u)) @ V(0, 0, -1), pole=R @ Y, foot=dict(plantar=lerp(0, 10, u)))
        for s, g in (("R", 1), ("L", -1)):
            S = trunk(p, B.SHOULDER * V(g, 1, 1))
            p["arm" + s] = dict(to=S + V(0.03 * g, 0.0, -(ARM - 0.02)), pole=V(0.3 * g, -1, 0), grip=V(-0.3 * g, 1, 0))
        return p
    st.pose = pose
    st.dumbbells()


@ex("good_morning_smith", (62, 8))
def _(st):
    y = 0.02
    def pose(u):
        a = lerp(6, 58, u)
        hy = y - (rx(-a) @ BACK)[1]
        k = keys(u, (0, 2), (1, -5))
        ky, kz = 0.0 + B.SHANK * sind(k), ANK + B.SHANK * cosd(k)
        P = V(0, hy, kz + math.sqrt(max(B.THIGH ** 2 - (hy - ky) ** 2, 0)) - 0.003)
        p = dict(pelvis=P, pitch=a, neck=-a * 0.35, legs=foot(0.13, 0, 10))
        return on_back(p, trunk(p, BACK))
    st.pose = pose
    st.smith(y)
    st.smith_bar(lambda J, u: trunk(pose(u), BACK))


@ex("cable_pull_through", (62, 8))
def _(st):
    p0 = st.tower(0, -1.15, 1.5, 0.30, V(0, 1, 0))
    def pose(u):
        v = 1 - u
        a, k = lerp(2, 72, v), lerp(2, 12, v)
        hy = lerp(0.02, -0.25, v)
        ky, kz = B.SHANK * sind(k), ANK + B.SHANK * cosd(k)
        P = V(0, hy, kz + math.sqrt(B.THIGH ** 2 - (hy - ky) ** 2) - 0.004)
        p = dict(pelvis=P, pitch=a, neck=-a * 0.3, legs=foot(0.20, 0, 14))
        h = lerp(V(0, 0.13, 0.84), V(0, -0.09, 0.66), v)
        p["arms"] = dict(to=h + X * 0.035, pole=V(1, -0.2, 0.2), grip=V(0, 0.4, 1))
        return p
    st.pose = pose
    rope(st, p0, knot=lambda J, u: mid(J, u) + V(0, -0.10, -0.045))


# ------------------------------------------------------------------------------------------------ single-leg squats

def split(front, back, w, z0, z1, lean0, lean1, rear=None, hipy=None):
    def pose(u):
        z = lerp(z0, z1, u); a = lerp(lean0, lean1, u)
        hy = lerp(*(hipy or ((front + back) / 2 + 0.05,) * 2), u)
        p = dict(pelvis=V(0, hy, z), pitch=a, neck=-a * 0.5)
        p["legR"] = dict(foot(w, front, 4), pole=V(0.12, 1, 0.1))
        p["legL"] = rear(u) if rear else on_ball(-w, back + 0.12, lerp(38, 58, u))
        return p
    return pose


def with_dumbbells(st, f, wide=0.03):
    def pose(u):
        p = f(u)
        for s, g in (("R", 1), ("L", -1)):
            S = trunk(p, B.SHOULDER * V(g, 1, 1))
            p["arm" + s] = dict(to=S + V((0.05 + wide) * g, 0.01, -(ARM - 0.025)), pole=V(0.3 * g, -1, 0), grip=V(0, 1, 0))
        return p
    st.pose = pose
    st.dumbbells()


@ex("bulgarian_split_squat_db", (62, 8))
def _(st):
    rear = lambda u: dict(to=V(-0.10, -0.80, 0.44 + 0.055), pole=V(-0.05, 1, -0.6), foot=dict(toe=V(0, -1, -0.12), up=V(0, 0.12, -1)))
    with_dumbbells(st, split(0.16, 0, 0.10, 0.86, 0.50, 8, 24, rear, (-0.16, -0.24)))
    st.bench((0, -0.86), length=0.36, width=1.0, h=0.44)


@ex("smith_split_squat", (60, 8))
def _(st):
    f = split(0.36, -0.42, 0.09, 0.80, 0.46, 0, 0)
    y = float(BACK[1]) - 0.05
    def pose(u):
        p = f(u); p["pelvis"][1] = y - (rx(-4) @ BACK)[1]; p["pitch"] = 4
        return on_back(p, trunk(p, BACK))
    st.pose = pose
    st.smith(y)
    st.smith_bar(lambda J, u: trunk(pose(u), BACK))


ALT = [(0.3, 0, 0), (1.25, 0, 1), (0.2, 1, 1), (1.15, 1, 0), (0.3, 0, 0), (1.25, 0, -1), (0.2, -1, -1), (1.15, -1, 0)]


@ex("reverse_lunge_db", (62, 8), ALT)
def _(st):
    def one(u):
        s = sstep(u, 0, 0.62)
        by = lerp(0.12, -0.62, s)
        heel = keys(u, (0, 0), (0.15, 22), (0.62, 42), (1, 58))
        L = on_ball(-0.10, by, heel, 6)
        L["to"] = L["to"] + Z * 0.09 * math.sin(math.pi * min(u / 0.62, 1))
        z = keys(u, (0, HIP - 0.006), (0.45, HIP - 0.07), (1, 0.50))
        a = lerp(0, 12, u)
        return dict(pelvis=V(0, lerp(-0.012, -0.30, sstep(u, 0.1, 1)), z), pitch=a, neck=-a * 0.5, legR=dict(foot(0.10, 0, 5), pole=V(0.1, 1, 0.05)), legL=L)
    with_dumbbells(st, lambda u: one(u) if u >= 0 else mirror(one(-u)))


@ex("walking_lunge_db", (62, 8), [(3.6, 0, 2, "lin")])
def _(st):
    D = 0.80
    def half(v):
        """Right foot planted at 0; the left goes from -D to +D while the hips travel from -D/2 to +D/2."""
        hy = -D / 2 + 0.03 + D * float(sstep(v, 0.02, 0.90))
        z = keys(v, (0, 0.50), (0.45, HIP - 0.035), (1, 0.50))
        up = (z - 0.50) / (HIP - 0.035 - 0.50)
        sw = float(sstep(v, 0.14, 0.82))
        L = on_ball(-0.10, lerp(-D, D, sw) + 0.12, keys(v, (0, 58), (0.18, 62), (0.45, 25), (0.80, 0), (1, 0)), 4)
        L["to"] = L["to"] + Z * 0.13 * math.sin(math.pi * sw)
        L["pole"] = V(-0.1, 1, 0.1)
        heel = keys(v, (0, 0), (0.55, 0), (1, 58))
        R = on_ball(0.10, 0.12, heel, 4)
        a = lerp(10, 2, up)
        return dict(pelvis=V(0, hy, z), pitch=a, neck=-a * 0.5, legR=R, legL=L)
    def pose(u):
        v = u % 1.0
        p = half(v)
        if u >= 1 and u < 2:
            p = mirror(p)
        s = V(0, -(v - 0.5) * D, 0)                 # the camera walks along
        p["pelvis"] = p["pelvis"] + s
        for k in ("legR", "legL"):
            p[k] = dict(p[k], to=p[k]["to"] + s)
        return p
    with_dumbbells(st, pose)
    for i in range(-3, 4):
        st.box((0.5, 0.03, 0.004), lambda J, u, i=i: V(0, i * D / 2 - (u * D) % (D / 2), 0.002), None, "frame", 0.002)


@ex("step_up_db", (108, 8))
def _(st):
    h = 0.42
    def pose(u):
        z = lerp(HIP - 0.05, HIP - 0.008 + h, sstep(u, 0.12, 1))
        hy = keys(u, (0, 0.06), (0.35, 0.22), (1, 0.37))
        a = keys(u, (0, 8), (0.3, 24), (1, 0))
        p = dict(pelvis=V(0, hy, z), pitch=a, neck=-a * 0.5, legR=dict(foot(0.10, 0.38, 5, h), pole=V(0.1, 1, 0.3)))
        s = float(sstep(u, 0.3, 1))
        L = on_ball(-0.10, lerp(0.12, 0.50, s), keys(u, (0, 0), (0.3, 35), (0.7, 30), (1, 0)), 4, lerp(0, h, sstep(u, 0.28, 0.9)))
        L["pole"] = V(-0.1, 1, 0.2)
        p["legL"] = L
        return p
    with_dumbbells(st, pose)
    st.box((0.62, 0.46, h), V(0, 0.46, h / 2), None, "pad", 0.02)


# ------------------------------------------------------------------------------------------------ leg machines

def leg_press(st, dir_deg, back, z0, w, out, up, near, foot_up=0.0, plate_w=0.62):
    """The sled moves along dir_deg above the horizontal; the trunk reclines by `back` degrees from upright."""
    d = V(0, cosd(dir_deg), sind(dir_deg)); n = V(0, -sind(dir_deg), cosd(dir_deg))
    P = V(0, 0, z0)
    far = B.THIGH + B.SHANK - 0.022
    def reach(u):
        return lerp(far, near, u)
    def pose(u):
        A = P + d * reach(u) + n * up
        hold = V(0.27, 0.10, z0 - 0.02)
        return dict(pelvis=P, pitch=-back, neck=14, legs=dict(to=A + X * w, pole=n + X * sind(out) * 1.5, foot=dict(toe=n * cosd(out) + X * sind(out), up=-d)),
                    arms=dict(to=hold, pole=V(0.7, -1, 0), grip=V(0, 1, 0.2)))
    st.pose = pose
    F = np.column_stack([X, d, n])
    c = lambda J, u: P + d * (reach(u) + ANK + 0.03) + n * (up + 0.10)
    st.box((plate_w, 0.05, 0.52), c, F, "iron", 0.02)
    t = V(0, -sind(back), cosd(back)); tn = V(0, cosd(back), sind(back))
    st.box((0.44, 0.09, 0.80), P + t * 0.33 - tn * 0.155, np.column_stack([X, tn, t]), "pad", 0.04)
    st.box((0.44, 0.36, 0.09), P + V(0, 0.05, -0.155), None, "pad", 0.04)
    st.box((0.24, 0.12, 0.20), P + t * 0.80 - tn * 0.12, np.column_stack([X, tn, t]), "pad", 0.04)
    for s in (-1, 1):
        st.rod(V(0.27 * s, 0.0, z0 - 0.03), V(0.27 * s, 0.20, z0 + 0.0), 0.013, "steel")
        st.rod(V(0.27 * s, 0.10, 0.02), V(0.27 * s, 0.10, z0 - 0.02), 0.018, "frame")
    return P, d, n, c, F


def press_sled(st, P, d, n, c, F):
    for s in (-1, 1):
        a = P + V(0.34 * s, 0, 0) + d * 0.28 - n * 0.16
        st.rod(a, a + d * 1.15, 0.022, "frame")
        st.rod(a + d * 1.10, V(0.34 * s, (a + d * 1.10)[1], 0.02), 0.022, "frame")
        st.rod(a, V(0.34 * s, a[1], 0.02), 0.022, "frame")
        for k in range(2):
            st.disc(lambda J, u, s=s, k=k: c(J, u) + X * s * (0.41 + 0.05 * k) + d * 0.20 - n * 0.06, X, 0.17, 0.042, "plate")
            st.disc(lambda J, u, s=s, k=k: c(J, u) + X * s * (0.41 + 0.05 * k) + d * 0.20 - n * 0.06, X, 0.05, 0.05, "rim")
        st.rod(lambda J, u, s=s: c(J, u) + d * 0.20 - n * 0.06 + X * s * 0.26, lambda J, u, s=s: c(J, u) + d * 0.20 - n * 0.06 + X * s * 0.51, 0.02, "steel")
        st.rod(lambda J, u, s=s: c(J, u) + d * 0.02 - n * 0.06 + X * s * 0.26, lambda J, u, s=s: c(J, u) + d * 0.22 - n * 0.06 + X * s * 0.26, 0.02, "steel")
    st.fit(lambda J, u: c(J, u) + n * 0.26, lambda J, u: c(J, u) + d * 0.36 - n * 0.06, V(0, 0.2, 0.02))


@ex("leg_press_45", (74, 10))
def _(st):
    press_sled(st, *leg_press(st, 45, 52, 0.42, 0.13, 12, 0.02, 0.40))


@ex("leg_press_high_wide", (128, 34))
def _(st):
    press_sled(st, *leg_press(st, 45, 52, 0.42, 0.25, 28, 0.13, 0.42))


@ex("leg_press_seated", (66, 10))
def _(st):
    P, d, n, c, F = leg_press(st, 8, 24, 0.56, 0.13, 10, 0.0, 0.44)
    st.box((0.10, 1.5, 0.06), V(0, 0.42, 0.10), None, "frame")
    st.rod(lambda J, u: c(J, u) + d * 0.03 - n * 0.2, lambda J, u: V(0, c(J, u)[1] + 0.03, 0.12), 0.024, "frame")
    st.weight_stack(-0.52, -0.25, lift=lambda J, u: 0.36 * (1 - u))
    st.fit(lambda J, u: c(J, u) + n * 0.27, V(0, 0.2, 0.02), V(-0.5, -0.25, 1.4))


@ex("leg_press_calf_raise", (76, 8))
def _(st):
    d = V(0, cosd(45), sind(45)); n = V(0, -sind(45), cosd(45))
    P = V(0, 0, 0.42)
    R = lambda p: about(X, p)
    def geo(u):
        a = lerp(-20, 34, u)                       # ankle: toes towards the shin, then pressed away
        toe = about(X, -a) @ n; sole = about(X, -a) @ d
        A = P + d * (B.THIGH + B.SHANK - 0.03) + n * 0.02
        return A, toe, sole, A + toe * 0.12 + sole * ANK
    def pose(u):
        A, toe, sole, _ = geo(u)
        return dict(pelvis=P, pitch=-52, neck=14, legs=dict(to=A + X * 0.10, pole=n, foot=dict(toe=toe, up=-sole)),
                    arms=dict(to=V(0.27, 0.10, 0.40), pole=V(0.7, -1, 0), grip=V(0, 1, 0.2)))
    leg_press(st, 45, 52, 0.42, 0.13, 12, 0.02, 0.40)
    for o, _p in st.dyn[:1]:
        bpy.data.objects.remove(o, do_unlink=True)
    st.dyn.pop(0)
    c = lambda J, u: P + d * ((geo(u)[3] - P) @ d + 0.028) + n * 0.32
    F = np.column_stack([X, d, n])
    st.box((0.62, 0.05, 0.46), c, F, "iron", 0.02)
    press_sled(st, P, d, n, c, F)
    st.pose = pose
    st.close = CALF


@ex("hack_squat_machine", (64, 8))
def _(st):
    th = 38
    e = V(0, -sind(th), cosd(th)); n = V(0, cosd(th), sind(th))
    A = V(0, 0.42, 0.34)
    def hip(u):
        return A - n * lerp(0.15, 0.20, u) + e * lerp(0.835, 0.30, u)
    def pose(u):
        P = hip(u)
        S = P + e * 0.50
        return dict(pelvis=P, pitch=-th, neck=10, legs=dict(to=A + X * 0.16, pole=n + X * 0.35, foot=dict(toe=n + X * 0.2, up=e)),
                    arms=dict(to=S + X * 0.27 + n * 0.16 - e * 0.10, pole=X * 0.6 - e, grip=n))
    st.pose = pose
    F = np.column_stack([X, n, e])
    st.box((0.66, 0.62, 0.05), A - e * (ANK + 0.026) + n * 0.10, F, "iron", 0.02)
    sled = lambda k, q=0: (lambda J, u: hip(u) + e * k - n * q)
    st.box((0.42, 0.08, 0.86), sled(0.26, 0.155), F, "pad", 0.04)
    for s in (-1, 1):
        st.box((0.10, 0.20, 0.09), lambda J, u, s=s: hip(u) + e * 0.585 + X * 0.135 * s - n * 0.02, F, "pad", 0.035)
        st.rod(lambda J, u, s=s: hip(u) + e * 0.42 + X * 0.27 * s + n * 0.10, lambda J, u, s=s: hip(u) + e * 0.42 + X * 0.27 * s - n * 0.18, 0.013, "steel")
        a = A - n * 0.42 + e * 0.0 + X * 0.30 * s
        st.rod(a - e * 0.10, a + e * 1.55, 0.022, "frame")
        st.rod(a + e * 1.50, V(0.30 * s, (a + e * 1.5)[1], 0.02), 0.022, "frame")
        st.disc(lambda J, u, s=s: hip(u) + e * 0.15 - n * 0.27 + X * 0.38 * s, X, 0.19, 0.045, "plate")
        st.disc(lambda J, u, s=s: hip(u) + e * 0.15 - n * 0.27 + X * 0.38 * s, X, 0.06, 0.055, "rim")
    st.box((0.7, 0.10, 0.06), V(0, 0.36, 0.05), None, "frame")
    st.rod(V(0, 0.36, 0.05), A - e * 0.12, 0.03, "frame")


def seat(st, P, back=12, length=0.46, bh=0.72):
    """A machine seat with a back pad under and behind the hips at P."""
    t = V(0, -sind(back), cosd(back)); tn = V(0, cosd(back), sind(back))
    st.box((0.40, length, 0.08), P + V(0, length / 2 - 0.13, -0.135), None, "pad", 0.035)
    st.box((0.36, 0.08, bh), P + t * (bh / 2 - 0.04) - tn * 0.165, np.column_stack([X, tn, t]), "pad", 0.035)
    st.rod(V(0, P[1] + 0.05, 0.03), P + V(0, 0.05, -0.18), 0.03, "frame")
    st.rod(P + t * 0.45 - tn * 0.20, V(0, P[1] - 0.42, 0.03), 0.024, "frame")
    st.box((0.08, 0.95, 0.05), V(0, P[1] - 0.02, 0.025), None, "frame")


def leg_ext(st, single=False):
    P = V(0, 0, 0.66)
    def shank(u):
        return lerp(-8, 84, u)
    hold = dict(to=V(0.25, 0.10, 0.60), pole=V(0.8, -1, 0), grip=V(0, 1, 0))
    def pose(u):
        leg = lambda a: dict(thigh=V(0.03, 1, 0.02), shank=pol(a), pole=Z, foot=dict(plantar=5))
        p = dict(pelvis=P, pitch=-12, arms=hold, legR=leg(shank(u)))
        p["legL"] = B.mirror_limb(leg(-8 if single else shank(u)))
        return p
    st.pose = pose
    seat(st, P, 12, 0.50)
    K = lambda J: (J["KR"] + J["KL"]) / 2 * V(0, 1, 1)
    side = X * 0.24
    pad = lambda J, u: J["AR"] + V(0, 0.0, 0) - J["kR"] * 0.03 + perp(J["TRf"][:, 1], J["kR"]) * 0 + _front(J) * 0.075
    if single:
        st.rod(lambda J, u: pad(J, u) - X * 0.07, lambda J, u: pad(J, u) + X * 0.09, 0.042, "pad")
        st.rod(lambda J, u: pad(J, u) + X * 0.09, lambda J, u: pad(J, u) * V(0, 1, 1) + side, 0.014, "steel")
    else:
        st.rod(lambda J, u: pad(J, u) * V(0, 1, 1) - X * 0.19, lambda J, u: pad(J, u) * V(0, 1, 1) + X * 0.19, 0.042, "pad")
        st.rod(lambda J, u: pad(J, u) * V(0, 1, 1) + X * 0.19, lambda J, u: pad(J, u) * V(0, 1, 1) + side, 0.014, "steel")
    st.rod(lambda J, u: pad(J, u) * V(0, 1, 1) + side, lambda J, u: K(J) + side, 0.02, "steel")
    st.disc(lambda J, u: K(J) + side, X, 0.06, 0.04, "rim")
    st.rod(V(0.24, 0.43, 0.63), V(0.24, 0.10, 0.50), 0.02, "frame")
    for s in (-1, 1):
        st.rod(V(0.25 * s, 0.02, 0.57), V(0.25 * s, 0.18, 0.60), 0.014, "steel")
    st.weight_stack(-0.50, -0.30, lift=lambda J, u: 0.30 * u)


def _front(J, s="R"):
    """The front side of the lower leg."""
    return norm(np.cross(-J["k" + s], J["T" + s + "f"][:, 0]))


@ex("leg_extension", (62, 10))
def _(st):
    leg_ext(st)


@ex("single_leg_extension", (62, 10))
def _(st):
    leg_ext(st, True)


@ex("seated_leg_curl", (64, 10))
def _(st):
    P = V(0, 0, 0.68)
    def pose(u):
        leg = dict(thigh=V(0.02, 1, 0.0), shank=pol(lerp(86, -22, u)), pole=Z, foot=dict(plantar=-5))
        return dict(pelvis=P, pitch=-18, legs=leg, arms=dict(to=V(0.17, 0.30, 0.84), pole=V(0.8, -0.6, -0.5), grip="over"))
    st.pose = pose
    seat(st, P, 18, 0.46)
    side = X * 0.24
    K = V(0, 0.43, 0.68)
    pad = lambda J, u: J["AR"] * V(0, 1, 1) - J["kR"] * 0.02 - _front(J) * 0.075
    st.rod(lambda J, u: pad(J, u) - X * 0.19, lambda J, u: pad(J, u) + side, 0.042, "pad")
    st.rod(lambda J, u: pad(J, u) + side, K + side, 0.02, "steel")
    st.disc(K + side, X, 0.06, 0.04, "rim")
    st.rod(V(-0.20, 0.33, 0.785), V(0.20, 0.33, 0.785), 0.045, "pad")
    st.rod(V(0.24, 0.33, 0.785), V(0.24, 0.33, 0.56), 0.018, "frame"); st.rod(V(0.20, 0.33, 0.785), V(0.24, 0.33, 0.785), 0.018, "frame")
    st.rod(V(-0.17, 0.30, 0.86), V(0.17, 0.30, 0.86), 0.013, "steel"); st.rod(V(0, 0.30, 0.86), V(0, 0.33, 0.79), 0.014, "steel")
    st.rod(V(0.24, 0.43, 0.65), V(0.24, 0.05, 0.52), 0.02, "frame")
    st.weight_stack(-0.50, -0.30, lift=lambda J, u: 0.30 * u)


@ex("lying_leg_curl", (66, 14))
def _(st):
    z = 0.66
    def pose(u):
        leg = dict(thigh=V(0.02, -1, 0.0), shank=rx(-lerp(6, 112, u)) @ V(0, -1, 0), pole=-Z, foot=dict(plantar=lerp(20, 5, u)))
        return dict(pelvis=V(0, 0, z), pitch=88, neck=-14, legs=leg, arms=dict(to=V(0.20, 0.66, 0.50), pole=V(1, 0, 0.1), grip=V(-0.2, 0, 1)))
    st.pose = pose
    st.box((0.40, 0.70, 0.08), V(0, 0.36, z - 0.155), None, "pad", 0.035)
    st.box((0.40, 0.44, 0.08), V(0, -0.20, z - 0.145), None, "pad", 0.035)
    K = V(0, -0.43, z)
    side = X * 0.24
    pad = lambda J, u: J["AR"] * V(0, 1, 1) - J["kR"] * 0.03 - _front(J) * 0.075
    st.rod(lambda J, u: pad(J, u) - X * 0.19, lambda J, u: pad(J, u) + side, 0.042, "pad")
    st.rod(lambda J, u: pad(J, u) + side, K + side, 0.02, "steel")
    st.disc(K + side, X, 0.06, 0.04, "rim")
    st.rod(K + side, V(0.24, -0.43, 0.04), 0.024, "frame")
    for y in (0.55, -0.30):
        st.rod(V(0, y, 0.03), V(0, y, z - 0.18), 0.028, "frame"); st.rod(V(-0.24, y, 0.025), V(0.24, y, 0.025), 0.022, "frame")
    st.rod(V(0, 0.55, 0.40), V(0, -0.30, 0.40), 0.026, "frame")
    for s in (-1, 1):
        st.rod(V(0.20 * s, 0.66, 0.42), V(0.20 * s, 0.66, 0.60), 0.013, "steel"); st.rod(V(0.20 * s, 0.66, 0.42), V(0, 0.55, 0.42), 0.013, "steel")


@ex("glute_ham_raise", (70, 8), [(0.45, 0, 0), (1.3, 0, 1), (0.35, 1, 1), (1.3, 1, 0)])
def _(st):
    K = V(0, 0, 0.92)
    st.fit(V(0, -0.5, 0.0), V(0, 0.1, 0.0))
    def pose(u):
        a = lerp(88, 6, u)                          # lean of thighs and trunk together
        P = K + rx(-a) @ V(0, 0, B.THIGH)
        leg = dict(to=V(0.10, -(B.SHANK - 0.004), 0.90), pole=V(0, 1, -0.3), foot=dict(toe=V(0, -0.15, -1), up=V(0, 1, -0.15)))
        return dict(pelvis=P, pitch=a, neck=-6, legs=leg, arms=CROSS)
    st.pose = pose
    for i in (-1, 1):
        st.rod(V(-0.24, 0.10 * 1, 0.80), V(0.24, 0.10, 0.80), 0.10, "pad")
    st.box((0.36, 0.04, 0.34), V(0, -0.53, 0.90), None, "iron", 0.015)
    st.rod(V(-0.20, -0.38, 0.985), V(0.20, -0.38, 0.985), 0.045, "pad"); st.rod(V(-0.20, -0.38, 0.815), V(0.20, -0.38, 0.815), 0.045, "pad")
    for s in (-1, 1):
        st.rod(V(0.25 * s, 0.10, 0.02), V(0.25 * s, 0.10, 0.80), 0.024, "frame"); st.rod(V(0.25 * s, -0.50, 0.02), V(0.25 * s, -0.50, 1.0), 0.024, "frame")
        st.rod(V(0.25 * s, -0.50, 0.70), V(0.25 * s, 0.10, 0.70), 0.022, "frame"); st.box((0.06, 0.95, 0.05), V(0.25 * s, -0.18, 0.025), None, "frame")
        st.rod(V(0.20 * s, -0.38, 0.985), V(0.25 * s, -0.50, 0.985), 0.016, "frame"); st.rod(V(0.20 * s, -0.38, 0.815), V(0.25 * s, -0.50, 0.815), 0.016, "frame")


# ------------------------------------------------------------------------------------------------ glutes and hips

def thrust(st, load, knee_z=0.5):
    """Hips up from a bench that carries the upper back."""
    bz, by = 0.43, -0.42
    sup = V(0, -0.105, 0.36)
    def pose(u):
        a = lerp(-52, -91, u)
        P = V(0, by, bz) - rx(-a) @ sup
        b = P + rx(-a) @ V(0, 0.115, -0.015)
        p = dict(pelvis=P, pitch=a, neck=lerp(10, 40, u), legs=dict(foot(0.15, 0.40, 14), pole=V(0.22, 0.5, 1)))
        p["arms"] = dict(to=b + X * 0.36, pole=V(1, -0.2, -0.5), grip="over")
        return p
    st.pose = pose
    return lambda J, u: J["P"] + J["Rp"] @ V(0, 0.122, -0.015)


def cross_bench(st, y, z=0.43):
    st.box((1.15, 0.30, 0.09), V(0, y - 0.13, z - 0.045), None, "pad", 0.035)
    st.rod(V(-0.42, y - 0.13, z - 0.11), V(0.42, y - 0.13, z - 0.11), 0.026, "frame")
    for s in (-1, 1):
        st.rod(V(0.42 * s, y - 0.13, 0.02), V(0.42 * s, y - 0.13, z - 0.11), 0.024, "frame"); st.rod(V(0.42 * s, y - 0.32, 0.022), V(0.42 * s, y + 0.06, 0.022), 0.022, "frame")


@ex("hip_thrust_barbell", (36, 22))
def _(st):
    at = thrust(st, None)
    cross_bench(st, -0.42)
    st.barbell(at)
    st.rod(lambda J, u: at(J, u) - X * 0.16, lambda J, u: at(J, u) + X * 0.16, 0.04, "pad")


@ex("hip_thrust_smith", (36, 22))
def _(st):
    at = thrust(st, None)
    cross_bench(st, -0.42)
    st.smith(0.0); st.smith_bar(at)
    st.rod(lambda J, u: at(J, u) - X * 0.16, lambda J, u: at(J, u) + X * 0.16, 0.04, "pad")


@ex("hip_thrust_machine", (40, 20))
def _(st):
    at = thrust(st, None)
    st.box((0.52, 0.12, 0.40), V(0, -0.49, 0.36), rx(12), "pad", 0.05)
    st.rod(lambda J, u: at(J, u) - X * 0.27, lambda J, u: at(J, u) + X * 0.27, 0.052, "pad")
    piv = V(0, -0.95, 0.42)
    for s in (-1, 1):
        st.rod(lambda J, u, s=s: at(J, u) + X * 0.30 * s, piv + X * 0.36 * s, 0.022, "steel"); st.rod(lambda J, u, s=s: at(J, u) + X * 0.27 * s, lambda J, u, s=s: at(J, u) + X * 0.30 * s, 0.02, "steel")
        st.rod(V(0.36 * s, -0.95, 0.03), piv + X * 0.36 * s, 0.026, "frame"); st.box((0.07, 1.7, 0.05), V(0.36 * s, -0.25, 0.025), None, "frame")
        st.disc(lambda J, u, s=s: lerp(piv, at(J, u), 0.62) + X * 0.43 * s, X, 0.18, 0.045, "plate"); st.disc(lambda J, u, s=s: lerp(piv, at(J, u), 0.62) + X * 0.43 * s, X, 0.055, 0.055, "rim")
    st.rod(V(0, -0.60, 0.03), V(0, -0.52, 0.30), 0.03, "frame"); st.box((0.72, 0.36, 0.03), V(0, 0.46, 0.0), None, "iron")


@ex("glute_bridge_barbell", (38, 20))
def _(st):
    sup = V(0, -0.088, 0.47)
    def pose(u):
        a = lerp(-91, -121, u)
        P = V(0, -0.47, 0.012) - rx(-a) @ sup
        b = P + rx(-a) @ V(0, 0.12, -0.02)
        return dict(pelvis=P, pitch=a, neck=lerp(4, 30, u), legs=dict(foot(0.14, 0.42, 12), pole=V(0.18, 0.4, 1)), arms=dict(to=b + X * 0.34, pole=V(1, -0.3, -0.3), grip="over"))
    st.pose = pose
    at = lambda J, u: J["P"] + J["Rp"] @ V(0, 0.122, -0.02)
    st.barbell(at)
    st.rod(lambda J, u: at(J, u) - X * 0.16, lambda J, u: at(J, u) + X * 0.16, 0.04, "pad")
    st.box((0.75, 1.75, 0.014), V(0, -0.25, 0.004), None, "belt", 0.006)


@ex("cable_kickback", (70, 8))
def _(st):
    p0 = st.tower(0, 0.725, 1.6, 0.16, V(0, -1, 0))
    def pose(u):
        a = 24
        P = V(0, -0.06, HIP - 0.008)
        t = lerp(18, -32, u)
        p = dict(pelvis=P, pitch=a, neck=-8, legL=foot(-0.09, 0.0, 4), legR=dict(thigh=pol(t, x=0.02), shank=pol(t - keys(u, (0, 34), (0.5, 30), (1, 6)), x=0.0), foot=dict(plantar=0)))
        p["legL"] = dict(foot(-0.09, 0.0, 0), pole=V(-0.05, 1, 0))
        p["arms"] = dict(to=V(0.11, 0.70, 1.14), pole=V(0.5, -0.2, -1), grip=V(0, 0, 1))
        return p
    st.pose = pose
    cuff(st, "R", p0)


@ex("cable_hip_abduction", (8, 8))
def _(st):
    p0 = st.tower(-0.72, 0.06, 1.6, 0.16, V(1, 0, 0))
    def pose(u):
        t = lerp(-7, 34, u)
        P = V(-0.06, 0, HIP - 0.008)
        return dict(pelvis=P, roll=-4, side=5, legL=dict(foot(-0.14, 0, 4), pole=V(0, 1, 0)), legR=dict(thigh=V(sind(t), 0.09 * (1 - u) + 0.02, -cosd(t)), shank=V(sind(t), 0.05 * (1 - u), -cosd(t)), foot=dict(plantar=0)),
                    armL=dict(to=V(-0.72, 0.17, 1.12), pole=V(-0.2, -0.6, -1), grip=V(0, 0, 1)), armR=ON_HIP)
    st.pose = pose
    cuff(st, "R", p0)


@ex("cable_hip_adduction", (10, 8))
def _(st):
    p0 = st.tower(1.25, 0.06, 1.6, 0.16, V(-1, 0, 0))
    def pose(u):
        t = lerp(30, -13, u)
        f = 0.13 * math.sin(math.pi * 0.5 * u)
        P = V(-0.04, 0, HIP - 0.010)
        return dict(pelvis=P, legL=dict(foot(-0.12, -0.02, 4), pole=V(0, 1, 0)), legR=dict(thigh=V(sind(t), f, -cosd(t)), shank=V(sind(t), f * 0.8, -cosd(t)), foot=dict(plantar=0)),
                    armR=dict(to=V(0.62, 0.16, 1.18), pole=V(0.4, -0.6, -1), grip=V(0, 0, 1)), armL=ON_HIP_L)
    st.pose = pose
    cuff(st, "R", p0)
    st.rod(V(0.62, 0.16, 0.0), V(0.62, 0.16, 1.32), 0.018, "frame"); st.disc(V(0.62, 0.16, 0.012), Z, 0.13, 0.024, "iron")


ON_HIP_L = B.mirror_limb(ON_HIP)


def hip_machine(st, outward):
    P = V(0, 0, 0.60)
    def pose(u):
        a = lerp(6, 42, u) if outward else lerp(42, 5, u)
        t = V(sind(a), cosd(a), 0.02)
        return dict(pelvis=P, pitch=-16, neck=6, legs=dict(thigh=t, shank=V(sind(a) * 0.12, cosd(a) * 0.12, -1), pole=Z, foot=dict(toe=V(sind(a), cosd(a), 0.06))), arms=dict(to=V(0.27, 0.06, 0.56), pole=V(0.8, -1, 0), grip=V(0, 1, 0)))
    st.pose = pose
    seat(st, P, 16, 0.42, 0.80)
    for s, g in (("R", 1), ("L", -1)):
        out = lambda J, s=s, g=g: norm(np.cross(J["t" + s], Z)) * g * (1 if outward else -1)
        F = lambda J, u, s=s, g=g: np.column_stack([norm(np.cross(J["t" + s] * V(1, 1, 0), Z)), norm(J["t" + s] * V(1, 1, 0)), Z])
        st.box((0.05, 0.24, 0.17), lambda J, u, s=s, out=out: J["K" + s] + out(J) * 0.095 - J["t" + s] * 0.06, F, "pad", 0.022)
        st.rod(lambda J, u, s=s, out=out: J["K" + s] + out(J) * 0.10 - J["t" + s] * 0.06 - Z * 0.06, lambda J, u, s=s, g=g: V(0.09 * g, 0.02, 0.40), 0.018, "steel")
        st.rod(V(0.27 * g, 0.0, 0.53), V(0.27 * g, 0.14, 0.55), 0.014, "steel"); st.rod(V(0.27 * g, 0.02, 0.53), V(0.20 * g, 0.02, 0.44), 0.014, "steel")
        st.box((0.10, 0.26, 0.03), lambda J, u, s=s: J["A" + s] + J["Q" + s] @ V(0, 0.05, -ANK - 0.016), lambda J, u, s=s: J["Q" + s], "iron", 0.012)
    st.weight_stack(0, -0.72, lift=lambda J, u: 0.26 * u)


@ex("hip_abduction_machine", (22, 20))
def _(st):
    hip_machine(st, True)


@ex("hip_adduction_machine", (22, 20))
def _(st):
    hip_machine(st, False)


@ex("side_lying_hip_abduction", (14, 14))
def _(st):
    # On the left side: the person's right points up and the head towards -x, with the shoulders a little higher.
    R = np.column_stack([Z, Y, -X])
    z = 0.155
    def pose(u):
        a = lerp(2, 40, u)
        up = V(sind(a), -0.03, -cosd(a))
        return dict(pelvis=V(0, 0, z), Rp=about(Y, 7) @ R, scapL=(-0.03, 0.02, 0.02), neck=0, side=4, legL=dict(thigh=R @ V(0.03, 0.30, -1), shank=R @ V(0.03, -0.55, -1), foot=dict(plantar=10)), legR=dict(thigh=R @ up, shank=R @ up, foot=dict(plantar=0)),
                    armL=dict(upper=V(-1, 0.20, -0.02), fore=V(-1, 0.10, 0.02), pole=V(0, 1, 0), grip=V(0, 1, 0.2)), armR=dict(to=V(-0.27, 0.27, 0.05), pole=V(0.3, 0.3, 1), grip=V(-1, 0, 0), open=True, hd=V(-0.3, 1, -0.05)))
    st.pose = pose
    st.box((1.95, 0.75, 0.014), V(0, 0.03, 0.004), None, "belt", 0.006)


# ------------------------------------------------------------------------------------------------ calves

def calf_stand(u, w=0.10, h=0.10, y=0.0, single=False):
    heel = lerp(-20, 36, u)
    R = on_ball(w, y + 0.12, heel, 4, h)
    A = R["to"]
    P = V(0, A[1] - 0.005, A[2] + math.sqrt((B.THIGH + B.SHANK - 0.003) ** 2 - (w - B.HIP_X) ** 2))
    return dict(pelvis=P, legs=dict(R, pole=V(0.05, 1, 0)))


def block(st, y=0.0, h=0.10, wide=0.6):
    st.box((wide, 0.26, h), V(0, y + 0.20, h / 2), None, "iron", 0.02)


CALF = ("KR", "KL", "toeR", "toeL", "heelR", "heelL")


@ex("standing_calf_raise_machine", (128, 6))
def _(st):
    def pose(u):
        p = calf_stand(u)
        p["arms"] = dict(to=p["pelvis"] + V(0.25, 0.20, 0.50), pole=V(0.6, -0.4, -1), grip=V(0, 1, 0.3))
        return p
    st.pose = pose
    block(st)
    top = lambda J, u, s=1: J["P"] + V(0.125 * s, 0.0, 0.585)
    for s in (-1, 1):
        st.box((0.11, 0.24, 0.085), lambda J, u, s=s: top(J, u, s), None, "pad", 0.035)
        st.rod(lambda J, u, s=s: J["P"] + V(0.25 * s, 0.10, 0.50), lambda J, u, s=s: J["P"] + V(0.25 * s, 0.32, 0.50), 0.013, "steel")
        st.rod(lambda J, u, s=s: J["P"] + V(0.25 * s, 0.32, 0.50), lambda J, u, s=s: J["P"] + V(0.125 * s, 0.32, 0.60), 0.016, "steel")
        st.rod(lambda J, u, s=s: J["P"] + V(0.125 * s, 0.0, 0.62), lambda J, u, s=s: J["P"] + V(0.125 * s, 0.46, 0.60), 0.02, "steel")
        st.rod(V(0.16 * s, 0.50, 0), V(0.16 * s, 0.50, 1.95), 0.026, "frame"); st.box((0.07, 1.0, 0.05), V(0.30 * s, 0.15, 0.025), None, "frame")
    st.box((0.40, 0.08, 0.09), lambda J, u: J["P"] + V(0, 0.48, 0.60), None, "iron"); st.rod(V(-0.30, 0.50, 0.03), V(0.30, 0.50, 0.03), 0.024, "frame")
    st.rod(V(-0.16, 0.50, 1.95), V(0.16, 0.50, 1.95), 0.026, "frame")
    st.close = CALF


@ex("smith_calf_raise", (128, 6))
def _(st):
    def pose(u):
        p = calf_stand(u)
        return on_back(dict(p, pitch=2), trunk(dict(p, pitch=2), BACK), 0.36)
    st.pose = pose
    y = float((calf_stand(0.5)["pelvis"] + rx(-2) @ BACK)[1])
    block(st)
    st.smith(y); st.smith_bar(lambda J, u: J["P"] + J["Rp"] @ BACK)
    st.close = CALF


@ex("single_leg_calf_raise_db", (118, 6))
def _(st):
    def pose(u):
        p = calf_stand(u, 0.03)
        P = p["pelvis"] + V(-0.05, 0, 0)
        p["pelvis"] = P
        p["legR"] = dict(p.pop("legs"))
        p["legL"] = dict(thigh=V(-0.02, 0.06, -1), shank=pol(-72), foot=dict(plantar=20))
        p["armR"] = dict(to=P + V(0.25, 0.01, -0.115), pole=V(0.3, -1, 0), grip=Y)
        p["armL"] = dict(to=V(-0.34, 0.42, 1.24), pole=V(-0.4, -0.5, -1), grip=V(0, 0.15, 1))
        return p
    st.pose = pose
    block(st, wide=0.45)
    st.dumbbell("R")
    st.rod(V(-0.34, 0.42, 0), V(-0.34, 0.42, 1.95), 0.024, "frame"); st.disc(V(-0.34, 0.42, 0.012), Z, 0.16, 0.024, "iron")
    st.close = CALF[:1] + CALF[2:3] + CALF[4:5]


@ex("seated_calf_raise", (112, 8))
def _(st):
    P = V(0, 0, 0.62)
    def pose(u):
        f = on_ball(0.10, 0.44 + 0.10, lerp(-20, 34, u), 2, 0.12)
        return dict(pelvis=P, pitch=2, legs=dict(f, pole=V(0.05, 0.6, 1)), arms=dict(to=V(0.12, 0.44, 0.86) + Z * 0.13 * (u - 0.4), pole=V(0.8, -0.4, -0.6), grip="over"))
    st.pose = pose
    st.box((0.40, 0.34, 0.08), P + V(0, 0.02, -0.14), None, "pad", 0.035); st.rod(V(0, 0.0, 0.03), P + V(0, 0, -0.18), 0.03, "frame")
    st.box((0.5, 0.20, 0.12), V(0, 0.62, 0.06), None, "iron", 0.02); st.box((0.09, 1.25, 0.05), V(0, 0.35, 0.025), None, "frame")
    k = lambda J, u: (J["KR"] + J["KL"]) / 2 + V(0, -0.07, 0.115)
    st.rod(lambda J, u: k(J, u) - X * 0.20, lambda J, u: k(J, u) + X * 0.20, 0.05, "pad")
    piv = V(0, 0.98, 0.52)
    st.rod(lambda J, u: k(J, u) + Z * 0.05, lambda J, u: piv, 0.022, "steel"); st.rod(V(0, 0.98, 0.03), piv, 0.026, "frame")
    st.rod(lambda J, u: k(J, u) + V(-0.14, 0.03, 0.10), lambda J, u: k(J, u) + V(0.14, 0.03, 0.10), 0.013, "steel"); st.rod(lambda J, u: k(J, u) + V(0, 0.03, 0.10), lambda J, u: k(J, u) + V(0, 0.03, 0.03), 0.013, "steel")
    for s in (-1, 1):
        st.disc(lambda J, u, s=s: k(J, u) + V(0.13 * s, 0.24, 0.02), X, 0.13, 0.045, "plate")
    st.rod(lambda J, u: k(J, u) + V(-0.16, 0.24, 0.02), lambda J, u: k(J, u) + V(0.16, 0.24, 0.02), 0.015, "steel")


@ex("tibialis_raise", (72, 6))
def _(st):
    def pose(u):
        f = on_heel(0.09, 0.27, lerp(0, 32, u), 4)
        P = V(0, 0.02, 0.0)
        A = f["to"]
        P[2] = A[2] + math.sqrt((B.THIGH + B.SHANK - 0.003) ** 2 - (A[1] - P[1]) ** 2)
        P[2] = min(P[2], HIP - 0.05)
        return dict(pelvis=P, pitch=0, legs=dict(f, pole=V(0.05, 1, 0)), arms=dict(on="chest", upper=V(0.16, 0.02, -1), fore=V(0.04, 0.10, -1), grip="neutral"))
    st.pose = pose
    st.box((1.3, 0.08, 1.95), V(0, -0.17, 0.975), None, "belt", 0.01)
    st.close = CALF
