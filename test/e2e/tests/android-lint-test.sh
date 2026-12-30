#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
LINT="$ROOT/tools/android-lint.sh"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT

printf '%s\n' 'java.lang.NoClassDefFoundError: androidx.compose.lint.ModifierDeclarationDetector' >"$scratch/classloader.log"
printf '%s\n' 'app/Foo.kt:12: Error: Modifier parameter must be first [ModifierParameter]' >"$scratch/finding.log"

[ "$(bash "$LINT" --classify "$scratch/classloader.log")" = infrastructure ]
[ "$(bash "$LINT" --classify "$scratch/finding.log")" = deterministic ]

export MOTD_GRADLE="$scratch/fake-gradle.sh" MOTD_LINT_LOG="$scratch/reports/android-lint.log" FIXTURE="$scratch"
unset MOTD_LINT_VARIANT MOTD_LINT_TEST_SOURCES
cat >"$MOTD_GRADLE" <<'SH'
set -euo pipefail

first=false
if [ ! -s "$FIXTURE/calls" ]; then
  first=true
fi
printf '%s\n' "$@" >>"$FIXTURE/calls"
case "${FAILURE:-}" in
  finding) cat "$FIXTURE/finding.log"; exit 17 ;;
  classloader)
    if "$first"; then
      cat "$FIXTURE/classloader.log"
      exit 18
    fi
    ;;
esac
echo "lint completed"
SH

run_lint() {
  local expected_status="$1" status=0
  shift
  : >"$scratch/calls"
  rm -f "$MOTD_LINT_LOG"
  bash "$LINT" >"$scratch/output.log" 2>&1 || status=$?
  if [ "$status" -ne "$expected_status" ]; then
    cat "$scratch/output.log" >&2
    printf 'expected lint exit %s, got %s\n' "$expected_status" "$status" >&2
    exit 1
  fi
  if [ "$(cat "$scratch/calls")" != "$(printf '%s\n' "$@")" ]; then
    printf 'unexpected Gradle arguments; expected:\n%s\nactual:\n' "$(printf '%s\n' "$@")" >&2
    cat "$scratch/calls" >&2
    exit 1
  fi
}

debug_args=(:app:lintDebug -PmotdMainSourcesLint=true --stacktrace)
release_args=(:app:lintRelease -PmotdMainSourcesLint=true --stacktrace)
FAILURE= run_lint 0 "${debug_args[@]}"
[ "$(cat "$MOTD_LINT_LOG")" = "lint completed" ]
FAILURE= MOTD_LINT_VARIANT=release run_lint 0 "${release_args[@]}"
FAILURE= MOTD_LINT_TEST_SOURCES=true run_lint 0 :app:lintDebug -PmotdMainSourcesLint=false --stacktrace
FAILURE=finding run_lint 17 "${debug_args[@]}"
cmp "$scratch/finding.log" "$MOTD_LINT_LOG"
FAILURE=classloader MOTD_LINT_VARIANT=release run_lint 0 "${release_args[@]}" "${release_args[@]}"
grep -q 'retrying once' "$scratch/output.log"
[ "$(cat "$MOTD_LINT_LOG")" = "lint completed" ]
for variant in none Release ''; do
  MOTD_LINT_VARIANT="$variant" run_lint 2
  grep -q 'MOTD_LINT_VARIANT must be debug or release' "$scratch/output.log"
  [ ! -e "$MOTD_LINT_LOG" ]
done
