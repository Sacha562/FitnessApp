"""Trunk work, conditioning and carries."""
from moves import *
from push import upright_seat, HOOK
from pull import one_arm, BAR


def put(st, p, joint, target):
    """Moves the pelvis so that a joint lands on the target."""
    n = len(st.body.log)
    for _ in range(3):
        p["pelvis"] = V(p["pelvis"]) + V(target) - st.body.solve(p)[joint]
    del st.body.log[n:]
    return p


KNEELING = dict(shank=V(0.0, -1, 0.02), pole=V(0, 1, 0.2), foot=dict(plantar=62))


def kneel(a, w=0.11):
    """Kneeling: the thighs lean forward by a degrees; the shins lie on the floor."""
    return dict(pelvis=V(0, 0, 0.062) + V(0, sind(a), cosd(a)) * B.THIGH, legs=dict(KNEELING, thigh=V((w - B.HIP_X) / B.THIGH, -sind(a), -cosd(a))))


def mat(st, y=0.0, length=1.7, width=0.62):
    st.box((width, length, 0.012), V(0, y, 0.004), None, "pad", 0.005)


@ex("ab_wheel_rollout", (66, 10))
def _(st):
    mat(st, -0.1, 0.9, 0.5)
    def pose(u):
        p = kneel(lerp(12, 52, u))
        p.update(pitch=lerp(62, 84, u), lumbar=lerp(8, 4, u), thor=lerp(12, 4, u), neck=-4)
        J = st.body.solve(dict(p, arms=RELAX))
        S = J["SR"]
        d = math.sqrt(max(0.594 ** 2 - (S[2] - 0.095) ** 2, 0))
        p["arms"] = dict(to=V(0.115, S[1] + d, 0.095), pole=V(1, -0.3, 0.2), grip="over")
        return p
    st.pose = pose
    st.rod(lambda J, u: mid(J, u) - X * 0.17, lambda J, u: mid(J, u) + X * 0.17, 0.016, "grip")
    st.disc(mid, X, 0.095, 0.05, "plate"); st.disc(mid, X, 0.04, 0.056, "rim")


SUPINE = dict(pelvis=V(0, 0, 0.118), pitch=-90)


@ex("dead_bug", (64, 18), [(1.1, 0, 1), (0.3, 1, 1), (1.1, 1, 2), (1.1, 2, 3), (0.3, 3, 3), (1.1, 3, 4)])
def _(st):
    mat(st, -0.05)
    def pose(u):
        a = keys(u, (0, 0.0), (1, 1.0), (2, 0.0)); b = keys(u, (2, 0.0), (3, 1.0), (4, 0.0))
        arm = lambda k: dict(upper=lerp(V(0.04, 0.02, 1), V(0.08, -1, 0.16), k), fore=lerp(V(-0.02, 0.0, 1), V(0.0, -1, 0.20), k), pole=V(1, 0, 0), grip=lerp(V(0, -1, 0), V(0, 0, 1), k))
        leg = lambda k: dict(thigh=lerp(V(0.03, 0.06, 1), V(0.03, 1, 0.16), k), shank=lerp(V(0, 1, 0.0), V(0, 1, 0.10), k), pole=V(0, -0.2, 1), foot=dict(plantar=lerp(-10, 20, k)))
        return dict(SUPINE, neck=8, armR=arm(a), legL=B.mirror_limb(leg(a)), armL=B.mirror_limb(arm(b)), legR=leg(b))
    st.pose = pose


# ------------------------------------------------------------------------------------------------ planks

def plank_pose(st, u, w=0.09, lift=0.0):
    """Forearm plank; u = 0: the knees still near the floor, 1: straight."""
    k = min(u, 1); f = dict(on_ball(w, 0.0, 72, 0), pole=V(0, 0.2, -1))
    Sz = 0.335
    p1 = line(f["to"], Sz)
    S = trunk(p1, V(0, 0, 0.485))
    P = p1["pelvis"] + V(0, -0.03, -0.115) * (1 - k) - V(0, max(w - 0.12, 0) * 0.13, 0) + Z * (0.012 + 0.005 * breath(u))
    d = S - P
    return dict(pelvis=P, pitch=math.degrees(math.atan2(d[1], d[2])), neck=-6, legs=f), S


FOREARM = dict(upper=V(-0.03, -0.02, -1), fore=V(-0.16, 1, 0.0), pole=V(0.2, -1, 0), grip=Z)


