#!/usr/bin/env bash
set +x
set -euo pipefail
if [ "$#" -ne 3 ]; then
  echo 'usage: apksim-suite.sh APK_DIR OUTPUT_DIR IMAGE' >&2
  exit 2
fi

exec 2>/dev/null
E2E_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
set -a
. "$E2E_DIR/fast-suite.env"
set +a

exec python3 - "$1" "$2" "$3" "$E2E_DIR" <<'PY'
import csv
import io
import json
import math
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

CLASS = "io.github.trevarj.motd.RequiredHeadlessE2eTest"
JOURNEY_ORDER = (
    "unreadHistoryEntersAtMarkerAndRemainsCanonical",
    "bootstrappedNavigationSettingsAndBouncerSmoke",
    "sendEchoPersistsVisibleRowAndReconnects",
    "onboardingTrustsEphemeralTlsAndImportsNetwork",
)
EXPECTED = {(CLASS, method) for method in JOURNEY_ORDER}
ARGUMENTS = {
    "annotation": "ANNOTATION", "sojuHost": "SOJU_HOST", "sojuPort": "SOJU_PORT",
    "sojuUser": "SOJU_USER", "sojuPassword": "SOJU_PASSWORD", "nick": "NICK",
    "channel": "CHANNEL", "ergoPort": "ERGO_PORT", "ergoUser": "ERGO_USER",
    "ergoPassword": "ERGO_PASSWORD", "secondNick": "SECOND_NICK", "e2eRunId": "RUN_ID",
}


def mount(source, target, readonly=False):
    buffer = io.StringIO()
    fields = ["type=bind", f"source={source}", f"target={target}"]
    csv.writer(buffer).writerow(fields + (["readonly"] if readonly else []))
    return buffer.getvalue().removesuffix("\r\n")


def classify_failure(failure):
    message = failure.get("message", "")
    if message.startswith("timed out ") or "TestTimedOutException" in message:
        return "TIMEOUT"
    if message.startswith("not run:"):
        return "TEST_NOT_RUN"
    if message.startswith("apksim "):
        return "PROCESS_INCOMPLETE"
    return "TEST_FAILED"


def case_result(node):
    try:
        duration = float(node.get("time", ""))
        if not math.isfinite(duration) or duration < 0:
            raise ValueError
    except ValueError:
        duration = None
    failure = node.find("failure")
    if failure is not None:
        return "fail", classify_failure(failure), duration
    if node.find("skipped") is not None:
        return "skipped", "SKIPPED_CASE", duration
    if duration is None or any(child.tag != "properties" for child in node):
        return "fail", "INVALID_CASE", duration
    return "pass", "NONE", duration


def report(xml, runner_failure):
    cases = {}
    if xml is not None and xml.stat().st_size:
        try:
            root = ET.parse(xml).getroot()
        except (ET.ParseError, OSError):
            runner_failure = runner_failure or "INVALID_REPORT"
        else:
            if root.tag != "testsuite" or root.get("name") != "apksim":
                runner_failure = runner_failure or "INVALID_REPORT"
            nodes = root.findall("testcase")
            for node in nodes:
                key = node.get("classname"), node.get("name")
                if key in EXPECTED:
                    cases[key] = ("fail", "DUPLICATE_CASE", None) if key in cases else case_result(node)
                elif key == ("(listing)", "incomplete"):
                    error = node.find("failure")
                    if error is not None:
                        kind = classify_failure(error)
                        runner_failure = runner_failure or ("TIMEOUT" if kind == "TIMEOUT" else "DISCOVERY_FAILED")
            if len(nodes) != len(EXPECTED) or cases.keys() != EXPECTED:
                runner_failure = runner_failure or "CASE_PARITY_FAILED"
            for field, count in (
                ("tests", len(nodes)),
                ("failures", sum(node.find("failure") is not None for node in nodes)),
                ("skipped", sum(node.find("skipped") is not None for node in nodes)),
            ):
                if root.get(field) != str(count):
                    runner_failure = runner_failure or "INVALID_REPORT"
    else:
        runner_failure = runner_failure or "MISSING_REPORT"

    outcomes = []
    for method in JOURNEY_ORDER:
        result, failure, duration = cases.get((CLASS, method), ("missing", "MISSING_CASE", None))
        outcomes.append(dict(name=f"{CLASS}#{method}", result=result, failureClass=failure, durationSeconds=duration))
    failure = runner_failure or next((case["failureClass"] for case in outcomes if case["result"] != "pass"), "NONE")
    return failure, outcomes


