# F-Droid packaging

motd is in fdroiddata. The "New app: motd" merge request
[!43407](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/43407) merged on
2026-08-07, and the metadata now lives on fdroiddata `master` at
[`metadata/io.github.trevarj.motd.yml`](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/io.github.trevarj.motd.yml).
Publication on f-droid.org follows on F-Droid's own timeline: the buildserver
rebuilds each merged `Builds:` entry from source and only then publishes.

This file is the recipe and signing reference. For what happens on each new
release, and for the cases where a human has to touch the metadata, see
[`human-fdroid-update.md`](human-fdroid-update.md).

The package is built from the full source checkout and verified against the
upstream-signed GitHub release APK. F-Droid publishes that upstream signature
only after its unsigned rebuild matches, so GitHub and F-Droid installations
stay update-compatible on the same key.

## Package identity

- Application ID: `io.github.trevarj.motd`
- Source: `https://github.com/trevarj/motd.git`, `subdir: app`, recursive
  submodules
- Use the default Google-free build with no product flavors. Do not pass
  `-PmotdPlay=true`; the opt-in Play build is not an F-Droid build input.
- arm64-v8a only, because that is the only ABI covered by the pinned libbox
  source and manifest.

## Versioning

The version code scheme is `major * 1000000 + minor * 1000 + patch`, which is
monotonic for the project's semantic release range and stays inside Android's
signed 32-bit limit. Release tags use `vMAJOR.MINOR.PATCH`.

Version discovery is automatic. The merged metadata ends with:

```yaml
AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9]+\.[0-9]+\.[0-9]+$
UpdateCheckData:
  gradle.properties|motdVersionCode=(\d+)|.|motdVersionName=([0-9]+\.[0-9]+\.[0-9]+)
CurrentVersion: <latest published versionName>
CurrentVersionCode: <latest published versionCode>
```

F-Droid's `checkupdates` bot matches the newest tag, reads `motdVersionCode` and
`motdVersionName` out of `gradle.properties` at that tag, clones the previous
`Builds:` entry, and resolves the tag to a full 40-character commit SHA. Every
`commit:` field must be that full SHA; a branch name or abbreviated SHA is not
accepted.

Each build re-supplies those values plus the source commit before the source
scan:

```yaml
prebuild:
  - printf '\nmotdVersionName=%s\nmotdVersionCode=%s\nmotdSourceCommit=%s\n' "$$VERSION$$" "$$VERCODE$$" "$$COMMIT$$" >> ../gradle.properties
```

## The merged recipe

This is the shape of the latest merged `Builds:` entry. Treat the fdroiddata
file as authoritative; this copy exists so a recipe change can be diffed against
the source tree.

```yaml
  - versionName: 0.12.5
    versionCode: 12005
    commit: 43d009e17a906434f1e41b3ac89dd7992e0c898d
    subdir: app
    submodules: true
    sudo:
      - apt-get update
      - apt-get install -y golang-go make unzip
    gradle:
      - foss
    srclibs:
      - go@go1.25.12
    rm:
      - app/libs/libbox.aar
      - app/src/google
      - firebase
      - third_party/gomobile/internal/binres/testdata/bootstrap.bin
      - third_party/sing-box/source/clients/android/settings.gradle.kts
      - third_party/whisper.cpp/source/models
      - third_party/llama.cpp/source/models
    prebuild:
      - printf '\nmotdVersionName=%s\nmotdVersionCode=%s\nmotdSourceCommit=%s\n' "$$VERSION$$"
        "$$VERCODE$$" "$$COMMIT$$" >> ../gradle.properties
      - sdkmanager "platforms;android-23"
      - sdkmanager "platforms;android-37.1" "build-tools;36.0.0"
      - source ../third_party/ai/source.lock && sdkmanager "cmake;$CMAKE_VERSION"
    build:
      - pushd "$$go$$/src"
      - ./make.bash
      - popd
      - export GOROOT="$$go$$"
      - export PATH="$$go$$/bin:$PATH"
      - export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
      - export LIBBOX_OUTPUT_DIR="$PWD/build/generated/libbox"
      - export LIBBOX_NDK_HOME="$$NDK$$"
      - export LIBBOX_PATCH_NDK_HOST_TOOLS=0
      - ../third_party/sing-box/build-libbox.sh
    preassemble:
      - :app:verifyAiNativeArtifacts
    ndk: 28.2.13676358
    gradleprops:
      - motdLibboxSource=true
      - motdLibboxAar=build/generated/libbox/libbox.aar
      - motdLibboxManifest=build/generated/libbox/libbox-v1.13.12.manifest
```

