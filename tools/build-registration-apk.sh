#!/usr/bin/env bash
set -euo pipefail
umask 077

if [[ $# != 2 ]]; then
  echo "Usage: $0 CONSOLE_SNIPPET_FILE OUTPUT_APK" >&2
  exit 1
fi
snippet=$1
output=$2
[[ -f "$snippet" && -s "$snippet" ]] || { echo 'Missing Play Console registration snippet file' >&2; exit 1; }
[[ ! -e "$output" && ! -L "$output" ]] || { echo 'Output already exists' >&2; exit 1; }
for name in MOTD_KEYSTORE_PATH MOTD_KEYSTORE_PASSWORD MOTD_KEY_ALIAS MOTD_KEY_PASSWORD; do
  [[ -n ${!name:-} ]] || { echo "Required signing variable missing: $name" >&2; exit 1; }
done
[[ -s "$MOTD_KEYSTORE_PATH" ]] || { echo 'Release signing keystore is missing or empty' >&2; exit 1; }
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Use nix develop}}"
build_tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-37.1/android.jar"
apksigner="$build_tools/lib/apksigner.jar"
expected=4104a03bbc48942df8346fbd331f7761d13f68af4a2ff4d14f730e501ce728c3
work="$(mktemp -d -- "$(dirname -- "$output")/.motd-registration.XXXXXXXX")"
trap 'rm -rf -- "$work"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir "$work/assets"
cp -- "$snippet" "$work/assets/adi-registration.properties"
cat > "$work/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="io.github.trevarj.motd"
    android:versionCode="1"
    android:versionName="1">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
    <application android:hasCode="false" android:label="motd registration proof" />
</manifest>
XML
"$build_tools/aapt2" link -I "$platform" --manifest "$work/AndroidManifest.xml" \
  -A "$work/assets" -o "$work/unsigned.apk"
"$build_tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
java -jar "$apksigner" sign --ks "$MOTD_KEYSTORE_PATH" --ks-key-alias "$MOTD_KEY_ALIAS" \
  --ks-pass env:MOTD_KEYSTORE_PASSWORD --key-pass env:MOTD_KEY_PASSWORD \
  --out "$work/proof.apk" "$work/aligned.apk"
certificate="$(java -jar "$apksigner" verify --print-certs "$work/proof.apk" |
  sed -n 's/^Signer #[0-9][0-9]* certificate SHA-256 digest: //p')"
[[ "$certificate" == "$expected" ]] || { echo 'Signer does not match the MOTD release certificate' >&2; exit 1; }
badging="$("$build_tools/aapt2" dump badging "$work/proof.apk")"
[[ "$badging" == "package: name='io.github.trevarj.motd' "* ]]
unzip -p "$work/proof.apk" assets/adi-registration.properties | cmp -s -- "$snippet" -
ln -T -- "$work/proof.apk" "$output"
printf 'Verified package ownership proof: %s\n' "$output"
