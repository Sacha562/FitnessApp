"""Pull-ups, pulldowns, one-arm work, rows, rear shoulders and shrugs."""
from moves import *
from push import raise_arm, two_towers, upright_seat, pec_arms

BAR = 2.25
FREE_L = B.mirror_limb(RELAX)


# ------------------------------------------------------------------------------------------------ two-arm pull-ups

def bar_frame(st, neutral=None):
    if neutral is None:
        st.pullup_bar(BAR, 0.72)
    else:
        st.pullup_bar(BAR + 0.03, 0.72, 0.22)
        for s in (-1, 1):
            st.rod(V(neutral * s, 0.22, BAR + 0.03), V(neutral * s, 0.17, BAR), 0.016, "steel")
            st.rod(V(neutral * s, 0.18, BAR), V(neutral * s, -0.10, BAR), 0.017, "steel")


GRIPS = dict(over=(0.29, dict(grip="over", pole=V(1, 0.45, -0.7))), under=(0.19, dict(grip="under", pole=V(0.3, 1, -0.6))),
             neutral=(0.22, dict(grip=V(0, -1, 0), pole=V(0.45, 1, -0.6))))


def pull(u, kind, top=0.565, **k):
    gx, a = GRIPS[kind]
    p = hang(gx, top, u, **k)
    p["arms"] = dict(a, to=V(gx, 0, BAR))
    p["scap"] = (0, 0, lerp(0.0, -0.03, float(sstep(u, 0, 0.4))))
    return p


def pullup(st, kind, belt=False, **k):
    bar_frame(st, GRIPS[kind][0] if kind == "neutral" else None)
    st.pose = lambda u: pull(u, kind, **k)
    if belt:
        st.dip_belt(1)


@ex("pullup_bw", (150, 2))
def _(st):
    pullup(st, "over")


@ex("chinup_bw", (62, 2))
def _(st):
    pullup(st, "under")


@ex("neutral_grip_pullup_bw", (132, 2))
def _(st):
    pullup(st, "neutral")


@ex("pullup_weighted", (38, 2))
def _(st):
    pullup(st, "over", True)


@ex("chinup_weighted", (54, 2))
def _(st):
    pullup(st, "under", True)


@ex("neutral_grip_pullup_weighted", (48, 2))
def _(st):
    pullup(st, "neutral", True)


KNEEL = dict(thigh=pol(10, x=0.03), shank=pol(-84, x=0.0), pole=Y, foot=dict(plantar=20))


def knee_pad(st, top=0.52):
    """The assisting platform under the knees; it slides on a column in front of the person."""
    c = lambda J, u: V(0, (J["KR"][1] + J["AR"][1]) / 2 + 0.02, J["KR"][2] - 0.095)
    st.box((0.46, 0.42, 0.07), c, None, "pad", 0.03)
    st.rod(lambda J, u: c(J, u) - Z * 0.03, lambda J, u: V(0, 0.50, c(J, u)[2] - 0.03), 0.026, "steel")
    st.box((0.24, 0.08, 0.14), lambda J, u: V(0, 0.50, c(J, u)[2] - 0.03), None, "iron")
    for s in (-1, 1):
        st.rod(V(0.08 * s, 0.50, 0.02), V(0.08 * s, 0.50, BAR + 0.03), 0.018, "frame")
    st.weight_stack(0, 0.70, lift=lambda J, u: max(0.0, 1.05 - c(J, u)[2]) * 0.55 + 0.05)


def assisted(st, kind):
    pullup(st, kind, legs=KNEEL)
    knee_pad(st)


@ex("assisted_pullup_machine", (146, 4))
def _(st):
    assisted(st, "over")


@ex("assisted_chinup_machine", (122, 4))
def _(st):
    assisted(st, "under")


@ex("assisted_neutral_pullup_machine", (130, 4))
def _(st):
    assisted(st, "neutral")


def box_legs(k, z, y=0.16):
    """Feet on a box of height z; k raises the heels."""
    return dict(on_ball(0.10, y + 0.06, 45 * k, 6, z), pole=V(0.2, 1, 0.2))


def blend_legs(a, b, t, P):
    """From a free leg (directions) to a foot on a surface."""
    A = V(P) + V(B.HIP_X, 0, 0) + norm(a["thigh"]) * B.THIGH + norm(a["shank"]) * B.SHANK
    d = lerp(norm(V(0, 0.55, -1)), V(b["foot"]["toe"]), t)
    return dict(to=lerp(A, V(b["to"]), t), pole=V(0.1, 1, 0.1), foot=dict(toe=d, up=perp(Z, d)))


TUCKED = dict(thigh=pol(12, x=0.02), shank=pol(-62, x=-0.03), foot=dict(plantar=28))
LOOSE = dict(thigh=pol(6, x=0.02), shank=pol(-26, x=-0.05), foot=dict(plantar=28))
STEP = [(0.45, 1, 1), (3.4, 1, 0, "lin"), (0.35, 0, 0), (0.55, 0, -1), (0.95, -1, -2), (0.45, -2, -3)]


def step_story(u):
    """height 1 = top; feet = on the box (0..1); up = legs doing the work."""
    h = u if u >= 0 else keys(u, (-3, 1.0), (-2, 1.0), (-1, 0.0), (0, 0.0))
    f = 0.0 if u >= 0 else keys(u, (-3, 0.0), (-2, 1.0), (-1, 1.0), (0, 0.0))
    return h, f


