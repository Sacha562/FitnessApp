#!/usr/bin/env bash
# render.sh <out dir> <parts> [clip.py arguments]: renders stills (default) or finished clips (--mode final) in <parts> parallel Blender processes.
BL="${BLENDER:-/c/Users/sivuc/Documents/programs/blender-5.2.2-windows-x64/blender.exe}"
out="$1"; n="$2"; shift 2
cd "$(dirname "$0")" || exit 1
for i in $(seq 1 "$n"); do
  "$BL" -b --factory-startup --python-exit-code 1 --python clip.py -- --out "$out" --part "$i/$n" "$@" 2>&1 | grep -E "Error|Traceback|line [0-9]|CHECK|SHEET|CLIP" &
done
wait
