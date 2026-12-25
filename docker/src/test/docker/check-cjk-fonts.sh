#!/bin/sh
# Regression check for #82840, #84195 and #84984: the StyleBI image must ship outline fonts for Han
# (fonts-noto-cjk), for emoji and symbols up to Unicode 9 (fonts-symbola) and for newer emoji (the
# bundled Noto Emoji), or server-side rendering (PDF/image export, chart text) draws
# Chinese/Japanese/Korean text and emoji as empty boxes. The first two come from the base image, the
# last one is added by docker/pom.xml, so a bare base image fails the last check.
# Usage: check-cjk-fonts.sh                      static check of the Dockerfile, pom.xml and font file
#        check-cjk-fonts.sh <image>              also run fc-list inside <image>
#        check-cjk-fonts.sh --container <name>   also run fc-list inside a running container
# The static check only reads the source files, which passes on a stale image; the image or
# container check is the one that inspects the installed fonts.
set -eu
dir=$(cd "$(dirname "$0")" && pwd)
dockerfile="$dir/../../main/docker/Dockerfile"
for pkg in fonts-noto-cjk fonts-symbola; do
  if ! grep -q "$pkg" "$dockerfile"; then
    echo "FAIL: $dockerfile does not install $pkg" >&2
    exit 1
  fi
done
echo "OK: Dockerfile installs fonts-noto-cjk and fonts-symbola"

fonts="$dir/../../main/docker/fonts"
if [ ! -s "$fonts/noto-emoji/NotoEmoji-wght.ttf" ]; then
  echo "FAIL: $fonts/noto-emoji/NotoEmoji-wght.ttf is missing" >&2
  exit 1
fi
if ! grep -A1 "<from>.*/src/main/docker/fonts</from>" "$dir/../../../pom.xml" \
    | grep -q "<into>/usr/local/share/fonts</into>"; then
  echo "FAIL: docker/pom.xml does not copy src/main/docker/fonts to /usr/local/share/fonts" >&2
  exit 1
fi
echo "OK: docker/pom.xml adds the bundled Noto Emoji font"

if [ $# -eq 0 ]; then
  exit 0
fi

# fc-list <args> inside the image or container
if [ "$1" = "--container" ]; then
  [ $# -ge 2 ] || { echo "usage: $0 --container <name>" >&2; exit 2; }
  target=$2
  fclist() { docker exec "$target" fc-list "$@"; }
else
  target=$1
  fclist() { docker run --rm --entrypoint fc-list "$target" "$@"; }
fi

# U+770B is a Han character, U+1F4C8 an emoji in Unicode 9, U+1F9FE and U+1FAE0 newer emoji (Unicode 11
# and 14). Only outline fonts count: the PDF printer cannot draw a bitmap font such as Noto Color Emoji.
for check in "770b Han" "1f4c8 emoji" "1f9fe newer emoji" "1fae0 newer emoji"; do
  cp=${check%% *}
  name=${check#* }
  out=$(fclist ":charset=$cp:outline=True" family)
  if [ -z "$out" ]; then
    echo "FAIL: $target has no outline font covering $name (U+$cp)" >&2
    exit 1
  fi
  echo "OK: $target has an outline font for $name: $(echo "$out" | head -n 1)"
done
