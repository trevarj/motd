#!/usr/bin/env bash
set -euo pipefail

paths=("$@")
[ "${#paths[@]}" -gt 0 ] || mapfile -t paths

runtime=false
irc=false
app=false
device=false
harness=false
android=false
lint_variant=none

select_debug_lint() {
  if [ "$lint_variant" = none ]; then
    lint_variant=debug
  fi
}

shipping_app() {
  runtime=true
  app=true
  device=true
  android=true
}

all_tiers() {
  shipping_app
  irc=true
  harness=true
  lint_variant=release
}

for path in "${paths[@]}"; do
  [ -n "$path" ] || continue
  case "$path" in
    app/src/main/*|app/libs/*)
      shipping_app; select_debug_lint
      ;;
    app/src/release/*|app/build.gradle.kts|app/lint.xml)
      shipping_app; lint_variant=release
      ;;
    app/src/debug/*)
      runtime=true; app=true; select_debug_lint
      ;;
    irc/src/main/*|irc/build.gradle.kts)
      shipping_app; irc=true; select_debug_lint
      ;;
    app/src/play/*|app/src/testPlay/*)
      # Keep stock validation conservative; Play itself is built by the manual Play AAB workflow.
      all_tiers
      ;;
    *.md|LICENSE|docs/*|site/*|screenshots/*|fastlane/metadata/*)
      ;;
    palettes/*|tools/palette-catalog.py|tools/test_palette_catalog.py)
      ;;
    irc/src/test/*)
      runtime=true; irc=true
      ;;
    # Compile the Macrobenchmark source in the app job; run timings on device.
    benchmark/*)
      runtime=true; app=true
      ;;
    app/src/test/*|app/src/testDebug/*|app/schemas/*)
      runtime=true; app=true
      ;;
    app/src/androidTest/*|app/src/e2e/*|test/e2e/*|.github/workflows/e2e.yml)
      runtime=true; device=true; harness=true
      ;;
    ai-whisper/*|ai-nemotron/*|ai-text/*|ai-translate/*|third_party/ai/*|third_party/whisper.cpp/*|third_party/llama.cpp/*|third_party/sing-box/*|third_party/gomobile|third_party/gomobile/*)
      shipping_app; select_debug_lint
      ;;
    .github/workflows/ci.yml)
      all_tiers
      ;;
    .github/actions/setup-native-toolchain/*)
      shipping_app; harness=true; select_debug_lint
      ;;
    .github/workflows/release.yml|tools/build-signed-release.sh|.github/scripts/CheckApkSigningBlocks.java)
      runtime=true; android=true; harness=true
      ;;
    tools/android-lint.sh)
      runtime=true; harness=true; lint_variant=release
      ;;
    .github/workflows/*|.github/actions/*|tools/ci-paths.sh|tools/prepush.sh|tools/pre-push-hook.sh|tools/install-pre-push-hook.sh|tools/test-prepush.py|flake.nix|flake.lock|.envrc)
      runtime=true; harness=true
      ;;
    build.gradle.kts|settings.gradle.kts|gradle.properties|gradlew|gradlew.bat|gradle/*)
      all_tiers
      ;;
    *)
      # Unknown runtime surface: spend resources rather than silently lose coverage.
      all_tiers
      ;;
  esac
done

printf 'runtime=%s\nirc=%s\napp=%s\ndevice=%s\nharness=%s\nandroid=%s\nlint_variant=%s\n' \
  "$runtime" "$irc" "$app" "$device" "$harness" "$android" "$lint_variant"