@ex("plank", (68, 10), HOLD())
def _(st):
    st.pose = lambda u: dict(plank_pose(st, u)[0], arms=FOREARM)


@ex("one_arm_plank", (56, 12), HOLD())
def _(st):
    def pose(u):
        p, S = plank_pose(st, 1 + max(u - 1, 0) if u > 1 else 1, w=0.24)
        k = min(u, 1)
        p["armR"] = dict(FOREARM, upper=V(-0.10, -0.02, -1), fore=V(-0.25, 1, 0))
        up = lerp(V(0.03, -0.02, -1), V(-0.30, -1, 0.10), k); fo = lerp(V(0.16, 1, 0), V(0.05, -1, -0.10), k) + V(-0.6, 0, -0.35) * math.sin(math.pi * k)
        p["armL"] = dict(upper=up, fore=fo, pole=V(-0.4, -0.5, 1) if k > 0.5 else V(-0.2, -1, 0), grip=lerp(Z, V(0.2, -0.2, -1), k) + V(0, 0.2, 0))
        p["roll"] = 0
        return p
    st.pose = pose


@ex("side_plank", (10, 10), HOLD())
def _(st):
    S = V(0, 0, 0.338)
    up = V(0, 0, 1)
    def body(roll):
        R = ry(roll)
        P = S - R @ B.SHOULDER
        return P, R
    lo, hi = 45.0, 90.0
    for _ in range(40):
        m = (lo + hi) / 2
        P, R = body(m)
        z = (P + R @ V(0.03, 0, -(B.THIGH + B.SHANK)))[2]
        lo, hi = (lo, m) if z > 0.055 else (m, hi)
    P1, R1 = body(lo)
    foot_r = P1 + R1 @ V(0.045, 0, -(B.THIGH + B.SHANK) + 0.006); foot_l = P1 + R1 @ V(-0.045, 0.02, -(B.THIGH + B.SHANK) + 0.006)
    toe = V(0, 1, 0); fu = R1 @ Z
    def pose(u):
        k = min(u, 1)
        P = P1 + V(0.0, -0.01, -0.13) * (1 - k) + Z * 0.005 * breath(u)
        d = S - P
        s = B.SHOULDER
        roll = math.degrees(math.atan2(d[0], d[2]) - math.atan2(s[0], s[2]))
        p = dict(pelvis=P, roll=roll, neck=0)
        n = len(st.body.log)
        p["armR"] = dict(upper=V(0, 0.0, -1), fore=V(0.04, 1, 0), pole=V(0, -1, 0), grip=Z)
        p["armL"] = B.mirror_limb(ON_HIP)
        J = st.body.solve(dict(p, legs=LOOSE_LEG)); del st.body.log[n:]
        p["pelvis"] = P + (S - J["SR"]) * 1.0 if k >= 1 else P + (S - J["SR"])
        p["legR"] = dict(to=foot_r, pole=V(0, 1, 0.1), foot=dict(toe=toe, up=fu)); p["legL"] = dict(to=foot_l, pole=V(0, 1, 0.1), foot=dict(toe=toe, up=fu))
        return p
    st.pose = pose


LOOSE_LEG = dict(thigh=-Z, shank=-Z)


# ------------------------------------------------------------------------------------------------ crunches and leg raises

@ex("cable_crunch", (72, 8))
def _(st):
    pl = st.tower(0, 0.98, 2.05, None, V(0, -1, 0))
    mat(st, 0.0, 0.8, 0.5)
    def pose(u):
        p = kneel(lerp(-4, -10, u))
        p.update(pitch=lerp(14, 32, u), lumbar=lerp(4, 30, u), thor=lerp(2, 32, u), neck=lerp(6, 14, u))
        p["arms"] = dict(on="chest", to=V(0.105, 0.115, 0.70), pole=V(0.8, 0.7, -1), grip=V(0, 0.2, 1))
        return p
    st.pose = pose
    rope(st, pl, knot=lambda J, u: mid(J, u) + norm(pl - mid(J, u)) * 0.17, tail=0.05)
    st.fit(pl)


def curl_up(u, p):
    """Rolls the pelvis up at the end of a knee raise."""
    k = float(sstep(u, 0.35, 1.0))
    p.update(pitch=p.get("pitch", 0) - 24 * k, lumbar=20 * k, thor=14 * k, neck=8 * k)
    return p