def step_box(st, z, y=0.16):
    st.box((0.52, 0.36, z), V(0, y + 0.12, z / 2), None, "frame", 0.02)


@ex("weighted_negative_pullup", (42, 6), STEP)
def _(st):
    bar_frame(st); z = 0.73; step_box(st, z, 0.14)
    def pose(u):
        h, f = step_story(u)
        p = pull(h, "over")
        if f > 0:
            p["legs"] = blend_legs(LOOSE, box_legs(h * 0.9, z, 0.14), f, p["pelvis"])
        return p
    st.pose = pose
    st.dip_belt(1)


@ex("scap_pull_bar", (158, 4), [(0.4, 0, 0), (0.8, 0, 1), (0.6, 1, 1), (0.8, 1, 0)])
def _(st):
    bar_frame(st)
    st.pose = lambda u: hang_active(u)
    st.close = CLOSE_BACK


CLOSE_BACK = ("SR", "SL", "GR", "GL", lambda J, u: J["head"], lambda J, u: J["L"])


def hang_active(u, breathe=0.0, gx=0.26, legs=None):
    """Straight arms: from a relaxed hang (0) to shoulder blades pulled down (1)."""
    p = hang(gx, 0.565, 0, legs=legs)
    k = lerp(0.012, -0.075, u)
    p.update(scap=(0, 0, k), pitch=lerp(0, -7, u), neck=-4 * u, arms=dict(to=V(gx, 0, BAR), grip="over", pole=V(1, 0.45, -0.7)))
    p["pelvis"] = V(0, lerp(0.012, -0.01, u), p["pelvis"][2] - k + 0.004 * breathe)
    return p


@ex("active_hang_bar", (158, 4), HOLD())
def _(st):
    bar_frame(st)
    st.pose = lambda u: hang_active(min(u, 1), breath(u))


@ex("two_arm_dead_hang", (150, 4), HOLD())
def _(st):
    bar_frame(st); step_box(st, 0.16, -0.10)
    def pose(u):
        k = min(u, 1)
        p = hang_active(0, breath(u), 0.24)
        p["pelvis"] = p["pelvis"] + Z * 0.004
        on = dict(on_ball(0.10, 0.02, 12, 6, 0.16), pole=V(0.1, 1, 0))
        p["legs"] = blend_legs(TUCKED, on, 1 - k, p["pelvis"]) if k < 1 else TUCKED
        return p
    st.pose = pose


@ex("typewriter_pullup", (152, 2), [(0.4, 0, 0), (1.0, 0, 1), (0.85, 1, 2), (1.5, 2, 3), (0.85, 3, 4), (1.0, 4, 5)])
def _(st):
    st.pullup_bar(BAR, 0.86)
    gx = 0.43
    def pose(u):
        h = keys(u, (0, 0.0), (1, 1.0), (4, 1.0), (5, 0.0)); x = keys(u, (1, 0.0), (2, 0.24), (3, -0.24), (4, 0.0))
        p = hang(gx, 0.575, h)
        p["pelvis"] = p["pelvis"] + V(x, 0, 0)
        p["roll"] = x * 14
        a = dict(to=V(gx, 0, BAR), grip="over", pole=V(0.7, 0.45, -1))
        p["arms"] = a
        return p
    st.pose = pose


# ------------------------------------------------------------------------------------------------ one-arm work (right hand at x = 0)

def one_arm(st, d, scap=0.0, roll=None, neutral=False, legs=None, left=None, left_t=1.0, yaw=None, pitch=None):
    """Hanging from the right hand with the shoulder at distance d below it. left = where the other hand holds on."""
    t = float(np.clip((0.60 - d) / 0.46, 0, 1))
    y = keys(d, (0.13, 0.11), (0.30, 0.16), (0.44, 0.13), (0.53, 0.085), (0.61, 0.015))
    S = V(-0.02 * t, -y, BAR - math.sqrt(max(d * d - y * y - (0.02 * t) ** 2, 0.0)))
    p = dict(pelvis=V(-0.17, 0, 1.2), roll=lerp(-7, -5, t) if roll is None else roll, yaw=lerp(4, 14, t) if yaw is None else yaw,
             pitch=lerp(0, -9, t) if pitch is None else pitch, scap=(0, 0, 0), scapR=(0, 0, scap), neck=-6 * t)
    p["armR"] = dict(to=V(0, 0, BAR), grip=V(0, -1, 0) if neutral else "under", pole=V(0.35, 1, -0.6))
    p["armL"] = FREE_L
    p["legs"] = legs or LOOSE
    st.points = st.points or [V(0, 0, BAR + 0.05), V(0, 0, 0.05)]
    log = len(st.body.log)
    for _ in range(3):
        J = st.body.solve(p)
        p["pelvis"] = p["pelvis"] + S - J["SR"]
    del st.body.log[log:]
    rest = p["pelvis"] + J["Rp"] @ V(-0.265, 0.06, -0.085)
    if left is not None:
        q = lerp(rest, V(left), left_t)
        p["armL"] = dict(to=q, pole=lerp(V(-0.5, -1, -0.2), V(-0.45, 0.8, -0.6), left_t), grip=lerp(V(0, 1, 0.1), V(-1, 0, 0), left_t))
    else:
        p["armL"] = dict(to=rest, pole=V(-0.5, -1, -0.2), grip=V(0, 1, 0.1))
    return p


