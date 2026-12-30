"""Renders exercise clips in Blender 5.2 (EEVEE).

  blender -b --factory-startup --python clip.py -- --out <dir> [--only a,b | --group lower | --part 1/4] --mode preview|final

preview: three stills per exercise joined into labelled sheets. final: every distinct frame once, then one H.264 MP4 per
exercise. The muscle colours come from the catalog's stimulus coefficients. Problems (a hand that cannot reach its bar, a
foot under the floor) are printed as CHECK lines.
"""
import argparse
import glob
import json
import os
import shutil
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bpy  # noqa: E402
import kit  # noqa: E402
from vec import *  # noqa: E402
from sheet import sheet  # noqa: E402
import moves  # noqa: E402

GROUPS = ["lower", "push", "pull", "arms", "core"]
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
CRF = 27


def catalog():
    f = sorted(glob.glob(os.path.join(ROOT, "algo/src/main/resources/fitness/catalog/catalog-*.json")))[-1]
    return {e["slug"]: e for e in json.load(open(f, encoding="utf-8"))["exercises"]}


def shade(e):
    """The same steps as the app's muscle map (shadeAlpha)."""
    a = lambda c: 1.0 if c >= 1 else 0.75 if c >= 0.75 else 0.5 if c >= 0.5 else 0.25 if c >= 0.25 else 0.0
    s = {k: a(v) for k, v in e["stimulus"].items()}
    if "anti_rotation" in s:
        s["obliques"] = max(s.get("obliques", 0), s["anti_rotation"])
    return s


def encode(frames, order, out):
    """PNG frames -> MP4 through Blender's own FFmpeg."""
    sc = bpy.data.scenes.new("enc")
    r = sc.render
    r.resolution_x, r.resolution_y, r.resolution_percentage, r.fps = kit.W, kit.H, 100, kit.FPS
    sc.view_settings.view_transform = "Standard"
    se = sc.sequence_editor_create()
    names = [os.path.basename(frames[u]) for u in order]
    st = se.strips.new_image(name="f", filepath=frames[order[0]], channel=1, frame_start=1)
    for n in names[1:]:
        st.elements.append(n)
    sc.frame_start, sc.frame_end = 1, len(names)
    r.image_settings.media_type = "VIDEO"
    f = r.ffmpeg
    f.format, f.codec, f.audio_codec = "MPEG4", "H264", "NONE"
    f.constant_rate_factor = "CUSTOM"; f.custom_constant_rate_factor = CRF
    f.ffmpeg_preset, f.gopsize = "BEST", 250
    r.use_sequencer = True
    tmp = out + ".tmp"
    r.filepath = tmp
    bpy.ops.render.render(animation=True, scene=sc.name)
    made = glob.glob(glob.escape(tmp) + "*")
    shutil.move(made[0], out)
    bpy.data.scenes.remove(sc)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--out", required=True); p.add_argument("--only", default=""); p.add_argument("--group", default="")
    p.add_argument("--part", default="1/1"); p.add_argument("--mode", default="preview"); p.add_argument("--us", default="")
    a = p.parse_args(sys.argv[sys.argv.index("--") + 1:])
    for g in GROUPS:
        if os.path.exists(os.path.join(HERE, g + ".py")) and (not a.group or a.group == g):
            __import__(g)
    cat = catalog()
    slugs = [s for s, e in moves.EX.items() if (s in a.only.split(",") if a.only else not a.group or e["fn"].__module__ == a.group)]
    i, n = map(int, a.part.split("/"))
    slugs = slugs[(len(slugs) * (i - 1)) // n:(len(slugs) * i) // n]
    os.makedirs(a.out, exist_ok=True)
    st = kit.Stage(os.path.join(a.out, "body.npz"))
    txt = bpy.data.curves.new("t", "FONT"); lab = bpy.data.objects.new("t", txt); st.fixed.objects.link(lab)
    lab.parent = st.cam; lab.location = (-1.25, 0.86, -5); lab.scale = (0.11,) * 3; txt.materials.append(kit.material("t", "FFFFFF", emit=1.0))
    lab.hide_render = a.mode == "final"
    shots = []
    for slug in slugs:
        t0 = time.time()
        e = moves.EX[slug]
        st.reset()
        st.view, st.time = e["view"], e["time"]
        if e["margin"]:
            st.margin = e["margin"]
        e["fn"](st)
        us = st.setup(shade(cat[slug]), cat[slug]["laterality"] == "unilateral")
        low = []
        if a.mode == "preview":
            st.sc.render.resolution_percentage = 62
            txt.body = slug
            lo, hi = min(us), max(us)
            pick = [float(x) for x in a.us.split(",")] if a.us else [0, kit.CLOSE, kit.CLOSE + 1] if st.close else ([0, 0.33, 0.66] if len(e["time"]) == 1 else [lo, 0.5, 1.0] if lo >= 0 else [lo, 0, hi])
            for k, u in enumerate(pick):
                f = os.path.join(a.out, f"{slug}_{k}.png")
                J = st.draw(u, f); shots.append(f)
                low += [min(J[q][2] for q in ("toeR", "toeL", "heelR", "heelL")) - st.ground]
        else:
            st.sc.eevee.taa_render_samples = 40
            d = os.path.join(a.out, "_f_" + slug); os.makedirs(d, exist_ok=True)
            frames = {}
            for u in us:
                if u not in frames:
                    frames[u] = os.path.join(d, f"f_{len(frames):04d}.png")
                    J = st.draw(u, frames[u])
                    low.append(min(J[q][2] for q in ("toeR", "toeL", "heelR", "heelL")) - st.ground)
            encode(frames, us, os.path.join(a.out, slug + ".mp4"))
            shutil.rmtree(d)
            print("CLIP", slug, len(us), "frames", len(frames), "drawn", os.path.getsize(os.path.join(a.out, slug + ".mp4")), "bytes", round(time.time() - t0, 1), "s")
        for m in sorted(set(st.body.log)):
            print("CHECK", slug, m)
        if min(low) < -0.02:
            print("CHECK", slug, f"foot {min(low) * 100:.1f} cm under the floor")
    if a.mode == "preview":
        per = len(shots) // max(1, len(slugs))
        cols = 6 if per == 3 else per
        size = cols * 5
        for k in range(0, len(shots), size):
            f = os.path.join(a.out, f"sheet_{a.group or 'x'}_{i}_{k // size}.png")
            sheet(shots[k:k + size], cols, f); print("SHEET", f)


main()
