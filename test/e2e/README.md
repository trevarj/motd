# motd device and end-to-end testing

This is the canonical operator guide for motd’s Android device harness. The
scripts in this directory are the behavioral authority.

The harness drives only `io.github.trevarj.motd.debug` through `adb` and
uiautomator. It refuses any package id without the `.debug` suffix because its
setup and teardown deliberately clear application data.

## Choose a test mode

| Mode | Best for | Entry point |
| --- | --- | --- |
| Focused visual warm loop | Required local visual verification only when cutting a release | Persistent owned emulator; commands below |
| Fast headless emulator | CI failure reproduction when lower-level checks cannot validate behavior | `./test/e2e/headless.sh fast` |
| Full headless emulator | Local A-H, J, R, then teardown shell-runbook sweep | `./test/e2e/headless.sh full` |
| Public screenshot showcase | Public asset capture attempt; current setup caveats below | `./test/e2e/headless.sh showcase` |
| Native local stack + USB device | Explicitly authorized physical-device validation | `./test/e2e/local-stack.sh` |
| Native ZNC + Ergo stack | Scheduled ZNC playback, reconnect, SASL, and capability degradation | `./test/e2e/znc-stack.sh` |
| Host-driven runbook | Broad UI interaction and crash sweep on a device or emulator | `./test/e2e/runbook.sh` |
| Required hosted suites | Fast real-stack journeys and Robolectric component tests | `.github/workflows/ci.yml` |
| JVM component suite | Fixture-free Compose/UI tests | `nix develop -c ./gradlew :app:testDebugUnitTest` |
| Hermetic emulator run | Manual exhaustive CI diagnostics | `.github/workflows/e2e.yml` |

The fast headless suite is a required pull-request and main-branch CI gate. It
runs exactly four isolated Kotlin journeys: TLS onboarding/import, one
canonical echo/send/reconnect row, a 260-row second-client unread/history recovery,
and bootstrapped navigation/settings/bouncer smoke. Host UIAutomator remains manual-only;
the exhaustive A-H/J/R/I workflow is diagnostics, not a required fast phase.
Release CI requires the exact tagged SHA's green `Required CI / gate`, then builds and verifies the signed FOSS artifact without rerunning those checks.
The required workflow also runs fixture-free component tests under Robolectric,
keeping UI-state coverage continuous without coupling those cases to Soju or an emulator.

The settings/bouncer journey also exercises hosted palette links through a local
SOCKS5/TLS fixture and the real owning-network preview route, with production
destination policy unchanged. Its complete palette JSON and pinned certificate
are instrumentation assets; no public palette endpoint is contacted. With
automatic loading and images disabled it checks manual Load, native light/dark
swatches, full preview Cancel and Apply, unchanged preferences before Apply,
one HTTPS request across both previews, and source composer/viewport retention.
The existing create/save/share/import journey remains in the same test.
Execute these journeys only in hosted CI. The light local pre-push hook runs cheap
validation, formatting and affected production Kotlin compilation, not test/E2E
compilation, full tests, Android lint, APK/native packaging or emulator journeys.
Its one Gradle invocation uses one worker, no parallelism, a 2 GiB heap, one active
processor, in-process Kotlin and a single-use daemon; this is not a total-RAM quota.
Hosted CI retains all full validation. Expensive local checks, including
`:app:compileE2eAndroidTestKotlin`, are explicit/on-demand diagnostics.
Targeted behavior tests and authorized actual-device smoke before UI handoff still
apply; follow the serial-targeted install workflow in the development guide.

Unread entry checks the persisted boundary at the unobscured viewport top: the
timeline extends behind the header, and the entry row can include a history seam
before its unread divider and message. Placement waits for the first local seam
query and the measured row; it does not wait for remote history.
+
The first two unread messages must remain
visible, ordered and unique, with the divider attached to the first. Failure
timeline snapshots include header and seam bounds alongside the divider and rows.

## Prerequisites

- Enter the project environment with `nix develop`; it supplies JDK 21 and
  Android platform tools. Do not install or invoke a separate host SDK.
- The local headless commands require Linux KVM access. Their first run enters
  the opt-in `.#emulator` shell and fetches the pinned API 34 AOSP image; normal
  builds do not carry that large closure.
- Physical-device validation requires explicit maintainer authorization. Connect
  and authorize that device, verify its `adb devices` entry, and always set its
  explicit `SERIAL`; never auto-select an attached phone. The headless lifecycle
  wrapper creates and pins its own emulator serial.
- Script entry points require `/usr/bin/env` and `/bin/sh`. A restricted host
  sandbox lacking those paths needed temporary mount-namespace bindings during
  the live visual proof; that was environment setup, not a harness change.
- Build the appropriate APK:

  ```sh
  nix develop -c ./gradlew :app:assembleDebug
  ```

  The physical-device APK is
  `app/build/outputs/apk/debug/app-debug.apk`. The x86_64 hermetic
  emulator uses `app/build/outputs/apk/e2e/app-e2e.apk`, which omits
  the arm64-only libbox core.

## Focused visual warm loop

Only when cutting a release, inspect fresh current-surface PNGs on the actual
emulator, exercise changed UI interactions, and capture/inspect a short MP4 for
interaction/navigation transitions. Routine feature/fix work does not run these
emulator, screenshot, or video checks. Nearest behavior tests still apply;
local `fast`/`full` suites are not routine and hosted CI is unchanged.