RAISED = lambda u: dict(thigh=pol(lerp(3, 118, u), x=0.03), shank=pol(lerp(-10, 18, u), x=0.0), pole=Y, foot=dict(plantar=20))


@ex("captains_chair_knee_raise", (58, 8))
def _(st):
    P = V(0, 0, 1.10)
    T0 = P + V(0, 0, 0.25)
    def pose(u):
        p = curl_up(u, dict(pelvis=P, legs=RAISED(u)))
        p["arms"] = dict(on="chest", upper=V(0.22, 0.05, -1), fore=V(0.05, 1, 0.02), pole=V(0.2, -1, 0), grip=Z)
        put(st, p, "T", T0)
        p["arms"] = dict(upper=V(0.22, 0.05, -1), fore=V(0.05, 1, 0.02), pole=V(0.2, -1, 0), grip=Z)
        return p
    st.pose = pose
    J = st.body.solve(pose(0))
    st.box((0.36, 0.08, 0.60), V(0, -0.165, P[2] + 0.32), None, "pad", 0.035)
    z = J["ER"][2] - 0.075; x = J["ER"][0]; g = J["GR"]
    for s in (-1, 1):
        st.box((0.13, 0.34, 0.06), V(x * s, J["ER"][1] + 0.10, z), None, "pad", 0.025)
        st.rod(V(x * s, -0.24, z - 0.05), V(x * s, g[1] + 0.02, z - 0.05), 0.022, "frame")
        st.rod(V(x * s, g[1], z - 0.05), V(x * s, g[1], g[2] + 0.07), 0.017, "grip")
        st.rod(V(x * s, -0.24, z - 0.05), V(x * s, -0.24, 0.03), 0.028, "frame"); st.box((0.07, 1.0, 0.05), V(x * s, 0.0, 0.025), None, "frame")
    st.rod(V(-x, -0.24, z - 0.05), V(x, -0.24, z - 0.05), 0.026, "frame"); st.rod(V(0, -0.24, z - 0.05), V(0, -0.24, P[2] + 0.6), 0.028, "frame"); st.rod(V(-x, -0.24, 0.05), V(x, -0.24, 0.05), 0.024, "frame")


@ex("hanging_knee_raise", (62, 4))
def _(st):
    st.pullup_bar(BAR, 0.72)
    base = hang(0.25, 0.565, 0)
    T0 = trunk(base, V(0, 0, 0.25))
    def pose(u):
        p = curl_up(u, dict(base, pitch=0, legs=RAISED(u), arms=dict(to=V(0.25, 0, BAR), grip="over", pole=V(1, 0.45, -0.7))))
        return put(st, p, "T", T0 + V(0, -0.03 * u, 0.0))
    st.pose = pose


SIDE_HANDS = dict(upper=V(0.20, 1, -0.10), fore=V(0.0, 1, -0.14), pole=V(1, 0, 0.3), grip=V(-1, 0, 0), open=True)


@ex("lying_leg_raise", (72, 14))
def _(st):
    mat(st, -0.05)
    def pose(u):
        a = lerp(6, 84, u)
        return dict(SUPINE, neck=6, arms=SIDE_HANDS, legs=dict(thigh=V(0.0, cosd(a), sind(a)), shank=V(-0.02, cosd(a - 4), sind(a - 4)), pole=V(0, -sind(a), cosd(a)), foot=dict(plantar=25)))
    st.pose = pose


@ex("reverse_crunch", (72, 14))
def _(st):
    mat(st, -0.05)
    T0 = trunk(SUPINE, V(0, 0, 0.25))
    def pose(u):
        k = lerp(0, 40, u)
        a = lerp(84, 138, u)
        p = dict(SUPINE, pitch=-90 - k, lumbar=k * 0.55, thor=k * 0.45, neck=6)
        p["legs"] = dict(thigh=V(0.02, cosd(a), sind(a)), shank=V(0.0, cosd(a - 98), sind(a - 98)), pole=V(0, -1, 1), foot=dict(plantar=15))
        p["arms"] = SIDE_HANDS
        return put(st, p, "T", T0)
    st.pose = pose


