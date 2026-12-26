# Release runbook

Only cut or alter a release when the user explicitly requests it. The current
automation in [release.yml](../.github/workflows/release.yml) is authoritative.

## Preflight

1. Inspect the branch, status, staged diff, and recent tags. Do not include
   unrelated work or assume uncommitted user changes should be released.
   When releasing the latest feature work, reconcile its pending changes with the
   candidate before tagging; never silently publish an older committed implementation.
2. Confirm the approved `v<semver>` tag is unused locally and remotely. Check
   that the four GitHub signing secrets are configured **by name only**:
   `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
3. Set `motdVersionName` and `motdVersionCode` in [gradle.properties](../gradle.properties).
   Include a nonempty `fastlane/metadata/android/en-US/changelogs/<motdVersionCode>.txt`
   with the bump in the candidate commit: the same user-facing text (under 500
   characters) appears in the GitHub release and on F-Droid.
4. Run the nearest local checks from [testing.md](testing.md). Only when
   cutting a release, also perform focused actual-emulator visual verification:
   inspect fresh screenshots of changed surfaces, exercise changed UI
   interactions, and capture/inspect a short MP4 for interaction/navigation
   transitions. Inspect the rendered states and both sides of transitions, not
   just capture-file existence. Reuse an owned warm emulator and its app data
   via the [visual warm loop](../test/e2e/README.md#focused-visual-warm-loop).
   Keep captures private and out of tracked screenshots; report concrete
   blockers and unverified behavior. Routine fixes do not run the release loop.
   Do not duplicate hosted release parity or run full local emulator E2E suites.
5. Push the prepared candidate with the required local hook. Before tagging,
   verify that the exact SHA passed **all** Required CI tiers, including `headless`,
   `android-lint`, `android-preview`, `gate`, and the `android` job's
   **Build and verify signed release APK** step.
   A path-filtered green gate with a skipped tier is insufficient. If needed,
   dispatch [full Required CI](../.github/workflows/ci.yml) for the branch holding
   the candidate (on main: `nix develop -c gh workflow run ci.yml --ref main`).
   Check the run's actual SHA and results; a later commit on main is not evidence.

## Cut the release

From a clean checkout at the verified candidate, set `TAG` to the approved
`v<semver>` and `CANDIDATE_SHA` to that exact CI-verified commit. Create and
push only its GPG-signed tag:

```sh
git tag -s "$TAG" "$CANDIDATE_SHA" -m "$TAG"
git push origin "refs/tags/$TAG"
```

The workflow requires the tag to match `v<motdVersionName>` from
`gradle.properties`, uses `motdVersionCode`, and embeds the tagged commit SHA
as source provenance. It builds and signs the FOSS APK and publishes:

- the renamed FOSS APK;
- complete corresponding libbox and AI source archives;
- GPL and Roboto license files;
- release-specific third-party notices; and
- `SHA256SUMS`.

Publication checks the tagged SHA's latest `Required CI / gate`; it does not
repeat tests, formatting or lint. It checks out the tag with its submodules on
a fresh runner and requires the tag and `HEAD` to match the event SHA. It runs
the [signed build helper](../tools/build-signed-release.sh) with `--clean` and
production signing credentials, never the disposable `--ci-key`. This mode uses
temporary Gradle home and project cache directories, disables Gradle build and
configuration caches, and does not restore Gradle state. It leaves shared caches
alone. Before upload, the workflow rejects an APK whose embedded Git revision
is missing or does not match the verified checkout.
For native artifact, signature and signing-block diagnostics, see
[signed release packaging](testing.md#signed-release-packaging).

The release description starts with the same detailed, user-facing changelog
shown on F-Droid, followed by source/license details and GitHub's generated full
changelog since the previous version.

## F-Droid

The app is merged into fdroiddata. The metadata is external to this repository
and is not advanced by the release workflow. `docs/fdroid.md` holds the recipe
and `docs/human-fdroid-update.md` the per-release steps.

F-Droid's `checkupdates` bot proposes each new version on its own by copying the
previous build entry. Do not clone fdroiddata, push a branch, or open or comment
on a merge request unless the maintainer asks. A tag with green CI is not by
itself grounds to touch fdroiddata.

The one thing that does belong in this repository is the recipe drifting from
the source tree. When a change alters the Gradle flavors or tasks, the NDK, Go,
JDK, SDK, or build-tools versions, the libbox manifest filename, the ABI set, or
any path listed under `rm:`, say so in the change and flag that the next
fdroiddata entry cannot be a plain copy.

## Failure recovery

- Inspect the failed job before changing code or secrets; distinguish runner,
  signing, Gradle, and packaging failures.
- For an F-Droid reproducibility failure, compare the recipe's full `commit:`,
  the peeled upstream tag (`git rev-parse "$TAG^{commit}"`), and the published
  APK's `META-INF/version-control-info.textproto` (`unzip -p`). Do not attribute
  DEX or profile differences to caches before comparing the same source commit.
  For an authorized local clean build, use a fresh checkout of the exact
  candidate with recursive submodules and the helper's `--clean` mode in the
  pinned Nix shell; do not delete shared caches.
- A retry runs against the same tagged commit. A source fix on `main` is not in
  that tag.
- Do not force-move a tag or delete a published release without explicit
  maintainer direction. Prefer a new patch release after fixing and verifying
  the cause.
- If a tag has never produced a published release, recreating it is still a
  history rewrite and requires explicit approval.
- Respect the user’s monitoring instruction: watch CI only when requested, and
  otherwise return the release/tag reference for them to follow.
