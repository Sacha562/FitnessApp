"""Stills of the figure alone from several sides, to judge its shape.

  blender -b --factory-startup --python figure.py -- --out <dir> [--lit chest_sternal,lats] [--close | --trunk]
"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import kit  # noqa: E402
import moves  # noqa: E402
from sheet import sheet  # noqa: E402
from vec import V  # noqa: E402

p = argparse.ArgumentParser()
p.add_argument("--out", required=True); p.add_argument("--lit", default=""); p.add_argument("--close", action="store_true"); p.add_argument("--trunk", action="store_true")
a = p.parse_args(sys.argv[sys.argv.index("--") + 1:])
os.makedirs(a.out, exist_ok=True)
st = kit.Stage(os.path.join(a.out, "body.npz"))
shots = []
st.reset()
arms = dict(upper=V(0.22, 0.02, -1), fore=V(0.12, 0.14, -1), pole=V(0.4, -1, 0), grip="neutral")
st.pose = lambda u: dict(moves.stand(0.11), arms=arms)
if a.close:
    st.only = ["SR", "SL"] + [lambda J, u, d=d: J["head"] + J["Rh"] @ V(*d) for d in ((0, 0, 0.11), (0, 0.1, 0), (0, -0.1, 0))]
if a.trunk:
    st.only = ["SR", "SL", "KR", "KL"]
for k, az in enumerate((0, 40, 90, 145, 180)):
    st.view = (az, 6)
    st.setup({m: 1.0 for m in a.lit.split(",") if m})
    f = os.path.join(a.out, f"fig_{'c' if a.close else 'f'}{k}.png")
    st.draw(0, f); shots.append(f)
sheet(shots, 5 if not (a.close or a.trunk) else 3, os.path.join(a.out, "figure_close.png" if a.close or a.trunk else "figure.png"))
print("SHEET", a.out)
