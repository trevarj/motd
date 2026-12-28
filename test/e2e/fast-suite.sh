#!/usr/bin/env bash
# Canonical launcher for exactly four isolated @FastHeadlessE2e methods.
set -euo pipefail

E2E_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$E2E_DIR/../.." && pwd)"
MODE="${1:-connected}"
shift || true
OUT_DIR="${FAST_E2E_OUT_DIR:-$E2E_DIR/artifacts/fast-suite}"
SUMMARY="$OUT_DIR/summary.json"
STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
. "$E2E_DIR/fast-suite.env"
. "$E2E_DIR/harness.sh"
. "$E2E_DIR/fast-suite-classifier.sh"
. "$E2E_DIR/fast-suite-privacy.sh"

# Bound the host transport even during post-failure collection. A hung `am instrument -w`
# otherwise consumes the entire job before the first on-device start marker can be pulled.
if [ "$MODE" = direct ]; then E2E_ADB_TIMEOUT=120s; fi

mkdir -p "$OUT_DIR"
# Each audit covers only this attempt; stale failure captures are intentionally not admissible.
find "$OUT_DIR" -mindepth 1 -maxdepth 1 -exec rm -rf -- {} +
printf '{"phase":"launcher_started"}\n' >"$OUT_DIR/fixture.jsonl"
cd "$REPO"

fixture_fingerprint() {
  case "$FAST_E2E_STACK_KIND" in
    hermetic) "$E2E_DIR/hermetic-stack.sh" tls-fingerprint ;;
    *) printf '%s\n' "${FAST_E2E_SOJU_TLS_SHA256:?FAST_E2E_SOJU_TLS_SHA256 is required for non-hermetic stacks}" ;;
  esac
}

