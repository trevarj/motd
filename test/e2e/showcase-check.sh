#!/usr/bin/env bash
# Check the complete set of independent README frames from runbook phase S.
set -euo pipefail

dir="${1:?usage: showcase-check.sh SCREENSHOT_DIR}"
for name in chat-list chat file-uploader; do
  light="$dir/$name.png"
  dark="$dir/$name-dark.png"
  for image in "$light" "$dark"; do
    [ -s "$image" ] || { echo "showcase: missing $image" >&2; exit 1; }
  done
  size="$(magick identify -format '%wx%h' "$light")"
  dark_size="$(magick identify -format '%wx%h' "$dark")"
  if [ "$size" != "$dark_size" ]; then
    echo "showcase: $name light/dark size mismatch ($size vs $dark_size)" >&2
    exit 1
  fi
  echo "showcase: $light and $dark ($size)"
done
