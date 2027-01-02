#!/usr/bin/env python3
"""Validate the signed Play AAB and its locally generated APK splits."""

import argparse
import hashlib
import json
import mmap
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

PACKAGE = "io.github.trevarj.motd"
ANDROID = "{http://schemas.android.com/apk/res/android}"
PAGE = 16384
R8_METADATA = "BUNDLE-METADATA/com.android.tools/r8.json"
R8_MAPPING = "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map"
APP_CLASS_MAPPING = re.compile(re.escape((PACKAGE + ".").encode()) + rb"(\S+) -> (\S+):\s*")
BUNDLE_LIB = re.compile(r"[^/]+/(lib/([^/]+)/[^/]+\.so)")
APK_LIB = re.compile(r"lib/[^/]+/[^/]+\.so")
BASE_LIBS = {f"base/lib/arm64-v8a/{name}" for name in (
    "libbox.so", "libmotd_nemotron.so", "libmotd_text.so", "libmotd_translate.so", "libmotd_whisper.so",
)}


def need(condition, message):
    if not condition:
        raise ValueError(message)


def output(*command):
    return subprocess.check_output(command, text=True, encoding="utf-8", errors="replace")


def check_manifest(xml, version_name, version_code):
    manifest = ET.fromstring(xml)
    need(manifest.get("package") == PACKAGE, f"Expected applicationId {PACKAGE}")
    need(manifest.get(ANDROID + "versionName") == version_name, "AAB versionName differs from stock")
    need(manifest.get(ANDROID + "versionCode") == version_code, "AAB versionCode differs from stock")
    need(manifest.get(ANDROID + "versionCodeMajor", "0") == "0", "Unexpected versionCodeMajor")
    app = manifest.find("application")
    need(app is not None and app.get(ANDROID + "debuggable", "false") == "false", "Expected a non-debuggable AAB")
    receivers = {receiver.get(ANDROID + "name"): receiver for receiver in app.findall("receiver")}
    prefix = "org.unifiedpush.android.embedded_fcm_distributor.impl."
    fcm = receivers.get(prefix + "FirebaseReceiver")
    need(fcm is not None and fcm.get(ANDROID + "exported") == "true"
         and fcm.get(ANDROID + "permission") == "com.google.android.c2dm.permission.SEND"
         and "com.google.android.c2dm.intent.RECEIVE" in {
             action.get(ANDROID + "name") for action in fcm.findall("intent-filter/action")
         }, "Missing protected Play push receiver in the merged manifest")
    distributor = receivers.get(prefix + "UnifiedPushReceiver")
    need(distributor is not None and distributor.get(ANDROID + "exported") == "false",
         "Missing private Play UnifiedPush receiver in the merged manifest")


def check_elf(details, name):
    need(re.search(r"^\s*Machine:\s*AArch64\s*$", details, re.MULTILINE), f"{name}: expected AArch64 ELF")
    need(re.search(r"^\s*Type:\s*DYN\b", details, re.MULTILINE), f"{name}: expected shared ELF")
    loads, relros = [], []
    for line in details.splitlines():
        fields = line.split()
        if not fields or fields[0] not in {"LOAD", "GNU_RELRO"}:
            continue
        offset, addr, _, _, size = (int(value, 16) for value in fields[1:6])
        if fields[0] == "LOAD":
            align = int(fields[-1], 16)
            need(align >= PAGE and (addr - offset) % PAGE == 0,
                 f"{name}: LOAD at {offset:#x} is not 16 KiB aligned (p_align={align:#x})")
            loads.append((addr, addr + size, "W" in "".join(fields[6:-1])))
        else:
            relros.append((addr, addr + size))
    need(loads, f"{name}: no ELF LOAD segments")
    for start, end in relros:
        if end % PAGE:
            need(not any(writable and low <= start < end < high for low, high, writable in loads),
                 f"{name}: writable data follows GNU_RELRO on a shared 16 KiB page")


def copy_entry(archive, entry, path):
    with archive.open(entry) as source, path.open("wb") as target:
        shutil.copyfileobj(source, target)


