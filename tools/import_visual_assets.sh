#!/usr/bin/env bash
set -euo pipefail
visual_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
visual_textures="$visual_root/source/src/main/resources/assets/sablehorizon/textures"
mkdir -p "$visual_textures/block" "$visual_textures/item"
# Mechanical resource import only: keep the approved artwork under design/ intact.
# 4x4 materials at 16x16 pixels each: a 64x64 sheet, not a 512px HD sheet.
for visual_block in blaze_cockpit radar_scanner vehicle_station; do
    /usr/bin/sips -z 64 64 "$visual_root/design/blocks/v1/$visual_block-texture-atlas-v1.png" \
        --out "$visual_textures/block/${visual_block}_atlas.png" >/dev/null
done
/usr/bin/sips -z 16 16 "$visual_root/design/items/v1/navigation_schedule-v1.png" \
    --out "$visual_textures/item/navigation_schedule.png" >/dev/null