def oa_frame(st, neutral=False):
    if not neutral:
        for s in (-1, 1):
            st.rod(V(-0.12 + 0.72 * s, 0, 0), V(-0.12 + 0.72 * s, 0, BAR + 0.06), 0.028, "frame"); st.box((0.07, 0.7, 0.05), V(-0.12 + 0.72 * s, 0, 0.025), None, "frame")
        st.rod(V(-0.84, 0, BAR), V(0.60, 0, BAR), 0.016, "steel")
        return
    top = BAR + 0.17
    for s in (-1, 1):
        st.rod(V(-0.12 + 0.72 * s, 0, 0), V(-0.12 + 0.72 * s, 0, top + 0.06), 0.028, "frame"); st.box((0.07, 0.7, 0.05), V(-0.12 + 0.72 * s, 0, 0.025), None, "frame")
    st.rod(V(-0.84, 0, top), V(0.60, 0, top), 0.016, "steel")
    st.rod(V(0, -0.07, BAR), V(0, 0.07, BAR), 0.017, "grip")
    for s in (-1, 1):
        st.rod(V(0, 0.066 * s, BAR), V(0, 0, top), 0.006, "cable")


DEAD, TOP, LEFT = 0.607, 0.145, V(-0.33, 0, BAR)


def reach(u):
    return lerp(DEAD, TOP, u)


@ex("oap_attempt", (128, 2), [(0.45, 0, 0), (1.5, 0, 1), (0.35, 1, 1), (1.5, 1, 0)])
def _(st):
    oa_frame(st)
    st.pose = lambda u: one_arm(st, reach(u), scap=lerp(0, -0.03, float(sstep(u, 0, 0.25))))


@ex("oap_finger_assisted", (140, 2), [(0.45, 0, 0), (1.5, 0, 1), (0.35, 1, 1), (1.5, 1, 0)])
def _(st):
    oa_frame(st)
    H = V(-0.42, 0.0, 1.86)
    st.pose = lambda u: one_arm(st, reach(u), scap=lerp(0, -0.03, float(sstep(u, 0, 0.25))), left=H)
    for s in (-1, 1):
        st.box((0.075, 0.012, 0.60), V(-0.42, 0.018 * s, BAR - 0.29), None, "band", 0.005)
    st.box((0.075, 0.052, 0.02), V(-0.42, 0, BAR + 0.018), None, "band", 0.008)


@ex("oap_assisted_machine", (128, 4), [(0.45, 0, 0), (1.4, 0, 1), (0.35, 1, 1), (1.4, 1, 0)])
def _(st):
    oa_frame(st)
    st.pose = lambda u: one_arm(st, reach(u), scap=lerp(0, -0.03, float(sstep(u, 0, 0.25))), legs=KNEEL, roll=-4, yaw=0)
    one_pad(st)


def one_pad(st):
    x = -0.17
    c = lambda J, u: V(x, (J["KR"][1] + J["AR"][1]) / 2 + 0.02, min(J["KR"][2], J["KL"][2]) - 0.085)
    st.box((0.46, 0.42, 0.07), c, None, "pad", 0.03)
    st.rod(lambda J, u: c(J, u) - Z * 0.03, lambda J, u: V(x, 0.50, c(J, u)[2] - 0.03), 0.026, "steel")
    st.box((0.24, 0.08, 0.14), lambda J, u: V(x, 0.50, c(J, u)[2] - 0.03), None, "iron")
    for s in (-1, 1):
        st.rod(V(x + 0.08 * s, 0.50, 0.02), V(x + 0.08 * s, 0.50, BAR + 0.03), 0.018, "frame")
    st.weight_stack(x, 0.70, lift=lambda J, u: max(0.0, 1.05 - c(J, u)[2]) * 0.55 + 0.05)


@ex("oa_negative", (124, 4), [(0.45, 1, 1), (4.0, 1, 0, "lin"), (0.35, 0, 0), (0.6, 0, -1), (0.95, -1, -2), (0.5, -2, -3)])
def _(st):
    oa_frame(st); z = 0.775
    st.box((0.52, 0.36, z), V(-0.15, 0.28, z / 2), None, "frame", 0.02)
    def pose(u):
        h, f = step_story(u)
        p = one_arm(st, reach(h), scap=lerp(0, -0.03, float(sstep(h, 0, 0.25))), left=LEFT, left_t=f, roll=-6 * (1 - f))
        if f > 0:
            b = box_legs(h * 0.9, z)
            for s, x in (("R", -0.05), ("L", -0.25)):
                q = dict(b, to=V(x, b["to"][1], b["to"][2]))
                a = dict(LOOSE) if s == "R" else B.mirror_limb(LOOSE)
                l = blend_legs(a, q, f, p["pelvis"] - V(0 if s == "R" else 2 * B.HIP_X, 0, 0))
                p["leg" + s] = l
        return p
    st.pose = pose


@ex("oa_scap_pull", (150, 4), [(0.4, 0, 0), (0.85, 0, 1), (0.6, 1, 1), (0.85, 1, 0)])
def _(st):
    oa_frame(st, True)
    st.pose = lambda u: oa_straight(st, u)
    st.close = ("SR", "SL", "GR", lambda J, u: J["head"], lambda J, u: J["L"])


