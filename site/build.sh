#!/usr/bin/env bash
set -euo pipefail

SITE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SITE_DIR/.." && pwd)"
OUT="${1:-$ROOT/_site}"

case "$OUT" in
  ""|"/")
    printf 'refusing to build into unsafe output path: %s\n' "$OUT" >&2
    exit 2
    ;;
esac

files=(
  index.html
  installation.html
  getting-started.html
  configuration.html
  guides.html
  privacy.html
  styles.css
  site.js
  spotlight.js
  gallery.js
)
media=("$SITE_DIR/media/"{chat-list-dark,appearance-dark,chat-list-light,links-light}.webp)
spotlight=(
  "$SITE_DIR/media/spotlight/"motd-{light,dark}.webp
  "$SITE_DIR/media/spotlight/"{chats,voice,dictation}.{webp,webm,mp4,vtt}
)
required=(
  "${files[@]/#/$SITE_DIR/}"
  "${media[@]}"
  "${spotlight[@]}"
  "$ROOT/screenshots/chat-list.png"
  "$ROOT/screenshots/chat.png"
  "$ROOT/screenshots/file-uploader.png"
  "$ROOT/docs/assets/brand/motd-favicon.png"
  "$ROOT/docs/assets/brand/motd-lockup-light.png"
  "$ROOT/docs/assets/brand/motd-lockup-dark.png"
  "$ROOT/docs/assets/badges/obtainium.png"
  "$ROOT/docs/assets/badges/openapk.png"
)
for file in "${required[@]}"; do
  [ -s "$file" ] || {
    printf 'missing required site asset: %s\n' "$file" >&2
    exit 1
  }
done

rm -rf -- "$OUT"
mkdir -p "$OUT/assets/brand" "$OUT/assets/badges" "$OUT/screenshots" "$OUT/media/spotlight"
cp "${files[@]/#/$SITE_DIR/}" "$OUT/"
cp "${media[@]}" "$OUT/media/"
cp "${spotlight[@]}" "$OUT/media/spotlight/"
cp "$ROOT/docs/assets/brand/"motd-{favicon,lockup-light,lockup-dark}.png "$OUT/assets/brand/"
cp "$ROOT/docs/assets/badges/"*.png "$OUT/assets/badges/"
cp "$ROOT/screenshots/"{chat-list,chat,file-uploader}.png "$OUT/screenshots/"

printf 'built documentation site: %s\n' "$OUT"