@ex("machine_crunch", (64, 8))
def _(st):
    p0 = upright_seat(st, 0.52, 2)
    def pose(u):
        p = dict(p0, pitch=lerp(-4, 14, u), lumbar=lerp(2, 24, u), thor=lerp(0, 28, u), neck=lerp(0, 12, u))
        p["arms"] = dict(on="chest", to=V(0.215, 0.10, 0.585), pole=V(0.4, 0.5, -1), grip=V(0, 0.15, 1))
        return p
    st.pose = pose
    for s, g in (("R", 1), ("L", -1)):
        piv = V(0.36 * g, 0.02, 0.86)
        top = lambda J, u, s=s, g=g: J["G" + s] + X * 0.12 * g
        st.rod(lambda J, u, s=s: J["G" + s] - J["thumb" + s] * 0.06, lambda J, u, s=s: J["G" + s] + J["thumb" + s] * 0.09, 0.016, "grip")
        st.rod(lambda J, u, s=s: J["G" + s] + J["thumb" + s] * 0.085, lambda J, u, top=top, s=s: top(J, u) + J["thumb" + s] * 0.085, 0.014, "steel")
        st.rod(lambda J, u, top=top, s=s: top(J, u) + J["thumb" + s] * 0.085, piv, 0.018, "steel"); st.disc(piv, X, 0.055, 0.05, "rim")
        st.rod(piv, V(0.36 * g, -0.10, 0.03), 0.022, "frame")
    st.rod(V(-0.36, -0.10, 0.03), V(0.36, -0.10, 0.03), 0.024, "frame")
    st.weight_stack(0, -0.72, lift=lambda J, u: 0.26 * u)


# ------------------------------------------------------------------------------------------------ rotation

@ex("cable_woodchop", (8, 8))
def _(st):
    pl = st.tower(-1.12, 0.14, 2.1, 1.95, V(1, 0, 0))
    def pose(u):
        p = squat(lerp(6, 14, u), lerp(8, 24, u), 0.24, 14)
        p.update(yaw=lerp(16, -16, u), twist=lerp(26, -30, u), pitch=lerp(2, 16, u), neck=-4, turn=lerp(6, -4, u))
        J = st.body.solve(dict(p, arms=RELAX)); m = (J["SR"] + J["SL"]) / 2
        a = lerp(52, -48, u)                                # to the left, to the right
        h = lerp(0.24, -0.42, u)
        c = m + V(-sind(a), cosd(a), 0) * 0.42 + Z * h
        p["armR"] = dict(to=c + V(0.02, 0, 0.035), pole=V(0.6, -0.3, -1), grip=V(0, -0.2, 1)); p["armL"] = dict(to=c + V(-0.02, 0, -0.035), pole=V(-0.6, -0.3, -1), grip=V(0, -0.2, 1))
        return p
    st.pose = pose
    st.rod(lambda J, u: J["GL"] - Z * 0.05, lambda J, u: J["GR"] + Z * 0.05, 0.014, "grip"); st.cable(mid, pl); st.fit(pl)


@ex("pallof_press", (20, 14))
def _(st):
    pl = st.tower(-1.05, 0.14, 1.9, 1.27, V(1, 0, 0))
    def pose(u):
        p = dict(stand(0.17, 10, soft=0.03), pitch=4, neck=-2)
        y = lerp(0.17, 0.555, u)
        p["armR"] = dict(on="chest", to=V(0.028, y, 0.345), pole=V(0.8, -0.4, -1), grip=V(-0.1, 0, 1)); p["armL"] = dict(on="chest", to=V(-0.028, y, 0.345), pole=V(-0.8, -0.4, -1), grip=V(0.1, 0, 1))
        return p
    st.pose = pose
    st.rod(lambda J, u: mid(J, u) - Z * 0.055, lambda J, u: mid(J, u) + Z * 0.055, 0.014, "grip"); st.cable(mid, pl)


@ex("russian_twist", (28, 14), [(0.9, -1, 1), (0.2, 1, 1), (0.9, 1, -1), (0.2, -1, -1)])
def _(st):
    mat(st, 0.1, 1.5, 0.6)
    leg = dict(on_heel(0.10, 0.64, 18, 6), pole=V(0.1, 0.4, 1))
    def pose(u):
        p = dict(pelvis=V(0, 0, 0.115), pitch=-40, lumbar=12, thor=10, neck=14, twist=-46 * u, turn=16 * u, legs=leg)
        a = 26 * u
        c = V(sind(a) * 0.40, cosd(a) * 0.36, 0.24)
        p["armR"] = dict(on="chest", to=c + V(0.03, 0, 0), pole=V(0.7, -0.4, -1), grip=V(-0.3, 0.2, 1)); p["armL"] = dict(on="chest", to=c - V(0.03, 0, 0), pole=V(-0.7, -0.4, -1), grip=V(0.3, 0.2, 1))
        return p
    st.pose = pose