API 23 is required by gomobile. The app compiles against Android SDK 37.1 with
build-tools 36.0.0. SDK CMake `3.31.6` is installed from the pin in
`third_party/ai/source.lock`. The buildserver supplies OpenJDK 21, so the recipe
selects it with `JAVA_HOME` instead of installing a JDK.

## The flavor collapse, as a worked example

The bot copies the previous entry verbatim, so a source-tree change that
invalidates any recipe field has to be applied by hand in a merge request. The
0.13.1 entry is the reference case for what that looks like.

The commit "build: remove Firebase/FCM and collapse the distribution flavor"
deletes the `distribution` flavor dimension, `app/src/google/`, `app/src/foss/`,
and `firebase/`, so the first release containing it needed two changes:

- `gradle: yes` instead of `gradle: [foss]`. `assembleFossRelease` no longer
  exists, so the copied entry would have failed outright.
- `rm:` reduced to `app/libs/libbox.aar`,
  `third_party/gomobile/internal/binres/testdata/bootstrap.bin`, and
  `third_party/sing-box/source/clients/android/settings.gradle.kts`. The
  `app/src/google` and `firebase` paths are gone.

Everything else carried over untouched. That went out as
[!45080](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/45080), whose
pipeline passed `fdroid lint`, `fdroid rewritemeta`, `fdroid build`, and the
`check apk` reproducibility comparison against the upstream-signed APK. v0.13.0
predates the collapse and was skipped rather than backfilled.

The published release asset keeps the name `motd-<tag>-foss.apk` because the
`Binaries:` line pins it; only the Gradle-derived input path changed.

## Native source build

F-Droid's `rm` step removes the checked-in libbox AAR and the upstream
whisper.cpp/llama.cpp model-fixture directories before scanning, while retaining
runtime sources and vendor licenses. The pinned llama.cpp `models` directory
includes tokenizer GGUF fixtures; the runtime build does not require them.
The external fdroiddata recipe must add `third_party/llama.cpp/source/models`
to `rm`; this repository documentation does not apply that remote change.
The libbox `build` step runs after scanning and source-tarball creation and
regenerates its AAR from recursively initialized submodules and F-Droid's pinned
Go toolchain. Gradle builds Whisper, tinyasr, Nemotron, text and compact translation libraries from source,
and the `preassemble` task asserts the exact native packaging contracts.

The separate `:ai-nemotron` library statically links the vendored transcribe.cpp
CPU runtime, with its own patched GGML and no external fetch. The Android ABI
baselines do not require ARM dot-product or x86 AVX instructions. No additional
F-Droid `srclibs`, scanner exclusions, or model files are needed. To reproduce
`third_party/ai/transcribe` from `third_party/ai/source.lock`, verify the SHA-256
of `https://codeload.github.com/handy-computer/transcribe.cpp/tar.gz/$TRANSCRIBE_COMMIT`
against `TRANSCRIBE_SOURCE_SHA256`. From the extracted root retain `LICENSE`,
`THIRD-PARTY-LICENSES.md`, `CMakeLists.txt`, `include/`, `src/`, `patches/ggml/`,
`ggml/{LICENSE,UPSTREAM,CMakeLists.txt,cmake/,include/}`, all files directly in
`ggml/src/` and its `ggml-cpu/` subtree. GGML already includes upstream's
patches; do not apply them again. CMake and release packaging check this
source subset against `TRANSCRIBE_CPU_TREE_SHA256`.

The separate `:ai-translate` library statically links the vendored Leanmt CPU
runtime, SentencePiece, Ruy and cpuinfo into `libmotd_translate.so` for the
same Android ABIs. The checked-in CPU sources are verified against
`LEANMT_CPU_TREE_SHA256` in `third_party/ai/source.lock` and are built offline
with the same pinned CMake and NDK. No additional F-Droid `srclibs`, scanner
exclusions, model packs, or binary dependencies are needed.

Before the offline build, the external recipe must provision the Rust version
pinned as `TINYASR_RUST_VERSION` in `third_party/ai/source.lock`, including the
`aarch64-linux-android` and `x86_64-linux-android` standard libraries, and expose
that toolchain's `bin` directory to Gradle through `MOTD_RUST_TOOLCHAIN_BIN`.
The repository vendors the tinyasr source without model weights; Cargo builds
it offline. Verify APK reproducibility on the updated F-Droid buildserver
before publishing.

Go must be built from the exact `go1.25.12` source commit
`d80d9a98f7e3a8f9b3a82d2c6079f84eb1101d46` with `src/make.bash`; a Nixpkgs
compiler of the same version can change native layout and fail verification.

