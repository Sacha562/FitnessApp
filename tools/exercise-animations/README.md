# Exercise animations (D175)

These scripts render the looping animation of every catalog exercise with Blender. The app shows the clips from
`app/src/main/assets/exercise_guide/<slug>.mp4`, with the text of `guide.json` in the same folder underneath.

## Rendering

You need Blender 5.2 or newer; its own Python and FFmpeg are used, nothing else has to be installed. Set `BLENDER` when
`blender.exe` is not at the path in `render.sh`. Run from Git Bash:

```bash
# Stills of three moments per exercise, joined in sheets, to check a motion (a few seconds per exercise)
./render.sh <out> 1 --only rdl_barbell,rdl_db

# The finished clips of everything, in three Blender processes at the same time (about a quarter of an hour)
./render.sh <out> 3 --mode final
```

Then copy `<out>/*.mp4` to the assets folder. `--group lower|push|pull|arms|core` renders one file of motions, and
`--us 0,0.5,1` picks the moments of the stills. A line that starts with `CHECK` reports a hand or foot that does not reach
its target or a foot under the floor. `frames.py` turns finished clips back into a sheet of stills.

## Files

| File | Content |
|---|---|
| `shape.py` | The figure at rest: trunk, head, limbs, hands, foot, hairline, shorts and the muscle zones |
| `body.py` | The figure in motion: the solver from a pose to joints, the skin that follows them, and the colours |
| `kit.py` | The stage: equipment, timing, camera, light |
| `moves.py` | The registry `@ex(slug, view, time)` and the shared stances, grips and attachments |
| `lower.py`, `push.py`, `pull.py`, `arms.py`, `core.py` | One motion per exercise |
| `clip.py` | The driver: reads the newest catalog, colours the muscles, renders and encodes |
| `sheet.py`, `frames.py` | Contact sheets |
| `figure.py` | Stills of the figure alone from five sides, to judge its shape |

## Changing the figure

Edit `shape.py`, look at the figure alone, then at stills of all exercises, and render every clip again, so that all clips
show the same figure. The meshes are cached in `<out>/body.npz`; the cache renews itself when `shape.py` changes.

```bash
blender -b --factory-startup --python figure.py -- --out <out> --close                         # head and shoulders
blender -b --factory-startup --python figure.py -- --out <out> --trunk --lit lats,erectors     # trunk with lit muscles
```

## Adding or changing an exercise

1. Write the motion with `@ex("<slug>", (azimuth, elevation))`. `st.pose` maps `u` to a pose: 0 is the start, 1 the end
   of the working range. Lengths are in metres, x is the figure's right, y is forward, z is up.
2. Check the stills, then render the clip and copy it to the assets folder.
3. Add the text to `guide.json`: `setup`, `move` and `watch`, one or two short sentences each. It must match the picture and
   the safety rules (D10): weighted and one-arm pulls and loaded dips never go to failure.
4. `ExerciseGuideAssetsTest` fails until every catalog exercise has both.

The highlighted muscles come from the catalog (`stimulus` 0.25 and higher, brighter for a higher number). When those numbers
change clearly, render the clip again.
