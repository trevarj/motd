# motd macrobenchmarks

Jetpack Macrobenchmark journeys against local IRC fixtures. `:benchmark` instruments `:app`'s
`benchmark` build type (`io.github.trevarj.motd.benchmark`): release code, not debuggable,
shell-profileable, debug-signed. Debuggable builds are several times slower in Compose, so never
compare numbers from `debug` or `e2e` builds.
The app's benchmark build runs Kotlin and KSP non-incrementally to avoid stale Compose
bytecode across measured builds. Build the APK once per source revision, not once per journey.

| Benchmark | Measures |
| --- | --- |
| `StartupBenchmark#coldStartToChatList` | Cold start of an onboarded soju account; the measured journey waits for the fixture channel row |
| `TimelineScrollBenchmark#flingIntoRetainedHistory` | One older-directed fling and its inertial tail in a warm, already-local plain-text chat timeline |
| `ChatInteractionBenchmark#firstKeyboardRise` | First composer tap in a populated chat after restarting the app, with the system keyboard initially hidden |
| `ChatInteractionBenchmark#send{Comfortable,Compact,TwoLine}PopulatedSteady` | First pending-bubble draw, first observable pending body, and separately the visible server echo, in a populated chat |
| `ChatInteractionBenchmark#firstSendComfortablePopulatedSteady` | Same send after restarting the app process, with the populated database retained |

- `timeToInitialDisplayMs` (TTID): Android's first rendered app frame, which can be an empty chat list.
- `timeToFullDisplayMs` (TTFD): the app's fully-drawn signal for the first usable local chat list.
- `FrameTimingMetric`: frame timing during the measured startup journey.
- For scrolling, report `frameDurationCpuMs` P50/P90/P95/P99 and, on API 31+, `frameOverrunMs`
  P50/P90/P95/P99 (positive means the frame missed its deadline). These describe the
  measured window, not startup, network history paging, or media-heavy chat performance.

Onboarding, certificate validation, and waiting for the seeded preview happen outside the measured
journey. These metrics do not measure TLS connection or history sync time.

Before every scroll iteration, setup opens the chat, scrolls until retained row 020 or older
is visible, and returns to newest (090 and the final welcome visible, jump button gone).
Only one fixed-step gesture in the center of the unobscured timeline and a bounded accessibility
settle are timed. An unchanged, unsettled, or boundary-adjacent landing fails; the oldest visible
row must remain newer than 045. Accessibility settling is not GPU-idle proof. On the chosen device,
check the first Perfetto trace for scrolling after finger release. The landing guard reduces paging
risk but does not prove that no network request overlapped. Keep refresh rate fixed: UIAutomator
dispatches swipe steps at VSync.

**Each test invocation clears all app data for `io.github.trevarj.motd.benchmark`**, including any
saved certificate trust. Keep personal data out of this package. The soju fixture setup imports
the local `libera` network through the real soju UI and accepts the certificate only if its
SHA-256 matches the required `sojuTlsSha256` argument.

## Running on a connected device

Use a dedicated device, preferably a physical phone for scroll measurements. Run the journeys
separately against fresh default-profile native soju fixture directories; stop one stack before
starting the other. The fixture uses `##motdtest` on `libera` with the final preview
`motdadb: welcome to the seed channel`. Initialize submodules and set the device once:

```sh
git submodule update --init --recursive
export ANDROID_SERIAL='<benchmark-device-serial>'
```

### Startup (ordinary seed)

```sh
(
  set -e
  export MOTD_STACK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/motd-startup.XXXXXX")"
  stack() { nix develop .#e2e-stack -c bash ./test/e2e/local-stack.sh "$@"; }
  trap 'stack down' EXIT
  MOTD_STACK_PROFILE=default MOTD_BENCHMARK_SCROLL=0 stack up
  fingerprint="$(stack tls-fingerprint)"
  nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
    '-Pandroid.testInstrumentationRunnerArguments.class=io.github.trevarj.motd.macrobenchmark.StartupBenchmark#coldStartToChatList' \
    -Pandroid.testInstrumentationRunnerArguments.sojuTlsSha256="$fingerprint"
)
```