def oa_straight(st, u, neutral=True, breathe=0.0, tilt=None, **k):
    s = lerp(0.012, -0.070, u)
    p = one_arm(st, DEAD - 0.001, scap=s, neutral=neutral, roll=lerp(-10, -5, u) if tilt is None else tilt, pitch=lerp(0, -5, u), **k)
    p["pelvis"] = p["pelvis"] + Z * 0.004 * breathe
    return p


@ex("oa_straight_arm_hold", (150, 4), HOLD())
def _(st):
    oa_frame(st, True)
    st.pose = lambda u: oa_straight(st, min(u, 1), breathe=breath(u))


def to_one_hand(st, neutral):
    oa_frame(st, neutral); z = 0.16
    st.box((0.52, 0.36, z), V(-0.15, 0.02, z / 2), None, "frame", 0.02)
    left = V(-0.035, 0.0, BAR - 0.11) if neutral else V(-0.30, 0, BAR)
    def pose(u):
        k = min(u, 1)
        free = float(sstep(k, 0.25, 1.0))
        p = oa_straight(st, 0, neutral, breath(u), left=left, left_t=1 - free, tilt=lerp(0, -10, free), legs=TUCKED)
        if k < 1:
            for s, x in (("R", -0.05), ("L", -0.25)):
                b = dict(on_ball(x, 0.05, 14, 4, z), pole=Y)
                a = dict(TUCKED) if s == "R" else B.mirror_limb(TUCKED)
                p["leg" + s] = blend_legs(a, b, 1 - float(sstep(k, 0, 0.7)), p["pelvis"] - V(0 if s == "R" else 2 * B.HIP_X, 0, 0))
        return p
    st.pose = pose


@ex("oa_dead_hang", (146, 4), HOLD(1.3))
def _(st):
    to_one_hand(st, True)


@ex("one_arm_dead_hang_bar", (140, 4), HOLD(1.3))
def _(st):
    to_one_hand(st, False)


ANGLES = [(0.9, 1, 1), (0.9, 1, 2), (0.9, 2, 2), (0.8, 2, 3), (0.9, 3, 3), (0.5, 3, 4), (1.0, 4, 5), (0.5, 5, 6)]


@ex("oa_hold_angle", (124, 2), ANGLES)
def _(st):
    oa_frame(st)
    def pose(u):
        d = keys(u, (1, TOP), (2, 0.438), (3, 0.536), (4, 0.536), (5, TOP), (6, TOP))
        return one_arm(st, d, scap=-0.03, left=LEFT, left_t=keys(u, (3, 0.0), (4, 1.0), (5, 1.0), (6, 0.0)))
    st.pose = pose


def one_hand_hold(st, d, machine):
    oa_frame(st)
    k = dict(legs=KNEEL, roll=-4, yaw=0) if machine else {}
    def pose(u):
        p = one_arm(st, d, scap=-0.03, left=LEFT, left_t=1 - min(u, 1), **k)
        p["pelvis"] = p["pelvis"] + Z * 0.004 * breath(u)
        return p
    st.pose = pose
    if machine:
        one_pad(st)


@ex("oa_top_hold", (124, 2), HOLD(0.9))
def _(st):
    one_hand_hold(st, TOP, False)


@ex("oa_top_hold_machine", (124, 4), HOLD(0.9))
def _(st):
    one_hand_hold(st, TOP, True)


@ex("oa_hold90_machine", (124, 4), HOLD(0.9))
def _(st):
    one_hand_hold(st, 0.438, True)


# ------------------------------------------------------------------------------------------------ pulldowns

def high_pulley(st, y, z=2.12, back=0.78):
    for s in (-1, 1):
        st.rod(V(0.11 * s, back, 0), V(0.11 * s, back, z + 0.08), 0.022, "frame")
    st.box((0.34, 0.5, 0.05), V(0, back, 0.025), None, "frame")
    for i in range(7):
        st.box((0.16, 0.07, 0.045), V(0, back, 0.09 + i * 0.052), None, "iron", 0.006)
    st.rod(V(0, back + 0.02, z + 0.08), V(0, y - 0.05, z + 0.08), 0.026, "frame"); st.box((0.27, 0.07, 0.06), V(0, back, z + 0.08), None, "frame")
    st.disc(V(0, y, z), X, 0.05, 0.026, "rim"); st.box((0.05, 0.05, 0.10), V(0, y, z + 0.04), None, "iron")
    st.fit(V(0, y, z + 0.06))
    return V(0, y + 0.045, z - 0.02)


def pulldown_seat(st, h=0.48):
    p = sit(h, 0, 0, 0.17, 0.40)
    st.box((0.38, 0.40, 0.08), V(0, 0.06, h - 0.04), None, "pad", 0.035); st.rod(V(0, 0.06, 0.02), V(0, 0.06, h - 0.08), 0.03, "frame")
    st.box((0.08, 1.0, 0.05), V(0, 0.35, 0.025), None, "frame")
    st.rod(V(-0.27, 0.29, h + 0.245), V(0.27, 0.29, h + 0.245), 0.055, "pad"); st.rod(V(0, 0.55, 0.03), V(0, 0.55, h + 0.245), 0.022, "frame"); st.rod(V(0, 0.55, h + 0.245), V(0, 0.29, h + 0.245), 0.018, "frame")
    return p


