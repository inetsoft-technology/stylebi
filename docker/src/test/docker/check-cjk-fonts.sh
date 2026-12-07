#!/bin/sh
# Regression check for #82840: the StyleBI base image must ship a CJK font.
# Usage: check-cjk-fonts.sh            static check of src/main/docker/Dockerfile
#        check-cjk-fonts.sh <image>    also run fc-list inside <image> and require a zh font
set -eu
dir=$(cd "$(dirname "$0")" && pwd)
dockerfile="$dir/../../main/docker/Dockerfile"
if ! grep -q 'fonts-noto-cjk' "$dockerfile"; then
  echo "FAIL: $dockerfile does not install fonts-noto-cjk" >&2
  exit 1
fi
echo "OK: Dockerfile installs fonts-noto-cjk"
if [ $# -ge 1 ]; then
  out=$(docker run --rm --entrypoint fc-list "$1" :lang=zh family)
  if [ -z "$out" ]; then
    echo "FAIL: image $1 has no font covering lang=zh" >&2
    exit 1
  fi
  echo "OK: image $1 has zh fonts"
fi
