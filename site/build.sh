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
  styles.css
  gallery.js
)
media=("$SITE_DIR/media/"{chat-list-dark,chat-dark,appearance-dark,chat-list-light,chat-light,links-light,chat-list-light-preview,chat-dark-preview}.webp)
required=(
  "${files[@]/#/$SITE_DIR/}"
  "${media[@]}"
  "$ROOT/screenshots/chat-list.png"
  "$ROOT/screenshots/chat.png"
  "$ROOT/screenshots/file-uploader.png"
  "$ROOT/docs/assets/brand/motd-favicon.png"
  "$ROOT/docs/assets/brand/motd-lockup-light.png"
  "$ROOT/docs/assets/brand/motd-lockup-dark.png"
  "$ROOT/docs/assets/brand/motd-wordmark.png"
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
mkdir -p "$OUT/assets/brand" "$OUT/assets/badges" "$OUT/screenshots" "$OUT/media"
cp "${files[@]/#/$SITE_DIR/}" "$OUT/"
cp "${media[@]}" "$OUT/media/"
cp "$ROOT/docs/assets/brand/"motd-{favicon,lockup-light,lockup-dark,wordmark}.png "$OUT/assets/brand/"
cp "$ROOT/docs/assets/badges/"*.png "$OUT/assets/badges/"
cp "$ROOT/screenshots/"{chat-list,chat,file-uploader}.png "$OUT/screenshots/"

printf 'built documentation site: %s\n' "$OUT"