def pulldown(st, gx, arms, bottom, half, bent=False, top_y=0.10, lean=(-4, -17)):
    p0 = pulldown_seat(st); pl = high_pulley(st, 0.13)
    S = trunk(dict(p0, pitch=lean[0]), V(0, -0.012, 0.535))
    top = V(0, top_y, S[2] + math.sqrt((ARM - 0.006) ** 2 - (gx - 0.162) ** 2 - (top_y - S[1]) ** 2))
    B1 = trunk(dict(p0, pitch=lean[1]), V(0, bottom[0], bottom[1]))
    at = lambda u: lerp(top, B1, u)
    st.pose = lambda u: dict(p0, pitch=lerp(*lean, float(sstep(u, 0, 0.8))), neck=-5 * u, scap=(0, 0, -0.03 * float(sstep(u, 0, 0.5))), arms=dict(arms, to=at(u) + X * gx))
    if bent:
        o = lambda x, z: (lambda J, u: mid(J, u) + V(x, 0, z))
        st.path([o(-half, -0.07), o(-half + 0.14, 0), o(half - 0.14, 0), o(half, -0.07)], 0.014, "steel")
        for s in (-1, 1):
            st.rod(o(s * half, -0.07), o(s * (half - 0.14), 0), 0.017, "grip")
    elif half:
        straight_bar(st, half)
    st.cable(pl, lambda J, u: mid(J, u) + Z * 0.02)
    return p0


@ex("lat_pulldown_wide", (148, 10))
def _(st):
    pulldown(st, 0.43, dict(grip="over", pole=V(0.8, 0.1, -1)), (0.135, 0.46), 0.56, True)


@ex("lat_pulldown_supinated", (130, 10))
def _(st):
    pulldown(st, 0.19, dict(grip="under", pole=V(0.3, 0.6, -1)), (0.16, 0.44), 0.42)


@ex("lat_pulldown_neutral", (134, 10))
def _(st):
    pulldown(st, 0.10, dict(grip=V(0, -1, 0.0), pole=V(0.5, 0.6, -1)), (0.17, 0.43), 0)
    v_handle(st, lambda J, u: Y, Z * 0.14)


def v_handle(st, along, apex):
    """Two parallel grips joined towards the cable."""
    top = lambda J, u: mid(J, u) + (apex(J, u) if callable(apex) else apex)
    for s in "RL":
        a = lambda J, u, s=s: J["G" + s] - along(J, u) * 0.06
        b = lambda J, u, s=s: J["G" + s] + along(J, u) * 0.06
        st.rod(a, b, 0.015, "grip"); st.rod(a, top, 0.009, "steel"); st.rod(b, top, 0.009, "steel")
    return top


@ex("single_arm_pulldown_cable", (128, 10))
def _(st):
    p0 = pulldown_seat(st); pl = high_pulley(st, 0.16)
    def pose(u):
        k = float(sstep(u, 0, 0.8))
        p = dict(p0, pitch=lerp(2, -8, k), roll=lerp(-5, 3, k), yaw=lerp(6, -4, k), neck=-3, scapR=(0, 0, lerp(0.0, -0.035, k)))
        p["armR"] = dict(to=lerp(V(0.10, 0.12, 1.70), V(0.27, 0.10, 1.03), u), pole=V(0.4, 0.5, -1), grip=lerp(V(-1, -0.6, 0), V(0.1, -1, 0), u))
        p["armL"] = dict(to=V(-0.17, 0.33, 0.80), pole=V(-1, -0.6, 0), grip=V(0.3, 1, 0))
        return p
    st.pose = pose
    d_handle(st, "R", pl)


@ex("straight_arm_pulldown", (118, 8))
def _(st):
    pl = st.tower(0, 1.14, 2.15, None, V(0, -1, 0))
    def pose(u):
        a = lerp(122, 20, u); lean = lerp(24, 14, u)
        p = stand(0.12, 8); p["pelvis"] = p["pelvis"] + V(0, -0.05, -0.015)
        d = pol(a, x=-0.02)
        return dict(p, pitch=lean, neck=-lean * 0.5, scap=(0, 0, lerp(0.0, -0.025, u)), arms=dict(upper=d, fore=norm(pol(a + 11, x=0.0)), pole=V(0.4, -1, 0), grip="over"))
    st.pose = pose
    straight_bar(st, 0.32); st.cable(pl, mid); st.fit(pl)


# ------------------------------------------------------------------------------------------------ rows

RETRACT = lambda u, k=1.0: (-0.012 * u * k, lerp(0.022, -0.030, u) * k, 0)


@ex("barbell_row_pronated", (128, 16))
def _(st):
    p0 = hinge(0.13, 0.55, 14, gx=0.27, w=0.13)
    B0 = V(0, 0.13, 0.565); B1 = trunk(p0, V(0, 0.155, 0.20))
    at = lambda J, u: lerp(B0, B1, u)
    st.pose = lambda u: dict(p0, scap=RETRACT(u), arms=dict(to=at(None, u) + X * 0.27, pole=V(0.55, -0.6, 1), grip="over"))
    st.barbell(at, plates=1)


