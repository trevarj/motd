# AGENTS.md — motd ground rules

These rules apply to all work in this repository. Current source, Gradle configuration,
tests, scripts, and GitHub workflows take precedence over descriptions of their behavior.

## Start here

1. Read the request, inspect `git status` and the relevant diff, then read the
   implementation and its tests. Treat existing changes as the user's: do not
   discard, rewrite, reformat, or stage unrelated work. Avoid destructive Git commands.
2. Read [the architecture](ARCHITECTURE.md) and choose the applicable guide in
   [the agent handbook](.agents/README.md). Use `rg` for text and file discovery.
   When connected, use the [project Gradle MCP](.agents/README.md#gradle-and-kotlin-agent-tools)
   for Gradle/dependency docs and sources. Use a working Kotlin LSP or IDE MCP
   for semantic navigation, references, and refactors; regex is not a substitute.
3. Use the pinned Nix flake for project tooling (`nix develop -c …`), not a
   global Android SDK or replacement toolchain.

## Architecture and implementation rules

- Keep `:irc` pure JVM, with parsing, protocol state, and transport testable
  using fake transports. IRC TCP/TLS uses Okio over `Socket`/`SSLSocket`; app WSS
  uses pinned OkHttp. Previews and uploads stream via `HttpURLConnection`. Do
  not introduce another networking stack without an explicit reason.
- Only `EventProcessor` writes IRC-derived state to Room. UI reads through
  repositories; connection and protocol actions go through `ConnectionManager`.
  Feature-local Android work may use its own repository or service.
- Use coroutines and `Flow`, sealed state/event hierarchies, and constructor
  injection. Keep Compose screens stateless where practical; ViewModels own
  state and side effects. Add stable semantics or tags for automated interactions.
- Use English title case for new page, section, sheet, and dialog headings
  (for example, **Control Panel**). Follow the
  [localization guide](docs/human-developing.md#localizing-the-app) for details.
- Preserve database migrations and serialized preferences unless the user
  explicitly waives migration for the change.
- Centralize dependency versions in `gradle/libs.versions.toml`; justify and
  test catalog changes. Use KSP, never kapt, for Hilt and Room. Lint warnings
  are errors. Keep release minification disabled unless the maintainer scopes a change.
- Keep one Google-free build with no product flavors. UnifiedPush is the only
  push mechanism; do not introduce Firebase/FCM or Play Store distribution
  unless the maintainer explicitly requests it.
- AI writing styles rewrite the whole message in natural, style-appropriate
  vernacular, idiom, and grammar. Preserve meaning; do not just proofread,
  append a flourish, or exaggerate the style.
- Splash, README, and export branding changes must leave themed in-app and
  launcher art alone unless explicitly requested. Preserve matte ceramic
  shading, including in black and white.
- For chat artwork, follow the [wallpaper skill](.agents/skills/motd-chat-wallpapers/SKILL.md).
  Patterned tiles must wrap complete motifs across both axes and corners;
  inspect repeated proofs and preserve the approved dense mix of scales.
  Scenic day/night scenes must share geometry. Use authored, rare, localized
  pixel animation; review triggered events at phone size, not accelerated playback.

## Build and verification

- Use GitHub Actions for full Gradle verification. Lightweight local checks
  such as formatting or scoped lint, and targeted debug builds for connected
  devices, are allowed when needed. Stop local Gradle daemons afterward. Set
  `MOTD_PREPUSH_HOSTED_GRADLE=1` to keep the push hook without starting Gradle.
  Use the [testing and pre-push matrix](.agents/testing.md) to choose coverage.
- For changed behavior, add or update a regression, or name the existing test
  that exercises the changed branch. Compilation or source review is not
  behavior evidence. Report which checks completed and what remains unverified.
- For UI changes, use a matching CI-built APK or a [serial-targeted debug
  install](docs/human-developing.md#debug-device-install). Perform a quick ADB
  check and inspect a fresh screencapture when a suitable device is available.
  Otherwise report visual testing as unverified; do not start an emulator solely
  for routine checks. Get explicit maintainer approval for physical-device
  testing beyond this smoke check.
- Cover a large new feature's main journey with an emulator test and update
  affected `RequiredHeadlessE2eTest` journeys. Hosted CI runs routine E2E coverage.
- Install the repository-local hook before direct pushes; never bypass it with
  `--no-verify`. Do not push known failures or unrelated changes while CI is red.
  Require a passing hosted `Required CI / gate` for the exact commit before
  merge, release, or declaring CI green.

## Changes, commits, and releases

- Do not commit, push, tag, publish, or cut a release unless the user requests it.
  Keep commits narrowly scoped. [GPG-sign every pull request commit](docs/human-developing.md#contributing);
  do not add a `Co-Authored-By:` trailer to LLM-assisted commits.
- A release request authorizes only the [release runbook](.agents/releases.md),
  including its visual preflight and signed tag. It does not authorize unrelated
  cleanup or moving an existing tag without explicit approval.
