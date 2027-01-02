# Releasing motd

Only cut or alter a release when the maintainer explicitly requests it. The
current automation in `.github/workflows/release.yml` is authoritative; when
this document and the workflow disagree, the workflow wins.

## Preflight

1. Inspect the branch, `git status`, the staged diff, and recent tags. Do not
   include unrelated work, and do not assume uncommitted user changes should be
   released.
2. Run the local FOSS release-parity unit/integration, lint, and build checks
   from [`human-developing.md`](human-developing.md). Do not run local emulator
   E2E.
3. Push the candidate commit and require the complete `Required CI` workflow,
   including `headless`, `android-lint`, `android`, and `gate`, to pass before tagging.
4. Confirm the requested semantic version and that the `v<semver>` tag does not
   already exist locally or remotely.
5. Confirm the four signing secrets exist in GitHub: `KEYSTORE_BASE64`,
   `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.

## Bump the version

Edit `gradle.properties` and commit the bump before tagging. The release
workflow derives both Android version fields from these properties and requires
the signed tag to match `v<versionName>`.

```properties
motdVersionName=0.10.8
motdVersionCode=10008
```

The version-code scheme is `major * 1000000 + minor * 1000 + patch`, which is
monotonic for the project's semantic release range and stays within Android's
signed 32-bit limit. Examples: `0.10.8 -> 10008`, `0.11.0 -> 11000`,
`1.0.0 -> 1000000`.

## Cut the release

Tag and push a GPG-signed `v<semver>` tag. Replace the example version with the
approved one.

```sh
git tag -s v0.10.8 -m "v0.10.8"
git push origin v0.10.8
```

The workflow requires the tag to match `v<versionName>` from
`gradle.properties`, uses the matching `motdVersionCode`, and embeds the tagged
commit SHA as source provenance. It then builds and signs the FOSS APK and
publishes:

- the renamed FOSS APK;
- complete corresponding libbox source;
- GPL and Roboto license files;
- release-specific third-party notices; and
- `SHA256SUMS`.

The release description should contain a changelog of commits since the last
version.

## Google Play candidate

The stock GitHub/F-Droid APK is unchanged. The manual
[Play AAB workflow](../.github/workflows/play-bundle.yml) builds the Google Push
variant from protected `main` and retains the signed bundle, `SHA256SUMS`, and
`verification.txt` as a GitHub Actions artifact. It does not publish to GitHub
Releases or upload to Play Console.

1. In GitHub, restrict the `google-play-upload` environment to protected `main`
   and require release-owner approval. Set its four secrets
   `PLAY_UPLOAD_KEYSTORE_BASE64`, `PLAY_UPLOAD_KEYSTORE_PASSWORD`,
   `PLAY_UPLOAD_KEY_ALIAS`, and `PLAY_UPLOAD_KEY_PASSWORD` using only the dedicated
   Play upload keystore. Set its `PLAY_UPLOAD_CERT_SHA256` variable to the
   registered **upload certificate** fingerprint (64 hex characters, no colons).
   Never put the GitHub/F-Droid signing key, the Play app signing key, or Play
   Console credentials in this environment.
2. On the exact release commit on `main`, require `Required CI / gate` to pass,
   then dispatch `Play AAB`. Enter the highest versionCode ever used for this
   app in Play Console, including test tracks, or `0` only for the first upload.
   The bundle has the stock application ID `io.github.trevarj.motd`, version
   fields, and source commit. An already-tagged newer stock version blocks the
   candidate. If the matching stock version tag exists, it must point to the
   same commit; if tagging later, tag the exact SHA from the artifact rather
   than the then-current head of `main`.
3. Review the successful run for that SHA and verify `sha256sum --check
   SHA256SUMS` after downloading the artifact. Keep the exact AAB for any later
   authorized upload. The gate checks its upload signature, manifest and source
   identity, [16 KiB BundleConfig and ELF alignment](https://developer.android.com/guide/practices/page-sizes)
   for all shipped native libraries (currently arm64-v8a), and ZIP alignment of
   uncompressed libraries in splits generated locally by pinned bundletool.
   Those splits are not Play-signed and are not device test evidence.
4. Only Play releases use R8. Review `verification.txt` for uncompressed DEX
   size, R8 coverage and evidence of renamed MOTD classes. The gate checks
   the signed bundle's R8 metadata against its DEX files and requires at least
   25% each for obfuscation, optimization and shrinking at 10 MB or more.
   Keep the exact bundle with its embedded mapping for retracing crashes.
   To inspect the candidate independently, run
   [`android analyze --analysis=optimization`](https://developer.android.com/tools/agents/android-cli/commands/analyze)
   on the AAB.

### Play Console and device gates

Perform these separately, only with maintainer authorization:

- Complete package registration, Play App Signing, and the required Console
  declarations. If Play Console requests the Android developer verification
  proof for the existing GitHub/F-Droid signer, the key owner builds it
  locally. Save the Console snippet privately in a mode-`0600` local file. In
  the checkout, source `$HOME/secrets/motd-release.env` and set
  `MOTD_KEYSTORE_PATH` to the existing release keystore if it is not already set.
  Run `nix develop -c bash tools/build-registration-apk.sh "$snippet_file"
  "$HOME/Downloads/motd-registration.apk"`. Do not send the snippet, proof APK,
  or private key to GitHub. The proof APK is for registration, not installation
  or distribution. Do not copy or transfer the stock signing key to Play as
  part of this procedure.
- Upload the verified AAB to an authorized Play internal testing track and
  review Play Console's 16 KiB verdict and [DEX code optimization](https://developer.android.com/google/play/vitals/code-optimization)
  for that version in App Bundle Explorer. Confirm all applicable scores meet
  the threshold; local checks are not a Play verdict. Get the **Play-generated** APKs for the
  device from that track or App Bundle Explorer; check their native splits
  with SDK Build-Tools 36.0.0 `zipalign -c -P 16 4` and confirm their signing
  certificate against the Console **app signing** fingerprint. The upload key
  never signs the APKs that users install.
- Install the Play-delivered splits on a compatible ARM64 Android 15+
  emulator or device. Confirm `adb shell getconf PAGE_SIZE` reports `16384`
  and ensure the app is not running under page-size compatibility mode. Check
  cold launch, opening a chat from the list and from a notification, returning
  to the list, and native functionality: an embedded libbox connection, AI
  transcription and text generation, and on-device translation. Verify Play
  push registration, background delivery, and disabling push. Repeat the
  release smoke check on a 4 KiB ARM64 device. Record the device, OS, page size,
  versionCode, and result.
- With disposable test data, verify upgrading a previously installed Play build
  from the testing track without losing data. Compare the Play app signing
  certificate with the published GitHub/F-Droid certificate and test both
  cross-store directions using increasing versionCodes. If the certificates
  differ and there is no compatible signer lineage, Android should reject
  in-place replacement despite the matching package ID. Document that as a
  channel-switch limitation rather than assuming an update or asking users to
  uninstall without a backup. This gate does not change the existing
  GitHub/F-Droid signing or update path.
- Verify [flexible in-app updates](https://developer.android.com/guide/playcore/in-app-updates/test)
  with two eligible Play builds of increasing versionCode. Check background
  download while chatting, cancellation, resuming a downloaded update, and
  explicit restart and installation. Internal App Sharing can exercise the
  update UI but is not evidence for cross-store signing or updates.
- In the Play listing and help, disclose that Google Translate powers offline
  translation and link to [Google Cloud Translation](https://cloud.google.com/translate).
  Include the ML Kit diagnostic data and Play Core update data in the
  [Data Safety worksheet](android-distribution.md#data-safety-worksheet).

## Local dry-run

The tracked `.envrc` points `MOTD_KEYSTORE_PATH` at
`~/secrets/motd-release.jks`. Keep the three remaining values in
`~/secrets/motd-release.env`, outside the repository:

```sh
install -d -m 700 "$HOME/secrets"
(umask 077; touch "$HOME/secrets/motd-release.env")
chmod 600 "$HOME/secrets/motd-release.env"
${EDITOR:?Set EDITOR first} "$HOME/secrets/motd-release.env"
```

The private file is shell syntax and must define the signing credentials:

```sh
export MOTD_KEYSTORE_PASSWORD='replace with the keystore password'
export MOTD_KEY_ALIAS='replace with the signing key alias'
export MOTD_KEY_PASSWORD='replace with the signing key password'
```

Do not commit that file or put the secret values directly in `.envrc`. After
creating or changing it, reload direnv and build the supported FOSS release:

```sh
direnv allow
MOTD_SOURCE_COMMIT="$(git rev-parse HEAD)" \
  ./gradlew :app:assembleRelease
