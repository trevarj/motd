# Building, linting, and testing motd

Enter the repository Nix shell first so the JDK and Android SDK match CI:

```sh
nix develop
```

direnv loads the same shell automatically via `.envrc` if you use it. All
Gradle commands below assume you are already inside this shell.

## Prerequisites

- Before rebuilding the bundled libbox AAR, initialize submodules recursively:

```sh
git submodule update --init --recursive
```

## Build

```sh
./gradlew :irc:test                   # protocol tests (pure JVM)
./gradlew :app:testDebugUnitTest  # app unit tests (Robolectric)
./gradlew :app:assembleDebug      # Google-free arm64 debug APK
```

The debug APK lands under `app/build/outputs/apk/debug/`. The debug build carries
the `.debug` application-id suffix, so it can coexist with a release install.
Ordinary Gradle, IDE, and CI builds use normal Kotlin incremental compilation
and the configured build caches.

Use `:app:compileDebugKotlin` to verify app Kotlin warning fixes without packaging
or installing an APK.

## Debug device install

For an authorized arm64 physical-device install, run this single invocation from
the repository root. Replace `<serial>` with the target's `adb devices` serial:

```sh
nix develop -c env ANDROID_SERIAL="<serial>" bash ./gradlew \
  :app:installDebug -PmotdAiAbis=arm64-v8a --stacktrace --console=plain
```

`installDebug` automatically reruns the app's debug KSP generation and Kotlin compilation
with incremental mode disabled, even when sources are unchanged. These tasks cannot reuse
previous outputs from up-to-date history or the build cache. Qualified and unqualified
task names and Gradle-resolved abbreviations use the same refresh.

Configuration caching and other tasks' caches remain enabled. Ordinary builds, tests and
release tasks retain their normal incremental settings; no manual compiler flags are needed.

This avoids Kotlin 2.4.21 Compose incremental output retaining callers of generated `$stable`
fields missing from recompiled classes, which caused `NoSuchFieldError` on channel entry.
The pinned Android Gradle plugin honors `ANDROID_SERIAL`, restricting installation to that device.
Keep app data: clearing data or uninstalling cannot repair mismatched bytecode.

The `-PmotdAiAbis=arm64-v8a` opt-in changes only the native AI modules' ABI
filters; AI features and source builds stay enabled. Without the property, both
modules still build `arm64-v8a` and `x86_64`. The property accepts a
comma-separated subset of those ABIs; empty or unsupported entries fail
configuration. Append `--dry-run` to
inspect the task graph without building or installing: the override should
remove only the AI `x86_64` CMake tasks, retaining their arm64 tasks and app
packaging/install tasks.

Keep single-ABI overrides command-local. Leave `motdAiAbis` unset for release
and F-Droid builds and when running `:app:verifyDebugAiNativeAars` or
`:app:verifyAiNativeArtifacts`; the four AI AARs must contain both ABIs.
The manual **Debug APK** workflow checks those AARs and the debug APK without
building the E2E APK.

The embedded VLESS transport (TCP + REALITY or WebSocket + TLS) uses bundled
libbox, which is arm64-v8a-only. Install debug and release APKs on arm64
devices; use the libbox-free E2E APK for x86_64 emulators.

To preview a seasonal chat-list wordmark in a debug build without changing the
device clock, cold-start the app with an ISO date:

```sh
adb -s <serial> shell am start -S -n io.github.trevarj.motd.debug/io.github.trevarj.motd.MainActivity \
  --es io.github.trevarj.motd.debug.SEASONAL_DATE 2026-12-31
```

Use `2026-10-31` for Halloween, `2026-12-24` for Christmas, or `2026-12-31`
for New Year. For Orthodox Easter, use `2027-05-02` and add
`--es io.github.trevarj.motd.debug.SEASONAL_COUNTRY GR` to preview in an eligible
region without changing the device's system locale. Tap the chat-list wordmark to
play or replay the effect. The Appearance setting still applies in previews.
Cold-start without extras to return to the device date and region.

## Localizing the app

Put app-authored interface text and accessibility labels in `app/src/main/res/values/`.
Unqualified resources are the complete English fallback. Use whole sentences with
positional format arguments and Android plurals rather than joining fragments or
assuming English singular/plural rules. Keep IRC commands, server text, user
content, and stable identifiers out of translations. Use `xliff:g` to protect
opaque literals that must appear inside translated text.

