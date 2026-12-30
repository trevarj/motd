# Testing and verification

Run all Gradle commands through the repository Nix shell with
`nix develop -c bash ./gradlew ...` (invoke the wrapper with the pinned Bash).
For changed behavior, run the nearest relevant unit test method in each affected
module. Add or update a regression, or name the existing method that exercises
the changed branch. A production compile or a source-only review is not a test.

For UI changes, if a device is available, install the changed debug build using
the [serial-targeted debug install workflow](../docs/human-developing.md#debug-device-install),
use ADB for a quick check, and inspect a fresh screencapture. Otherwise, report
visual testing as unverified and leave it to the user. Do not boot an emulator
solely for a routine check.
Add an emulator test covering the main journey of a large new feature and update
affected `RequiredHeadlessE2eTest` journeys. Hosted CI runs them.

## Before committing or pushing

1. Map changed files through `tools/ci-paths.sh` and the command matrix below;
   include consumers of changed interfaces, DI, signatures, and resources, not
   just edited source files.
   Shared rendering or paging changes must include existing consumer regressions,
   not only newly added tests for the changed feature.
2. Run the local checks in the matrix, including regressions in affected consumers.
   A filtered test run still compiles the entire test source set and its dependencies.
3. For Kotlin/Gradle changes run **root** `ktlintCheck`, not only
   `:app:ktlintCheck`: other modules and root scripts can fail Required CI.
   If applying `ktlintFormat`, scope the diff to your work and run it separately
   before checking so the checks cannot read pre-format inputs.
   Run `git diff --check` and, for staged changes, `git diff --cached --check`.
4. Record which checks actually completed. If an earlier Gradle task fails,
   trailing tasks are not verified; fix it and run the remaining checks.
   Report skipped or blocked checks explicitly, never as passing.
5. Before a direct push, install the [repository-local hook](#enforced-local-pre-push-gate).
   Do not push known failures or unrelated changes while CI is red. Check a fix
   locally, then require the exact candidate's hosted `Required CI / gate`
   before merge/release or declaring CI green. Inspect a failing job's existing
   logs and artifacts immediately; don't wait for `gate` or rerun to confirm.

Ordinary local Nix development shells limit Gradle to two workers without
cross-project parallelism, JVM processor-sized pools to two CPUs, and each native
Ninja build to a shared two-job compile/link pool. Their Gradle and Kotlin daemon
heaps remain capped at 4 GiB each. The light hook overrides these defaults only
for its invocation with the tighter limits below. Neither policy is an aggregate
OS resource quota; hosted builds retain their existing settings.

## Command matrix

Prefix Gradle tasks with `nix develop -c bash ./gradlew` and append `--stacktrace`.
Rows are additive. The last column is hosted coverage or explicit local diagnosis,
**not** a list of extra checks to run before every commit.

| Changed surface | Local before commit or push | Hosted or on demand |
| --- | --- | --- |
| Documentation only | `git diff --check`; check links, commands, and referenced paths | Path classifier and stable gate |
| Kotlin or Gradle | Root `ktlintCheck` plus affected production compilation and rows below | Required CI for classified paths |
| Workflow, CI path rules, shell harness/config | Inspect [path classifier](../tools/ci-paths.sh); `nix develop -c actionlint` for workflows; `nix develop -c bash ./test/e2e/validate.sh` and relevant dry run for harness changes | Applicable CI tiers |
| IRC parser/client/transport | `:irc:compileKotlin` and nearest `:irc:test` method; include affected app consumers | `:irc:test` |
| App code, DI, resources or build configuration | `:app:compileDebugKotlin` and nearest `:app:testDebugUnitTest` method | `:app:assembleDebug`, `:app:compileDebugUnitTestKotlin`, full app tests and applicable E2E/packaging |
| App `test` or `testDebug` | Nearest affected unit/Robolectric method | Full `:app:testDebugUnitTest` |
| `androidTest`, E2E journey or interface used there | Update affected journey; run nearest relevant local behavior regression | `:app:compileE2eAndroidTestKotlin` for diagnosis, or `:app:assembleE2e :app:assembleE2eAndroidTest`; debug compilation does not cover instrumentation |
| Android production code, resources, manifest or config | Affected production compilation above | `nix develop -c bash ./tools/android-lint.sh` checks debug sources with warnings as errors. Use `MOTD_LINT_VARIANT=release` for release overlays and `MOTD_LINT_TEST_SOURCES=true` to include test sources. |
| Native AI modules | `:ai-whisper:compileDebugKotlin` or `:ai-text:compileDebugKotlin` as affected, plus nearest affected behavior method | Module `assembleDebug` / `lintDebug` for diagnosis; hosted APK/native verification |
| Macrobenchmark | Check affected production code and regressions; consult the [benchmark guide](../benchmark/README.md) for fixture and device requirements | App CI compiles `:benchmark:compileBenchmarkKotlin`; it does not measure timings |
| Room entities, schema or migrations | Nearest database regression; review and commit generated `app/schemas` changes | App CI rejects modified or untracked schemas |
| Cross-module or release-sensitive work | Nearest affected unit methods in each module; for a release also follow [release preflight](releases.md#preflight) | Signed packaging/native verification |

For hosted journey changes, inspect `test/e2e/hermetic-stack.sh` and its
`test/e2e/hermetic/` configuration. Required CI uses that fixture, not the native
`local-stack.sh` development stack. Verify protocol identity/capability assumptions
against the actual fixture, not just a profile label or successful APK compilation.

To target one unit test method:

```sh
nix develop -c bash ./gradlew :app:testDebugUnitTest \
  --tests '<fully-qualified-class.method>' --stacktrace
```

Use `:irc:test` instead for protocol tests. These filters narrow execution, not
compilation of the test source set and its dependencies. Release visual checks
use the x86_64 `:app:assembleE2e` APK instead.

App test JVMs export `java.base/jdk.internal.access` to unnamed modules in
`app/build.gradle.kts` so Robolectric 4.17's FileDescriptor interceptor can use
`SharedSecrets` on JDK 21. No broader module opens are needed for this access.
Required CI runs the unfiltered app test task with two workers, each using two
processors. Workers still recycle after five classes to limit shared native
Compose state. Local test runs still default to one test worker.
Robolectric uses Maven Central at `repo.maven.apache.org`. The Required CI app
job caches its instrumented SDKs and fetches missing jars with retries and
checksum verification before tests, so a rate limit does not fail each test
class separately. When adding an SDK to tests or updating Robolectric, keep
the SDK coordinates in `ci.yml` in sync with Robolectric's `DefaultSdkProvider`.

Native text-selection gesture tests use SDK 26: Robolectric's API 28+ magnifier can fail during
surface teardown. Keep production selection unchanged. Use `ShadowWindowManagerImpl.views`
to inspect native toolbar windows on SDK 26; `WindowInspector` requires API 29.

## Behavior-test arrangements

Arrange the state needed for the behavior under test. Use stable action tags and
typed navigation targets rather than translated display labels. Give generic editor operations
explicit input trees; rely on stock defaults only in default/reset tests. Reuse
existing local helpers rather than adding a second generic fixture framework.
Before holding repository reads for a later `ChatViewModel` action, await
`entryPreparationReady.first { it }` so entry initialization cannot consume the
action's read barrier.
For native-slot hosts using real IO, await registered host state before presenting.
`advanceUntilIdle()` does not drain teardown suspended outside the test scheduler.
For exact-jump completion, await the real `onJumpHandled` callback; a cleared
jump target can precede asynchronous message resolution.
For timeline geometry across navigation, settle IME insets to the same state
before capturing the baseline and comparing the restored viewport.

Keep security, persistence, migration, accessibility, and legitimate boundary
assertions; remove coupling to incidental wording, catalog size, or default-menu
layout outside tests of those contracts.
For failure mappings, assert category-keyed expectations rather than enum order;
shared runtime categories must each retain an explicit expected result.

## Enforced local pre-push gate

Direct pushes require the repository-local Git hook. Install it once per clone:

```sh
nix develop -c bash tools/install-pre-push-hook.sh
```

The installer preserves unknown hooks and custom hook configurations. It pins the
wrapper's Bash interpreter, including on hosts without `/usr/bin/env`. Git invokes
it automatically before pushes. Do not use `--no-verify` to bypass it.

The hook validates the actual pushed refs, peels tags, and requires each candidate
to match the current clean committed `HEAD`. It checks the union of exact remote-old
endpoint diffs, not a merge-base or potentially stale `origin/main`. New refs or
unavailable remote commits select all light checks; deletions need no build.

`tools/ci-paths.sh` scopes the light local checks without changing hosted CI.
After validating the pushed paths, the hook runs the applicable tool checks in
one pinned Nix shell. It keeps shell/workflow syntax checks, palette validation
and its Python checker regressions, and applicable harness validators.
Kotlin/runtime changes run root formatting checks and affected production compilation (`:irc:compileKotlin`
and/or `:app:compileDebugKotlin`) in one Gradle invocation.
That invocation uses one worker, no parallel execution, a 2 GiB Gradle heap,
`ActiveProcessorCount=1`, in-process Kotlin compilation, and a single-use daemon
with no persistent Gradle or separate Kotlin daemon. These hook-only overrides
retain the Nix SDK/aapt2 flags; the heap cap is not a total-RAM guarantee.

Set `MOTD_PREPUSH_HOSTED_GRADLE=1` on a push or manual preflight to run those
Gradle checks only in GitHub Actions. The installed hook still checks refs,
whitespace, shell and workflow syntax, palettes, and applicable harnesses.
Dispatch full Required CI on the pushed branch if its normal push does not
run all required checks. Verify the exact commit before promotion to `main`.

Full tests, Android lint, APK/native packaging and verification, test/E2E source
compilation, and emulator journeys remain hosted CI responsibilities. The hook
never builds or signs an APK, installs to a device, or starts an emulator.
Targeted behavior tests and authorized actual-device UI smoke checks before
handoff remain required as described above; the hook does not replace them.

Manual diagnostics use `bash tools/prepush.sh [BASE ...]`; the script enters Nix itself.
Without bases, `MOTD_PREFLIGHT_BASE` or `origin/main` is used; `--all` forces every
light check. Failed checks stop the push. Fix and commit failures before trying again.

## Signed release packaging

For explicit on-demand release-build or packaging-failure diagnosis, exercise the
same bounded signed build that Required CI and publication use:

```sh
nix develop -c bash ./tools/build-signed-release.sh --ci-key
```

The explicit CI mode creates and removes a disposable keystore and refuses an
existing signing environment. Its APK is test-signed, not for distribution.
Without `--ci-key`, all four production signing variables are required. The helper
builds only the release variant, verifies its native contents and cryptographic
signature, and rejects forbidden signing-block metadata. Hosted CI runs it for
app-tier changes; the light pre-push hook does not. On GitHub-hosted runners,
both CI and publication give the packaging Gradle JVM a 6 GiB heap for APK
compression, while the Kotlin daemon stays capped at 4 GiB. Local limits
are unchanged.

Packaging and debuggable E2E journeys do not prove that ART accepts release DEX.
On an authorized connected device, check the actual non-debug APK without
installing it or clearing app data:

```sh
nix develop -c bash tools/verify-release-dex.sh "$SERIAL" app/build/outputs/apk/release/app-release.apk
```

The check loads `ChatScreenKt` through device ART using temporary shell-owned
files. A known-bad APK must reproduce its specific verifier error before using
this as differential regression evidence. This is class-verification coverage,
not a full chat UI journey; updating the official installation requires its
production signing key.

Hosted CI independently selects app tests, signed release packaging, lint, and
device journeys. `android-lint` checks one variant's app sources: debug for
ordinary app changes, release for release-sensitive changes and full manual
dispatches. `headless` verifies the x86_64 APK it installs. The manual
[Debug APK workflow](../.github/workflows/nightly-build.yml) verifies the arm64
debug APK and dual-ABI native libraries before uploading the APK.

For explicit local diagnosis of debug and E2E native artifacts:

```sh
nix develop -c bash ./gradlew --no-daemon --no-parallel --max-workers=2 \
  :app:verifyAiNativeArtifacts --stacktrace
```

## Deterministic generated tests

Generated tests default locally to checked-in regressions plus eight generated
cases per target. Required CI explicitly selects the PR workload and replaces the
seed with the candidate commit; `.github/workflows/fuzz.yml` selects the larger
nightly profile.

The nightly workflow runs one fresh-seed shard for each module. The IRC shard
covers 200,000 parser cases and 75,000 mapper cases. The app shard covers 75,000
presentation cases, 1,500 canonical-timeline cases with 128 operations each,
and 500 EventProcessor cases. Job summaries report effective counts, index
ranges, and any manual overrides.

- `MOTD_FUZZ_SEED=<text>` selects an exact seed.
- `MOTD_FUZZ_CASE=<index>` replays one independently seeded case.
- `MOTD_FUZZ_PROFILE=pr|nightly` selects a hosted workload; unset uses the local workload.
- `MOTD_FUZZ_CASES=<count>` and `MOTD_FUZZ_STEPS=<count>` override campaign size.
  Only positive values apply (`0` falls back to the selected profile).
- `MOTD_FUZZ_SHARD=<zero-based index>` offsets generated case indices by one
  configured case-count, allowing parallel jobs to cover disjoint cases under
  the same reproducible seed. Exact `MOTD_FUZZ_CASE` replay ignores the shard.

Failures print an exact Nix/Gradle replay command and write the generated
operation trace below the module's `build/fuzz-failures/` directory. Minimize a
real failure into a named JUnit regression and retain its target, generator
version, seed, case, and fixture in that module's
`src/test/resources/fuzz/regressions.tsv` file.

## Device and E2E selection

- Release-only emulator visuals, private captures, and warm-loop requirements
  live in [release preflight](releases.md#preflight). Routine UI work uses the
  serial-targeted ADB check above, not a local `fast` or `full` suite.
- `.github/workflows/ci.yml` owns the complete required gate. Its `headless` job runs exactly
  four isolated `@FastHeadlessE2e` methods on API 36 Pixel 6 AOSP, while the parallel
  component tier runs fixture-free Compose/UI tests through `:app:testDebugUnitTest` under
  Robolectric. Documentation-only
  changes run the path classifier and stable gate without booting Android jobs.
  An `action_required` external-PR run is not evidence; obtain approval and
  require the exact candidate or integration SHA to pass before merging.
- Hardware- or OS-integration evidence may require physical-device validation
  beyond the quick ADB check; obtain explicit maintainer authorization first.
- Reproduce the focused CI suite with `./test/e2e/headless.sh fast` only for
  explicitly requested E2E diagnosis, not routine task validation.
- For explicitly requested ZNC diagnosis (SASL, two clients, reconnect gaps or
  native playback), use `test/e2e/znc-stack.sh`. Its TLS endpoint is adb-reversed
  at `127.0.0.1:6698`; see the [native ZNC fixture](../test/e2e/README.md#native-znc-fixture)
  for credentials, commands, and expected capability degradation.
- Fixture-free Compose/component tests live in `app/src/testDebug` and run with
  `:app:testDebugUnitTest`; only real-stack journeys and their support remain in `androidTest`.
- `test/e2e/fast-suite.sh` is the canonical fast-suite launcher and fixture
  argument source for local direct instrumentation and connected CI. Do not duplicate its
  annotation or fixture arguments in workflow YAML.
- Use `test/e2e/runbook.sh` for multi-screen interaction and crash sweeps. The
  local headless `full` command runs A-H/J/V/R before teardown phase I on the isolated emulator;
  the exhaustive hosted runbook is manual-only, while scheduled proxy and ZNC probes stay enabled.
- Use `:app:assembleE2e` only for x86_64 emulator testing. It deliberately
  excludes the arm64-only embedded libbox core and is not representative of
  obfuscation support.

For focused release visual checks or explicitly debugging CI E2E, follow
[`../test/e2e/README.md`](../test/e2e/README.md) for setup and owned-session teardown.
Never point the destructive E2E reset flow at the release application id.

### Surface-effects graphics coverage

`SettingsHomeAndPrimitivesUiTest` owns fixture-free native-graphics regressions:
`admissionGateIsCapturedBeforeTranslucentConsumersCanReplayMessages` checks the
root capture's admission gate; `productionFabPreservesShapeAndContentAtZeroFullAndMasterOffOpacity`
checks FAB opacity branches, shape, foreground color, and clicks.
`productionFabUsesRawPageWithoutCapturingItselfAndMasterRestoresPixels` and
`rootOverlayFabBlursBothPanesWithoutCapturingItself` retain raw-source/root-overlay
coverage. `nativeBackdrop_composerCompletion_parentReplay_motion_and_sharp_rows`
checks the real nick, command and emoji completion popup against wallpaper and
timeline sources, including movement, blur, clipping, sharp text and row clicks.
`nativeBackdrop_autocomplete_opaque_glass_zero_and_tintFallback_preserve_shape_foreground_and_clicks`
checks native opaque fills, glass, zero opacity, and missing-capture/API 30 tint fallbacks,
including shape, foreground and clicks on API 30/34.
Use a trailing `*` when filtering multi-SDK methods so Robolectric's `[SDK]`
variants run alongside the unsuffixed default SDK.
The `nativeBackdrop_dropdown_crossWindow_static_motion_and_sharp_foreground`,
`nativeBackdrop_modalSheet_crossWindow_static_and_native_motion`, and
`nativeBackdrop_menuInsideSheet_parentFallback_and_content_updates` regressions
retain popup/sheet alignment, sharp foreground, and parent-source fallback.

Robolectric native captures do not prove HWUI shadow compositing, autonomous
producer/consumer window-frame delivery, or physical-display presentation.
Use focused on-device or release-emulator checks for those hardware-specific
behaviors; ordinary fixture-free instrumentation tests are not part of this tier.

