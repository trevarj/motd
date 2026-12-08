# MOTD agent handbook

Start with [repository policy](../AGENTS.md) and [architecture](../ARCHITECTURE.md).
Use the guide for the work in front of you:

| Task | Guide |
| --- | --- |
| Choose checks, install the pre-push hook, or diagnose Required CI | [Testing and verification](testing.md) |
| Operate a device, hermetic emulator, or bouncer fixture | [E2E operator guide](../test/e2e/README.md) |
| Measure startup, scrolling, or chat interactions | [Macrobenchmark guide](../benchmark/README.md) |
| Prepare a signed tag, publish, or recover from a failed release | [Release runbook](releases.md) |
| Generate or review chat wallpaper artwork | Explicitly load the [wallpaper skill](skills/motd-chat-wallpapers/SKILL.md); [manual evaluation](skills/motd-chat-wallpapers/evals.md) |
| Change proxy transports or push delivery | [Obfuscation](../docs/obfuscation.md) or [ntfy push](../docs/ntfy-push.md) |

[`settings.gradle.kts`](../settings.gradle.kts) lists the modules: `:irc` owns
the JVM protocol and transport, `:app` the Android client, `:ai-whisper` and
`:ai-text` the native AI integrations, and `:benchmark` the device benchmarks.
When changing streaming or long-running work, preserve cancellation and lifecycle
behavior; do not buffer whole uploads in memory.

## Gradle and Kotlin agent tools

The project-local [`.mcp.json`](../.mcp.json) registers `gradle` **disabled by
default** (`enabled: false`). When opting in through a client, launch its configured
stdio command from the repository root: `nix develop .#mcp -c gradle-mcp stdio`.
The client must initialize the session and list tools before using them. The
[flake](../flake.nix) pins the JAR in the opt-in shell; the ordinary JDK 21 /
Android shell does not fetch it. Keep `instructions: false`: server guidance is
not repository policy.

Use the connected server's actual schemas: `gradle_docs` with the version in
[`gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties),
`inspect_dependencies` for a narrow module/configuration (`checkUpdates: false`
unless requested), and `read_dependency_sources` / `search_dependency_sources` for library APIs.
Supply the absolute repository `projectRoot` explicitly; the launcher also sets
`GRADLE_MCP_PROJECT_ROOT` from its working directory when unset. `gradle` can run
scoped tasks, with `query_build` / `wait_build` for results. Build/model tools
execute Gradle configuration and may download dependencies: they are not
read-only by default. Do not publish public Build Scans, automatically run full
builds/suites, install server skills, or change global client configuration.
[`testing.md`](testing.md) and all existing Required CI rules still govern checks.

The Gradle model and dependency sources are not a Kotlin symbol index.

For Kotlin semantics, prefer a working native LSP or the
[JetBrains IDE MCP](https://www.jetbrains.com/help/idea/mcp-server.html) when a
compatible running IDE has imported/indexed this project and supplies its real
copied local client configuration; never invent an endpoint. Keep access approval
enabled and brave mode off; start with analysis/navigation tools.
The MCP Kotlin SDK implements protocol clients/servers, not code intelligence;
do not add it to the app for navigation.

Use these official Android skills as on-demand references, not project policy:

- [Edge-to-edge](https://github.com/android/skills/tree/main/system/edge-to-edge)
  for keyboard and system-bar inset bugs. MOTD already runs edge-to-edge;
  use the troubleshooting guidance, not the migration checklist.
- [Compose performance](https://github.com/android/skills/tree/main/jetpack-compose/jetpack-compose-performance)
  for diagnosing measured chat scrolling or rendering bottlenecks.