### Timeline fling (extended seed)

The opt-in stack adds 90 numbered short and wrapping plain-text rows before the same final
welcome. `up` fails unless the host CHATHISTORY probe sees all 90 rows and the final welcome
in a retained LATEST batch with strictly increasing millisecond timestamps. Do not run
`seed` or generate other channel traffic after `up`.

```sh
(
  set -e
  export MOTD_STACK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/motd-scroll.XXXXXX")"
  stack() { nix develop .#e2e-stack -c bash ./test/e2e/local-stack.sh "$@"; }
  trap 'stack down' EXIT
  MOTD_STACK_PROFILE=default MOTD_BENCHMARK_SCROLL=1 stack up
  fingerprint="$(stack tls-fingerprint)"
  nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
    '-Pandroid.testInstrumentationRunnerArguments.class=io.github.trevarj.motd.macrobenchmark.TimelineScrollBenchmark#flingIntoRetainedHistory' \
    -Pandroid.testInstrumentationRunnerArguments.sojuTlsSha256="$fingerprint"
)
```

The benchmark defaults to the native fixture account at `sojuHost=127.0.0.1`, `sojuPort=6697`,
with `nick=motdadb`, `channel=##motdtest`, and `iterations=10`. Fixture account overrides are
`sojuUser` and `sojuPassword`. Results (JSON and Perfetto traces) land in
`benchmark/build/outputs/connected_android_test_additional_output/`.
Record device/API, display size, refresh rate, compilation mode, and iteration count with
results. Compare only runs with the same device geometry, font scale, and gesture settings.
There is no CI timing threshold.

The default build is arm64 only. For an x86_64 emulator (no embedded obfuscation core), add
`-PmotdBenchmarkAbi=x86_64 -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`.
Emulator numbers are for spotting regressions between commits, not absolute phone performance.

## Cold startup with retained Soju history

This is a separate, single-launch benchmark, not a Macrobenchmark journey. It uses
`:app:assembleHistorybench` (`io.github.trevarj.motd.historybench`): non-debuggable,
shell-profileable and debug-signed. The runner installs it fresh, applies Android's `speed`
compiler filter, commits and marks one anchor read in each room, then force-stops the app.
It sends the burst through native Ergo while the app is stopped and independently checks
the retained corpus over Soju's TLS IRC connection. Only then does it cold-launch the normal
launcher activity and observe commits. A proof provider is present only in this APK and
requires ADB shell UID; the manifest also declares `android.permission.DUMP`. The app and
host probe trust only the fixture certificate for the generated loopback endpoint.

From the repo root, with submodules initialized, use the same unlocked, screen-on primary
user on a dedicated USB-connected device (Android 10+, unrooted ADB shell; turn off Wi-Fi
and mobile data before creating an ADB reverse). Build and save one APK per revision. The default APK ABI is
`arm64-v8a`; `-PmotdBenchmarkAbi=x86_64` builds for an emulator without the libbox native
core. Keep emulator and phone observations separate.

```sh
nix develop -c bash ./gradlew :app:assembleHistorybench

serial='<benchmark-device-serial>'
apk=app/build/outputs/apk/historybench/app-historybench.apk
runs="$(mktemp -d "${TMPDIR:-/tmp}/motd-history.XXXXXX")"
run_history() {
  nix develop -c nix develop .#e2e-stack -c bash -c '
    export PATH="$ANDROID_SDK_ROOT/platform-tools:$PATH"
    exec python3 benchmark/run-history-startup.py "$@"
  ' historybench "$@"
}
run_history --serial "$serial" --apk "$apk" \
  --output "$runs/12x40" --channels 12 --messages 40
run_history --serial "$serial" --apk "$apk" \
  --output "$runs/14x120" --channels 14 --messages 120
```