The application checkout pins sing-box and gomobile as Git submodules. The
sing-box checkout in turn pins its Android client submodule, so F-Droid's
recursive submodule initialization supplies all three exact revisions without
custom `srclibs` metadata for them. Their revisions are also recorded in
[`third_party/sing-box/source.lock`](../third_party/sing-box/source.lock).
The source builder verifies each checkout, requires Go `1.25.12` and OpenJDK 21,
validates NDK `28.2.13676358`, and rejects any JNI entry other than
`jni/arm64-v8a/libbox.so`. Go fetches the checksummed modules needed by the
normal build; no redundant `go mod download` step is required. The shared
F-Droid NDK is validated but not patched.

The source builder now binds the complete upstream libbox package directly with
the feature/linker pins in `source.lock`: `with_utls,with_clash_api,badlinkname,
tfogo_checklinkname0`, API 23, and `-Wl,--pack-dyn-relocs=android` through Go's
external linker. It omits unused Naive/Cronet, Tailscale, QUIC, WireGuard, and
gVisor features, not the SOCKS/VLESS/REALITY/uTLS/WebSocket/TLS paths or command
server bridge. APS2 relocations work below the app's unchanged API 26 minimum;
no RELR or new F-Droid toolchain/recipe step is required. The generated manifest
records the exact tags and flags. The complete-source asset includes the wrapper's
gomobile environment fix and host smoke, while upstream checkouts are restored.

The Gradle verifier stays strict for normal GitHub builds: the tracked AAR must
match its pinned SHA-256. `motdLibboxSource=true` relaxes only that
byte-for-byte comparison for a source rebuild; the manifest hash, libbox version
(`v1.13.12`), arm64 ABI, and exact JNI contents are still checked.

## Reproducible signing

The fdroiddata metadata references the upstream release APK and pins the release
certificate:

```yaml
Binaries: https://github.com/trevarj/motd/releases/download/v%v/motd-v%v-foss.apk
AllowedAPKSigningKeys: 4104a03bbc48942df8346fbd331f7761d13f68af4a2ff4d14f730e501ce728c3
```

`Binaries:` is templated with `v%v` and needs no per-version edit.
`AllowedAPKSigningKeys` must never change between versions.

The release workflow derives both Android version fields from
`gradle.properties` and rejects a mismatched tag. Keep the release keystore and
its backups safe: changing the key would prevent installed copies from receiving
updates from either distribution channel, and would break the F-Droid pin.

The Android build disables AGP dependency metadata in APKs and bundles. F-Droid
rejects that extra signing block; dependency provenance remains available in the
pinned fdroiddata recipe and the release's complete libbox source bundle.

## Store listing and changelogs

F-Droid reads the listing from `fastlane/metadata/android/en-US/` in this
repository, not from fdroiddata: `title.txt`, `short_description.txt`,
`full_description.txt`, `images/`, and one `changelogs/<versionCode>.txt` per
release. A missing changelog file means an empty "What's New" for that version,
so add it before tagging (see [`.agents/releases.md`](../.agents/releases.md)).

## FOSS boundary

F-Droid and GitHub use the same default build without Play SDKs. For the first
release containing the opt-in Play update and translation libraries, add
`app/src/play` and `app/src/testPlay` to that version’s F-Droid `rm:` list before
the source scan. Keep the existing removals. The Play dependencies, overlay,
implementation and SDK tests are not needed for the reproducible stock build.
See [the recipe update procedure](human-fdroid-update.md#4-intervene-when-the-recipe-itself-changed).

Check that the stock runtime classpath is Google-free:

```sh
if nix develop -c ./gradlew :app:dependencies --configuration releaseRuntimeClasspath | rg -i 'firebase|play-services|com\.google\.mlkit|com\.google\.android\.play:|embedded-fcm'; then
  echo "Google-only dependency reached the runtime classpath" >&2
  exit 1
fi
```

Adding another ABI requires a new source build, artifact verification, and an
explicit metadata update.

## Local metadata checks

Run these from an fdroiddata checkout. `fdroidserver` is not in the project
flake; invoke it with `nix shell` rather than editing `flake.nix`:

```sh
nix shell nixpkgs#fdroidserver -c fdroid readmeta io.github.trevarj.motd
nix shell nixpkgs#fdroidserver -c fdroid lint io.github.trevarj.motd
```

`fdroid build --test --verbose io.github.trevarj.motd:<versionCode>` exercises
the provisioned Go, JDK, NDK, SDK, and offline module cache, so it is expected
to run on an F-Droid buildserver rather than locally.
