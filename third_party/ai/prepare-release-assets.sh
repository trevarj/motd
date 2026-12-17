#!/usr/bin/env bash
# Package the pinned local AI runtime sources and extend existing release compliance assets.
set -euo pipefail
export LC_ALL=C
umask 022

root_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
lock_file="$root_dir/third_party/ai/source.lock"
release_tag="${1:-}"
output_dir="${2:-$root_dir/release-assets}"
repository="${GITHUB_REPOSITORY:-}"

fail() {
  echo "$*" >&2
  exit 1
}

[[ -n "$release_tag" && -n "$repository" ]] || {
  echo "usage: GITHUB_REPOSITORY=owner/repo $0 <release-tag> [output-dir]" >&2
  exit 2
}
[[ "$release_tag" =~ ^[A-Za-z0-9._-]+$ ]] || fail "invalid release tag"
[[ "$repository" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || fail "invalid repository slug"

for required in awk find git grep gzip install mkdir mktemp mv rm sha256sum sort tar xargs; do
  command -v "$required" >/dev/null || fail "missing required command: $required"
done

root_inputs=(
  ai-whisper
  ai-nemotron
  ai-text
  ai-translate
  third_party/ai
  settings.gradle.kts
  build.gradle.kts
  app/build.gradle.kts
  gradle/libs.versions.toml
  gradle.properties
  flake.nix
  flake.lock
  .gitattributes
  docs/fdroid.md
  THIRD_PARTY_NOTICES.md
)
git -C "$root_dir" diff --quiet -- "${root_inputs[@]}" || fail "AI release sources have unstaged changes"
git -C "$root_dir" diff --cached --quiet HEAD -- "${root_inputs[@]}" || fail "AI release sources have staged changes"
[[ -z "$(git -C "$root_dir" ls-files --others --exclude-standard -- "${root_inputs[@]}")" ]] || \
  fail "AI release sources contain untracked files"

# shellcheck disable=SC1090
source "$lock_file"
for required in WHISPER_REPOSITORY WHISPER_COMMIT WHISPER_LICENSE WHISPER_LICENSE_FILE \
  TINYASR_REPOSITORY TINYASR_COMMIT TINYASR_LICENSE TINYASR_LICENSE_FILE TINYASR_RUST_VERSION TINYASR_SOURCE_SHA256 \
  TRANSCRIBE_REPOSITORY TRANSCRIBE_COMMIT TRANSCRIBE_LICENSE TRANSCRIBE_SOURCE_SHA256 TRANSCRIBE_CPU_TREE_SHA256 TRANSCRIBE_GGML_COMMIT \
  NEMOTRON_MODEL_REPOSITORY NEMOTRON_MODEL_REVISION NEMOTRON_MODEL_FILE NEMOTRON_MODEL_BYTES NEMOTRON_MODEL_SHA256 NEMOTRON_MODEL_LICENSE \
  NEMOTRON_CHECKPOINT NEMOTRON_CHECKPOINT_REVISION \
  ANDROID_NDK_VERSION CMAKE_VERSION LLAMA_REPOSITORY LLAMA_COMMIT LLAMA_LICENSE LLAMA_LICENSE_FILE \
  LEANMT_REPOSITORY LEANMT_COMMIT LEANMT_LICENSE LEANMT_LICENSE_FILE LEANMT_CPU_TREE_SHA256 \
  LEANMT_SENTENCEPIECE_REPOSITORY LEANMT_SENTENCEPIECE_COMMIT LEANMT_RUY_REPOSITORY LEANMT_RUY_COMMIT \
  LEANMT_CPUINFO_REPOSITORY LEANMT_CPUINFO_COMMIT \
  TEXT_MODEL_REPOSITORY TEXT_MODEL_REVISION TEXT_MODEL_FILE TEXT_MODEL_BYTES TEXT_MODEL_SHA256 TEXT_MODEL_LICENSE; do
  [[ -n "${!required:-}" ]] || fail "source.lock does not define $required"
done
[[ "$WHISPER_COMMIT" =~ ^[0-9a-f]{40}$ ]] || fail "source.lock contains an invalid commit"
[[ "$WHISPER_LICENSE" == MIT ]] || fail "whisper.cpp must remain pinned as MIT licensed"
[[ "$WHISPER_LICENSE_FILE" == third_party/whisper.cpp/source/LICENSE ]] || \
  fail "unexpected whisper.cpp license path"
[[ "$LLAMA_COMMIT" =~ ^[0-9a-f]{40}$ && "$LLAMA_LICENSE" == MIT ]] || fail "invalid llama.cpp pin"
[[ "$LLAMA_LICENSE_FILE" == third_party/llama.cpp/source/LICENSE ]] || fail "unexpected llama.cpp license path"
[[ "$LEANMT_COMMIT" =~ ^[0-9a-f]{40}$ && "$LEANMT_SENTENCEPIECE_COMMIT" =~ ^[0-9a-f]{40}$ &&
   "$LEANMT_RUY_COMMIT" =~ ^[0-9a-f]{40}$ && "$LEANMT_CPUINFO_COMMIT" =~ ^[0-9a-f]{40}$ &&
   "$LEANMT_CPU_TREE_SHA256" =~ ^[0-9a-f]{64}$ && "$LEANMT_LICENSE" == GPL-2.0-or-later ]] || fail "invalid Leanmt pin"
[[ "$LEANMT_LICENSE_FILE" == third_party/ai/leanmt/LICENSE && -f "$root_dir/$LEANMT_LICENSE_FILE" ]] || \
  fail "Leanmt license is missing"
[[ "$TINYASR_COMMIT" =~ ^[0-9a-f]{40}$ && "$TINYASR_LICENSE" == GPL-3.0-or-later ]] || fail "invalid tinyasr pin"
[[ "$TINYASR_SOURCE_SHA256" =~ ^[0-9a-f]{64}$ ]] || fail "invalid tinyasr source checksum"
[[ "$TINYASR_LICENSE_FILE" == third_party/ai/tinyasr/LICENSE && -f "$root_dir/$TINYASR_LICENSE_FILE" ]] || \
  fail "tinyasr license is missing"
[[ "$TRANSCRIBE_COMMIT" =~ ^[0-9a-f]{40}$ && "$TRANSCRIBE_GGML_COMMIT" =~ ^[0-9a-f]{40}$ &&
   "$TRANSCRIBE_SOURCE_SHA256" =~ ^[0-9a-f]{64}$ && "$TRANSCRIBE_LICENSE" == MIT ]] || fail "invalid transcribe.cpp pin"
[[ "$NEMOTRON_MODEL_REVISION" =~ ^[0-9a-f]{40}$ && "$NEMOTRON_CHECKPOINT_REVISION" =~ ^[0-9a-f]{40}$ &&
   "$NEMOTRON_MODEL_BYTES" =~ ^[1-9][0-9]*$ && "$NEMOTRON_MODEL_SHA256" =~ ^[0-9a-f]{64}$ &&
   "$NEMOTRON_MODEL_LICENSE" == OpenMDW-1.1 ]] || fail "invalid Nemotron model pin"
verify_source() {
  local name="$1" relative="$2" expected_commit="$3" expected_repository="$4" license_file="$5"
  local source_dir="$root_dir/$relative" actual_commit parent_commit configured_repository first_line

  [[ -d "$source_dir" ]] || fail "$name submodule is not initialized"
  configured_repository="$(git -C "$root_dir" config -f .gitmodules --get "submodule.$relative.url")"
  [[ "$configured_repository" == "$expected_repository" ]] || fail "$name repository does not match source.lock"
  parent_commit="$(git -C "$root_dir" ls-tree HEAD -- "$relative" | awk '$1 == "160000" && $2 == "commit" { print $3 }')"
  [[ "$parent_commit" == "$expected_commit" ]] || fail "$name gitlink does not match source.lock"
  actual_commit="$(git -C "$source_dir" rev-parse HEAD)"
  [[ "$actual_commit" == "$expected_commit" ]] || fail "$name checkout does not match source.lock"
  [[ -z "$(git -C "$source_dir" status --porcelain=v1 --untracked-files=all)" ]] || \
    fail "$name source checkout is dirty"
  [[ -z "$(git -C "$source_dir" submodule status --recursive)" ]] || \
    fail "$name has nested source submodules that this archive does not yet package"

  [[ -f "$root_dir/$license_file" ]] || fail "$name license is missing"
  git -C "$source_dir" ls-files --error-unmatch LICENSE >/dev/null || fail "$name license is not pinned"
  IFS= read -r first_line < "$root_dir/$license_file"
  [[ "$first_line" == "MIT License" ]] || fail "$name license is not MIT"
  grep -Fq "Permission is hereby granted, free of charge" "$root_dir/$license_file" || \
    fail "$name MIT grant is incomplete"
  grep -Fq 'THE SOFTWARE IS PROVIDED "AS IS"' "$root_dir/$license_file" || \
    fail "$name MIT disclaimer is incomplete"
}

verify_source "whisper.cpp" "third_party/whisper.cpp/source" "$WHISPER_COMMIT" "$WHISPER_REPOSITORY" "$WHISPER_LICENSE_FILE"
verify_source "llama.cpp" "third_party/llama.cpp/source" "$LLAMA_COMMIT" "$LLAMA_REPOSITORY" "$LLAMA_LICENSE_FILE"

mkdir -p "$output_dir"
output_dir="$(cd "$output_dir" && pwd)"
notice_name="motd-${release_tag}-THIRD_PARTY_NOTICES.md"
notice_path="$output_dir/$notice_name"
checksums_path="$output_dir/SHA256SUMS"
compliance_path="$output_dir/release-compliance.md"
libbox_name="motd-libbox-source-${release_tag}.tar.gz"
[[ -f "$output_dir/$libbox_name" && -f "$notice_path" && -f "$checksums_path" && -f "$compliance_path" ]] || \
  fail "prepare the existing licensed release assets before the AI source asset"
awk -v name="$libbox_name" '$2 == name { found = 1 } END { exit !found }' "$checksums_path" || \
  fail "SHA256SUMS does not contain the libbox source entry"

work_dir="$(mktemp -d "${TMPDIR:-/tmp}/motd-ai-source.XXXXXX")"
trap 'rm -rf "$work_dir"' EXIT
package_name="motd-ai-source-${release_tag}"
package_dir="$work_dir/$package_name"
mkdir -p "$package_dir"

copy_tracked() {
  local repository_dir="$1" destination="$2"
  shift 2
  mkdir -p "$destination"
  git -C "$repository_dir" ls-files -z -- "$@" |
    tar --create --file=- --null --directory="$repository_dir" --files-from=- |
    tar --extract --file=- --directory="$destination"
}

copy_tracked "$root_dir" "$package_dir" \
  ai-whisper ai-nemotron ai-text ai-translate third_party/ai THIRD_PARTY_NOTICES.md docs/fdroid.md \
  settings.gradle.kts build.gradle.kts app/build.gradle.kts gradle/libs.versions.toml gradle.properties flake.nix flake.lock .gitattributes
copy_tracked "$root_dir/third_party/whisper.cpp/source" "$package_dir/third_party/whisper.cpp/source" .
copy_tracked "$root_dir/third_party/llama.cpp/source" "$package_dir/third_party/llama.cpp/source" .

whisper_license_sha256="$(sha256sum "$root_dir/$WHISPER_LICENSE_FILE" | awk '{ print $1 }')"
llama_license_sha256="$(sha256sum "$root_dir/$LLAMA_LICENSE_FILE" | awk '{ print $1 }')"
tinyasr_license_sha256="$(sha256sum "$root_dir/$TINYASR_LICENSE_FILE" | awk '{ print $1 }')"
leanmt_license_sha256="$(sha256sum "$root_dir/$LEANMT_LICENSE_FILE" | awk '{ print $1 }')"
cat > "$package_dir/SOURCE-MANIFEST.txt" <<EOF
release-tag=${release_tag}
whisper-repository=${WHISPER_REPOSITORY}
whisper-commit=${WHISPER_COMMIT}
whisper-license=${WHISPER_LICENSE}
whisper-license-sha256=${whisper_license_sha256}
tinyasr-repository=${TINYASR_REPOSITORY}
tinyasr-commit=${TINYASR_COMMIT}
tinyasr-license=${TINYASR_LICENSE}
tinyasr-license-sha256=${tinyasr_license_sha256}
tinyasr-upstream-archive-sha256=${TINYASR_SOURCE_SHA256}
tinyasr-rust-version=${TINYASR_RUST_VERSION}
transcribe-repository=${TRANSCRIBE_REPOSITORY}
transcribe-commit=${TRANSCRIBE_COMMIT}
transcribe-ggml-commit=${TRANSCRIBE_GGML_COMMIT}
transcribe-license=${TRANSCRIBE_LICENSE}
transcribe-upstream-archive-sha256=${TRANSCRIBE_SOURCE_SHA256}
transcribe-cpu-tree-sha256=${TRANSCRIBE_CPU_TREE_SHA256}
nemotron-model-repository=${NEMOTRON_MODEL_REPOSITORY}
nemotron-model-revision=${NEMOTRON_MODEL_REVISION}
nemotron-model-file=${NEMOTRON_MODEL_FILE}
nemotron-model-bytes=${NEMOTRON_MODEL_BYTES}
nemotron-model-sha256=${NEMOTRON_MODEL_SHA256}
nemotron-model-license=${NEMOTRON_MODEL_LICENSE}
nemotron-checkpoint=${NEMOTRON_CHECKPOINT}
nemotron-checkpoint-revision=${NEMOTRON_CHECKPOINT_REVISION}
llama-repository=${LLAMA_REPOSITORY}
llama-commit=${LLAMA_COMMIT}
llama-license=${LLAMA_LICENSE}
llama-license-sha256=${llama_license_sha256}
leanmt-repository=${LEANMT_REPOSITORY}
leanmt-commit=${LEANMT_COMMIT}
leanmt-license=${LEANMT_LICENSE}
leanmt-license-sha256=${leanmt_license_sha256}
leanmt-cpu-tree-sha256=${LEANMT_CPU_TREE_SHA256}
leanmt-sentencepiece-repository=${LEANMT_SENTENCEPIECE_REPOSITORY}
leanmt-sentencepiece-commit=${LEANMT_SENTENCEPIECE_COMMIT}
leanmt-ruy-repository=${LEANMT_RUY_REPOSITORY}
leanmt-ruy-commit=${LEANMT_RUY_COMMIT}
leanmt-cpuinfo-repository=${LEANMT_CPUINFO_REPOSITORY}
leanmt-cpuinfo-commit=${LEANMT_CPUINFO_COMMIT}
text-model-repository=${TEXT_MODEL_REPOSITORY}
text-model-revision=${TEXT_MODEL_REVISION}
text-model-file=${TEXT_MODEL_FILE}
text-model-bytes=${TEXT_MODEL_BYTES}
text-model-sha256=${TEXT_MODEL_SHA256}
text-model-license=${TEXT_MODEL_LICENSE}
android-ndk-version=${ANDROID_NDK_VERSION}
cmake-version=${CMAKE_VERSION}
model-weights=excluded
EOF

is_model_payload() {
  local path="${1,,}"
  case "$path" in
    *.gguf|*.ggml|*.bin|*.spm|*.safetensors|*.ckpt|*.pt|*.pth|*.onnx|*.onnx.gz|*.tzf|*.tzf.gz|*.tflite|*.mlmodel|*.h5|*.hdf5|*.npy|*.npz|*.weights|*.pb|*.tensor|*.engine|*.blob|\
    *.mlmodelc|*.mlmodelc/*|*.mlpackage|*.mlpackage/*|\
    */models/*.zip|*/models/*.tar|*/models/*.tar.gz|*/models/*.tgz|\
    *coreml*.zip|*openvino*.zip|*openvino*.xml)
      return 0
      ;;
  esac
  return 1
}

while IFS= read -r -d '' candidate; do
  if is_model_payload "${candidate#"$package_dir/"}"; then
    rm -rf -- "$candidate"
  fi
done < <(find "$package_dir" -depth \( -type f -o -type l -o -type d \) -print0)

# Verify what is actually going to ship (including all enabled CPU sources,
# vendor license grants and upstream patches), not just the working tree.
(
  cd "$package_dir/third_party/ai/transcribe"
  grep -Fqx "sha:  $TRANSCRIBE_GGML_COMMIT" ggml/UPSTREAM || fail "unexpected transcribe.cpp ggml pin"
  digest="$(find . -type f -printf '%P\0' | sort -z | xargs -0 sha256sum | sha256sum)"
  [[ "${digest%% *}" == "$TRANSCRIBE_CPU_TREE_SHA256" ]] || fail "transcribe.cpp CPU source package does not match source.lock"
)
(
  cd "$package_dir/third_party/ai/leanmt"
  digest="$(find . -type f -printf '%P\0' | sort -z | xargs -0 sha256sum | sha256sum)"
  [[ "${digest%% *}" == "$LEANMT_CPU_TREE_SHA256" ]] || fail "Leanmt CPU source package does not match source.lock"
)

archive_name="${package_name}.tar.gz"
outer_tar="$work_dir/${package_name}.tar"
archive_tmp="$work_dir/$archive_name"
tar --sort=name --mtime='@0' --owner=0 --group=0 --numeric-owner --format=gnu \
  --directory="$work_dir" --create --file="$outer_tar" "$package_name"
gzip -n -9 < "$outer_tar" > "$archive_tmp"

tar --list --gzip --file="$archive_tmp" > "$work_dir/archive-entries.txt"
while IFS= read -r entry; do
  is_model_payload "$entry" && fail "model payload was packaged: $entry"
done < "$work_dir/archive-entries.txt"
for required_entry in \
  "$package_name/SOURCE-MANIFEST.txt" \
  "$package_name/third_party/ai/source.lock" \
  "$package_name/third_party/whisper.cpp/source/LICENSE" \
  "$package_name/third_party/whisper.cpp/source/include/whisper.h" \
  "$package_name/ai-whisper/build.gradle.kts" \
  "$package_name/ai-whisper/src/main/cpp/CMakeLists.txt" \
  "$package_name/third_party/ai/patches/whisper-allocation-failure.cmake" \
  "$package_name/ai-whisper/src/main/cpp/whisper_jni.cpp" \
  "$package_name/ai-whisper/src/main/cpp/tinyasr.cmake" \
  "$package_name/ai-whisper/src/main/cpp/tinyasr_jni.cpp" \
  "$package_name/ai-whisper/src/main/kotlin/io/github/trevarj/motd/ai/whisper/TinyAsrRuntime.kt" \
  "$package_name/third_party/ai/tinyasr/LICENSE" \
  "$package_name/third_party/ai/tinyasr/Cargo.toml" \
  "$package_name/third_party/ai/tinyasr/Cargo.lock" \
  "$package_name/third_party/ai/tinyasr/include/tinyasr.h" \
  "$package_name/third_party/ai/tinyasr/src/lib.rs" \
  "$package_name/ai-nemotron/build.gradle.kts" \
  "$package_name/ai-nemotron/src/main/cpp/CMakeLists.txt" \
  "$package_name/ai-nemotron/src/main/cpp/nemotron_jni.cpp" \
  "$package_name/ai-nemotron/src/main/kotlin/io/github/trevarj/motd/ai/nemotron/NemotronRuntime.kt" \
  "$package_name/third_party/ai/transcribe/LICENSE" \
  "$package_name/third_party/ai/transcribe/THIRD-PARTY-LICENSES.md" \
  "$package_name/third_party/ai/transcribe/ggml/LICENSE" \
  "$package_name/third_party/ai/transcribe/include/transcribe.h" \
  "$package_name/third_party/llama.cpp/source/LICENSE" \
  "$package_name/third_party/llama.cpp/source/include/llama.h" \
  "$package_name/third_party/ai/patches/llama-build-info.cmake" \
  "$package_name/ai-text/build.gradle.kts" \
  "$package_name/ai-text/src/main/cpp/CMakeLists.txt" \
  "$package_name/ai-text/src/main/cpp/text_engine.h" \
  "$package_name/ai-text/src/main/cpp/text_engine.cpp" \
  "$package_name/ai-text/src/main/cpp/text_jni.cpp" \
  "$package_name/ai-text/src/main/kotlin/io/github/trevarj/motd/ai/text/TextRuntime.kt" \
  "$package_name/ai-translate/build.gradle.kts" \
  "$package_name/ai-translate/src/main/cpp/CMakeLists.txt" \
  "$package_name/ai-translate/src/main/cpp/translation_engine.cpp" \
  "$package_name/ai-translate/src/main/cpp/translation_jni.cpp" \
  "$package_name/ai-translate/src/main/kotlin/io/github/trevarj/motd/ai/translate/NativeTranslationRuntime.kt" \
  "$package_name/third_party/ai/leanmt/LICENSE" \
  "$package_name/third_party/ai/leanmt/LICENSE.MPL-2.0" \
  "$package_name/third_party/ai/leanmt/third_party/sentencepiece/LICENSE" \
  "$package_name/third_party/ai/leanmt/third_party/ruy/LICENSE" \
  "$package_name/third_party/ai/leanmt/third_party/ruy/third_party/cpuinfo/LICENSE" \
  "$package_name/ai-whisper/src/main/kotlin/io/github/trevarj/motd/ai/whisper/WhisperRuntime.kt"; do
  grep -Fqx "$required_entry" "$work_dir/archive-entries.txt" || fail "source archive is missing $required_entry"
done

install -m 0644 "$archive_tmp" "$output_dir/$archive_name"
source_sha256="$(sha256sum "$output_dir/$archive_name" | awk '{ print $1 }')"
source_url="https://github.com/${repository}/releases/download/${release_tag}/${archive_name}"

grep -Fq "## Release-specific AI source provenance: ${release_tag}" "$notice_path" && \
  fail "release notice already contains AI source provenance"
cat >> "$notice_path" <<EOF

## Release-specific AI source provenance: ${release_tag}

- Pinned Whisper, tinyasr, transcribe.cpp, llama/GGML and Leanmt sources: [${archive_name}](${source_url})
- AI source archive SHA-256: \`${source_sha256}\`

The archive contains the enabled runtime sources and retained upstream/vendor
license grants, JNI/Kotlin/CMake/Gradle wrappers and pinned source-only rebuild
settings. Optional model/test/binary fixtures are excluded; no imported/downloaded
model weights or precompiled runtime fallback are redistributed.
Model retraining or regeneration is not claimed.
EOF

cat >> "$compliance_path" <<EOF

The optional local AI runtimes use source-built Whisper, tinyasr, transcribe.cpp, llama/GGML and Leanmt.
Their [source archive](${source_url}) (SHA-256: \`${source_sha256}\`) includes
enabled sources and upstream licenses, wrappers and pinned build settings.
It contains no model weights; the optional Qwen (Apache-2.0), Nemotron (OpenMDW-1.1),
and Mozilla Firefox Translations (MPL-2.0) model packs are distributed separately.
Downloaded model retraining/regeneration is not part of this native-runtime corresponding-source claim.
EOF

checksums_tmp="$work_dir/SHA256SUMS"
awk -v archive="$archive_name" -v notice="$notice_name" \
  '$2 != archive && $2 != notice { print }' "$checksums_path" > "$checksums_tmp"
(
  cd "$output_dir"
  sha256sum "$archive_name" "$notice_name"
) >> "$checksums_tmp"
install -m 0644 "$checksums_tmp" "$checksums_path"

echo "$output_dir/$archive_name"
echo "SHA-256: $source_sha256"
