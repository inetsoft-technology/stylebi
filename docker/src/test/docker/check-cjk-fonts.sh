#!/bin/sh
# Regression check for #82840 and #84195: the StyleBI base image must ship an outline font for Han
# (fonts-noto-cjk) and one for emoji and symbols (fonts-symbola), or server-side rendering (PDF/image
# export, chart text) draws Chinese/Japanese/Korean text and emoji as empty boxes.
# Usage: check-cjk-fonts.sh                      static check of src/main/docker/Dockerfile
#        check-cjk-fonts.sh <image>              also run fc-list inside <image>
#        check-cjk-fonts.sh --container <name>   also run fc-list inside a running container
# The static check only reads the Dockerfile text, which passes on a stale image; the image or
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

# U+770B is a Han character, U+1F4C8 an emoji. Only outline fonts count: the PDF printer cannot draw
# a bitmap font such as Noto Color Emoji.
for check in "770b Han" "1f4c8 emoji"; do
  cp=${check%% *}
  name=${check#* }
  out=$(fclist ":charset=$cp:outline=True" family)
  if [ -z "$out" ]; then
    echo "FAIL: $target has no outline font covering $name (U+$cp)" >&2
    exit 1
  fi
  echo "OK: $target has an outline font for $name: $(echo "$out" | head -n 1)"
done