TLS_SHA256="$(fixture_fingerprint)"
[[ "$TLS_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo "fixture certificate fingerprint is invalid" >&2; exit 2; }

instrumentation_args=(
  "-Pandroid.testInstrumentationRunnerArguments.annotation=$FAST_E2E_ANNOTATION"
  "-Pandroid.testInstrumentationRunnerArguments.sojuHost=$FAST_E2E_SOJU_HOST"
  "-Pandroid.testInstrumentationRunnerArguments.sojuPort=$FAST_E2E_SOJU_PORT"
  "-Pandroid.testInstrumentationRunnerArguments.sojuUser=$FAST_E2E_SOJU_USER"
  "-Pandroid.testInstrumentationRunnerArguments.sojuPassword=$FAST_E2E_SOJU_PASSWORD"
  "-Pandroid.testInstrumentationRunnerArguments.nick=$FAST_E2E_NICK"
  "-Pandroid.testInstrumentationRunnerArguments.channel=$FAST_E2E_CHANNEL"
  "-Pandroid.testInstrumentationRunnerArguments.ergoPort=$FAST_E2E_ERGO_PORT"
  "-Pandroid.testInstrumentationRunnerArguments.ergoUser=$FAST_E2E_ERGO_USER"
  "-Pandroid.testInstrumentationRunnerArguments.ergoPassword=$FAST_E2E_ERGO_PASSWORD"
  "-Pandroid.testInstrumentationRunnerArguments.secondNick=$FAST_E2E_SECOND_NICK"
  "-Pandroid.testInstrumentationRunnerArguments.sojuTlsSha256=$TLS_SHA256"
  "-Pandroid.testInstrumentationRunnerArguments.e2eRunId=$FAST_E2E_RUN_ID"
)

write_summary() {
  local result="$1" rc="$2" started="$3" classification="$4" attempts="$5"
  printf '{"suite":"required-headless","mode":"%s","result":"%s","exitCode":%s,"testsStarted":%s,"failureClass":"%s","attempts":%s,"startedAt":"%s","finishedAt":"%s"}\n' \
    "$MODE" "$result" "$rc" "$started" "$classification" "$attempts" "$STARTED_AT" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" >"$SUMMARY"
}

pretest_classification() {
  [ -f "$OUT_DIR/pretest.json" ] || { printf 'UNKNOWN\n'; return; }
  sed -n 's/.*"class":"\([A-Z_]*\)".*/\1/p' "$OUT_DIR/pretest.json" | head -1 | grep . || printf 'UNKNOWN\n'
}

run_gradle_suite() {
  local task="$1"
  shift
  set +e
  "$REPO/gradlew" "$task" "${instrumentation_args[@]}" "$@" --stacktrace
  local rc=$?
  set -e
  return "$rc"
}

assert_required_gradle_results() {
  local count
  count="$(find "$REPO/app/build/outputs/androidTest-results" -type f -name '*.xml' -mmin -15 -print0 2>/dev/null \
    | xargs -0 -r grep -ho '<testcase ' | wc -l | tr -d ' ')"
  [ "$count" = 4 ] || { echo "required fast suite must report exactly 4 cases; got ${count:-0}" >&2; return 1; }
}

discover_direct_methods() {
  local runner="$1"
  # Keep only fixed test identifiers; raw instrumentation output is neither retained nor uploaded.
  direct_adb "discover methods" shell am instrument -w -r -e log true -e annotation "$FAST_E2E_ANNOTATION" "$runner" \
    | tr -d '\r' | awk -F= '
        /^INSTRUMENTATION_STATUS: class=/ { klass=$2 }
        /^INSTRUMENTATION_STATUS: test=/ && klass != "" {
          method=klass "#" $2
          if (!seen[method]++) print method
        }
      '
}

# Only fixed phase names and case ordinals go to CI, never adb arguments or test output.
direct_adb() {
  local phase="$1" rc=0
  shift
  echo "required headless: $phase" >&2
  # The caller consumes both adb streams privately; only our own diagnostics use stderr.
  e2e_adb "$@" 2>&1 || rc=$?
  if [ "$rc" -eq 124 ] || [ "$rc" -eq 137 ]; then
    echo "required headless: $phase exceeded $E2E_ADB_TIMEOUT or was killed (exit $rc)" >&2
  fi
  return "$rc"
}

run_direct_suite() {
  local app_apk test_apk runner method channel_arg instrument_output discovered clear_output rc=0 ordinal=0
  local -a methods
  app_apk="${FAST_E2E_APP_APK:-$REPO/app/build/outputs/apk/e2e/app-e2e.apk}"
  test_apk="${FAST_E2E_TEST_APK:-$REPO/app/build/outputs/apk/androidTest/e2e/app-e2e-androidTest.apk}"
  if [ "${1:-}" = --prebuilt ]; then
    [ -f "$app_apk" ] && [ -r "$app_apk" ] && [ -s "$app_apk" ] ||
      { echo "required fast suite needs a readable, non-empty prebuilt app APK" >&2; return 2; }
    [ -f "$test_apk" ] && [ -r "$test_apk" ] && [ -s "$test_apk" ] ||
      { echo "required fast suite needs a readable, non-empty prebuilt test APK" >&2; return 2; }
  else
    # Daemon on for warm rebuilds; --max-workers=2 because the emulator + native
    # stack are already resident and competing for the 14 GiB box's RAM.
    "$REPO/gradlew" :app:assembleE2e :app:assembleE2eAndroidTest --stacktrace --max-workers=2 || return $?
  fi
  direct_adb "install app" install -r -g "$app_apk" >/dev/null || return $?
  direct_adb "install tests" install -r "$test_apk" >/dev/null || return $?
  runner="$(direct_adb "find runner" shell pm list instrumentation | sed -n "s#^instrumentation:\([^ ]*\) (target=${FAST_E2E_TARGET_PACKAGE})#\1#p" | head -1 | tr -d '\r')" || return $?
  [ -n "$runner" ] || return 1
  channel_arg="'$FAST_E2E_CHANNEL'"
  discovered="$(discover_direct_methods "$runner")" || return $?
  mapfile -t methods <<<"$discovered"
  [ "${#methods[@]}" -eq 4 ] || { echo "required fast suite must discover exactly 4 Class#method cases" >&2; return 1; }
  for method in "${methods[@]}"; do
    ordinal=$((ordinal + 1))
    clear_output="$(direct_adb "clear target $ordinal/4" shell pm clear "$FAST_E2E_TARGET_PACKAGE")" || return $?
    [ "${clear_output//$'\r'/}" = Success ] || { echo "required fast suite could not clear target package" >&2; return 1; }
    # A journey has many independent waits, including a 180s font download. This is a
    # last-resort host deadline, not a replacement for any on-device assertion timeout.
    instrument_output="$(E2E_ADB_TIMEOUT=12m direct_adb "run journey $ordinal/4" shell am instrument -w -r -e class "$method" \
      -e sojuHost "$FAST_E2E_SOJU_HOST" -e sojuPort "$FAST_E2E_SOJU_PORT" \
      -e sojuUser "$FAST_E2E_SOJU_USER" -e sojuPassword "$FAST_E2E_SOJU_PASSWORD" \
      -e nick "$FAST_E2E_NICK" -e channel "$channel_arg" \
      -e ergoPort "$FAST_E2E_ERGO_PORT" -e ergoUser "$FAST_E2E_ERGO_USER" \
      -e ergoPassword "$FAST_E2E_ERGO_PASSWORD" -e secondNick "$FAST_E2E_SECOND_NICK" \
      -e sojuTlsSha256 "$TLS_SHA256" -e e2eRunId "$FAST_E2E_RUN_ID" "$runner")" || rc=$?
    if [ "$rc" -eq 0 ]; then
      printf '%s\n' "$instrument_output" | tr -d '\r' | grep -qx 'INSTRUMENTATION_CODE: -1' || rc=1
      printf '%s\n' "$instrument_output" | tr -d '\r' | grep -qx 'INSTRUMENTATION_STATUS_CODE: 0' || rc=1
      if printf '%s\n' "$instrument_output" | grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|FAILURES!!!|Process crashed'; then
        rc=1
      fi
    fi
    unset instrument_output
    echo "required headless: collect journey $ordinal/4 (exit $rc)" >&2
    e2e_pull_required_e2e_artifacts "$OUT_DIR"
    [ "$rc" -eq 0 ] || return "$rc"
  done
}

run_attempt() {
  case "$MODE" in
    connected) run_gradle_suite :app:connectedE2eAndroidTest "$@" ;;
    direct) run_direct_suite "$@" ;;
    *) echo "usage: $0 connected [Gradle arguments...] | $0 direct [--prebuilt]" >&2; return 2 ;;
  esac
}

