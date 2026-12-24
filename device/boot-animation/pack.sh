#!/usr/bin/env bash
# Packs frames/ (produced by export-frames.js) into bootanimation.zip, per AOSP's own format
# (frameworks/base/cmds/bootanimation/FORMAT.md): desc.txt plus part0/ of sequentially-named
# PNGs, the whole archive stored (not deflated) since the player reads parts directly from the
# zip. `c 1 0 part0`: a "c" part always plays to completion once, regardless of when boot itself
# finishes - the right choice for a deliberate ~5s branding moment, not a throwaway loading spinner.
set -euo pipefail
cd "$(dirname "$0")"

rm -rf build bootanimation.zip
mkdir -p build/part0
cp frames/*.png build/part0/
echo "1080 2400 30" > build/desc.txt
echo "c 1 0 part0" >> build/desc.txt

# zip -r traverses directories in filesystem order, not sorted order - FORMAT.md requires frames
# added in sequential order, so add desc.txt first, then each part0/*.png explicitly sorted
# (bash's own glob expansion is lexicographic, which matches these zero-padded names' numeric
# order) rather than letting zip -r pick its own order.
(cd build && zip -0q ../bootanimation.zip desc.txt)
(cd build && zip -0q ../bootanimation.zip part0/*.png)
rm -rf build

echo "wrote $(dirname "$0")/bootanimation.zip ($(du -h bootanimation.zip | cut -f1))"
