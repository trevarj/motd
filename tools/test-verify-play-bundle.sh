#!/usr/bin/env bash
# Real bundletool, SDK/NDK tooling, and signatures; no app build or release keys.
set -euo pipefail
repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
bundletool="$(realpath "${1:?Usage: test-verify-play-bundle.sh /path/to/bundletool.jar}")"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK required}}"
bin="$sdk/build-tools/36.0.0"
clang="${ANDROID_NDK_HOME:?Pinned NDK required}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"
sha=1234567890abcdef1234567890abcdef12345678
mkdir -p module/manifest module/lib/arm64-v8a module/dex classes
cat > AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="io.github.trevarj.motd" android:versionCode="1000000" android:versionName="1.0.0">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
    <application android:extractNativeLibs="false">
        <receiver android:name="org.unifiedpush.android.embedded_fcm_distributor.impl.FirebaseReceiver"
            android:exported="true" android:permission="com.google.android.c2dm.permission.SEND">
            <intent-filter><action android:name="com.google.android.c2dm.intent.RECEIVE" /></intent-filter>
        </receiver>
        <receiver android:name="org.unifiedpush.android.embedded_fcm_distributor.impl.UnifiedPushReceiver"
            android:exported="false" />
    </application>
</manifest>
XML
"$bin/aapt2" link --proto-format --manifest AndroidManifest.xml \
  -I "$sdk/platforms/android-37.1/android.jar" -o proto.apk
unzip -p proto.apk AndroidManifest.xml > module/manifest/AndroidManifest.xml
unzip -p proto.apk resources.pb > module/resources.pb
printf 'package io.github.trevarj.motd; public class BuildConfig { public static final String MOTD_SOURCE_COMMIT = "%s"; }\n' \
  "$sha" > BuildConfig.java
printf 'class Fixture { static int sum(int a, int b) { return a + b; } }\n' >> BuildConfig.java
javac --release 11 -d classes BuildConfig.java
# Use the SDK's real R8 output, including the Play keep rule for the source commit.
# Build-Tools 36 exposes the metadata consumer through the Java API, not the CLI.
cat > CompileFixture.java <<'JAVA'
import com.android.tools.r8.R8;
import com.android.tools.r8.R8Command;
import com.android.tools.r8.origin.Origin;
import java.nio.file.Files;
import java.nio.file.Path;