Reuse an owned warm emulator and its app data, or start one owned session from
the repository root. Keep these exports for its whole lifecycle; use unoccupied
ports, never kill another session to free them.
The fresh temporary namespace avoids existing AVD/app state and tracked artwork.
The wrapper enters the separate opt-in `.#emulator` runtime only when needed.

```sh
export UI_SESSION="$(mktemp -d /tmp/motd-ui-dev.XXXXXX)"
export MOTD_HEADLESS_STATE_DIR="$UI_SESSION/state"
export MOTD_HEADLESS_STACK_DIR="$UI_SESSION/stack"
export MOTD_HEADLESS_AVD_HOME="$UI_SESSION/avd"
export MOTD_HEADLESS_AVD_NAME=motd-ui-dev-api34
export MOTD_HEADLESS_EMULATOR_PORT=5558
export MOTD_HEADLESS_ERGO_PORT=17667
export MOTD_HEADLESS_SOJU_PORT=17697
export MOTD_HEADLESS_SOJU_HTTP_PORT=17698
export MOTD_STACK_PROFILE=showcase
export MOTD_SHOWCASE_SCREENSHOT_DIR="$UI_SESSION/captures"
nix develop -c ./test/e2e/headless.sh up
nix develop
```

In that Nix shell, pin the owned emulator before sourcing only `lib.sh`, not the
credential-bearing `.envrc`. During release verification, repeat the
build/install/resume commands after edits to the release candidate; keep
onboarding and app data, with no `pm clear` or reseeding unless the changed
scenario needs a reset.

```sh
set -euo pipefail
export SERIAL="$(cat "$MOTD_HEADLESS_STATE_DIR/emulator.serial")"
test "$SERIAL" = emulator-5558
adb -s "$SERIAL" get-state
export MOTD_PKG=io.github.trevarj.motd.debug
export E2E_OUT_DIR="$MOTD_SHOWCASE_SCREENSHOT_DIR"
. ./test/e2e/lib.sh
ensure_device
./gradlew :app:assembleE2e --stacktrace --max-workers=2
adb_ install -r app/build/outputs/apk/e2e/app-e2e.apk
adb_shell am start -n "$MOTD_PKG/io.github.trevarj.motd.MainActivity"
dump
```

On first launch use the existing soju onboarding/import UI: fixture host
`127.0.0.1`, port `$MOTD_HEADLESS_SOJU_PORT`, TLS, nickname `motdadb`, and fictional
account `motd` / `motdtest`. Verify the fixture certificate with
`MOTD_STACK_DIR="$MOTD_HEADLESS_STACK_DIR" MOTD_SOJU_PORT="$MOTD_HEADLESS_SOJU_PORT" ./test/e2e/local-stack.sh tls-fingerprint`
before trusting it. Observe the network switch and leave it selected for import;
do not blindly toggle it. The current showcase run failed setup assumptions, so
it is not a proven successful bootstrap: its import toggle deselected an already
selected network, and Settings required drawer/overflow navigation.

If recovering that state, use `tap_desc 'Open navigation drawer'`, then
`long_press_tag_prefix_containing_text drawer_network_row_ '127.0.0.1'`,
`tap_text 'Bouncer Settings'`, and `tap_tag network_settings_bouncer_networks`.
Inspect the fresh dump; tap `bouncer_switch_1` only if it is enabled and unchecked.
Back twice returns to chats. In the default composer, the paperclip is inline
when the draft is empty and in the `+` toolbar when typing. Reuse existing
dump/text/description/tag helpers; never guess tap coordinates. Navigate to
the actual changed surface rather than assuming showcase left it open.

From the actual chat list, this exercised attachment example illustrates fresh
before/after captures and a transition clip. Substitute the changed interaction
and its real selectors; confirm the current surface with a fresh dump first.

```sh
dump
tap_text '#guix'
input_tag chat_composer_field "A small note for the next build"
tap_tag chat_composer_tools
wait_for_tag chat_composer_attachment 8
tap_tag chat_composer_attachment
wait_for_text 'Share something' 8
adb_shell screencap -p /sdcard/motd-ui-dev.png
adb_ pull /sdcard/motd-ui-dev.png "$E2E_OUT_DIR/before.png"
# Inspect before.png now: require the actual sheet, not a dialog or launcher.
adb_shell screenrecord --time-limit 30 /sdcard/motd-ui-dev.mp4 &
recorder=$!
sleep 1
adb_shell input keyevent 4
wait_for_tag chat_composer_attachment 8
adb_shell screencap -p /sdcard/motd-ui-dev.png
adb_ pull /sdcard/motd-ui-dev.png "$E2E_OUT_DIR/after-back.png"
tap_tag chat_composer_attachment
wait_for_text 'Share something' 8
adb_shell screencap -p /sdcard/motd-ui-dev.png
adb_ pull /sdcard/motd-ui-dev.png "$E2E_OUT_DIR/after-open.png"
wait "$recorder"
adb_ pull /sdcard/motd-ui-dev.mp4 "$E2E_OUT_DIR/interaction.mp4"
```

Inspect all fresh PNGs and the clip, not just successful command exits. Require
the intended rendered states and both sides of the transition. Native recording
has no audio; if native resolution fails, retry with `--size 720x1280`. Probe for
a decodable stream and positive duration. Use available lockfile-backed FFmpeg
tools, or the pinned shell below; if direct video inspection is unavailable,
decode frames and inspect frames showing both states:

```sh
nix shell github:NixOS/nixpkgs/767b0d3ec98a143ad9ed7dfc0d5553510ac27133#ffmpeg-headless \
  -c ffprobe -v error -show_entries format=duration:stream=codec_name,width,height \
  -of json "$E2E_OUT_DIR/interaction.mp4"
nix shell github:NixOS/nixpkgs/767b0d3ec98a143ad9ed7dfc0d5553510ac27133#ffmpeg-headless \
  -c ffmpeg -i "$E2E_OUT_DIR/interaction.mp4" -vf fps=1 -frames:v 30 \
  "$E2E_OUT_DIR/frame-%02d.png"
```

Captures and XML may expose credentials, server details, and conversation text:
use fictional fixture data, keep artifacts private in the temporary directory,
and do not upload raw dumps/logcat or overwrite tracked `screenshots/`.
Report what was visibly checked, artifact paths, and any blocker/unverified
behavior. A recording failure is not completed transition verification.
Keep the session alive for release verification edits; when finished, exit the
Nix shell and run
`nix develop -c ./test/e2e/headless.sh down` with the same exports. This stops
only the owned emulator/stack and preserves its AVD and capture artifacts;
do not use `reset` for the warm loop.

## Fast local headless loop

Only when lower-level checks cannot validate behavior, run:

```sh
./test/e2e/headless.sh fast
```

The lifecycle wrapper owns a dedicated AVD, emulator serial, native soju/ergo
stack, adb reverse, and temporary state. Every adb command includes that serial,
so an attached phone is never installed to, cleared, reversed, or reconfigured.
Each method gets a fresh instrumentation process and cleared debug-app data;
the direct launcher discovers exactly four annotated `Class#method` cases from
the installed test package, clears the target package before each one, and does
not retain raw instrumentation output. Connected Gradle runs use the same fixture
configuration and enforce isolation with Android Test Orchestrator.

Required CI uses the direct launcher: AGP 9.4's connected task can report success
after `Invalid userId -2` without starting any case. Direct mode requires a
completed instrumentation result from each of the four discovered methods.

Required CI cold-boots a fresh API 34 AVD with the emulator build used by the
local Nix shell. The hosted launcher runs `ci-emulator-suite.sh` with the action's
explicit serial. It requires GitHub CI and QEMU confirmation before removing any
preinstalled E2E packages.
Normal local launchers never perform this uninstall. Build, install, discovery and
data-clear failures abort before running cases against stale or uninitialized state.

The four journeys cover:

- onboarding, self-signed fixture trust, soju login, and network import;
- one real UI send whose canonical Room event remains visible after reconnect;
  an offline Send hold saves a scheduled message outside the transcript, and
  reconnect produces its canonical echo; dispatch of the actual posted reply
  and mark-read PendingIntents while outside the chat reconnects for the
  reply and produces one echoed public-channel row; the captured
  read action covers the mention but leaves a later ordinary event unread; and
- a second-client offline gap crossing a Paging window, first-unread viewport placement,
  frozen read state, canonical ordering, exactly-once recovery, and deliberate read advancement; and
- About → Community joining `#motd` through the configured private fixture, navigation,
  settings, themes, and Soju control-center panels. The journey observes a real server
  self-JOIN and its persisted buffer before requiring the conversation to open.

The send/reconnect journey uploads `app/src/androidTest/assets/required-voice.ogg`
with metadata stripping enabled. This is a one-second mono Opus tone with a removable
comment, not an empty placeholder. Regenerate it from the repository root with:

```sh
nix shell --inputs-from . nixpkgs#ffmpeg -c ffmpeg \
  -hide_banner -loglevel error -f lavfi \
  -i sine=frequency=440:sample_rate=48000:duration=1 \
  -ac 1 -c:a libopus -b:a 16k -map_metadata -1 \
  -metadata comment=required-headless-metadata-fixture \
  -fflags +bitexact -flags:a +bitexact \
  -y app/src/androidTest/assets/required-voice.ogg
```

The Soju account is its Control Center. Networks, Channels, Upstream Sign-In,
and Console open full-page panels; Admin appears only for authorized accounts.
Back from a panel returns to its caller. The Networks directory shortcut
opens the Networks panel directly.
The networks drawer marks Soju roots and configured ZNC connections with a
bouncer badge; only a Soju root offers the Bouncer Settings shortcut.

The production Activity, Room database, services, TLS transport, and bouncer
connection are used. The fixture replaces only the remote IRC network. This is
therefore strong evidence for functional Android behavior, including semantics,
navigation, persistence boundaries, and protocol integration. It is not proof
of physical input latency, GPU-specific rendering, Doze/background delivery,
UnifiedPush, system picker/provider behavior, OEM notification behavior, or
release signing/install upgrades; retain a physical-device check for those.

Android Auto support is notification-only. The existing send/reconnect journey
dispatches the actual reply and mark-read PendingIntents to the private action
service. Head-unit bridging, read-aloud, voice recognition, and OEM behavior
still require an Android Auto host; the default AOSP emulator is not one.