# ------------------------------------------------------------------------------------------------ back extension

@ex("back_extension_45", (78, 8))
def _(st):
    a = 45
    d = V(0, sind(a), cosd(a)); n = V(0, cosd(a), -sind(a))      # up along the legs; out of the front of the body
    A = V(0, -0.42, 0.24)
    P = A + d * (B.THIGH + B.SHANK - 0.004)
    leg = dict(to=A + X * 0.10, pole=n, foot=dict(toe=n + d * 0.12, up=d))
    st.pose = lambda u: dict(pelvis=P, pitch=lerp(128, a - 1, u), lumbar=lerp(12, 0, u), thor=lerp(14, 0, u), neck=lerp(-2, -4, u), legs=leg, arms=CROSS)
    R = np.column_stack([X, n, d])
    st.box((0.46, 0.09, 0.30), P - d * 0.22 + n * 0.135, R, "pad", 0.035)
    st.box((0.46, 0.34, 0.03), A - d * 0.095 + n * 0.09, R, "frame", 0.01)
    st.rod(A + d * 0.07 - n * 0.095 - X * 0.24, A + d * 0.07 - n * 0.095 + X * 0.24, 0.045, "pad")
    b = A - d * 0.11 + n * 0.10
    st.rod(b, P - d * 0.24 + n * 0.20, 0.028, "frame"); st.rod(P - d * 0.24 + n * 0.20, V(0, P[1] + 0.12, 0.03), 0.028, "frame"); st.rod(b, V(0, b[1], 0.03), 0.028, "frame")
    st.box((0.08, 1.2, 0.05), V(0, 0.02, 0.025), None, "frame"); st.box((0.6, 0.08, 0.05), V(0, 0.55, 0.025), None, "frame"); st.box((0.6, 0.08, 0.05), V(0, -0.5, 0.025), None, "frame")
    st.rod(A + d * 0.07 - n * 0.095 + X * 0.24, A + d * 0.07 + n * 0.10 + X * 0.24, 0.014, "steel"); st.rod(A + d * 0.07 + n * 0.10 + X * 0.24, b, 0.014, "steel")


@ex("back_extension_machine", (104, 10))
def _(st):
    h = 0.56
    st.box((0.40, 0.42, 0.08), V(0, 0.04, h - 0.04), None, "pad", 0.035); st.rod(V(0, 0.04, 0.02), V(0, 0.04, h - 0.08), 0.03, "frame")
    st.box((0.34, 0.07, 0.20), V(0, -0.175, h + 0.10), None, "pad", 0.03); st.rod(V(0, -0.20, h + 0.06), V(0, -0.20, 0.03), 0.024, "frame")
    st.box((0.08, 1.25, 0.05), V(0, 0.18, 0.025), None, "frame"); st.box((0.50, 0.04, 0.26), V(0, 0.78, 0.22), rx(28), "frame", 0.015)
    leg = dict(to=V(0.13, 0.65, 0.25), pole=V(0.1, 0.3, 1), foot=dict(toe=V(0.08, 0.55, 1), up=V(0, -1, 0.55)))
    def pose(u):
        return dict(pelvis=V(0, 0, h + 0.105), pitch=lerp(44, -12, u), lumbar=lerp(14, -3, u), thor=lerp(14, -2, u), neck=lerp(-6, 0, u), legs=leg, arms=CROSS)
    st.pose = pose
    pad = lambda J, u: J["T"] + J["Rt"] @ V(0, -0.175, 0.16)
    st.rod(lambda J, u: pad(J, u) - X * 0.20, lambda J, u: pad(J, u) + X * 0.20, 0.055, "pad")
    for g in (-1, 1):
        piv = V(0.29 * g, 0.0, h + 0.13)
        st.rod(lambda J, u, g=g: pad(J, u) + X * 0.18 * g, lambda J, u, g=g: pad(J, u) + X * 0.29 * g, 0.016, "steel"); st.rod(lambda J, u, g=g: pad(J, u) + X * 0.29 * g, piv, 0.018, "steel")
        st.disc(piv, X, 0.055, 0.05, "rim"); st.rod(piv, V(0.29 * g, 0.0, 0.03), 0.022, "frame")
    st.rod(V(-0.29, 0, 0.03), V(0.29, 0, 0.03), 0.024, "frame")
    st.fit(V(0, 0.3, 0.0))
    st.weight_stack(0, -0.78, lift=lambda J, u: 0.28 * u); st.box((0.08, 0.5, 0.05), V(0, -0.55, 0.025), None, "frame")


