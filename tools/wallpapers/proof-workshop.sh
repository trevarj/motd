#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'HELP'
From the repository root:
  nix develop -c bash tools/wallpapers/proof-workshop.sh [STARTER_ID | DESIGN_FILE ...]
  nix develop -c bash tools/wallpapers/proof-workshop.sh --all
  nix develop -c bash tools/wallpapers/proof-workshop.sh --stroke-study

No arguments: Chat Doodles, Notebook Doodles, Arcade Doodles and the editable examples
  in tools/wallpapers/workshop/.  --all: all bundled Workshop starters.
  --stroke-study: compare Chat Doodles at minimum, standard and maximum weight.
Pass one or more starter IDs or shared .motd-wallpaper.json files, e.g.
  motd motd-margin-notes 'My Recipe.motd-wallpaper.json'

Native Android renders go to build/wallpaper-previews/workshop/<id>/:
  phone-{light,dark,amoled}.png   390 x 844 dp at 2x
  repeat-{light,dark}.png         3 x 3 periods at 1x
  offset-{light,dark}.png         same, shifting ink half a period on both axes
  mask.png                        one period, transparent, full-strength ink
  <id>.motd-wallpaper.json        editable design including referenced SVGs

Open workshop/index.html for the gallery. workshop/manifest.json describes
this run only. Counts exclude seam copies.
The pixel check compares the repeated mask to the source alpha modulo the
period. Inspect contours and joins visually too; the backdrop is not tiled.
The first requested design starts with cold renderer caches. Offscreen draw
times exclude PNG encoding and are not device/UI latency measurements.
HELP
}

case "${1:-}" in
  -h|--help) usage; exit 0 ;;
  --all|--stroke-study) if (($# != 1)); then usage >&2; exit 2; fi ;;
esac
if (($# == 0)); then
  set -- backchannel motd-margin-notes arcade-dusk tools/wallpapers/workshop/*.motd-wallpaper.json
fi

inputs=()
for input in "$@"; do
  if [[ -f $input && $input != *$'\n'* && $input != *$'\r'* ]]; then
    [[ $input == /* ]] || input=$PWD/$input
  elif [[ ! $input =~ ^[a-z0-9][a-z0-9-]*$ && ! ( $1 == --all || $1 == --stroke-study ) ]]; then
    printf 'Expected a starter ID or existing design file: %q\n' "$input" >&2
    exit 2
  fi
  inputs+=("$input")
done
printf -v sources '%s\n' "${inputs[@]}"
export MOTD_WORKSHOP_PROOF_SOURCES=${sources%$'\n'}
export MOTD_WORKSHOP_PROOF_DIR=$PWD/build/wallpaper-previews/workshop

# Environment selections and external design files are not Gradle task inputs.
# Rerun just this test task, leaving compilation and dependencies incremental.
bash ./gradlew :app:testDebugUnitTest --rerun \
  --tests io.github.trevarj.motd.ui.chat.WallpaperWorkshopProofTest.renderProofs --stacktrace
printf 'Workshop proof manifest: %s/manifest.json\n' "$MOTD_WORKSHOP_PROOF_DIR"