def check_r8(bundle, dex_bytes, base_checksums):
    metadata = json.loads(bundle.read(R8_METADATA))
    need(isinstance(metadata, dict) and isinstance(metadata.get("options"), dict)
         and isinstance(metadata.get("stats"), dict) and isinstance(metadata.get("dexFiles"), list)
         and all(isinstance(dex, dict) and isinstance(dex.get("checksum"), str) for dex in metadata["dexFiles"]),
         "Invalid R8 metadata")
    need(sorted(dex["checksum"] for dex in metadata["dexFiles"]) == sorted(base_checksums),
         "R8 checksums differ from the signed base DEX files")
    print(f"Uncompressed DEX: {dex_bytes} bytes; verified R8 base DEX checksums")

    # R8 reports the percentage of items for which each transformation is *disabled*.
    # https://developer.android.com/google/play/vitals/code-optimization
    for metric, flag in (("Obfuscation", "isObfuscationEnabled"), ("Optimization", "isOptimizationsEnabled"),
                         ("Shrinking", "isShrinkingEnabled")):
        need(metadata["options"].get(flag) is True, f"R8 {metric} is disabled")
        disabled = metadata["stats"].get(f"no{metric}Percentage")
        need(type(disabled) in (int, float) and 0 <= disabled <= 100, f"Invalid R8 {metric} percentage")
        coverage = 100 - disabled
        print(f"R8 {metric} coverage: {coverage:.2f}%")
        need(dex_bytes < 10_000_000 or coverage >= 25, f"R8 {metric} coverage below 25% for at least 10 MB of DEX")

    # The signed map must show actual app class renaming, not just repackaging or library changes.
    with bundle.open(R8_MAPPING) as mapping:
        for line in mapping:
            match = APP_CLASS_MAPPING.fullmatch(line)
            if match and match[1].rsplit(b".", 1)[-1] != match[2].rsplit(b".", 1)[-1]:
                print("R8 mapping confirms MOTD class renaming; confirm final scores in Play Console.")
                return
    raise ValueError("R8 mapping shows no renamed MOTD classes")


def check_dex(bundle, dexdump, scratch, expected):
    # The app already embeds the release commit in BuildConfig. Read the actual constant,
    # not an unsigned sidecar or just a SHA string anywhere in the DEX.
    descriptor = "L" + PACKAGE.replace(".", "/") + "/BuildConfig;"
    found = []
    dex_bytes = 0
    base_checksums = []
    for entry in bundle.infolist():
        if not re.fullmatch(r"[^/]+/dex/classes[0-9]*\.dex", entry.filename):
            continue
        dex_bytes += entry.file_size
        if not entry.filename.startswith("base/"):
            continue
        copy_entry(bundle, entry, scratch)
        with scratch.open("rb") as dex, mmap.mmap(dex.fileno(), 0, access=mmap.ACCESS_READ) as data:
            base_checksums.append(hashlib.sha256(data).hexdigest())
            if data.find(descriptor.encode()) < 0:
                continue
        in_class = in_field = False
        with subprocess.Popen([dexdump, "-e", scratch], stdout=subprocess.PIPE,
                              text=True, encoding="utf-8", errors="replace") as process:
            for line in process.stdout:
                key, _, value = line.partition(":")
                key, value = key.strip(), value.strip()
                if key == "Class descriptor":
                    in_class = value == f"'{descriptor}'"
                    in_field = False
                elif in_class and key == "name":
                    in_field = value == "'MOTD_SOURCE_COMMIT'"
                elif in_class and in_field and key == "value":
                    found.append(value)
                    in_field = False
            need(process.wait() == 0, f"dexdump failed on {entry.filename}")
    need(found == [f'"{expected}"'], f"AAB BuildConfig source commit {found} differs from {expected}")
    check_r8(bundle, dex_bytes, base_checksums)


def file_sha(stream):
    return hashlib.file_digest(stream, "sha256").hexdigest()


def check_bundle(bundle, readelf, scratch, dexdump, commit):
    libraries = set()
    names = set()
    with ZipFile(bundle) as archive:
        check_dex(archive, dexdump, scratch / "classes.dex", commit)
        shared_object = scratch / "native.so"
        for entry in archive.infolist():
            match = BUNDLE_LIB.fullmatch(entry.filename)
            if not match:
                continue
            name, abi = match.groups()
            need(abi == "arm64-v8a", f"Unexpected shipped ABI {abi} in {entry.filename}")
            names.add(entry.filename)
            copy_entry(archive, entry, shared_object)
            check_elf(output(readelf, "-Whl", shared_object), entry.filename)
            with shared_object.open("rb") as stream:
                libraries.add((name, file_sha(stream)))
            print(f"16 KiB ELF: {entry.filename}")
    need(BASE_LIBS <= names, f"Missing native libraries: {sorted(BASE_LIBS - names)}")
    return libraries


