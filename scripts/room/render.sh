#!/usr/bin/env bash
# Renders Muse's room into the app: render.sh <folder for the frames> [clip...], a clip being e.g. work or work-night.
# Needs Blender 5.2 (BLENDER=path) and ffmpeg. Frames that exist already are kept; delete them after changing room.py.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
blender=${BLENDER:-$HOME/.local/opt/blender-5.2/blender}
frames=$1; shift
clips=("$@")
[ ${#clips[@]} -gt 0 ] || clips=(work room {read,music,tea,sleep}{,-night}) # Muse does not work after sunset
jobs=${JOBS:-1}
raw=$here/../../app/src/main/res/raw
mkdir -p "$frames" "$raw"
for clip in "${clips[@]}"; do
    night=(); [[ $clip == *-night ]] && night=(--night)
    seq 0 $((jobs - 1)) | xargs -P "$jobs" -I{} "$blender" -b --factory-startup -P "$here/room.py" -- \
        --shot "${clip%-night}" "${night[@]}" --out "$frames" --samples "${SAMPLES:-16}" --part "{}/$jobs" \
        > "$frames/$clip.log" 2>&1
    ffmpeg -loglevel error -y -framerate 15 -i "$frames/$clip-%04d.png" -c:v libx264 -profile:v main -preset slow \
        -crf 21 -pix_fmt yuv420p -g 30 -movflags +faststart -an "$raw/room_${clip/-/_}.mp4"
    echo "$clip done"
done
