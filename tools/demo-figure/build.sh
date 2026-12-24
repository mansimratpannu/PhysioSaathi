#!/bin/sh
# Turns the pictures export.html wrote to out/ into the app's own. See README.md.
set -e
cd "$(dirname "$0")"
to=../../app/src/main/res/drawable-nodpi
mkdir -p "$to"
ls out/figure_*.png | xargs -P 6 -I{} sh -c 'cwebp -quiet -q 80 -alpha_q 85 -m 6 "$1" -o "$2/$(basename "$1" .png).webp"' _ {} "$to"
ls "$to"/figure_*.webp | wc -l