attempts=1
rc=0
run_attempt "$@" || rc=$?
# Distinct from `rc`, which the case-count assertion below can also raise: only a failing
# instrumentation attempt owes a per-test failure capture.
attempt_failed=false
[ "$rc" -eq 0 ] || attempt_failed=true
e2e_collect_gradle_required_e2e_artifacts "$OUT_DIR"
e2e_pull_required_e2e_artifacts "$OUT_DIR"
if [ "$MODE" != direct ] && [ "$rc" -eq 0 ]; then assert_required_gradle_results || rc=1; fi
declared="$(pretest_classification)"
classification="$(e2e_classify_attempt "$OUT_DIR" "$declared")"
started=false
if [ "$MODE" = direct ] && [ "$rc" -eq 0 ]; then
  started=true
else
  e2e_attempt_started "$OUT_DIR" && started=true
fi
if [ "$rc" -ne 0 ] && [ "$started" = false ] && e2e_retry_allowed "$classification"; then
  attempts=2
  rc=0
  run_attempt "$@" || rc=$?
  attempt_failed=false
  [ "$rc" -eq 0 ] || attempt_failed=true
  e2e_collect_gradle_required_e2e_artifacts "$OUT_DIR"
  e2e_pull_required_e2e_artifacts "$OUT_DIR"
  if [ "$MODE" != direct ] && [ "$rc" -eq 0 ]; then assert_required_gradle_results || rc=1; fi
  classification="$(e2e_classify_attempt "$OUT_DIR" "$(pretest_classification)")"
  e2e_attempt_started "$OUT_DIR" && started=true
fi
e2e_audit_required_artifacts "$OUT_DIR" || { write_summary fail 1 "$started" PRIVACY_AUDIT_FAILED "$attempts"; exit 1; }
# Only meaningful on a red run, and it must run BEFORE the failure exit below so an unreadable
# bundle is reported as its own class rather than uploaded under the real failure's name.
if [ "$rc" -ne 0 ] && ! e2e_assert_required_artifacts_collected "$OUT_DIR" "$attempt_failed" "$started"; then
  write_summary fail "$rc" "$started" ARTIFACTS_MISSING "$attempts"
  exit "$rc"
fi
if [ "$rc" -ne 0 ]; then
  write_summary fail "$rc" "$started" "$classification" "$attempts"
  exit "$rc"
fi
write_summary pass 0 "$started" NONE "$attempts"