@ex("tbar_row", (124, 16))
def _(st):
    p0 = hinge(0.16, 0.56, 16, gx=0.07, w=0.21, out=14)
    piv = V(0, -1.35, 0.05)
    H0 = V(0, 0.16, 0.60); H1 = trunk(p0, V(0, 0.165, 0.24))
    r = np.linalg.norm(H0 - piv)
    at = lambda u: piv + norm(lerp(H0, H1, u) - piv) * r
    st.pose = lambda u: dict(p0, scap=RETRACT(u), arms=dict(to=at(u) + X * 0.065, pole=V(0.45, -0.7, 1), grip=Y))
    n = lambda J, u: norm(at(u) - piv)
    c = lambda k, dz=0.055: (lambda J, u: at(u) + n(J, u) * k + Z * dz * 0 - Z * 0.055)
    st.rod(piv, c(0.55), 0.016, "steel"); st.rod(c(0.17), c(0.56), 0.025, "steel")
    for k, rr in ((0.24, 0.19), (0.29, 0.19)):
        st.disc(c(k), n, rr, 0.044, "plate"); st.disc(c(k), n, 0.055, 0.05, "rim")
    for s in "RL":
        st.rod(lambda J, u, s=s: J["G" + s] - Y * 0.06, lambda J, u, s=s: J["G" + s] + Y * 0.06, 0.015, "grip")
        for d in (-0.06, 0.06):
            st.rod(lambda J, u, s=s, d=d: J["G" + s] + Y * d, c(0.0), 0.008, "steel")
    st.box((0.34, 0.34, 0.03), V(0, -1.35, 0.015), None, "iron"); st.ball(piv, 0.04, "frame")
    st.fit(piv, lambda J, u: c(0.5)(J, u))


@ex("db_row_single_arm", (122, 20))
def _(st):
    h = 0.46
    st.bench((-0.13, 0.22), length=1.20, h=h)
    P = V(-0.02, -0.12, h + 0.045 + B.THIGH - 0.02)
    def pose(u):
        p = dict(pelvis=P, pitch=76, neck=-14, twist=lerp(3, -5, u) * -1, scapR=(0, lerp(0.035, -0.03, u), 0), scapL=(0, 0.01, -0.02))
        p["legL"] = dict(thigh=V(-0.10, 0.18, -1), shank=V(0.0, -1, 0.02), pole=Y, foot=dict(plantar=35))
        p["legR"] = dict(foot(0.22, -0.16, 14), pole=V(0.4, 1, 0))
        S = trunk(p, V(0.182, -0.03, 0.485))
        p["armR"] = dict(to=lerp(V(0.19, S[1] + 0.05, S[2] - 0.60), trunk(p, V(0.24, 0.05, 0.20)), u), pole=V(0.25, -0.5, 1), grip=Y)
        p["armL"] = dict(to=V(-0.17, S[1] + 0.02, h + 0.035), hd=V(0, 1, -0.05), pole=V(-1, -0.6, 0), grip=V(1, 0, 0), open=True)
        return p
    st.pose = pose
    st.dumbbell("R", r=0.075, half=0.10)


@ex("inverted_row_smith", (112, 10))
def _(st):
    z = 1.02
    f = dict(on_heel(0.09, 0.0, 62, 4), pole=V(0, 0.2, 1))
    A = f["to"]
    y1 = float(trunk(line(A, z - 0.17, -1), V(0, 0, 0.40))[1])
    def pose(u):
        p = line(A, lerp(z - 0.565, z - 0.155, u), -1)
        return dict(p, legs=f, neck=8, scap=RETRACT(u), arms=dict(to=V(0.30, y1, z), pole=V(0.7, 0.35, -1), grip="over"))
    st.pose = pose
    st.smith(y1, height=1.9); st.rod(V(-0.8, y1, z), V(0.8, y1, z), 0.015, "steel")
    for s in (-1, 1):
        st.box((0.05, 0.07, 0.10), V(0.62 * s, y1, z), None, "iron")


def chest_pad(st, p, z=0.36, size=(0.30, 0.07, 0.34)):
    R = rx(-p["pitch"])
    c = trunk(p, V(0, 0.175, z))
    st.box(size, c, R, "pad", 0.03)
    return c


@ex("machine_row", (128, 12))
def _(st):
    p0 = sit(0.50, 0, 4, 0.20, 0.42)
    st.box((0.38, 0.40, 0.08), V(0, 0.04, 0.46), None, "pad", 0.035); st.rod(V(0, 0.04, 0.02), V(0, 0.04, 0.42), 0.03, "frame"); st.box((0.08, 1.3, 0.05), V(0, 0.40, 0.025), None, "frame")
    c = chest_pad(st, p0)
    st.rod(c + Y * 0.03, V(0, 0.85, c[2]), 0.022, "frame"); st.rod(V(0, 0.85, 0.03), V(0, 0.85, 1.45), 0.03, "frame")
    st.pose = lambda u: dict(p0, scap=RETRACT(u, 1.2), arms=dict(on="chest", to=lerp(V(0.21, 0.63, 0.38), V(0.27, 0.13, 0.27), u), pole=V(0.5, -1, -0.45), grip=V(0, 0.1, 1)))
    for s, g in (("R", 1), ("L", -1)):
        piv = V(0.30 * g, 0.85, 1.42)
        st.rod(lambda J, u, s=s: J["G" + s] - Z * 0.07, lambda J, u, s=s: J["G" + s] + Z * 0.07, 0.017, "grip")
        e = lambda J, u, s=s, g=g: J["G" + s] + V(0.0, 0.0, 0.07)
        st.rod(e, piv, 0.018, "steel"); st.disc(piv, X, 0.05, 0.05, "rim")
    st.rod(V(-0.30, 0.85, 1.42), V(0.30, 0.85, 1.42), 0.024, "frame")
    st.weight_stack(0, 1.05, lift=lambda J, u: 0.30 * u)