```

The signed APK is
`app/build/outputs/apk/release/app-release.apk`. Verify its signature
before installing or distributing it:

```sh
apksigner verify --verbose --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

The command must report verification success and the expected signer
certificate. If `MOTD_KEYSTORE_PATH` is unset, Gradle can assemble an unsigned
release APK; that is not a valid release artifact.

## Failure recovery

- Inspect the failed job before changing code or secrets; distinguish runner,
  signing, Gradle, and packaging failures.
- A retry runs against the same tagged commit. A source fix on `main` is not in
  that tag.
- Do not force-move a tag or delete a published release without explicit
  maintainer direction. Prefer a new patch release after fixing and verifying
  the cause.
- If a tag has never produced a published release, recreating it is still a
  history rewrite and requires explicit approval.
- Respect the maintainer's monitoring instruction: watch CI only when asked,
  and otherwise return the release/tag reference for them to follow.

## Next: F-Droid

motd is merged into fdroiddata, and F-Droid's `checkupdates` bot proposes the
new build entry on its own. Nothing needs doing for a plain version bump. If the
release changed the Gradle flavors or tasks, the NDK, Go, JDK, or SDK versions,
the libbox manifest, the ABI set, or a scanned path, the copied recipe will not
build and needs a hand-written entry. See
[`human-fdroid-update.md`](human-fdroid-update.md).
