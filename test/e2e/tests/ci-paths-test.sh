#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
CLASSIFIER="$ROOT/tools/ci-paths.sh"

assert_paths() {
  local expected="$1"
  shift
  local actual
  actual="$(bash "$CLASSIFIER" "$@")"
  [ "$actual" = "$expected" ] || {
    printf 'classification mismatch for %s\nexpected:\n%s\nactual:\n%s\n' "$*" "$expected" "$actual" >&2
    exit 1
  }
}

none=$'runtime=false\nirc=false\napp=false\ndevice=false\nharness=false\nandroid=false\nlint_variant=none'
irc_test=$'runtime=true\nirc=true\napp=false\ndevice=false\nharness=false\nandroid=false\nlint_variant=none'
app_test=$'runtime=true\nirc=false\napp=true\ndevice=false\nharness=false\nandroid=false\nlint_variant=none'
production_irc=$'runtime=true\nirc=true\napp=true\ndevice=true\nharness=false\nandroid=true\nlint_variant=debug'
production_app=$'runtime=true\nirc=false\napp=true\ndevice=true\nharness=false\nandroid=true\nlint_variant=debug'
device_only=$'runtime=true\nirc=false\napp=false\ndevice=true\nharness=true\nandroid=false\nlint_variant=none'
harness=$'runtime=true\nirc=false\napp=false\ndevice=false\nharness=true\nandroid=false\nlint_variant=none'
signed_release=$'runtime=true\nirc=false\napp=false\ndevice=false\nharness=true\nandroid=true\nlint_variant=none'
native_setup=$'runtime=true\nirc=false\napp=true\ndevice=true\nharness=true\nandroid=true\nlint_variant=debug'
lint_wrapper=$'runtime=true\nirc=false\napp=false\ndevice=false\nharness=true\nandroid=false\nlint_variant=release'
debug=$'runtime=true\nirc=false\napp=true\ndevice=false\nharness=false\nandroid=false\nlint_variant=debug'
release=$'runtime=true\nirc=false\napp=true\ndevice=true\nharness=false\nandroid=true\nlint_variant=release'
all=$'runtime=true\nirc=true\napp=true\ndevice=true\nharness=true\nandroid=true\nlint_variant=release'

assert_paths "$none" README.md docs/testing.md
assert_paths "$none" palettes/index.json palettes/sample/1.motd-palette.json
assert_paths "$none" tools/palette-catalog.py tools/test_palette_catalog.py
assert_paths "$production_app" palettes/index.json app/src/main/kotlin/MainActivity.kt
assert_paths "$irc_test" irc/src/test/kotlin/ParserTest.kt
assert_paths "$app_test" app/src/test/kotlin/RepoTest.kt app/src/testDebug/kotlin/UiTest.kt
assert_paths "$app_test" app/schemas/1.json benchmark/build.gradle.kts benchmark/src/main/kotlin/StartupBenchmark.kt
assert_paths "$production_irc" irc/src/main/kotlin/IrcClient.kt
assert_paths "$production_app" app/src/main/kotlin/MainActivity.kt
assert_paths "$production_app" app/src/main/assets/help.md
assert_paths "$production_app" app/src/main/resources/defaults.properties
assert_paths "$device_only" app/src/androidTest/kotlin/RequiredHeadlessE2eTest.kt
assert_paths "$device_only" app/src/e2e/AndroidManifest.xml
assert_paths "$device_only" test/e2e/hermetic/soju/Dockerfile
assert_paths "$device_only" test/e2e/hermetic/docker-compose.yml
assert_paths "$device_only" test/e2e/hermetic-stack.sh
assert_paths "$none" test/e2e/hermetic/README.md
assert_paths "$production_app" app/src/main/AndroidManifest.xml app/src/main/res/values/strings.xml
assert_paths "$harness" .github/workflows/fuzz.yml
assert_paths "$device_only" .github/workflows/e2e.yml
assert_paths "$device_only" test/e2e/fast-suite.sh
assert_paths "$signed_release" .github/workflows/release.yml
assert_paths "$signed_release" tools/build-signed-release.sh
assert_paths "$signed_release" .github/scripts/CheckApkSigningBlocks.java
assert_paths "$native_setup" .github/actions/setup-native-toolchain/action.yml
assert_paths "$lint_wrapper" tools/android-lint.sh
assert_paths "$debug" app/src/debug/AndroidManifest.xml
assert_paths "$release" app/src/release/AndroidManifest.xml
assert_paths "$release" app/build.gradle.kts
assert_paths "$release" app/lint.xml
assert_paths "$release" app/src/debug/AndroidManifest.xml app/src/release/AndroidManifest.xml
assert_paths "$release" app/src/release/AndroidManifest.xml app/src/debug/AndroidManifest.xml
assert_paths "$production_app" ai-translate/build.gradle.kts
assert_paths "$production_app" ai-nemotron/src/main/cpp/Native.cc
assert_paths "$production_app" third_party/ai/leanmt/src/Model.cc
assert_paths "$production_app" third_party/ai/source.lock
assert_paths "$production_app" app/libs/libbox.aar third_party/sing-box/source.lock
assert_paths "$production_irc" irc/src/test/kotlin/ParserTest.kt app/src/main/kotlin/MainActivity.kt
assert_paths "$all" app/src/play/dependencies.gradle.kts
assert_paths "$all" app/src/testPlay/kotlin/PlayTest.kt
assert_paths "$all" .github/workflows/ci.yml
assert_paths "$all" unknown/runtime.surface
assert_paths "$all" unexpected/runtime.surface
