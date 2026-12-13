#!/usr/bin/env bash
# Shrinks the bundled theme fonts (app/src/main/res/font/*.ttf) in place.
#
#   pip install fonttools && tools/fonts/subset_fonts.sh
#
# Keeps the scripts the keyboard types in (Latin incl. Vietnamese, Greek, Cyrillic, Armenian, Georgian,
# Myanmar), punctuation, currency, arrows and symbols; drops private-use icons, rare historic scripts,
# TrueType hinting (Android renders without it) and stylistic alternates. Characters that are left out
# are drawn by the system font. Run it again after replacing a font with a new upstream version:
# subsetting an already subset font changes nothing.
set -euo pipefail
cd "$(dirname "$0")/../../app/src/main/res/font"
UNICODES="U+0000-058F,U+0E3F,U+1000-109F,U+10A0-10FF,U+1C80-1CBF,U+1E00-1EFF,U+2000-2BFF,U+2D00-2D2F,U+FB00-FB06,U+FEFF,U+FFFD"
for f in *.ttf; do
  before=$(stat -c%s "$f")
  pyftsubset "$f" --unicodes="$UNICODES" --layout-features+=tnum --no-hinting \
    --name-IDs='*' --name-languages='*' --notdef-outline --output-file="$f.tmp"
  mv "$f.tmp" "$f"
  echo "$f: $before -> $(stat -c%s "$f") bytes"
done

# The app only varies weight (FontVariation.weight). Inter's optical size and Tektur's width axes are pinned
# to their defaults, which is what Android draws anyway; their variation data is a third of each file.
pin() {
  local f=$1 axis=$2
  if python3 -c "import sys; from fontTools.ttLib import TTFont; t=TTFont(sys.argv[1]); sys.exit(0 if 'fvar' in t and sys.argv[2] in [a.axisTag for a in t['fvar'].axes] else 1)" "$f" "$axis"; then
    fonttools varLib.instancer "$f" "$axis=drop" -q -o "$f.tmp" && mv "$f.tmp" "$f"
    echo "$f: pinned $axis -> $(stat -c%s "$f") bytes"
  fi
}
pin inter.ttf opsz
pin tektur.ttf wdth
