#!/usr/bin/env bash
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mapfile -t git_env < <(git rev-parse --local-env-vars)
unset "${git_env[@]}"
bases=()
all=false
candidate="$(git -C "$REPO" rev-parse --verify 'HEAD^{commit}')"
while [ "$#" -gt 0 ]; do
  case "$1" in
    --all) all=true ;;
    --head)
      shift
      [ "$#" -gt 0 ] && [ "$1" = "$candidate" ] || {
        echo "Push candidate changed; check out the pushed commit before checking." >&2
        exit 1
      }
      ;;
    -*) echo "Usage: bash tools/prepush.sh [--all] [--head COMMIT] [BASE ...]" >&2; exit 1 ;;
    *) bases+=("$1") ;;
  esac
  shift
done
if ! "$all" && [ "${#bases[@]}" -eq 0 ]; then
  bases+=("${MOTD_PREFLIGHT_BASE:-origin/main}")
fi
cd "$REPO"
[ -z "$(git status --porcelain)" ] || {
  echo "pre-push checks require a clean committed tree" >&2
  exit 1
}
paths_file="$(mktemp)"
trap 'rm -f "$paths_file"' EXIT
for base in "${bases[@]}"; do
  base="$(git rev-parse --verify --end-of-options "$base^{commit}")"
  git diff --check "$base" "$candidate"
  git diff --no-renames --name-only -z "$base" "$candidate" >> "$paths_file"
done
mapfile -d '' -t changed < "$paths_file"
if "$all"; then
  changed+=(unknown/runtime.surface)
fi
declare -A seen_tiers=()
classification="$(bash ./tools/ci-paths.sh "${changed[@]}" </dev/null)"
while IFS= read -r entry; do
  case "$entry" in
    runtime=true|runtime=false|irc=true|irc=false|app=true|app=false|device=true|device=false|harness=true|harness=false)
      declare "$entry"
      ;;
    android=true|android=false|lint_variant=none|lint_variant=debug|lint_variant=release) ;;
    *) echo "Invalid CI path classification: $entry" >&2; exit 1 ;;
  esac
  tier="${entry%%=*}"
  if [[ ${seen_tiers[$tier]+seen} ]]; then
    echo "Duplicate CI path classification: $tier" >&2
    exit 1
  fi
  seen_tiers["$tier"]=1
done <<< "$classification"
[ "${#seen_tiers[@]}" -eq 7 ] || {
  echo "Incomplete CI path classification" >&2
  exit 1
}

declare -A checked_shell=()
for path in "${changed[@]}"; do
  if [[ "$path" == *.sh && -f "$path" && ! ${checked_shell[$path]+checked} ]]; then
    bash -n -- "$path"
    checked_shell["$path"]=1
  fi
done
gradle_tasks=()
case "${MOTD_PREPUSH_HOSTED_GRADLE-0}" in
  0)
    if "$runtime"; then
      gradle_tasks+=(ktlintCheck)
    fi
    if "$irc"; then
      gradle_tasks+=(:irc:compileKotlin)
    fi
    if "$app" || "$device"; then
      gradle_tasks+=(:app:compileDebugKotlin)
    fi
    ;;
  1)
    if "$runtime"; then
      echo "Gradle checks delegated to GitHub Required CI"
    fi
    ;;
  *)
    echo "MOTD_PREPUSH_HOSTED_GRADLE must be 0 or 1" >&2
    exit 2
    ;;
esac
nix develop -c bash -euo pipefail -c '
  harness="$1"
  shift
  catalog_args=()
  while [ "$1" != -- ]; do
    catalog_args+=(--base "$1")
    shift
  done
  shift
  python3 tools/palette-catalog.py --check "${catalog_args[@]}"
  python3 -m unittest discover -s tools -p test_palette_catalog.py
  if "$harness"; then
    actionlint
    bash ./test/e2e/validate.sh
  fi
  if [ "$#" -gt 0 ]; then
    JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=1 bash ./gradlew \
      --no-daemon --no-parallel --max-workers=1 \
      "-Dorg.gradle.jvmargs=-Xmx2g -XX:ActiveProcessorCount=1 -Dfile.encoding=UTF-8" \
      -Pkotlin.compiler.execution.strategy=in-process \
      "$@" --stacktrace
  fi
' motd-prepush "$harness" "${bases[@]}" -- "${gradle_tasks[@]}"
[ "$(git rev-parse --verify 'HEAD^{commit}')" = "$candidate" ] || {
  echo "HEAD changed during pre-push checks" >&2
  exit 1
}
[ -z "$(git status --porcelain)" ] || {
  echo "pre-push checks changed the working tree" >&2
  exit 1
}
echo "Pre-push checks passed for $candidate"