@ex("chest_supported_row_pronated", (126, 18))
def _(st):
    # Prone on a pad that leans 42 degrees, the feet on a footplate.
    P = V(0, 0, 0.92)
    p0 = dict(pelvis=P, pitch=50, neck=-16)
    legs = dict(on_ball(0.13, -0.40, 40, 6, 0.10), pole=V(0.1, 1, 0.1))
    n = rx(-50) @ Y; t = rx(-50) @ Z
    st.box((0.28, 0.07, 0.62), P + t * 0.24 + n * 0.17, rx(-50), "pad", 0.03)
    st.rod(P + t * 0.24 + n * 0.20, V(0, 0.30, 0.03), 0.03, "frame"); st.box((0.08, 1.5, 0.05), V(0, 0.12, 0.025), None, "frame"); st.box((0.62, 0.30, 0.04), V(0, -0.38, 0.08), None, "frame")
    S = trunk(p0, V(0, 0.01, 0.485))
    H0 = V(0, S[1] + 0.06, S[2] - 0.575); H1 = trunk(p0, V(0, 0.10, 0.27))
    st.pose = lambda u: dict(p0, legs=legs, scap=RETRACT(u), arms=dict(to=lerp(H0, H1, u) + X * 0.36, pole=V(1, -0.3, 0.75), grip="over"))
    piv = V(0, 1.05, 0.30)
    e = lambda J, u, g: mid(J, u) + V(0.36 * g, 0, 0)
    for s, g in (("R", 1), ("L", -1)):
        st.rod(lambda J, u, s=s: J["G" + s] - X * 0.07, lambda J, u, s=s: J["G" + s] + X * 0.07, 0.017, "grip")
        k = lambda J, u, s=s, g=g: J["G" + s] + X * 0.075 * g
        st.rod(k, V(0.435 * g, 1.05, 0.30), 0.018, "steel"); st.disc(V(0.435 * g, 1.05, 0.30), X, 0.05, 0.05, "rim")
        q = lambda J, u, k=k, g=g: lerp(k(J, u), V(0.435 * g, 1.05, 0.30), 0.35) + X * 0.05 * g
        st.disc(q, X, 0.15, 0.045, "plate"); st.disc(q, X, 0.045, 0.055, "rim")
    st.rod(V(-0.435, 1.05, 0.30), V(0.435, 1.05, 0.30), 0.024, "frame"); st.rod(V(0, 1.05, 0.03), V(0, 1.05, 0.30), 0.03, "frame"); st.box((0.5, 0.07, 0.05), V(0, 1.05, 0.025), None, "frame"); st.box((0.08, 0.5, 0.05), V(0, 0.85, 0.025), None, "frame")
    st.fit(V(0, 1.05, 0.05))


def cable_row(st, gx, low, arms):
    P = V(0, 0, 0.47)
    st.box((0.34, 0.75, 0.08), V(0, 0.12, 0.33), None, "pad", 0.035)
    for y in (-0.18, 0.42):
        st.rod(V(0, y, 0.02), V(0, y, 0.30), 0.026, "frame")
    st.box((0.08, 1.35, 0.05), V(0, 0.45, 0.025), None, "frame")
    st.box((0.56, 0.04, 0.26), V(0, 0.905, 0.30), rx(18), "frame", 0.015)
    pl = st.tower(0, 1.22, 1.5, 0.62, V(0, -1, 0))
    st.fit(V(0, -0.2, 0.02), pl + V(0, 0.12, 0))
    leg = dict(to=V(0.13, 0.775, 0.31), pole=V(0.25, 0.2, 1), foot=dict(toe=V(0.12, 0.32, 1), up=V(0, -1, 0.32)))
    def pose(u):
        p = dict(pelvis=P, pitch=lerp(11, -5, float(sstep(u, 0, 0.8))), neck=-4, legs=leg, scap=RETRACT(u, 1.2))
        S = trunk(p, V(0, 0.02, 0.485))
        p["arms"] = dict(arms, to=lerp(V(gx, S[1] + math.sqrt(0.595 ** 2 - 0.15 ** 2 - max(gx - 0.18, 0.05) ** 2), S[2] - 0.15), trunk(p, V(gx, low[0], low[1])), u))
        return p
    st.pose = pose
    return pl


@ex("seated_cable_row_neutral", (124, 14))
def _(st):
    pl = cable_row(st, 0.065, (0.18, 0.19), dict(pole=V(0.45, -1, -0.3), grip=V(0, 0.2, 1)))
    top = v_handle(st, lambda J, u: Z, Y * 0.15)
    st.cable(top, pl)


@ex("seated_cable_row_wide_pronated", (136, 16))
def _(st):
    pl = cable_row(st, 0.40, (0.15, 0.32), dict(pole=V(1, -0.6, -0.15), grip="over"))
    straight_bar(st, 0.50); st.cable(mid, pl)


# ------------------------------------------------------------------------------------------------ rear shoulders

@ex("cable_rear_delt_fly", (162, 10))
def _(st):
    pr, pl = two_towers(st, 0.92, 1.45, 0.38, 2.0)
    def pose(u):
        a = lerp(-18, 84, u)
        up = V(sind(a), cosd(a), -0.02); fo = V(sind(a - 12), cosd(a - 12), 0.0)
        return dict(stand(0.12), pitch=2, scap=RETRACT(u, 0.7), armR=dict(upper=up, fore=fo, pole=V(1, -1, -0.4), grip=Z), armL=dict(upper=mir(up) + Z * 0.08 * (1 - u), fore=mir(fo) + Z * 0.05 * (1 - u), pole=V(-1, -1, -0.4), grip=Z))
    st.pose = pose
    for s, p in (("R", pl), ("L", pr)):
        st.ball(lambda J, u, s=s: J["G" + s], 0.026, "grip"); st.cable(p, lambda J, u, s=s: J["G" + s])