Use English title case for page, section, sheet, and dialog headings (for
example, “Security & Privacy” and “Connect Without Encryption?”). Capitalize
the first and last words and other major words; lowercase interior articles,
coordinating conjunctions, and short prepositions. Keep prose in sentence case,
preserve brand and user-supplied names, and follow each translation’s own
capitalization rules. Material picker overrides affect English only; the
library still supplies the other translations.

Keep complete translations in the matching `values-<locale>` directories and
the app-language list in `app/src/main/res/xml/app_locales.xml` in sync. The
explicit list excludes dependency-only languages and pseudolocales. Add new
strings to English and the supported catalogs together; Android lint checks
translation coverage and format arguments. For languages with more than one
writing system, use script-qualified resources rather than mixing scripts.
Use Android's legacy `in` and `iw` tags for Indonesian and Hebrew in both
places; Android maps them to users' Indonesian and Hebrew locales. Use the
`b+fil` resource qualifier for Filipino's three-letter language tag.

Debug and E2E builds include Android's `en-XA` (expanded text) and `ar-XB`
(mirrored text) pseudolocales. Check labels, wrapping, directional controls, and
mixed-direction names and technical values. The pseudolocales are not release languages.

## Verification

Use the authoritative local command matrix in
[`.agents/testing.md`](../.agents/testing.md). While editing, run the nearest
relevant test method; before handoff/push, run its class once. For cross-module
changes, do this for the nearest affected tests in each module:

```sh
./gradlew :app:testDebugUnitTest \
  --tests '<fully-qualified-class.method>' --stacktrace
```

Use the class filter for handoff and `:irc:test` for protocol changes. Filters
narrow execution, not compilation of test sources and dependencies. The command
above assumes the Nix shell; alternatively use
`nix develop -c ./gradlew :app:testDebugUnitTest --tests '<fully-qualified-class.method>' --stacktrace`.

Run root `ktlintCheck` for Kotlin/Gradle changes and affected production
compilation. The installed light pre-push hook does not run behavior tests.
Hosted checks follow the coverage in the command matrix; expensive local
checks are explicit/on-demand.

For database changes, run the nearest database regression and review/commit
generated `app/schemas` changes. Targeted tests still apply before handoff.
For UI changes, perform an authorized actual-device smoke check and inspect a fresh
screencapture when a device is available; otherwise report visual testing unverified.
Use the serial-targeted install workflow above; do not start a routine emulator.

Install automatic repository-local push checks once per clone:

```sh
nix develop -c bash tools/install-pre-push-hook.sh
```

Normal direct pushes require a clean committed `HEAD` and check actual pushed
remote bases using the shared CI classifier; new or unavailable bases select all
light checks. The hook runs cheap shell/workflow syntax, palette/Python checker
regressions and applicable harness validation, then root formatting and affected
production Kotlin compilation in one Gradle invocation. It uses one worker, no
parallel execution, a 2 GiB Gradle heap, one active processor, in-process Kotlin,
and a single-use daemon, preserving Nix SDK/aapt2 flags. These hook-only limits do
not cap total RAM or change hosted CI. No tests, test/E2E compilation, Android lint,
APK signing/builds, native verification, device installs or emulators run in the hook.
Do not bypass it with `--no-verify`; Git hooks are local safeguards, not server policy.

For manual diagnostics, use `bash tools/prepush.sh [BASE ...]`; the script enters Nix itself.
Without bases, `MOTD_PREFLIGHT_BASE` or `origin/main` is used. `--all` selects every tier.

Require all applicable hosted `Required CI / gate` checks before merge. Inspect
an individual failed job's existing diagnostics and begin fixing it immediately
rather than waiting for aggregate `gate`; remaining coverage continues normally.

## Portable text-engine proof

`:ai-text` builds the same CPU engine for JNI and the host-only
`motd_text_smoke` executable. It does not bundle weights or fetch them during
configuration or inference. Keep the independently verified pinned model
outside the checkout (identity, byte length and SHA-256 are in
`third_party/ai/source.lock`).

From the repository Nix shell, after verifying that artifact:

```sh
cmake="$ANDROID_HOME/cmake/3.31.6/bin/cmake"
"$cmake" -S ai-text/src/main/cpp -B ai-text/build/host-smoke -G Ninja \
  -DMOTD_HOST_SMOKE=ON -DCMAKE_BUILD_TYPE=Release
"$cmake" --build ai-text/build/host-smoke --target motd_text_smoke --parallel 2
ai-text/build/host-smoke/bin/motd_text_smoke \
  --model "${XDG_CACHE_HOME:-$HOME/.cache}/motd-ai-smoke/Qwen3.5-2B-Q4_K_M.gguf" \
  --self-checks --examples
```

The CMake wrapper enforces the production CPU/privacy flags for both targets.
Self-checks distinguish tokenizer/parser fixtures from real inference,
exercise joined load/prefill/decode cancellation, and compare one-shot
isolation with a fresh engine. Examples print actual output and check completion,
known correction errors, unchanged already-correct text, deliberately informal
style rewrites, protected literals and instruction-only content. Use
`--composer-examples` instead of `--self-checks --examples` for editing cases,
or `--style-examples` for only Formal, Business, Silly and Custom. The latter
includes contrasting pirate and terse professional requests on the same
already-correct source, checking requested vocabulary/direct wording, the
request for the recipient to send, first-person review, deadline of 5 and tomorrow.
The time guard rejects any added AM/PM spelling, including `5:00PM`, `5PM`
and dotted forms, because these fixtures contain no meridiem.
The warm-style check also rejects new first-person future commitments when the
source contains no promise. Custom demonstrations contain only one request, so
their review/read wording cannot leak into an unrelated message.
Silly must change the message body rather than only its closing thanks.
An author-created casual spoken-English
instruction is printed for human review, not scored by a dialect heuristic.
These mechanical checks do not establish semantic quality.
Host results do not measure Android RAM, latency, thermals, battery or gestures.

All operations use one JSON object: `text`, plus `style_instruction` only for
Custom or `target_language` only for Translate. The actual untrusted object stays
in the single sentinel segment tokenized with `parse_special=false`. Style tasks
rewrite `text` according to guidance without copying that guidance, preserving
actors, requests versus commitments, negation, facts and unspecified times.
Formal and Business retain their stronger tone instructions and inline examples,
without chat demonstrations. Silly requests a creative, naturally playful rewrite
of the whole message, using appropriate colloquial expressions, vernacular and
idioms to reshape its grammar, structure and cadence, not a few word edits or an
appended riff. Its static trusted pair demonstrates a natural notes-by-3 request,
without theatrical exaggeration, fantasy or added content. Custom applies the
requested voice, register or dialect consistently to every existing clause,
with fitting expressions, idioms, vocabulary, vernacular and grammatical changes.
Natural usage and the original meaning take precedence over forced cliches.
Professional, restrained and terse styles remain possible; neither extra length
nor a universally casual voice is required. Its contrasting warm and casual
spoken-English pairs use the same single notes-send-me-by-3 request, without a
review/read promise. The separate multi-clause smoke source already contains the
speaker's next-day review commitment; style changes must preserve both clauses.
The shared style policy treats the model as an editor for the same author, not
an assistant answering the message. It forbids adding help offers, promises,
actions or intentions absent from the source, while allowing fact-neutral courtesy.
All demonstration user messages use the actual JSON field
schema; assistant responses are plain unquoted text. No private saved style is
embedded.
All operations use greedy decoding on both host and Android. Creative expression
comes from stronger style instructions and trusted role examples, not randomness.
The higher-randomness trial changed actors and unspecified times, so it was
abandoned in favor of meaning preservation. These are editing policy choices,
not a claim of measured creative or semantic quality.
Correct and Translate prompts and payloads, model/runtime pins, nonthinking
template/parser, token boundaries and limits are unchanged.
An earlier prompt revision's eight focused style cases completed and passed their
mechanical checks; the final editor-policy revision has not completed verification.
Formal/Business changed the informal report request; Silly rephrased its
body; warm Custom no longer added an unsolicited review promise. Pirate and
terse professional instructions produced different wording for the same correct
source, retaining the send request, deadline and next-day review.
The literal Custom case retained the source's literal tag and mention without
copying instruction-only content, but omitted other source wording.

Physical-device checks in `##motdtest` observed:

- Silly previously only added “Thanks a bunch!”; the revised request used
  “Hey squad” and “send the report my way by 5”.