# ------------------------------------------------------------------------------------------------ conditioning and carries

@ex("bike_erg", (74, 8), CYCLE(1.1))
def _(st):
    C = V(0, 0.20, 0.32); r = 0.165
    pedal = lambda u, ph: C + V(0, math.sin(2 * math.pi * (u + ph)), math.cos(2 * math.pi * (u + ph))) * r
    def pose(u):
        p = dict(pelvis=V(0, -0.10, 0.99), pitch=24, neck=-14, arms=dict(to=V(0.20, 0.52, 1.13), pole=V(0.7, -0.3, -1), grip=V(-0.6, 0.8, 0.3)))
        for s, g, ph in (("R", 1, 0.0), ("L", -1, 0.5)):
            q = pedal(u, ph) + X * 0.115 * g
            t = 14 + 14 * math.sin(2 * math.pi * (u + ph + 0.35))
            f = on_ball(0, 0, t, 2 * g)
            p["leg" + s] = dict(to=f["to"] + q + Z * 0.02, pole=V(0.05 * g, 1, 0.2), foot=dict(f["foot"], bend=0))
        return p
    st.pose = pose
    for g, ph in ((1, 0.0), (-1, 0.5)):
        x = X * 0.05 * g
        st.rod(C + x, lambda J, u, ph=ph, x=x: pedal(u, ph) + x, 0.014, "steel")
        st.rod(lambda J, u, ph=ph, x=x: pedal(u, ph) + x, lambda J, u, ph=ph, g=g: pedal(u, ph) + X * 0.16 * g, 0.012, "steel")
        st.box((0.09, 0.09, 0.022), lambda J, u, ph=ph, g=g: pedal(u, ph) + X * 0.115 * g, None, "iron", 0.008)
        st.rod(V(0, 0.44, 1.08), V(0.20 * g, 0.50, 1.10), 0.015, "steel"); st.rod(V(0.20 * g, 0.50, 1.10), V(0.20 * g, 0.62, 1.14), 0.018, "grip")
    st.disc(C, X, 0.075, 0.03, "rim")
    F = V(0, 0.68, 0.36); st.disc(F, X, 0.25, 0.05, "plate"); st.disc(F, X, 0.05, 0.06, "rim")
    for k in range(3):
        st.rod(lambda J, u, k=k: F + X * 0.03 + V(0, math.sin(2 * math.pi * (u + k / 3)), math.cos(2 * math.pi * (u + k / 3))) * 0.05, lambda J, u, k=k: F + X * 0.03 + V(0, math.sin(2 * math.pi * (u + k / 3)), math.cos(2 * math.pi * (u + k / 3))) * 0.19, 0.010, "rim")
    st.rod(V(0, -0.14, 0.88), V(0, 0.02, 0.36), 0.026, "frame"); st.rod(V(0, 0.02, 0.36), F, 0.03, "frame"); st.rod(F, V(0, 0.44, 1.08), 0.026, "frame")
    st.box((0.24, 0.27, 0.06), V(0, -0.13, 0.885), None, "pad", 0.028); st.box((0.22, 0.05, 0.14), V(0, 0.50, 1.20), rx(-20), "iron", 0.015)
    st.rod(V(0, 0.02, 0.36), V(0, -0.35, 0.05), 0.026, "frame"); st.rod(F, V(0, 0.85, 0.05), 0.026, "frame")
    st.box((0.46, 0.07, 0.05), V(0, -0.35, 0.025), None, "frame"); st.box((0.46, 0.07, 0.05), V(0, 0.85, 0.025), None, "frame")
    st.fit(V(0, 0.93, 0.1))