The outer shell supplies the pinned SDK (ADB and SDK `aapt2`); the inner shell supplies
the pinned fixture tools (Ergo, Soju, `sojuctl`, OpenSSL, and Python in a UTF-8 locale).
The exact runner does not look for translated UI labels or require a device locale change.
Use a short output path without spaces; the fixture uses Unix-domain sockets under that
path. Each `--output` must be a new directory. Host listeners bind only to `127.0.0.1`;
the default TCP ports are 19667 for Ergo and 19697 for Soju. Only Soju is reversed to the
device. If needed, choose separate unused unprivileged ports with `--ergo-port` and
`--soju-port`. Never expose a listener, use wireless ADB or reuse a real account. The
runner refuses to replace an existing historybench package or ADB reverse, and cleans up
its own install, reverse and fixture directory on exit while preserving proof files.
After a hard interruption or reported cleanup failure, verify ownership before manually
stopping the fixture with `nix develop .#e2e-stack -c python3 benchmark/soju-history-corpus.py down "$output/corpus"`
(`output` is the interrupted run's output directory). Use the pinned shell for device cleanup:
`nix develop -c adb -s "$serial" reverse --remove tcp:19697` (use that run's Soju port) and
`nix develop -c adb -s "$serial" uninstall io.github.trevarj.motd.historybench`.
Do not remove another run's resources.

| Balanced case | Expected durable state at cold catch-up |
| --- | --- |
| 12×40 | 480 new rows plus 12 retained anchors; ordinals 0–40 per room, no missing interval |
| 14×120 | 700 new rows plus 14 retained anchors; ordinals 0 and 71–120 per room, one recoverable gap between the anchor and 71 in each room |

A timestamp-only zero-width boundary at the anchor is reported separately from a missing
interval. The run fails on mismatched ordinals or server times, changed anchors or read
markers, wrong cursor or gap geometry, or non-history delivery of burst rows. Keep
`summary.json` with the server and app proof JSON, diagnostic journal and launcher output.
`visibleWaveChannels` names the first wave of 12 rooms, not rooms observed on screen; the
14-room case also reports the overflow boundary and completion for all rooms.

`--diagnostics full` is the default and preserves the stock logging workload. Use
`--diagnostics landmarks` on an APK that supports it to omit nonessential diagnostic
events before formatting or writing them, while retaining the phase, wave-membership,
and retry evidence used by the runner. Both modes use the same timing and exact proof.
The runner records `diagnosticsMode` in `summary.json` and treats older APKs and
summaries without this field as `full`.

For a paired comparison, repeat with the candidate APK and a fresh output directory,
adding `--baseline "$runs/14x120/summary.json"` for the same case (likewise for 12×40).
Use ordinary-launcher proofs from the same serial/device build and API, ABI, compiler
filter, case and negotiated capability. The exact proof totals, checkpoint coverage
relative to the newest corpus row, and visible-wave room membership must match. Keep
the diagnostics mode the same when comparing revisions. To isolate logging overhead,
run `full` and `landmarks` with the exact same APK and pass one run's `summary.json`
as `--baseline` for the other; cross-mode comparisons reject different APK hashes.
Keep device conditions comparable and repeat pairs in alternating order before drawing
a performance conclusion. Manually pinned or notification-opened trials are not
ordinary-launcher baselines.

`*DurableAfterMsRange` bounds completion using committed Room observations and the
Android `/proc/uptime` launch timestamp (10 ms resolution). The lower bound allows for
that launch timestamp's truncation and uses the preceding query's start (or process start).
The upper bound is the qualifying query's end. Check `maxSampleGapMs`, and report both
ends of each interval. Discovery is bounded by diagnostic landmarks, not measured
at the wire; the exact SQL proof comes after
sampling. None of these are first-visible UI, frame or TLS latency measurements.
`visibleWaveComparison` reports `improved`, `regressed`, or `overlapping bounds` for a
single eligible pair. Overlap is inconclusive; a slower non-overlapping pair is a
measurement, not a harness failure or a CI threshold.

### Optional SQLite comparison

On a physical phone, add `--sqlite` to either case with a historybench APK that supports it.
After the ordinary timed launch and exact Room snapshot proof, the runner saves `sqlite.json`
and exports the final diagnostic journal. The raw comparison uses identical private copies
of one settled database snapshot with the platform and bundled SQLite drivers. It checks
matching results for recent-page reads, room boundaries, FTS searches and a synthetic history
page commit. The report includes both engine versions, source IDs, selected compile options,
writer settings and repeated timings. These are warmed, single-connection driver workloads,
not two versions of the app running Room.

The app still uses platform SQLite through Room. `summary.json` adds
`roomLatestPageTransactions`, one elapsed-time sample per cold child LATEST page (12 or 14).
Each sample includes the count of primary messages returned by the server, not just newly
inserted rows. The interval starts after the per-network writer lock is acquired and includes
Room/coroutine wait, Kotlin ingestion and commit; it is not pure SQL time. Launch-relative
offsets still inherit the launch clock's 10 ms uncertainty. Separately, `sqlite.json` includes
`pagingRefreshSamplesUs` from one actual local Room `PagingSource` refresh per settled room,
outside startup. These are not remote history, UI rendering or bundled Room timings. A move
to the bundled driver for Room would require separately porting its legacy migrations,
callbacks, open-helper and transaction APIs.

## Running on a device farm

Build both APKs (`:app:assembleBenchmark :benchmark:assembleBenchmark`) and run the
self-instrumenting test APK with the corresponding class/method filter and fixture arguments.
Use a disposable, correctly seeded fixture on a private network reachable by the test device;
do not expose the listener publicly or use a real account.

## Chat interactions (direct, loopback-only fixture)

Use a dedicated physical device with the app in English and the same shell-profileable `benchmark` build. The
`ChatInteractionBenchmark` class onboards directly as `motdbench` without TLS or credentials.
It does not use the soju fixture or `sojuTlsSha256`.

Start the Python 3.10+ stdlib fixture from the repository root and wait for
`IRC fixture ready on 127.0.0.1:17668`:

```sh
nix develop -c python3 benchmark/chat-fixture.py
```

Use USB ADB on a dedicated device with Wi-Fi and mobile data off before creating the
reverse: `adbd` may bind the device-side port on all interfaces even when the host
listener binds to loopback. Do not run this fixture over wireless ADB.
In another terminal, reverse the port and run either the full class or one journey
(set `METHOD` to the test method name to append `#methodName` to the filter):

```sh
SERIAL='<benchmark-device-serial>'
export ANDROID_SERIAL="$SERIAL"
nix develop -c adb -s "$SERIAL" reverse tcp:17668 tcp:17668
benchmark=io.github.trevarj.motd.macrobenchmark.ChatInteractionBenchmark
nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=${benchmark}${METHOD:+#$METHOD}"
```

Remove the reverse with `nix develop -c adb -s "$SERIAL" reverse --remove tcp:17668`
and stop the fixture with Ctrl-C when done. `--port` changes the host listener port for
local diagnostics; the benchmark expects port 17668 on the device. Keep the listener on
loopback only: never expose it, tunnel it onto a public interface, or use a real IRC account.
The fixture has no authentication, TLS, durable storage, rate limits, or other production
server behavior beyond its small IRC subset.

Run `firstKeyboardRise` with the same device, IME, and compilation mode on both revisions.
It restarts the app, not the keyboard process, on each iteration. The reported IME-window
and composer-rise times are accessibility observations, not presentation timestamps.
Use the Perfetto trace and app frame timings to judge smoothness during the rise.

Both rooms reload their seed on each connection. `#bench-a` has 40 retained rows including
a tagged embedded reply, a roster with `benchalice` and 300 unrelated nicks, and the newest
anchor `chat-a ready`.
`#bench-b` has `chat-b ready`. In `#bench-a`, each unique plain `0 bench fail …` payload is
rejected immediately the first time; its next send gets a labelled self echo after 1.2 seconds
so the app can expose pending retry separately from confirmation. `bench burst…` echoes
normally and adds six incoming rows, ending with `incoming burst ready`.

### Composer-to-timeline sends

| Layout | Keyboard stays open | Back immediately after Send | Scroll immediately after Send |
| --- | --- | --- | --- |
| Comfortable | `sendComfortableSteady` | `sendComfortableDismiss` | `sendComfortableScroll` |
| Compact | `sendCompactSteady` | `sendCompactDismiss` | `sendCompactScroll` |
| Two-line | `sendTwoLineSteady` | `sendWhileDismissingKeyboard` | `sendTwoLineScroll` |

`sendComfortableReplySteady` also sends an embedded reply and checks the echoed row shows
the staged parent. Layout selection, opening
the keyboard and staging the text all happen before measurement. The fixture delays each
`bench flight` echo by 350 ms. Steady and dismissal journeys check the keyboard state, one
echoed row, and no departure from newest.

Local outgoing rows take their full height without a placement spring. For an eligible
single-row send, measure the real bubble's flight from the composer separately from
tap-to-first-readable glyphs. With the IME steady and dismissing, history makes room on the
first frame and keyboard movement does not restart the flight.

The scroll journeys start at newest and immediately swipe down 70% of the unobscured timeline
in 14 steps after tapping Send. They require a newly visible history row, the return-to-newest
button still present and the sent row offscreen after a one-second accessibility settle.
The unique echo is checked on reopening at newest, outside the trace. `ToHistory` latency
includes the settle: do not compare it to tap-to-echo latency or treat it as animation duration.

To run just the ten send journeys against the direct fixture, using the `benchmark` variable above:

```bash
methods=(sendComfortable{Steady,Dismiss,Scroll} sendCompact{Steady,Dismiss,Scroll}
         sendTwoLine{Steady,Scroll} sendWhileDismissingKeyboard sendComfortableReplySteady)
filter=$(printf '%s,' "${methods[@]/#/${benchmark}#}")
nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=${filter%,}"
```

### Populated steady sends

For a before/after comparison, run the **same harness** on both revisions of the release-style
`benchmark` app. On the dedicated USB device prepared above, start a fresh direct fixture with the
same flags for each run. This example uses a deep seed and no concurrent traffic:

```sh
nix develop -c python3 benchmark/chat-fixture.py --history-rows 600 --roster-extra 300 --burst-rows 0
```

In the terminal with `ANDROID_SERIAL` and the USB reverse:

```sh
nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
  '-Pandroid.testInstrumentationRunnerArguments.class=io.github.trevarj.motd.macrobenchmark.ChatInteractionBenchmark#sendComfortablePopulatedSteady' \
  -Pandroid.testInstrumentationRunnerArguments.compilationMode=aot \
  -Pandroid.testInstrumentationRunnerArguments.iterations=10
```

Use `sendCompactPopulatedSteady` and `sendTwoLinePopulatedSteady` in place of
`sendComfortablePopulatedSteady` to measure the other layouts.

Keep the compilation mode, iteration count, keyboard, refresh rate and display settings fixed.
Save each run's JSON, Perfetto traces and `MotdChatBench` output before running the other revision.
Compare the `ToPendingBody` median and p95 within each layout. The test starts at newest
with the keyboard open and stages a unique body before the tap. It must observe one matching
visible numeric-ID row before the echo, then one matching server-ID row with no local duplicate
after settling. Comfortable and Compact also require the pending status; Two-line continuations
omit the timestamp and status header. Both latencies start at the same tap.
`ToEchoedRow` includes the fixture's 1.5 s delay; report it separately.
These are accessibility observations, not GPU frame presentation timestamps. For frame
latency, measure from the app-targeted Send `ACTION_UP` to the SurfaceFlinger present
timestamp for the frame containing `motd pending bubble draw`. Report draw time separately
if the corresponding frame was dropped or cannot be matched.

The `#bench-a` fixture knobs are independent; omitting them retains the original seed and
roster, with no live burst:

| Flag | Default | Effect |
| --- | ---: | --- |
| `--history-rows` | 40 | Total seed rows, 40–5000; extra rows precede the usual seed |
| `--roster-extra` | 300 | Unrelated nicks, 0–5000, in addition to the client and the two named senders |
| `--burst-rows` | 0 | Incoming rows per measured send, 0–500; use only for a separate burst comparison |
| `--omit-populated-echo-time` | off | Omit the server timestamp only from the measured self-echo; preserve the pending row's clock time |

During the first untimed setup, the fixture replays the extra retained rows on the same connection
before echoing a unique setup message. This delivers the deep seed to the app without relying on
the 50-row CHATHISTORY page limit; matching message IDs identify overlap with already paged rows.
The benchmark waits for the setup echo and logs `chat_message_bench-prefill-600-…` for the
600-row seed. This acknowledges ordered delivery before the measured send, not a local SQL count
or a 600-row visible page. Previous measured sends remain in the timeline for later iterations.
An opt-in burst starts only when the fixture receives a measured send from that connection, emits
the configured finite batch before its echo delay, and creates no periodic or background traffic.
Burst rows also remain in the local history, so keep the same iteration count and compare that
profile only to itself. Do not send setup or burst triggers to a real IRC network.

Use the timestamp-free echo arm to measure same-position, metadata-only confirmation. Keep
the default timestamped echo as a fallback control. In the Perfetto window, `motd compact
confirmed` identifies the compact confirmation; a `select` followed by `retimed` rejects the
small page and uses the native refresh. Neither arm removes the intentional 1.5 s fixture delay.

### App Baseline Profile

The generated `app/src/main/baselineProfiles/baseline-prof.txt` ships in the release and
benchmark APKs. It records app code used to open a populated chat, send a plain message and
an embedded reply, and send while dismissing the keyboard. It is not a DEX-layout Startup Profile.

To regenerate, use the direct loopback fixture with `--history-rows 600` as above on an API 33+
device, then run:

```sh
nix develop -c bash ./gradlew :benchmark:connectedBenchmarkAndroidTest \
  '-Pandroid.testInstrumentationRunnerArguments.class=io.github.trevarj.motd.macrobenchmark.ChatBaselineProfile#firstSend'
```

Replace the checked-in profile with the test's `ChatBaselineProfile_firstSend-baseline-prof.txt`
from the additional test output. Do not copy the timestamped duplicate. The collector clears only
the benchmark app's data and completes onboarding and history replay before collection.

For comparison, run `firstSendComfortablePopulatedSteady` on the same APK source with and without
the app profile file. `compilationMode=baseline` requires the packaged profile and uses zero
compilation warmups; the APK without the app profile still has dependency profiles. Use
`compilationMode=aot` as a fully compiled reference. Each iteration restarts the app process
before opening the chat and staging the draft. Report pending-body observations separately from
the fixture echo and use Perfetto's frame timeline for deadline misses.

### Other interactions

On first join, setup uses the return-to-newest action if the initial unread viewport hides the
ready marker, then waits for the marker before leaving the room.

The class covers warm switching between the two loaded rooms, incremental key input, nick
autocomplete, a long multiline accessibility replacement and edit, jumping from an embedded reply
to its source, and failed-send controls, retry, and local deletion. Deletion reports opening
the confirmation separately from applying it. Failure journeys keep earlier rows: run the same
iteration count when comparing builds. The replacement journey does not use the system
clipboard or measure a paste.
Before timing the pick, the nick journey waits for the clickable `benchalice` suggestion and
reads its visible center. It verifies the pick by the completed editor text; its timings do not
identify the first frame containing the suggestion.

`ChatInteractionBenchmark#scrollDuringPresenceWave` opens a tracked private query and flings
through the channel while the direct fixture sends paced MONITOR changes. Run with
`-Pandroid.testInstrumentationRunnerArguments.presenceMode=active` and `presenceMode=quiet`
in separate, otherwise identical runs. Both check that history moved and the fixture completed;
the query badge must turn online only in the active run. Full-window frame metrics also include
the send and return-to-list controls; the separate scroll observation does not.

For fully compiled comparisons, pass `-Pandroid.testInstrumentationRunnerArguments.compilationMode=aot`.
The default for chat interactions is `baseline` (require the packaged Baseline Profile with zero compilation warmups).
`iterations` defaults to 10.

Report results **per journey**, not as a class-wide aggregate. Keep the per-method JSON
and Perfetto traces with the device/API, refresh rate, compilation mode and iterations;
use the same device geometry, font scale and gesture settings for comparisons.
Report `frameDurationCpuMs` and, where available, `frameOverrunMs` percentiles for the
measured window. A visible or settled accessibility node marks a UI observation, not
GPU presentation or idleness; use the trace to check frame presentation and jank. These
numbers do not characterize production IRC latency, TLS, or soju.
