#!/usr/bin/env python3
"""One absent-process, release-like historybench launch against an owned real Soju corpus."""

import argparse
from contextlib import ExitStack
import datetime as dt
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import ssl
import subprocess
import sys
import tempfile
import time

from network_phone_probes import check_uploads, open_relays


PACKAGE = "io.github.trevarj.motd.historybench"
FIXTURE = Path(__file__).with_name("soju-history-corpus.py")
PROVIDER = f"content://{PACKAGE}.proof"
EPOCH = dt.datetime(1970, 1, 1, tzinfo=dt.timezone.utc)
CASES = {(12, 40), (14, 120)}
DIAGNOSTICS_MODES = ("full", "landmarks")
LAUNCH_CLOCK_QUANTUM_MS = 10


def require(condition, message):
    if not condition:
        raise ValueError(message)


def run(cmd, timeout=30, check=True):
    result = subprocess.run(cmd, encoding="utf-8", stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    if check and result.returncode:
        # Do not echo argv or the fixture's setup stdout (contains disposable credentials).
        raise ValueError(f"{Path(cmd[0]).name} command failed ({result.returncode}): {result.stdout if cmd[0] != sys.executable else 'see private fixture state'}")
    return result


def stamp(iso):
    return (dt.datetime.fromisoformat(iso.replace("Z", "+00:00")) - EPOCH) // dt.timedelta(milliseconds=1)


def save(path, result):
    path.write_text(json.dumps(result, indent=2) + "\n")


def source_rows(path, channels, messages):
    raw = json.loads(path.read_text())["channels"]
    require(set(raw) == {f"#history-{i:02}" for i in range(1, channels + 1)}, "Unexpected corpus room set")
    result = {}
    for name, rows in raw.items():
        require([row["ordinal"] for row in rows] == list(range(messages + 1)), f"Unexpected server corpus ordinals in {name}")
        times = [stamp(row["timestamp"]) for row in rows]
        require(all(a < b for a, b in zip(times, times[1:])), f"Non-injective server timestamps in {name}")
        result[int(name[-2:])] = times
    return result


def verify_rooms(proof, corpus, burst, initial=None):
    rooms = {room["channel"]: room for room in proof["rooms"]}
    require(len(proof["rooms"]) == len(rooms) and rooms.keys() == corpus.keys(), "Missing/duplicate durable fixture rooms")
    # This is one child-network TARGETS watermark, repeated by the Room join, not a room cursor.
    # A final page's commit can precede checkpoint settlement, especially with no overflow.
    checkpoints = {room["watermark"] for room in rooms.values()}
    require(len(checkpoints) == 1 and None not in checkpoints, "Missing or inconsistent child TARGETS watermark")
    anchor_latest = max(times[0] for times in corpus.values())
    require(next(iter(checkpoints)) >= anchor_latest, "Child TARGETS watermark predates the frozen anchors")
    for channel, room in rooms.items():
        rows = room["rows"]
        times = corpus[channel]
        bounded = burst > 50
        start = burst - 49 if bounded else 1
        expected = [0, *range(start, burst + 1)]
        actual = [row[0] for row in rows]
        label = f"#history-{channel:02}"
        require(actual == expected, f"{label}: expected ordinals {expected}, got {actual}")
        require(room["joined"] and [row[2] for row in rows] == [times[i] for i in expected], f"{label}: membership or server times differ")
        require(room["readEvent"] in (rows[0][1], (1 << 63) - 1) and room["readTime"] == room["remoteRead"] == times[0],
                f"{label}: anchor/read marker wrong")
        require(room["newest"] == times[burst] and room["oldest"] is not None and room["oldest"] <= times[0], f"{label}: cursor range wrong")
        expected_gaps = {f"{times[0]}:{times[start]}:1"} if bounded else {""}
        if burst and not bounded and proof["capability"]["references"] == ["TIMESTAMP"]:
            expected_gaps.add(f"{times[0]}:{times[0]}:1")
        require(room["gaps"] in expected_gaps, f"{label}: unexpected gap geometry {room['gaps']!r}")
        if initial is not None:
            require(room["id"] == initial[channel]["id"] and rows[0][:4] == initial[channel]["rows"][0][:4], f"{label}: seed anchor was replaced")
            require(all(row[4] and not row[5] for row in rows[1:]), f"{label}: tail included non-history or live delivery")
    return rooms


def summarize(proof, trace, start, stop, child, rooms, include_sqlite=False):
    offset = proof["clockUtcMs"] - proof["clockElapsedMs"]
    logs = []
    for line in trace.splitlines():
        fields = line.split()
        if not fields or line.startswith("#"):
            continue
        utc = stamp(fields[0])
        vals = dict(field.split("=", 1) for field in fields[1:] if "=" in field)
        elapsed = utc - offset
        if elapsed >= proof["processStartMs"] - 3:
            logs.append((elapsed, vals))
    relevant = [(at, fields) for at, fields in logs if fields.get("network_id") == str(child)]
    require(not any(f.get("event") == "events_dropped" for _, f in logs), "Diagnostic journal dropped events")

    def events(name):
        return [(at, fields) for at, fields in relevant if fields.get("event") == name]

    ready = [(at, f) for at, f in events("state_changed") if f.get("state") == "Ready"]
    sync = events("network_sync_started")
    batch = events("batch_started")
    require(ready and sync and batch, "Missing Ready/discovery/batch diagnostic landmarks")
    ready_at, ready_fields = ready[0]
    # Bound Soju children can emit initial Ready before the post-bind CAP ACK.
    cap = proof["capability"]
    require(cap and cap["limit"] >= 50 and cap["references"], "Unexpected/missing app history capability observation")
    require(not any(f.get("event") in {"catch_up_failed", "target_history_refused", "target_history_timed_out"} or f.get("retry_recommended") == "true" for _, f in relevant), "Catch-up needed a retry or reported an error")

    windows = {}
    wave_two = events("catch_up_wave_two_started")
    visible_channels = set(rooms)
    if len(rooms) > 12:
        require(wave_two and int(wave_two[0][1]["targets"]) == len(rooms) - 12, "Missing/mismatched overflow diagnostic landmark")
        # Fingerprints identify actual rooms entering playback before the baseline overflow boundary.
        boundary_seq = int(wave_two[0][1]["seq"])
        targets = {f.get("target_fp") for _, f in events("batch_finished") if int(f["seq"]) < boundary_seq}
        visible_channels = {ch for ch in rooms if hashlib.sha256(f"#history-{ch:02}".encode()).hexdigest()[:16] in targets}
        require(len(visible_channels) == 12, "Could not identify all twelve planned visible-wave fixture rooms")
    for sample in proof["samples"]:
        low = sample["priorFromMs"] or proof["processStartMs"]
        high = sample["toMs"]
        for channel, count, newest in sample["rooms"]:
            if newest and channel in rooms and count == len(rooms[channel]["rows"]):
                windows.setdefault(channel, [low, high])
    require(windows.keys() == rooms.keys(), "Missed qualifying committed snapshots")

    def endpoint(channels, relative_to, start_uncertainty_ms=0):
        low, high = (max(windows[ch][i] for ch in channels) - relative_to for i in range(2))
        return [max(0, low - start_uncertainty_ms), high]

    boundary_count = sum(room["gaps"] == f"{room['readTime']}:{room['readTime']}:1" for room in rooms.values())
    summary = {
        "launchT0ElapsedMs": start,
        "launchClockQuantumMs": LAUNCH_CLOCK_QUANTUM_MS,
        "launcherCommandReturnedAfterMs": stop - start,
        "processStartedAfterMs": proof["processStartMs"] - start,
        "childReadyDiagnosticAfterMs": ready_at - start,
        "childReadyAdvertisedHistoryCap": ready_fields.get("cap_chathistory") == "true",
        "historyCapabilityObservedAfterMs": cap["observedMs"] - start,
        "capability": {k: v for k, v in cap.items() if k != "observedMs"},
        "discoveryStartApproxAfterMs": sync[0][0] - start,
        "discoveryEndUpperBoundAfterMs": batch[0][0] - start,
        "visibleWaveChannels": sorted(visible_channels),
        "visibleWaveDurableAfterMsRange": endpoint(visible_channels, start, LAUNCH_CLOCK_QUANTUM_MS),
        "visibleWaveDurableAfterReadyMsRange": endpoint(visible_channels, ready_at),
        "visibleWaveOverflowBoundaryDiagnosticAfterMs": wave_two[0][0] - start if wave_two else None,
        "allNewestDurableAfterMsRange": endpoint(rooms, start, LAUNCH_CLOCK_QUANTUM_MS),
        "allNewestDurableAfterReadyMsRange": endpoint(rooms, ready_at),
        "perRoomObservationsElapsedMs": windows,
        "exactProofAfterMs": proof["proofMs"] - start,
        "exactVerificationAfterLastSampleMs": proof["proofMs"] - proof["lastObservedMs"],
        "maxSampleGapMs": proof["maxSampleGapMs"],
        "fixtureMessagesDurable": sum(len(room["rows"]) - 1 for room in rooms.values()),
        "retainedAnchors": len(rooms),
        "gapRooms": sum(bool(room["gaps"]) for room in rooms.values()) - boundary_count,
        "zeroWidthBoundaryRooms": boundary_count,
        "observedChildWatermarkUtcMs": next(iter(rooms.values()))["watermark"],
        "newestFixtureRowUtcMs": max(room["newest"] for room in rooms.values()),
    }
    if include_sqlite:
        launch_us = start * 1000
        cold_start_us = max(start, proof["processStartMs"]) * 1000
        transactions = [
            fields for _, fields in events("page_transaction_committed")
            if fields.get("component") == "history" and int(fields["started_elapsed_us"]) >= cold_start_us
        ]
        require(len(transactions) == len(rooms),
                f"Expected {len(rooms)} cold child LATEST transactions, got {len(transactions)}")
        channels_by_target = {hashlib.sha256(f"#history-{ch:02}".encode()).hexdigest()[:16]: ch for ch in rooms}
        require({fields.get("target_fp") for fields in transactions} == channels_by_target.keys(),
                "Cold child LATEST transactions do not cover the exact fixture rooms")
        sync_seq = int(sync[0][1]["seq"])
        overflow_seq = int(wave_two[0][1]["seq"]) if wave_two else None
        samples = []
        for fields in transactions:
            channel = channels_by_target[fields["target_fp"]]
            seq = int(fields["seq"])
            require(seq > sync_seq and (overflow_seq is None or (seq < overflow_seq) == (channel in visible_channels)),
                    f"Room {channel}: LATEST transaction was outside its catch-up phase")
            primary_count = int(fields["primary_count"])
            elapsed_us = int(fields["elapsed_us"])
            require(primary_count == min(len(rooms[channel]["rows"]), 50) and elapsed_us >= 0,
                    f"Room {channel}: invalid LATEST transaction sample")
            samples.append({
                "channel": channel,
                "primaryCount": primary_count,
                "startedAfterLaunchUs": int(fields["started_elapsed_us"]) - launch_us,
                "elapsedUs": elapsed_us,
            })
        summary["roomLatestPageTransactions"] = sorted(samples, key=lambda sample: sample["startedAfterLaunchUs"])
    return summary


def verify_sqlite(proof, channels):
    require(proof.get("rooms") == channels, "SQLite snapshot has the wrong fixture room count")
    paging_samples = proof.get("pagingRefreshSamplesUs")
    require(isinstance(paging_samples, list) and len(paging_samples) == channels and
            all(type(value) is int and value >= 0 for value in paging_samples),
            "Expected one settled Room Paging refresh sample per channel")
    for name in ("platform", "bundled"):
        engine = proof.get(name)
        require(isinstance(engine, dict) and
                isinstance(engine.get("sqliteVersion"), str) and engine["sqliteVersion"] and
                isinstance(engine.get("sqliteSourceId"), str) and engine["sqliteSourceId"] and
                isinstance(engine.get("compileOptions"), list),
                f"Missing {name} SQLite engine identity")
        require(engine.get("journalMode") == "wal" and engine.get("synchronous") == 1 and
                engine.get("foreignKeys") == 1 and engine.get("walAutoCheckpointPages") == 1000,
                f"Unexpected {name} SQLite writer settings")
    reports = proof.get("proof", {})
    for workload in ("recent", "boundaries", "fts", "committedAppend"):
        result = reports.get(workload, {})
        require(type(result.get("rows")) is int and result["rows"] > 0 and
                re.fullmatch(r"[a-f0-9]{1,16}", result.get("checksum", "")),
                f"Missing shared SQLite row proof for {workload}")


def aapt2(override):
    if override:
        return override
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if sdk:
        found = sorted(Path(sdk).glob("build-tools/*/aapt2"), reverse=True)
        if found:
            return str(found[0])
    shell = shutil.which("aapt2")
    if shell:
        return shell
    raise ValueError("aapt2 needed to validate APK ownership; pass --aapt2")


def compare_visible_wave(before, after):
    require(isinstance(before, dict), "Baseline must be a benchmark summary object")
    before_diagnostics = before.get("diagnosticsMode", "full")
    require(before_diagnostics in DIAGNOSTICS_MODES, "Unknown baseline diagnostics mode")
    require(before_diagnostics == after["diagnosticsMode"] or before.get("apkSha256") == after["apkSha256"],
            "Cross-mode comparisons require the exact same APK to isolate diagnostic overhead")
    matched = (
        "case", "abi", "sdk", "deviceFingerprint", "deviceSerialSha256", "compilerFilter", "capability",
        "fixtureMessagesDurable", "retainedAnchors", "gapRooms", "zeroWidthBoundaryRooms", "visibleWaveChannels",
    )
    mismatched = [key for key in matched if before.get(key) != after[key]]
    require(not mismatched, f"Baseline and candidate conditions/proofs do not match: {', '.join(mismatched)}")

    def covered_corpus(summary):
        watermark = summary.get("observedChildWatermarkUtcMs")
        newest = summary.get("newestFixtureRowUtcMs")
        require(type(watermark) is int and watermark > 0 and type(newest) is int and newest > 0,
                "Invalid discovery checkpoint evidence")
        return watermark >= newest

    require(covered_corpus(before) == covered_corpus(after),
            "Baseline and candidate have different discovery checkpoint coverage")
    old = before.get("visibleWaveDurableAfterMsRange")
    new = after["visibleWaveDurableAfterMsRange"]
    require(isinstance(old, list) and len(old) == 2 and all(type(value) is int for value in old) and 0 <= old[0] <= old[1],
            "Invalid baseline visible-wave observation range")
    if new[0] > old[1]:
        return "regressed"
    old_lower = old[0] if "launchClockQuantumMs" in before else max(0, old[0] - LAUNCH_CLOCK_QUANTUM_MS)
    if new[1] < old_lower:
        return "improved"
    return "overlapping bounds"


def experiment(args):
    apk = args.apk.resolve(strict=True)
    badging = run([aapt2(args.aapt2), "dump", "badging", str(apk)]).stdout
    require(re.search(rf"^package: name='{re.escape(PACKAGE)}'", badging, re.M), "Refusing an APK outside the isolated historybench package")
    abi_match = re.search(r"^native-code:\s*(.+)$", badging, re.M)
    require(abi_match, "Unable to identify benchmark APK ABI")
    abi, = re.findall(r"'([^']+)'", abi_match[1])
    require(not re.search(r"^application-debuggable", badging, re.M), "History benchmark APK must not be debuggable")
    adb = ["adb", "-s", args.serial]
    output = args.output.resolve()
    output.mkdir(mode=0o700)
    state = output / "corpus"
    installed = reverse = filehost_reverse = False
    reverse_port = f"tcp:{args.soju_port}"
    filehost_port = f"tcp:{args.filehost_port}"
    relays = ExitStack()

    def shell(*argv, timeout=30, check=True):
        return run([*adb, "shell", shlex.join(map(str, argv))], timeout=timeout, check=check).stdout.strip()

    def corpus(action, *extra):
        result = run([sys.executable, str(FIXTURE), action, str(state), *map(str, extra)], timeout=120, check=False)
        if result.returncode:
            detail = next((line for line in result.stdout.splitlines() if line.startswith("history fixture: ")), "")
            raise ValueError(f"Soju corpus {action} failed ({result.returncode}): {detail or 'see private fixture state'}")
        return result.stdout

    def provider(method, **params):
        command = ["content", "call", "--uri", PROVIDER, "--method", method]
        for name, value in params.items():
            kind = "i" if type(value) is int else "s"
            command.extend(["--extra", f"{name}:{kind}:{value}"])
        raw = shell(*command, timeout=90)
        prefix = "proof="
        if prefix not in raw or not raw.startswith("Result: Bundle["):
            (output / f"{method}-error.txt").write_text(raw + "\n")
            raise ValueError(f"{method} failed; see {method}-error.txt")
        payload, _ = json.JSONDecoder().raw_decode(raw.split(prefix, 1)[1])
        save(output / f"{method}.json", payload)
        return payload

    def resolve_launcher():
        name = shell("cmd", "package", "resolve-activity", "--brief", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", PACKAGE).splitlines()[-1]
        require(re.fullmatch(re.escape(PACKAGE) + r"/[\w.]+", name), "Missing isolated normal launcher activity")
        return ["am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", name]

    def network_proofs(capture, launch, pid, child):
        parts = {}
        for label, delay in (("normal", 0), ("delayed", 0.25)):
            capture.options_delay = delay
            request_start = len(capture.http)
            uploaded = provider("network-uploads", child=child, port=args.filehost_port)
            parts[label] = check_uploads(state, args.filehost_port, uploaded, capture.http[request_start:])
            save(output / f"uploads-{label}.json", uploaded)
        if args.lag:
            start = time.monotonic()
            shell("input", "keyevent", "KEYCODE_HOME")
            require(PACKAGE not in shell("dumpsys", "activity", "activities").split("topResumedActivity=")[-1].splitlines()[0],
                    "Home did not background the benchmark launcher")
            corpus("live", 9001)
            live = provider("network-live-proof", child=child, channels=args.channels, channel=1, ordinal=9001)
            require(live["pid"] == int(pid) and live["row"][4:] == [False, True], "Background delivery was not live on the original process")
            time.sleep(max(0, start + 125 - time.monotonic()))
            resume = time.monotonic()
            shell(*launch)
            corpus("live", 9002)
            live = provider("network-live-proof", child=child, channels=args.channels, channel=1, ordinal=9002)
            require(live["pid"] == int(pid) and live["row"][4:] == [False, True], "Resume delivery was not live on the original process")
            time.sleep(max(0, resume + 35 - time.monotonic()))
            parts["lag"] = capture.lag(start, resume, time.monotonic())
        parts["registry"] = provider("network-registry")
        parts["mirror"] = provider("network-mirror")
        return parts

    try:
        require(shell("am", "get-current-user") == "0", "Only the unlocked primary Android user is supported")
        sdk = int(shell("getprop", "ro.build.version.sdk"))
        require(sdk >= 29 and abi in shell("getprop", "ro.product.cpu.abilist").split(","), "Device needs Android 10+ and an ABI matching the APK")
        users = re.findall(r"UserInfo\{(\d+):", shell("pm", "list", "users"))
        require("0" in users, "Unable to enumerate Android users for package ownership check")
        for user in users:
            packages = shell("pm", "list", "packages", "--user", user, "-u", PACKAGE).splitlines()
            require(f"package:{PACKAGE}" not in packages, "Historybench already exists; refusing to replace or clear it")
        filehost = ["--https-port", args.https_port, "--filehost-port", args.filehost_port] if args.network else []
        corpus("up", "--channels", args.channels, "--messages", args.messages, "--soju-port", args.soju_port, "--ergo-port", args.ergo_port, *filehost)
        reverse_target = reverse_port
        if args.network:
            relay_port, capture = relays.enter_context(open_relays(state, args.soju_port, args.https_port, args.filehost_port))
            reverse_target = f"tcp:{relay_port}"
        run([*adb, "reverse", "--no-rebind", reverse_port, reverse_target])
        reverse = True
        if args.network:
            run([*adb, "reverse", "--no-rebind", filehost_port, filehost_port])
            filehost_reverse = True
        installation = run([*adb, "install", "--user", "0", str(apk)], timeout=90).stdout
        require("Success" in installation.splitlines(), "Android did not confirm the fresh historybench installation")
        installed = True
        if sdk >= 33:
            shell("pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
        # Apply the same non-profile-guided compiler filter before setup on both revisions.
        require("Success" in shell("cmd", "package", "compile", "-m", "speed", "-f", PACKAGE, timeout=60), "Device could not apply the speed compiler filter")
        cert_der = ssl.PEM_cert_to_DER_cert((state / "cert.pem").read_text())
        pin = hashlib.sha256(cert_der).hexdigest()
        setup = provider("setup", port=args.soju_port, pin=pin, mode=args.mode, diagnostics=args.diagnostics)
        # Stock APKs ignore the extra and omit this field: they only support full logging.
        require(setup.get("diagnosticsMode", "full") == args.diagnostics,
                f"APK did not enable requested diagnostics mode {args.diagnostics}")
        child = setup["child"]
        if args.marker_queries:
            provider("network-marker-seed", child=child, count=args.marker_queries)
        launch = resolve_launcher()
        shell(*launch)
        anchors = provider("anchors", child=child, channels=args.channels)
        if args.marker_queries:
            provider("network-marker-proof", child=child, count=args.marker_queries)
        shutil.copyfile(state / "anchors.json", output / "server-anchors.json")
        seed = verify_rooms(anchors, source_rows(output / "server-anchors.json", args.channels, 0), 0)
        shell("am", "force-stop", PACKAGE)
        require(not shell("pidof", PACKAGE, check=False), "Fixture app remained running after force-stop")
        corpus("burst")
        (output / "server-verify.txt").write_text(corpus("verify"))
        shutil.copyfile(state / "burst.json", output / "server-burst.json")
        frozen = source_rows(output / "server-burst.json", args.channels, args.messages)
        require(all(rows[0] == seed[ch]["rows"][0][2] and rows[1] - rows[0] > 1000 for ch, rows in frozen.items()), "Frozen corpus changed the seed or reused its discovery second")
        newest_server_ms = max(times[-1] for times in frozen.values())
        wait_ms = newest_server_ms + 250 - int(shell("date", "+%s%3N"))
        require(wait_ms <= 5000, "Device wall clock is too far behind the Soju fixture")
        if wait_ms > 0:
            time.sleep(wait_ms / 1000)
        require(int(shell("date", "+%s%3N")) >= newest_server_ms, "Device UTC has not reached the retained corpus")

        # CLOCK_BOOTTIME in centiseconds, read on Android just before launch and after am returns.
        cmd = f"if pidof {PACKAGE} >/dev/null; then exit 31; fi; "
        cmd += "read -r t _ </proc/uptime; echo t0=$t; " + shlex.join(launch) + "; status=$?; "
        cmd += "read -r t _ </proc/uptime; echo returned=$t; exit $status"
        launch_requested = time.monotonic()
        raw_launch = shell("sh", "-c", cmd)
        (output / "launcher.txt").write_text(raw_launch + "\n")
        t0, returned = (round(float(re.search(rf"^{key}=(\d+\.\d+)$", raw_launch, re.M)[1]) * 1000) for key in ("t0", "returned"))
        require("Error" not in raw_launch and "Warning" not in raw_launch, "Normal launcher did not cold-start the device app")
        pid = shell("sh", "-c", f"for i in 1 2 3 4 5 6 7 8 9 10; do pidof {PACKAGE} && exit; sleep .1; done; exit 32")
        proof_args = dict(child=child, channels=args.channels, burst=args.messages, mode=args.mode, pid=int(pid))
        proof = provider("measure", **proof_args)

        def diagnostics():
            journal = shell("content", "read", "--uri", PROVIDER + "/diagnostics")
            (output / "diagnostics.txt").write_text(journal + "\n")
            return journal

        if not args.sqlite:
            trace = diagnostics()
        try:
            require(shell("pidof", PACKAGE) == pid and proof["processStartMs"] >= t0, "Startup process was not the normally launched cold process")
            diagnostics_mode = proof.get("diagnosticsMode", "full")
            require(diagnostics_mode == args.diagnostics, "Requested diagnostics mode did not persist across force-stop")
            require(proof["lastObservedMs"] is not None, "Timed out with incomplete durable coverage; partial samples are in measure.json")
            rooms = verify_rooms(proof, frozen, args.messages, seed)
            if args.sqlite:
                sqlite = provider("sqlite", **proof_args)
        finally:
            if args.sqlite:
                trace = diagnostics()
        if args.sqlite:
            verify_sqlite(sqlite, args.channels)
        summary = summarize(proof, trace, t0, returned, child, rooms, include_sqlite=args.sqlite)
        summary["case"] = [args.channels, args.messages, args.mode]
        summary["abi"] = abi
        summary["sdk"] = sdk
        summary["deviceFingerprint"] = shell("getprop", "ro.build.fingerprint")
        summary["deviceSerialSha256"] = hashlib.sha256(args.serial.encode()).hexdigest()
        summary["compilerFilter"] = "speed"
        summary["diagnosticsMode"] = diagnostics_mode
        with apk.open("rb") as f:
            summary["apkSha256"] = hashlib.file_digest(f, "sha256").hexdigest()
        try:
            if args.baseline:
                before = json.loads(args.baseline.read_text())
                summary["visibleWaveComparison"] = compare_visible_wave(before, summary)
        finally:
            save(output / "summary.json", summary)
            print(json.dumps(summary, indent=2))
        if args.network:
            try:
                marker = capture.markers(launch_requested, args.channels, args.marker_queries)
                marker["proof"] = provider("network-marker-proof", child=child, count=args.marker_queries)
                save(output / "marker-wire.json", marker)
                save(output / "network.json", network_proofs(capture, launch, pid, child))
            finally:
                save(output / "wire.json", capture.irc)
                save(output / "http.json", capture.http)
    finally:
        # Clean only resources acquired by this invocation, not the user's other app or reverses.
        cleanup_failed = False
        for command in (
            [*adb, "uninstall", PACKAGE] if installed else None,
            [*adb, "reverse", "--remove", reverse_port] if reverse else None,
            [*adb, "reverse", "--remove", filehost_port] if filehost_reverse else None,
        ):
            if command is not None:
                try:
                    cleanup_failed |= bool(run(command, check=False).returncode)
                except subprocess.TimeoutExpired:
                    cleanup_failed = True
        try:
            relays.close()
        finally:
            if state.is_dir():
                try:
                    cleanup_failed |= bool(run([sys.executable, str(FIXTURE), "down", str(state)], check=False).returncode)
                except subprocess.TimeoutExpired:
                    cleanup_failed = True
        if cleanup_failed:
            print("Cleanup failed for an owned benchmark resource; do not reuse this run's package, port or fixture directory without checking ownership.", file=sys.stderr)
            if sys.exc_info()[0] is None:
                raise ValueError("Benchmark cleanup failed")


def main():
    parser = argparse.ArgumentParser(
        description=__doc__,
        epilog=(
            "Use the same unlocked, screen-on primary user/device, matching APK ABI and ports for both "
            "revisions. Requires unrooted adb shell, adb reverse, aapt2 and the native .#e2e-stack tools. "
            "Startup t0 is device /proc/uptime (10 ms resolution) immediately before am start. "
            "Committed completion uses Room observation ranges, not diagnostic batch-end or UI previews; "
            "discovery end is only an upper bound and exact proof runs after the timed observation."
        ),
    )
    parser.add_argument("--serial", required=True, help="explicit adb serial; unlocked primary user")
    parser.add_argument("--apk", required=True, type=Path, help="isolated non-debuggable :app:assembleHistorybench APK")
    parser.add_argument("--output", required=True, type=Path, help="new output directory (must not already exist)")
    parser.add_argument("--channels", required=True, type=int)
    parser.add_argument("--messages", required=True, type=int)
    parser.add_argument("--mode", default="balanced", choices=("balanced",))
    parser.add_argument("--diagnostics", default="full", choices=DIAGNOSTICS_MODES,
                        help="full logging (default, including stock APKs) or benchmark landmarks only")
    parser.add_argument("--sqlite", action="store_true", help="compare platform and bundled SQLite after exact startup proof")
    parser.add_argument("--baseline", type=Path, help="optional matched baseline summary.json; different diagnostics modes require identical APKs")
    parser.add_argument("--aapt2", help="Android SDK aapt2 for validating APK package and ABI")
    parser.add_argument("--soju-port", default=19697, type=int)
    parser.add_argument("--ergo-port", default=19667, type=int)
    parser.add_argument("--network", action="store_true", help="measure network workloads after the exact startup proof")
    parser.add_argument("--marker-queries", default=0, type=int, help="optionally seed archived query targets for scaled marker startup")
    parser.add_argument("--lag", action="store_true", help="include a 125-second Home and 35-second resume wire sample")
    parser.add_argument("--https-port", default=19698, type=int)
    parser.add_argument("--filehost-port", default=19699, type=int)
    args = parser.parse_args()
    try:
        require((args.channels, args.messages) in CASES, "Choose 12×40 (overlap/no gap) or 14×120 (visible wave + overflow/gaps)")
        require(re.fullmatch(r"[\w.:-]+", args.serial) and args.serial not in {".", ".."}, "Invalid device serial")
        require(1024 <= args.soju_port <= 65535 and 1024 <= args.ergo_port <= 65535 and args.soju_port != args.ergo_port, "Ports must be distinct and unprivileged")
        require(not (args.marker_queries or args.lag) or args.network, "--marker-queries and --lag require --network")
        require(0 <= args.marker_queries <= 244, "Choose 0..244 synthetic query targets")
        if args.network:
            ports = {args.soju_port, args.ergo_port, args.https_port, args.filehost_port}
            require(len(ports) == 4 and all(1024 <= port <= 65535 for port in ports), "All network fixture ports must be different and unprivileged")
        lockdir = Path(tempfile.gettempdir()) / f"motd-historybench-{os.getuid()}"
        lockdir.mkdir(mode=0o700, exist_ok=True)
        with (lockdir / args.serial).open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            experiment(args)
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        parser.exit(1, f"history startup: {error}\n")


if __name__ == "__main__":
    main()
