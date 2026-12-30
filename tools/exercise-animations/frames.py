"""Decodes frames of finished clips back into a contact sheet, to check what the phone will show.

  blender -b --factory-startup --python frames.py -- --out sheet.png --at 0,0.3,0.6 a.mp4 b.mp4 ...
"""
import argparse
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy  # noqa: E402
from sheet import sheet  # noqa: E402

p = argparse.ArgumentParser()
p.add_argument("--out", required=True); p.add_argument("--at", default="0,0.33,0.66"); p.add_argument("--scale", type=int, default=62); p.add_argument("--cols", type=int, default=6); p.add_argument("--gap", type=int, default=4)
p.add_argument("files", nargs="+")
a = p.parse_args(sys.argv[sys.argv.index("--") + 1:])
sc = bpy.context.scene
r = sc.render
r.resolution_x, r.resolution_y, r.resolution_percentage = 640, 480, a.scale
r.image_settings.file_format = "PNG"
sc.view_settings.view_transform = "Standard"
tmp = tempfile.mkdtemp()
out = []
for f in a.files:
    se = sc.sequence_editor_create()
    s = se.strips.new_movie(name="m", filepath=os.path.abspath(f), channel=1, frame_start=1)
    n = s.frame_final_duration
    print("CLIP", os.path.basename(f), n, "frames", s.elements[0].orig_width, "x", s.elements[0].orig_height)
    for k, t in enumerate(a.at.split(",")):
        sc.frame_set(1 + min(n - 1, int(float(t) * n)))
        r.filepath = os.path.join(tmp, f"{os.path.basename(f)}_{k}.png")
        bpy.ops.render.render(write_still=True)
        out.append(r.filepath)
    sc.sequence_editor_clear()
sheet(out, a.cols, a.out, a.gap)
print("SHEET", a.out)