@ex("db_rear_delt_fly", (158, 26))
def _(st):
    p0 = hinge(0.25, 0.40, 5, gx=0.20, w=0.13)
    def pose(u):
        a = lerp(4, 82, u)
        up = V(sind(a), 0.10, -cosd(a)); fo = V(sind(a - 14), 0.16, -cosd(a - 14))
        return dict(p0, scap=RETRACT(u, 0.7), arms=dict(upper=up, fore=fo, pole=V(0.4, -0.4, 1), grip=Y))
    st.pose = pose
    st.dumbbells(r=0.055, half=0.075)


@ex("reverse_pec_deck", (160, 14))
def _(st):
    p0 = sit(0.50, 0, 3, 0.20, 0.42)
    st.box((0.38, 0.40, 0.08), V(0, 0.04, 0.46), None, "pad", 0.035); st.rod(V(0, 0.04, 0.02), V(0, 0.04, 0.42), 0.03, "frame"); st.box((0.08, 1.0, 0.05), V(0, 0.28, 0.025), None, "frame")
    c = chest_pad(st, p0, 0.38, (0.30, 0.07, 0.44))
    st.rod(c + Y * 0.03, V(0, 0.62, c[2]), 0.022, "frame"); st.rod(V(0, 0.62, 0.03), V(0, 0.62, 1.62), 0.03, "frame")
    def pose(u):
        a = lerp(6, 88, u)
        return dict(p0, scap=RETRACT(u, 0.7), arms=dict(on="chest", upper=V(sind(a), cosd(a), -0.08), fore=V(sind(a - 14), cosd(a - 14), -0.02), pole=V(1, -1, -0.4), grip=Z))
    st.pose = pose
    top = 1.62
    st.rod(V(0, 0.62, top), V(0, 0.0, top), 0.026, "frame"); st.rod(V(-0.2, 0, top), V(0.2, 0, top), 0.03, "frame")
    for s, g in (("R", 1), ("L", -1)):
        Q = V(0.20 * g, 0, top); st.disc(Q, Z, 0.05, 0.05, "rim")
        o = lambda J, u, s=s: V(J["G" + s][0], J["G" + s][1], top)
        st.rod(Q, o, 0.02, "steel"); st.ball(o, 0.02, "steel"); st.rod(o, lambda J, u, s=s: J["G" + s] - Z * 0.07, 0.015, "steel")
        st.rod(lambda J, u, s=s: J["G" + s] - Z * 0.065, lambda J, u, s=s: J["G" + s] + Z * 0.065, 0.019, "grip")
    st.fit(V(0, 0, top + 0.03))


@ex("face_pull_cable", (134, 8))
def _(st):
    pl = st.tower(0, 1.25, 2.0, 1.66, V(0, -1, 0))
    def pose(u):
        p = dict(stand(0.13), pitch=lerp(3, -3, u), scap=RETRACT(u, 0.8))
        p["legR"] = foot(0.12, 0.10, 8); p["legL"] = foot(-0.12, -0.12, -14)
        p["pelvis"] = p["pelvis"] - Z * 0.012
        p["arms"] = dict(on="chest", to=lerp(V(0.055, 0.585, 0.555), V(0.29, 0.10, 0.70), u), pole=lerp(V(1, -0.2, -0.5), V(1, -0.5, -0.35), u), grip=lerp(V(-0.2, 0.0, 1), V(0.0, -1, 0.35), u))
        return p
    st.pose = pose
    rope(st, pl, knot=lambda J, u: mid(J, u) + Y * lerp(0.13, 0.20, u), tail=0.05)


# ------------------------------------------------------------------------------------------------ shrugs

SHRUG = [(0.4, 0, 0), (0.8, 0, 1), (0.55, 1, 1), (0.8, 1, 0)]
CLOSE_TRAP = ("SR", "SL", "ER", "EL", lambda J, u: J["head"] + Z * 0.08, lambda J, u: J["T"])


def shrug(st, x, y):
    st.pose = lambda u: dict(stand(0.11), scap=(0, 0, lerp(-0.012, 0.070, u)), arms=dict(upper=V(x, y, -1), fore=V(x * 0.7, y + 0.06, -1), pole=V(0.4, -1, 0), grip=Y if x > 0.12 else "over"))
    st.close = CLOSE_TRAP


@ex("db_shrug", (150, 8), SHRUG)
def _(st):
    shrug(st, 0.17, 0.02); st.dumbbells(r=0.080, half=0.11)


@ex("smith_shrug", (152, 8), SHRUG)
def _(st):
    shrug(st, 0.10, 0.14)
    y = lambda J, u: mid(J, u)
    yy = float(st.body.solve(st.pose(0))["GR"][1])
    st.smith(yy); st.smith_bar(y)


@ex("cable_shrug", (146, 8), SHRUG)
def _(st):
    shrug(st, 0.06, 0.16)
    pl = st.tower(0, 0.75, 1.5, 0.22, V(0, -1, 0))
    straight_bar(st, 0.32); st.cable(pl, mid)