- The existing private register style previously returned ordinary wording;
  the latest observed result was “Send the report my way by 5, yeah? I'll check it
  tomorrow, sure.” for `Please send the report by 5. I will review it tomorrow.`
- An author-created pirate instruction produced “Ahoy matey! Send the report my
  way by 5, and I'll be reviewing it tomorrow, ahoy!” for that same source.
  The temporary diagnostic style remains on the test device.

These are limited observations, not dialect fidelity or semantic-quality proof.
The model still sometimes encloses results in quotes, omits wording or adds an
implicit recipient. Review every result. Style-name special cases, semantic
detectors, retries, source fallbacks and model substitutions are not used.

Experimental limitations remain: French translation changed the time spelling;
Japanese inserted a paragraph break and reverse translation added “me”. Hindi's
first sentence was “मैंने भविष्य में नहीं जा सकता।”, losing “tomorrow”; Arabic
reverse translation lost the explicit count of two files. Hostile literal-source
correction previously completed but changed tag whitespace and JSON escaping.
Still-earlier prompts produced unchanged styles and a literal-source
`OUTPUT_LIMIT` result. Apply and Copy remain disabled for incomplete output.
There is no semantic detector,
source-text fallback, or guarantee that prompt edits fix every model error.
Users must review every result; original IRC formatting is not retained.
These limited device samples are not a quality/performance benchmark; Android
RAM, latency, thermals and battery remain unmeasured.

## Contributing

Sign every commit in a pull request with GPG (`git commit -S`). Check that
GitHub marks your commits **Verified** before requesting review.

## Device and E2E testing

Do not run the headless emulator suite during routine local development; it
materially slows the maintainer's workstation. Local verification stops at the
nearest unit/integration tests and assembly only when needed.

When you need an APK for an x86_64 emulator, build and verify just the E2E APK:

```sh
./gradlew -PmotdAiAbis=x86_64 :app:verifyE2eAiNativeArtifacts
```

The override skips the AI modules' arm64 native builds. Verification checks
the E2E APK's x86_64 AI libraries and that it contains neither bundled libbox
JNI nor model weights. The APK lands at `app/build/outputs/apk/e2e/app-e2e.apk`.

For the local stack, physical-device, and emulator harnesses, follow
[`../test/e2e/README.md`](../test/e2e/README.md). The agent-facing selection
matrix in [`../.agents/testing.md`](../.agents/testing.md) describes which
suite fits which task. Those harnesses have their own shell requirements
documented alongside them.

## Message sound auditions

```sh
nix develop .#sprite-studies -c node tools/wallpapers/gallery/server.mjs
```

Open [Message tones](http://127.0.0.1:4173/sounds/polished) to compare the previous
Soft Glass default with the synthetic studies. Try Muted Nylon, then play a receive
burst with **Soften rapid repeats** on and off to compare the level change.
Then check a favorite on an actual phone speaker. The browser filter approximates
speaker bandwidth; it is not a device recording.

The [sampled-instrument audition](http://127.0.0.1:4173/sounds/sampled) compares
direct recordings from the CC0 Versilian Community Sample Library against the
earlier MIDI cues rendered through FluidSynth and Frank Wen's FluidR3 GM2 bank.
Soft Vibes is the new app default. Wire Zither, Mallet Xylophone, and Dry Woodblock
are selectable for send or receive. Previously saved voices remain available.

```sh
nix develop .#sound-authoring -c node tools/chat-sounds/generate-sampled-audition.mjs
```

You can also open `build/sound-previews/sampled.html` directly in a browser.
It includes the rendered clips and does not need the server or the SoundFont.

To regenerate or check the bundled Android send/receive assets:

```sh
nix develop .#sound-authoring -c node tools/chat-sounds/generate-studies.mjs --android
nix develop .#sound-authoring -c node tools/chat-sounds/generate-studies.mjs --android --check
```

The selected CC0 recordings retain their native pitch. Warm and Bright are
alternate EQ renders; Natural mode varies the decay. Android still applies the
user’s pitch offset and the receive melody during playback. The audition’s
notification clips are not used by Android notification channels.

## Architecture

For data flow, connection ownership, and module boundaries, see
[`../ARCHITECTURE.md`](../ARCHITECTURE.md).
