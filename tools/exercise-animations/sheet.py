"""Joins PNG files into one sheet. Runs inside Blender's Python: sheet(files, columns, out)."""
import bpy
import numpy as np


def sheet(files, cols, out, gap=4):
    ims = []
    for f in files:
        i = bpy.data.images.load(f); i.colorspace_settings.name = "Non-Color"
        a = np.empty(len(i.pixels), np.float32); i.pixels.foreach_get(a)
        ims.append(a.reshape(i.size[1], i.size[0], 4)[::-1]); bpy.data.images.remove(i)
    h, w = ims[0].shape[:2]
    rows = (len(ims) + cols - 1) // cols
    S = np.ones((rows * (h + gap), cols * (w + gap), 4), np.float32); S[..., :3] = 0.02
    for k, a in enumerate(ims):
        r, c = divmod(k, cols)
        S[r * (h + gap):r * (h + gap) + h, c * (w + gap):c * (w + gap) + w] = a
    o = bpy.data.images.new("sheet", S.shape[1], S.shape[0]); o.colorspace_settings.name = "Non-Color"
    o.pixels.foreach_set(S[::-1].ravel()); o.filepath_raw = out; o.file_format = "PNG"; o.save(); bpy.data.images.remove(o)