For a [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu)
or parked vehicle check, connect the phone, leave motd outside the target
conversation, and send a fresh DM and a channel mention after projection starts.
Confirm both appear on the phone before checking car display, read-aloud, voice
reply, and mark-read. An ordinary watched channel message should remain phone-only.
Repeat with restricted preview modes and confirm that hidden content is neither
shown nor spoken. motd does not provide a car launcher tile or pre-session history.
For sideloaded builds, check **Unknown sources** in Android Auto's developer
settings ([installation guidance](https://developer.android.com/training/cars/testing#unknown-sources)).

On a display-less Linux host, DHU 2.1 projected successfully over the
serial-targeted ADB tunnel with `SDL_VIDEODRIVER=dummy SDL_RENDER_DRIVER=software`
and `--headless --adb=127.0.0.1:<forwarded-port>`. Use the DHU's `screenshot`
command to inspect the projection. Voice checks still need working host audio;
successful screen projection does not establish that read-aloud or replies work.

The emulator and stack remain alive after a passing run to make the next run
fast. Manage their lifecycle explicitly:

```sh
./test/e2e/headless.sh status
./test/e2e/headless.sh full
./test/e2e/headless.sh down
./test/e2e/headless.sh reset
```

`full` runs A-H, the safe Soju-control and retained-history phases J/R, then teardown phase I on
the same isolated emulator. J/R intentionally precede I because teardown clears app state.
`down` preserves the AVD; `reset` deletes only the wrapper's isolated AVD,
stack, and state directories. Failures save a JSON summary and privacy-safe
required-E2E structure under `test/e2e/artifacts/fast-suite/`; the fast gate
does not capture screenshots, raw logcat, arbitrary semantics text, credentials,
addresses, nicks, channels, or message content.

Palette sharing waits for the actual import preview, not a chooser click return
flag. Native chooser polling pumps Compose's test clock while the platform UI is
active. Unconfirmed selection captures public chooser labels, bounded node
structure, resolved targets, and window/power state under `chooser-failure/`;
payload strings and text from editable or password fields are excluded.

Newest-row waits seek the loaded Room key, then wait for composition and align
the target node. Do not sweep the timeline to find that row: a miss can park the
viewport at the oldest history boundary instead of observing the newest row.

Unread-entry failures capture the real target rank, composed divider and row
bounds before Compose teardown. `diagnostics.log` records entry page/header
gates and placement stages; exported message IDs and row tags are fingerprints,
not raw identities or message text.

## Public screenshot showcase

The showcase command attempts to provision a separate local fixture with
believable `#guix`, `#debian`, `#emacs`, and `#rust` channels, fictional nicks,
and seeded messages. It drives the production Compose screens through the
existing headless emulator, selects Ayu Light/Ayu Dark, and composites captures
into these tracked assets by default. See the warm-loop setup caveats above:
the latest local attempt failed, so do not assume a successful initial setup.

- `screenshots/chat-list.png` — the multi-channel chat list;
- `screenshots/chat.png` — a seeded `#guix` conversation; and
- `screenshots/file-uploader.png` — the in-app attachment source chooser.

```sh
nix develop -c ./test/e2e/headless.sh showcase
```

The optional `MOTD_SHOWCASE_SCREENSHOT_DIR` environment variable can point at
another output directory. The workflow never touches a physical device or a
release package; it uses only the wrapper's `.debug` APK and isolated emulator.

### Hosted refresh

`.github/workflows/screenshots.yml` (`Showcase Screenshots`, `workflow_dispatch`
only) mirrors the same capture on a KVM-backed hosted runner: it starts the
showcase profile of the native stack, boots an API 34 AOSP emulator, and runs
runbook phases `a s` against the reversed loopback endpoints. It deletes the
tracked PNGs before capturing so the `showcase-screenshots` artifact can only
contain fresh frames, and it uploads runbook and bouncer diagnostics on failure.

The job stops at the artifact. Downloading it, replacing `screenshots/*.png`,
and committing stays a maintainer action so the public assets land in a signed
commit.

## Native local bouncer stack

The native stack runs ephemeral ergo and soju instances under
`/tmp/motd-stack`, publishes TLS soju on host port `6697`, and uses `adb reverse`
so a USB device reaches it at `127.0.0.1:6697`.
Missing fixture binaries cause the script to re-enter the lockfile-backed
`nix develop .#e2e-stack` shell; it never resolves an unpinned registry shell.

```sh
./test/e2e/local-stack.sh up
./test/e2e/local-stack.sh status
./test/e2e/local-stack.sh seed
./test/e2e/local-stack.sh history-check
./test/e2e/local-stack.sh control-check
./test/e2e/local-stack.sh read-marker-check
./test/e2e/local-stack.sh down
```

For member-sheet checks, keep the seeder joined long enough to drive the UI in
another terminal: `SEED_HOLD_SECONDS=180 ./test/e2e/local-stack.sh seed`. The
seed also sends a deterministic direct message to `motdadb`.

For the debug-only auto-follow trace, enable the log tag before launching the
chat and capture only its structured records:

```sh
adb shell setprop log.tag.MotdAutoFollow DEBUG
adb logcat -c
adb logcat -v epoch MotdAutoFollow:D '*:S'
```

The trace records row identity/classification, Paging state, follow decisions,
viewport settlement, and read-marker timing; it never records message text,
nicks, addresses, or credentials. It is disabled in release builds and remains
dormant in debug builds until the log tag is enabled.

Entry and page-load markers separate anchor resolution, observer registration and Room load
boundaries. `page_cache_*` records admission, reuse and retirement reasons without message text.
Validate a cache hit against materialized rows, absence of a new initial Room load, exact target
settlement and actual painted frames; a hit marker or veil timeout alone is not performance proof.

Reset the tag to its normal threshold after capture:

```sh
adb shell setprop log.tag.MotdAutoFollow INFO
```

The native stack provides deterministic inputs for the baseline matrix:

```sh
./test/e2e/local-stack.sh burst       # 12 numbered PRIVMSGs, then QUIT
./test/e2e/local-stack.sh jpq         # JOIN/PART/JOIN/QUIT, no chat text
./test/e2e/local-stack.sh jpq-storm 200 # paced peer PART/JOIN cycles for live chat viewport checks
./test/e2e/local-stack.sh push TOKEN  # tagged highlight + DM for UnifiedPush checks
./test/e2e/local-stack.sh canonical TOKEN # repeated text + account-backed PM nick rewrite
./test/e2e/local-stack.sh reconnect-gap TOKEN # retained TOKEN g01 through g40
./test/e2e/local-stack.sh reconnect-current TOKEN # live TOKEN c01 through c03
./test/e2e/local-stack.sh pause-soju  # delay socket processing without disconnecting
./test/e2e/local-stack.sh resume-soju
./test/e2e/local-stack.sh stop-soju   # force EOF; preserve config/database
./test/e2e/local-stack.sh start-soju  # restart and exercise client reconnect/catch-up
```

`control-check` connects through the public TLS listener as both the admin and
non-admin fixture users. It verifies help-based authorization, channels,
temporary network/user mutations, SASL, CertFP, broadcast notices, and debug
enable/disable cleanup without adding Python dependencies beyond the Nix shell.

`read-marker-check` connects two downstream clients to the same Soju network,
sends a timestamped message, and verifies that `draft/read-marker` broadcasts
between clients, never regresses after an older SET, and remains available after
a downstream reconnect. The live response is required inside motd’s bounded
five-second reconnect barrier: motd converges its durable local marker with the
server maximum before CHATHISTORY replay can populate unread-count queries.

`soju-read-marker-check` is the soju.im/read (`READ` command) fallback sibling:
both downstream clients request `soju.im/read` and decline `draft/read-marker`,
so Soju broadcasts `READ` instead of `MARKREAD`. It asserts the same
set/get/broadcast/persist parity as `read-marker-check` against the older
pre-standard extension. Soju picks the broadcast command per downstream client,
so a client that ACKs only `soju.im/read` sees `READ` traffic only.

`history-check [EXACT_TEXT]` authenticates as the fixture bouncer user, requires
`##motdtest` in a `CHATHISTORY TARGETS` response bounded from
`1970-01-01T00:00:00.000Z`, then requires its seeded message from
`CHATHISTORY LATEST`. It makes the first-sync discovery path and its required
three-digit fractional timestamp visible without needing an Android device.

The reconnect seed modes accept only nonempty alphanumeric tokens. `reconnect-gap`
posts forty older rows ending in `TOKEN g40`; `reconnect-current` posts three live
rows ending in `TOKEN c03`. Native `stop-soju`/`start-soju` preserve the exact
fixture database and configuration, verify the recorded listener goes down, then
wait for the listener and upstream `[connected]` status after restart.

Always pair `pause-soju` with `resume-soju`; both target the exact PID recorded
by the fixture rather than matching processes by command line.

`up` wipes previous stack state, provisions accounts and the `libera` bouncer
network, seeds `##motdtest`, and installs the reverse. It fails if ports `6667`
or `6697` are already occupied. Stop the owner by its exact PID; never use a
broad `pkill -f` pattern for ergo or soju.

The private Ergo fixture intentionally advertises `NETWORK=Libera.Chat` so the
Community journey exercises the production Libera route eligibility and real
`JOIN #motd` → persisted self-JOIN → conversation flow. The bouncer alias alone
(`libera`) is not upstream identity. This changes only the fixture's advertised
protocol identity: its local endpoints, TLS trust and fictional credentials stay
unchanged, and it never connects to public Libera.Chat. Production still excludes
known non-Libera upstreams; do not bypass that filter or create a public/direct
profile to make the journey pass.

Onboard the debug app with **Bouncer → soju**:

| Field | Value |
| --- | --- |
| Host | `127.0.0.1` |
| Port / TLS | `6697`, TLS enabled |
| Username | `motd` |
| Password | `motdtest` |

Trust the local self-signed certificate, import `libera`, and open
`##motdtest`. These credentials are local test fixtures, not secrets.

For BouncerServ authorization checks, the same stack also provisions the
non-admin account `motduser` / `motdusertest`. Use a separate debug app profile
or clear only the debug package before switching accounts. The admin account
must expose `user` and `server` command families; the non-admin account must not.

The same script exposes `obfs-*` and `obfs-xray-*` commands for VLESS + REALITY
compatibility and negative-path validation. After `up`, use
`obfs-xray-up`, `obfs-xray-validate`, and `obfs-xray-history-check` to prove
the embedded-client-compatible sing-box → Xray path carries both the TLS IRC
connection and retained history. `obfs-xray-up` reverses the local VLESS
ingress and prints a local-only URI for an arm64 device's Embedded REALITY
setting; leave the bouncer destination as `127.0.0.1:6697`. Run the base stack
first and see [`../../docs/obfuscation.md`](../../docs/obfuscation.md) for the
product model.

## Native ZNC fixture

The sibling ZNC fixture reuses the deterministic local Ergo network, adds a
self-signed ZNC 1.10.1 TLS listener on `6698`, and installs a separate adb
reverse. It owns the base stack it starts and tears it down by recorded PID.

```sh
./test/e2e/znc-stack.sh up
./test/e2e/znc-stack.sh status
./test/e2e/znc-stack.sh probe
./test/e2e/znc-stack.sh seed
./test/e2e/znc-stack.sh down
```

Connect the debug app with **Bouncer → ZNC** and trust the ephemeral certificate:

| Field | Value |
| --- | --- |
| Host | `127.0.0.1` |
| Port / TLS | `6698`, TLS enabled |
| Nickname | `motdadb` |
| Bouncer username | `motd` |
| ZNC network | `libera` |
| Bouncer password | `motdtest` |

The app combines the separate username and network inputs into ZNC's
`motd/libera` SASL authcid. Runtime state and logs remain under
`/tmp/motd-znc-stack` (override with `MOTD_ZNC_STACK_DIR`). The focused E2E
runner can exercise this branch with instrumentation arguments
`bouncerKind=znc`, `sojuPort=6698`, and `zncNetwork=libera`.

`probe` is a dependency-free socket test covering CAP negotiation, SASL PLAIN,
two attached clients, channel/query routing, self echo, a fully detached gap,
and timestamped native playback. The pinned fixture currently advertises
`batch`, `echo-message`, `message-tags`, `sasl=PLAIN`, `server-time`, and ZNC
extensions, but not `draft/chathistory`. App recovery must therefore accept
ZNC's native playback and must not issue CHATHISTORY merely because the Ergo
upstream supports it.

## IRCv3 profile and legacy avatar fixtures

For the complete profiles journey, use the two-client fixture on an authorized
device with fictional data. The device's IRC connection and avatar HTTPS
requests use a fixture-only SOCKS5 route; the host peer uses direct loopback.
The proxy accepts only `profile.test:6670` and `profile.test:443`, uses no DNS
or Internet, and serves two different images. Leave application HTTPS
destination checks and certificate verification enabled.

In a Nix shell with Python 3, OpenSSL and adb, set `SERIAL` to the explicit
authorized device id and keep `PROFILE_STATE` for both terminals:

```sh
: "${SERIAL:?Set the authorized device serial explicitly}"
adb -s "$SERIAL" get-state
export PROFILE_STATE="$(mktemp -d)"
export PROFILE_VERSION=3
umask 077
openssl req -x509 -newkey rsa:2048 -nodes -days 2 \
  -subj /CN=profile.test -addext subjectAltName=DNS:profile.test \
  -keyout "$PROFILE_STATE/key.pem" -out "$PROFILE_STATE/cert.pem"
openssl x509 -in "$PROFILE_STATE/cert.pem" -noout -fingerprint -sha256
adb -s "$SERIAL" reverse tcp:16770 tcp:16770
python3 test/e2e/fixtures/avatar-metadata-server.py --profile "$PROFILE_VERSION" \
  --tls-cert "$PROFILE_STATE/cert.pem" --tls-key "$PROFILE_STATE/key.pem" \
  --socks-port 16770 --log "$PROFILE_STATE/wire.log"
```

In a second terminal set `PROFILE_STATE` to that same path and choose the same
version. The peer registers as `fixturepeer`, subscribes to all seven keys and
joins `#profiles` on a separate IRC socket:

```sh
python3 test/e2e/fixtures/avatar-metadata-server.py --profile "$PROFILE_VERSION" \
  --tls-cert "$PROFILE_STATE/cert.pem" --peer
```

Add a custom network in the debug app: host `profile.test`, port `6670`, TLS on,
nickname `profilephone`, authentication None. Initial direct lookup is expected
to fail: select **Save anyway**, then in that network's settings expand
Connection / Obfuscation and save SOCKS5 host `127.0.0.1`, port `16770`. Connect
and accept the fixture's TLS leaf only after matching the printed fingerprint.
Join `#Profiles`; the fixture preserves the spelling already created by the
peer and resolves both spellings to the same channel. The phone starts at `+o`.
Leave device-managed self-avatar sync off; turn shared avatars on for the image
check.

In **Network Settings → User profile**, enter and explicitly publish each of the
following. After publishing, reopen User profile via the channel overflow and
check **Current server value**. For the channel fields use **Channel info →
Channel profile**. The peer should see an unsolicited update for every row.
While editing, no SET should appear until Publish or Remove is tapped.

| Target | Key | Fictional value |
| --- | --- | --- |
| `profilephone` | `avatar` | `https://profile.test/self.png?s={size}` |
| `profilephone` | `bot` | `Fixture Bot` |
| `profilephone` | `color` | `#3F51B5` |
| `profilephone` | `display-name` | `Fixture Phone` |
| `profilephone` | `homepage` | `https://example.org/profile` |
| `profilephone` | `pronouns` | `they/them` |
| `profilephone` | `status` | `Ready to chat` |
| `#profiles` | `avatar` | `https://profile.test/channel.png?s={size}` |
| `#profiles` | `display-name` | `Fixture Room` |

In the peer terminal enter `METADATA profilephone GET avatar bot color display-name homepage pronouns status`
and `METADATA #PROFILES GET avatar display-name`. Each response is a `metadata`
batch with one `761` per published field. After explicitly removing all nine
fields in the app, repeat both GETs: require one `766` per field. For each UI
operation the wire log identifies the app's outgoing SET (`C[profilephone]`),
its matching server reply (`S[profilephone]`), and the unsolicited delivery
(`S[fixturepeer]`, `761`/`766` in v3 or `METADATA` in v2). v2 peer removals
have no value argument. Verify `HTTPS ... GET /self.png?s=…` and
`/channel.png?s=…` with status `200`, and the actual distinct images, using
**Preview** in the corresponding editor if needed.

Use the peer console for live permission and independent-user checks:
Publish a channel display name first so the read-only screen has a value to
show and the denial has a previous value to preserve.

```text
MODE #profiles -o profilephone
MODE #profiles +v profilephone
METADATA #profiles SET display-name :Should be denied
MODE #profiles +q profilephone
FIXTURE REJECT #profiles display-name
METADATA * SET display-name :Fixture Observer
METADATA * SET bot :Fixture Peer Bot
METADATA * SET color :#3F51B5
METADATA * SET homepage :https://example.org/observer
METADATA * SET pronouns :they/them
METADATA * SET status :Watching the channel
METADATA * SET avatar :https://profile.test/self.png?s={size}
PRIVMSG #profiles :Profile fixture message
```

Pause after `-o` and again after `+v`: the phone shows read-only values with
neither write control. The peer's unauthorized SET receives
`FAIL METADATA KEY_NO_PERMISSION`. After `+q` (above operator in advertised
`PREFIX=(qov)!@+`), the phone regains editing. The `FIXTURE REJECT` command makes
only the next matching SET fail despite the visible role; the editor must report
the denial and keep its current server value. Try again to confirm success. Check
the peer's nick sheet and name presentation in the timeline while ensuring its
IRC nick stays visible. In **Settings → Chat → Conversation**, toggle
**Display names first**; try both orders and restore the original. Turn off shared-avatar consent and
confirm the remote image falls back, even if the URL remains visible in
metadata; restore consent afterward. Every peer key can be independently
cleared with `METADATA * SET <key>`. Remove the temporary channel display name
before finishing. Disconnect/reconnect and check the new wire segment contains
no unprompted profile SETs.

To rerun in v2, stop the fixture and peer and repeat with `PROFILE_VERSION=2`
and fresh wire log output (a restart starts with no published values). Keep the
same certificate and key when reusing the app's verified pin. To finish, delete
only the disposable network, stop both terminals, and remove its reverse:

```sh
adb -s "$SERIAL" reverse --remove tcp:16770
```

The required `bootstrappedNavigationSettingsAndBouncerSmoke` instrumentation
journey also runs an isolated pinned loopback IRC fixture with no host or ADB
changes. It exercises both User profile entry points, Channel Info navigation,
published/removed values, a denied write, and member/voice/operator/higher
prefix transitions, checking exact SET arguments against the fixture's wire
history.

For the previous avatar-only smoke, omit `--profile`. The plaintext fixture
advertises v2, creates `#avatars` and publishes a remote HTTPS avatar with a
`{size}` placeholder; it can use an external endpoint and is not the isolated
profile journey:

```sh
python3 test/e2e/fixtures/avatar-metadata-server.py
adb -s "$SERIAL" reverse tcp:6670 tcp:6670
```

Add a custom network at `127.0.0.1:6670`, TLS off, authentication None, and any
valid identity. Confirm the plaintext warning for this local reverse only.
Publish and clear a self HTTPS URL. Turning off **Show shared user avatars**
should send `METADATA * UNSUB avatar`, clear the remote image and show the
monogram fallback. Restore the preference; the transcript defaults to
`/tmp/motd-avatar-metadata.log`.

Delete the disposable network, remove the reverse, and stop the fixture with
Ctrl-C:

```sh
adb -s "$SERIAL" reverse --remove tcp:6670
```

## IRCv3 Ready fixture

The deterministic plaintext fixture on port `6671` is shaped like a capable
Solanum connection. It negotiates ratified `no-implicit-names`,
`userhost-in-names`, and `extended-monitor`; advertises `MONITOR` and `WHOX`;
forwards a two-client invite; and emits nested netsplit/netjoin batches inside
CHATHISTORY. The probe asserts that no implicit NAMES arrives, then checks the
explicit NAMES/WHOX snapshot, MONITOR online/offline/list numerics, invite
delivery and ordered batch traffic directly. The soju leg proves alias
selection and clean degradation: the pinned bouncer omits upstream
`userhost-in-names` and strips netsplit batch wrappers while preserving the
WHOX identity and individual JOIN/QUIT membership mutations.
`invite-check` separately holds a soju downstream client open while a direct
Ergo client invites the upstream app nick, proving the two-client bouncer path.

```sh
./test/e2e/local-stack.sh up
./test/e2e/local-stack.sh ready-up
./test/e2e/local-stack.sh ready-check
./test/e2e/local-stack.sh invite-check
```

For a physical-device check, add a custom plaintext network at
`127.0.0.1:6671` with no authentication, or import the `ready-fixture` network
from the local soju account. Join `#ready`; the server must not send a roster
until Channel info, completion, or moderation requests it. Send
`/msg solanum.ready.test READY-BATCHES` to insert the deterministic split/join
pills. The transcript is `/tmp/motd-stack/ircv3-ready.log`.

```sh
./test/e2e/local-stack.sh ready-down
./test/e2e/local-stack.sh down
```

## Run the host-driven UI sweep

Copy the local template and adjust only when needed:

```sh
cp test/e2e/.env.example test/e2e/.env
nix develop -c ./test/e2e/runbook.sh
```

`test/e2e/.env` is ignored and sourced automatically. Environment variables
override its values. Important options are:

- `MOTD_APK`, `MOTD_PKG` — APK and debug package under test.
- `MOTD_SOJU_HOST`, `MOTD_SOJU_PORT`, `MOTD_SOJU_USER`, `MOTD_SOJU_PASS` —
  bouncer connection.
- `MOTD_NICK`, `MOTD_TEST_CHANNEL`, `MOTD_SECOND_NICK` — deterministic fixture
  identities and channel.
- `SERIAL` — explicit device selection.
- `E2E_PHASES` — space-separated phase letters, for example:

  ```sh
  E2E_PHASES="a b c" nix develop -c ./test/e2e/runbook.sh
  ```

The harness selects nodes by exact visible text, content description, or stable
Compose test tag surfaced as a resource id. Coordinates are derived only from a
matched node’s bounds. After every step it checks the crash log and connection
failure log.

### Phase coverage

| Phase | Coverage | Hermetic status |
| --- | --- | --- |
| A | Clean install, onboarding, TLS trust, bouncer import | Required |
| B | Chat list, server drawer, connection state and scoping | Required |
| C | Join, send, history, autocomplete, actions, reactions, reply, search | Required |
| D | Channel info, topic, mute/pin, members, leave dialog | Required with the long-lived member fixture |
| E | Channel browser and LIST search | Required |
| F | Settings, themes, message presentation, delivery, networks, about | Required |
| G | Compact and comfortable rendering | Required |
| H | Inline image viewer | Conditional; skipped without a reachable seeded image |
| I | Delete-chat cancellation, final crash sweep, clean reset | Required |
| J | Soju control-center panels, admin discovery, safe console command | Required with the local admin fixture |
| K | ntfy discovery, soju WebPush ACK, background/cold/Doze delivery, exactly-once notifications and visible rows | Conditional; skipped without F-Droid ntfy |
| R | Force-stop, retained 40-row reconnect gap, soju stop/start, newest-window and older-scroll proof | Required in the manual hermetic sweep |
| S | Deterministic public screenshot showcase | Required when selected by `headless.sh showcase` |

Phase E searches for the registered `#motd-browser` fixture through the IME, joins it, waits for
the authoritative self-JOIN, and verifies that the new buffer reaches the chat list.

Phase K is intentionally excluded from the default headless sweep because it needs an installed
UnifiedPush distributor and network access to its HTTPS relay. With the native stack already up,
run a clean debug-only proof using:

```sh
SERIAL=<device> \
MOTD_APK=app/build/outputs/apk/debug/app-debug.apk \
MOTD_SOJU_HOST=127.0.0.1 MOTD_SOJU_USER=motd MOTD_SOJU_PASS=motdtest \
E2E_PHASES="a k" nix develop -c ./test/e2e/runbook.sh
```

The test uses public ntfy only for encrypted WebPush bodies. It never prints endpoint URLs or key
material, never touches `io.github.trevarj.motd`, and always exits forced-idle mode during cleanup.
The runbook also snapshots all three global Android animation scales before disabling animations
and restores the exact original values on every normal exit, failure, or interruption. If the
snapshot cannot be completed, it leaves the device's animation settings unchanged.

The minimal committed environment is A–C. The manual exhaustive workflow widens this to
A–H/J/R/I. DM, mention, typing, member, and moderation checks need a live second
identity; missing optional fixture state is reported as a skip rather than a
false failure.

### Results and diagnostics

Each step logs `ok`, `FAIL`, `SKIP`, or a diagnostic note, followed by a final
check/failure/skip count. The command writes `summary.json` and exits non-zero
on failures. XML dumps, failure logcat, and diagnostic screenshots go
to `test/e2e/artifacts/`, which is ignored. The showcase phase is the explicit
exception: its three named PNGs are public outputs, while ordinary runbook
screenshots remain diagnostic or color-only checks. Accessibility/semantic
state is the preferred oracle for ordinary tests.

Common failure causes:

- `unauthorized`/`offline` device or an unset `SERIAL` with multiple devices;
- a stale process holding `6667` or `6697`;
- a notification or certificate dialog covering onboarding;
- IME movement between dump and tap;
- delayed IRC registration/history; or
- missing second-identity/image fixtures in optional phases.

Use `local-stack.sh status`, inspect the saved artifact and XML dump, and check
the exact failing step before increasing timeouts or changing selectors.

## Hermetic Docker and emulator path

The hermetic stack is ergo → soju with self-signed TLS and deterministic
CHATHISTORY, exposed to Android emulators at `10.0.2.2:6697`.

```sh
./test/e2e/hermetic-stack.sh up
cp test/e2e/.env.ci test/e2e/.env
nix develop -c ./gradlew :app:assembleE2e
nix develop -c ./test/e2e/runbook.sh
./test/e2e/hermetic-stack.sh down
```

The hermetic controller also exposes `reconnect-gap TOKEN`, `reconnect-current
TOKEN`, `history-check [EXACT_TEXT]`, `stop-soju`, and `start-soju`. Its
stop/start path uses Docker Compose service lifecycle commands only: it never
uses `down` or removes the soju volume, and restart waits for health plus the
exact upstream `[connected]` status.

Running this manually requires an already-booted x86_64 emulator. CI supplies
the emulator and installs the E2E APK before invoking the same runbook. Stack
topology and intentional image/version pins are documented in
[`hermetic/README.md`](hermetic/README.md).

## Stable selector policy

Prefer a stable per-item test tag for repeatable rows and a content description
for icon-only or color-only state. Existing anchors include onboarding controls,
drawer network rows, message containers, the composer field, channel members,
settings switches, bouncer rows, and search results. If UI copy or hierarchy
changes, update the semantics and the runbook in the same change.