def check_splits(apks, zipalign, scratch, libraries):
    delivered = set()
    apk_file = scratch / "split.apk"
    with ZipFile(apks) as splits:
        for entry in splits.infolist():
            if not entry.filename.startswith("splits/") or not entry.filename.endswith(".apk"):
                continue
            copy_entry(splits, entry, apk_file)
            with ZipFile(apk_file) as apk:
                libs = [lib for lib in apk.infolist() if APK_LIB.fullmatch(lib.filename)]
                if not libs:
                    continue
                for lib in libs:
                    with apk.open(lib) as stream:
                        delivered.add((lib.filename, file_sha(stream)))
            check = subprocess.run([zipalign, "-c", "-P", "16", "4", apk_file])
            need(check.returncode == 0, f"{entry.filename}: APK ZIP alignment failed")
            print(f"16 KiB ZIP alignment: {entry.filename}")
    need(libraries == delivered, f"Locally generated splits differ from AAB native libraries: "
         f"missing={sorted(libraries - delivered)}, extra={sorted(delivered - libraries)}")


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("bundle", type=Path)
    cli.add_argument("bundletool", type=Path)
    cli.add_argument("version_name")
    cli.add_argument("version_code")
    cli.add_argument("commit")
    cli.add_argument("upload_cert_sha256", type=str.lower)
    args = cli.parse_args()
    need(re.fullmatch(r"[0-9a-f]{64}", args.upload_cert_sha256), "Invalid upload certificate SHA-256")
    need(re.fullmatch(r"[0-9a-f]{40}", args.commit), "Expected a full Git commit SHA")
    sdk = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ["ANDROID_HOME"])
    ndk = Path(os.environ["ANDROID_NDK_HOME"])
    build_tools = sdk / "build-tools/36.0.0"
    readelf = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
    dexdump, zipalign = build_tools / "dexdump", build_tools / "zipalign"
    tool = ["java", "-jar", args.bundletool]
    bundle_arg = f"--bundle={args.bundle}"
    subprocess.run(["java", Path(__file__).with_name("VerifyPlayBundleSigner.java"),
                    args.bundle, args.upload_cert_sha256], check=True)
    subprocess.run([*tool, "validate", bundle_arg], check=True)
    check_manifest(output(*tool, "dump", "manifest", bundle_arg), args.version_name, args.version_code)
    config = json.loads(output(*tool, "dump", "config", bundle_arg))
    native = config.get("optimizations", {}).get("uncompressNativeLibraries", {})
    need(native.get("alignment") == "PAGE_ALIGNMENT_16K", "BundleConfig does not request PAGE_ALIGNMENT_16K")
    print(f"{PACKAGE} {args.version_name} ({args.version_code}) {args.commit}; PAGE_ALIGNMENT_16K")

    with tempfile.TemporaryDirectory() as work:
        scratch = Path(work)
        libraries = check_bundle(args.bundle, readelf, scratch, dexdump, args.commit)
        # Never pass the upload key to bundletool. These APKs only check local split packaging.
        apks = scratch / "local.apks"
        keystore = scratch / "local.p12"
        subprocess.run(["keytool", "-genkeypair", "-keystore", keystore, "-storepass", "motd-check-only",
                        "-alias", "motd-check", "-dname", "CN=MOTD local split check", "-keyalg", "RSA",
                        "-keysize", "2048", "-validity", "2", "-noprompt"], check=True)
        subprocess.run([*tool, "build-apks", bundle_arg, f"--output={apks}", f"--ks={keystore}",
                        "--ks-key-alias=motd-check", "--ks-pass=pass:motd-check-only"], check=True)
        check_splits(apks, zipalign, scratch, libraries)
    print("Static AAB and local split checks passed; no Play-generated APKs or devices were tested.")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError) as error:
        raise SystemExit(str(error)) from error