class CompileFixture {
    public static void main(String[] args) throws Exception {
        var json = new StringBuilder();
        R8.run(R8Command.parse(args, Origin.unknown())
                .setBuildMetadataConsumer(metadata -> json.append(metadata.toJson())).build());
        Files.writeString(Path.of("r8.json"), json);
    }
}
JAVA
printf '%s\n' '-keep,allowobfuscation,allowoptimization class io.github.trevarj.motd.Fixture { static int sum(int,int); }' > fixture.pro
java -cp "$bin/lib/d8.jar" CompileFixture.java --release --min-api 26 --lib "$sdk/platforms/android-37.1/android.jar" \
  --pg-conf "$repo/app/src/play/proguard-rules.pro" --pg-conf fixture.pro --pg-map-output proguard.map \
  --output module/dex classes/io/github/trevarj/motd/*.class
printf 'int fixture(void) { return 16; }\n' > fixture.c
"$clang" -nostdlib -shared -Wl,-z,max-page-size=16384 fixture.c -o module/lib/arm64-v8a/libbox.so
for lib in nemotron text translate whisper; do
  cp module/lib/arm64-v8a/libbox.so "module/lib/arm64-v8a/libmotd_$lib.so"
done
printf '%s\n' '{"optimizations":{"uncompressNativeLibraries":{"enabled":true,"alignment":"PAGE_ALIGNMENT_16K"}}}' > config.json
export TEST_SIGNING_PASSWORD=motd-check-only
keytool -genkeypair -keystore test.p12 -storepass:env TEST_SIGNING_PASSWORD -alias fixture \
  -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=MOTD verifier fixture' >/dev/null 2>&1
fingerprint="$(keytool -exportcert -keystore test.p12 -storepass:env TEST_SIGNING_PASSWORD -alias fixture | sha256sum | cut -d ' ' -f1)"

build_fixture() {
  python3 - <<'PY'
from pathlib import Path
from zipfile import ZipFile

with ZipFile("module.zip", "w") as archive:
    for path in Path("module").rglob("*"):
        if path.is_file():
            archive.write(path, path.relative_to("module"))
PY
  java -jar "$bundletool" build-bundle --modules=module.zip --config=config.json --output="$1" \
    --metadata-file=com.android.tools/r8.json:r8.json \
    --metadata-file=com.android.tools.build.obfuscation/proguard.map:proguard.map
  rm module.zip
  jarsigner -keystore test.p12 -storepass:env TEST_SIGNING_PASSWORD "$1" fixture >/dev/null
}
verify() {
  python3 "$repo/tools/verify-play-bundle.py" "$1" "$bundletool" "$2" "$3" "$4" "$5"
}
expect_verify_failure() {
  local message="$1"
  shift
  if verify "$@" > rejected.log 2>&1 || ! grep -Fq "$message" rejected.log; then
    cat rejected.log >&2
    echo "Expected rejection: $message" >&2
    exit 1
  fi
  echo "Rejected: $message"
}

build_fixture good.aab
verify good.aab 1.0.0 1000000 "$sha" "$fingerprint"
expect_verify_failure 'versionCode differs from stock' good.aab 1.0.0 1000001 "$sha" "$fingerprint"
expect_verify_failure 'unexpected signer SHA-256' good.aab 1.0.0 1000000 "$sha" "$(printf '%064d' 0)"
expect_verify_failure 'AAB BuildConfig source commit' good.aab 1.0.0 1000000 "$(printf '%040d' 0)" "$fingerprint"
cp good.aab unsigned-entry.aab
python3 - <<'PY'
from zipfile import ZipFile

with ZipFile("unsigned-entry.aab", "a") as archive:
    archive.writestr("unsigned-entry", "Not signed\n")
PY
expect_verify_failure 'unsigned-entry: expected exactly one signature' unsigned-entry.aab 1.0.0 1000000 "$sha" "$fingerprint"
python3 - "$repo/tools/verify-play-bundle.py" "$bin/zipalign" <<'PY'
import importlib.util
import json
import sys
from pathlib import Path
from zipfile import ZipFile

spec = importlib.util.spec_from_file_location("verify_play_bundle", sys.argv[1])
verify = importlib.util.module_from_spec(spec)
sys.dont_write_bytecode = True
spec.loader.exec_module(verify)

# Exercise the size boundary and malformed evidence without building a 10 MB fixture.
metadata = json.loads(Path("r8.json").read_text())
mapping = Path("proguard.map").read_bytes()
with Path("module/dex/classes.dex").open("rb") as dex:
    checksums = [verify.file_sha(dex)]


def check_evidence(expected, *, info=metadata, names=mapping, size=10_000_000):
    with ZipFile("evidence.zip", "w") as archive:
        if info is not None:
            archive.writestr(verify.R8_METADATA, json.dumps(info))
        archive.writestr(verify.R8_MAPPING, names)
        try:
            verify.check_r8(archive, size, checksums)
        except (ValueError, KeyError) as error:
            if not expected or expected not in str(error):
                raise
            print(f"Rejected: {error}")
        else:
            if expected:
                raise SystemExit(f"Expected rejection: {expected}")


check_evidence("r8.json", info=None)
check_evidence("Invalid R8 metadata", info={})
check_evidence("R8 checksums differ", info={**metadata, "dexFiles": []})
stats = metadata["stats"]
stats.update(noObfuscationPercentage=75, noOptimizationPercentage=75, noShrinkingPercentage=75)
check_evidence(None)
check_evidence("no renamed MOTD classes", names=b"io.github.trevarj.motd.Fixture -> a.Fixture:\nlib.Helper -> a:\n")
for metric in ("Obfuscation", "Optimization", "Shrinking"):
    key = f"no{metric}Percentage"
    stats[key] = 75.01
    check_evidence(f"R8 {metric} coverage below 25%")
    check_evidence(None, size=9_999_999)
    stats[key] = 75
check_evidence("R8 Obfuscation is disabled", info={**metadata, "options": {**metadata["options"], "isObfuscationEnabled": False}})

# A stored native entry at its default ZIP offset must fail the split alignment check.
lib = "lib/arm64-v8a/libbox.so"
with ZipFile("unaligned.apk", "w") as archive:
    archive.write(Path("module") / lib, lib)
with ZipFile("unaligned.apks", "w") as archive:
    archive.write("unaligned.apk", "splits/unaligned.apk")
try:
    verify.check_splits("unaligned.apks", sys.argv[2], Path.cwd(), set())
except ValueError as error:
    if str(error) != "splits/unaligned.apk: APK ZIP alignment failed":
        raise
    print(f"Rejected: {error}")
else:
    raise SystemExit("Unaligned APK passed the split alignment gate")
PY
"$clang" -nostdlib -shared -Wl,-z,max-page-size=4096 fixture.c -o module/lib/arm64-v8a/libbox.so
build_fixture bad-elf.aab
expect_verify_failure 'LOAD at 0x0 is not 16 KiB aligned' bad-elf.aab 1.0.0 1000000 "$sha" "$fingerprint"