def run_suite(apk_dir, image, fingerprint, private, xml):
    args = ["-e", "sojuTlsSha256", fingerprint]
    for key, setting in ARGUMENTS.items():
        args.extend(["-e", key, os.environ[f"FAST_E2E_{setting}"]])
    cidfile = private / "container-id"
    command = [
        "docker", "run", "--rm", "--pull=never", "--network", "host", "--cap-drop", "ALL",
        "--security-opt=no-new-privileges", "--log-driver", "none", "--cidfile", str(cidfile),
        "--env", "APKSIM_STANDBY=0", "--entrypoint", "instrument.py",
        "--mount", mount(apk_dir / "app-e2e.apk", "/work/app-e2e.apk", readonly=True),
        "--mount", mount(apk_dir / "app-e2e-androidTest.apk", "/work/app-e2e-androidTest.apk", readonly=True),
        "--mount", mount(xml.parent, "/results"), "--", image,
        "/work/app-e2e.apk", "/work/app-e2e-androidTest.apk", "--xml", "/results/junit.xml",
        "--isolate", "-j", "1", "--order", "suite", "--timings", "off", "--keep-class-errors",
        "--prewarm", "off", "--prepare", "off", "--retry-isolated", "0", "--grant-permissions",
        "--test-timeout", "720", *args, "--", "--realtime-clock",
    ]
    start = time.monotonic()
    failure, code = None, None
    try:
        with subprocess.Popen(command, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) as docker:
            try:
                code = docker.wait(timeout=18 * 60)
            finally:
                if code is None:
                    docker.kill()
    except subprocess.TimeoutExpired:
        failure = "TIMEOUT"
    except OSError:
        failure = "RUNNER_ERROR"
    finally:
        duration = round(time.monotonic() - start, 3)
        if code is None and cidfile.is_file():
            try:
                subprocess.run(["docker", "rm", "-f", cidfile.read_text().strip()],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
            except (OSError, subprocess.TimeoutExpired):
                pass
    return failure, code, duration


def benchmark(apk_dir, image, fixture_script):
    if not all((apk_dir / name).is_file() for name in ("app-e2e.apk", "app-e2e-androidTest.apk")):
        return (*report(None, "APK_MISSING"), 0.0)
    try:
        fingerprint = subprocess.run(["bash", fixture_script, "tls-fingerprint"], check=True,
                                     stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=30).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        fingerprint = b""
    if len(fingerprint) != 64 or any(c not in b"0123456789abcdef" for c in fingerprint):
        return (*report(None, "FIXTURE_FINGERPRINT_FAILED"), 0.0)

    with tempfile.TemporaryDirectory(prefix="motd-apksim-") as temp_dir:
        private = Path(temp_dir)
        results = private / "results"
        results.mkdir()
        results.chmod(0o755)
        xml = results / "junit.xml"
        xml.touch()
        xml.chmod(0o666)
        runner_failure, code, duration = run_suite(apk_dir, image, fingerprint.decode("ascii"), private, xml)
        failure, cases = report(xml, runner_failure)
        if code not in (0, 1) and not runner_failure:
            failure = "RUNNER_ERROR"
        elif code == 1 and failure == "NONE":
            failure = "RUNNER_ERROR"
    return failure, cases, duration


def interrupted(signum, _frame):
    raise SystemExit(128 + signum)


signal.signal(signal.SIGTERM, interrupted)
signal.signal(signal.SIGINT, interrupted)
apk_dir, output_dir, image, e2e_dir = sys.argv[1:]
output = Path(output_dir).resolve()
output.mkdir(parents=True, exist_ok=True)
result_file = output / "result.json"
result_file.unlink(missing_ok=True)
failure, cases, duration = benchmark(Path(apk_dir).resolve(), image, Path(e2e_dir) / "hermetic-stack.sh")
result = "pass" if failure == "NONE" else "fail"
with result_file.open("w") as stream:
    json.dump(dict(result=result, failureClass=failure, durationSeconds=duration, cases=cases), stream, indent=2)
    stream.write("\n")
result_file.chmod(0o644)
for case in cases:
    duration = case["durationSeconds"]
    timing = f" ({duration:.3f}s)" if duration is not None else ""
    print(f'{case["name"]}: {case["result"]} [{case["failureClass"]}]{timing}')
sys.exit(0 if result == "pass" else 1)
PY