@ex("rower_erg", (78, 10), [(0.25, 0, 0), (0.85, 0, 1), (0.2, 1, 1), (1.4, 1, 0)])
def _(st):
    leg = dict(to=V(0.11, 0.78, 0.34), pole=V(0.12, 0, 1), foot=dict(toe=V(0.06, 0.62, 0.8), up=V(0, -0.8, 0.62)))
    fan = V(0, 1.22, 0.52)
    def pose(u):
        a, b, c = (float(sstep(u, *q)) for q in ((0.0, 0.70), (0.25, 0.90), (0.45, 1.0)))
        p = dict(pelvis=V(0, lerp(0.36, -0.045, a), 0.50), pitch=lerp(26, -20, b), lumbar=lerp(6, 0, b), neck=lerp(-8, 2, b), legs=leg)
        J = st.body.solve(dict(p, arms=RELAX)); S = (J["SR"] + J["SL"]) / 2
        far = V(0, S[1] + math.sqrt(0.59 ** 2 - (S[2] - 0.80) ** 2), 0.80); near = J["T"] + J["Rt"] @ V(0, 0.17, 0.0)
        p["arms"] = dict(to=lerp(far, near, c) + X * 0.17, pole=V(0.45, -1, -0.5), grip="over")
        return p
    st.pose = pose
    straight_bar(st, 0.24, 0.015, mat="grip"); st.cable(mid, fan + V(0, -0.20, 0.16))
    st.rod(V(0, -0.65, 0.345), V(0, 1.0, 0.345), 0.034, "frame"); st.box((0.32, 0.24, 0.045), lambda J, u: V(0, J["P"][1] - 0.01, 0.405), None, "pad", 0.02)
    st.disc(fan, X, 0.26, 0.16, "plate"); st.disc(fan, X, 0.09, 0.17, "rim")
    st.box((0.38, 0.03, 0.30), V(0, 0.86, 0.32), rx(38), "frame", 0.012)
    st.rod(V(0, -0.62, 0.345), V(0, -0.62, 0.03), 0.026, "frame"); st.box((0.5, 0.07, 0.05), V(0, -0.62, 0.025), None, "frame"); st.rod(V(0, 1.0, 0.345), V(0, 1.25, 0.03), 0.026, "frame"); st.box((0.5, 0.07, 0.05), V(0, 1.25, 0.025), None, "frame")
    st.fit(fan + V(0, 0.27, 0), V(0, -0.65, 0.02))


@ex("farmer_carry_db", (62, 8), CYCLE(1.3))
def _(st):
    stance, front, rear = 0.60, 0.26, -0.32
    speed = (front - rear) / stance
    def step(ph, x, g):
        ph %= 1.0
        if ph < stance:
            y = lerp(front, rear, ph / stance); z = 0.0
            t = keys(ph, (0.0, -16), (0.10, 0), (0.36, 0), (stance, 34))
        else:
            q = (ph - stance) / (1 - stance)
            y = lerp(rear, front, float(sstep(q, 0, 1))); z = 0.055 * math.sin(math.pi * q)
            t = keys(ph, (stance, 34), (0.78, 12), (1.0, -16))
        f = on_ball(x, y + 0.12, t, 4 * g, z) if t >= 0 else on_heel(x, y - 0.045, -t, 4 * g, z)
        return dict(f, pole=V(0.03 * g, 1, 0))
    def pose(u):
        w = 2 * math.pi * u
        p = dict(pelvis=V(0.012 * math.cos(w - 1.9), -0.01, 0.888 + 0.012 * math.cos(2 * w - 0.4 - math.pi * 0.6)), pitch=3, yaw=4 * math.cos(w), twist=-6 * math.cos(w), neck=-3)
        p["legR"] = step(u, 0.085, 1); p["legL"] = step(u + 0.5, -0.085, -1)
        s = 3 * math.cos(w)
        p["armR"] = dict(upper=pol(-s, x=0.16), fore=pol(8 - s, x=0.12), pole=V(0.4, -1, 0), grip=Y); p["armL"] = dict(upper=pol(s, x=-0.16), fore=pol(8 + s, x=-0.12), pole=V(-0.4, -1, 0), grip=Y)
        return p
    st.pose = pose
    st.dumbbells(r=0.085, half=0.12)
    gap = speed / 2
    for k in range(-2, 4):
        st.box((0.55, 0.03, 0.006), lambda J, u, k=k: V(0, k * gap - speed * (u % 0.5), 0.003), None, "frame", 0.002)
