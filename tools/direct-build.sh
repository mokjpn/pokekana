#!/usr/bin/env bash
# Build offline with an installed SDK. Never reuse a project owner's private signing key.
set -euo pipefail
umask 077
if [[ $# -gt 1 || ($# -eq 1 && "$*" != --unsigned) ]]; then
    echo 'Usage: ./tools/direct-build.sh [--unsigned]' >&2
    exit 2
fi
cd "$(dirname "$0")/.."
if [[ -z "${JAVA_HOME:-}" && -x /usr/libexec/java_home ]]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 17 || /usr/libexec/java_home)"
    export JAVA_HOME
fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" ]]; then
    if [[ "$(uname)" == Darwin ]]; then sdk="$HOME/Library/Android/sdk"; else sdk="$HOME/Android/Sdk"; fi
fi
bt="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
cache="$PWD/build/deps"
out="$PWD/build/direct"
for tool in java javac jar keytool python3 shasum unzip; do
    command -v "$tool" >/dev/null || { echo "Missing tool: $tool" >&2; exit 1; }
done
for tool in d8 aapt2 zipalign apksigner; do
    [[ -x "$bt/$tool" ]] || { echo "Missing $tool. Check ANDROID_HOME and Android Build Tools 35.0.0." >&2; exit 1; }
done
[[ -f "$platform" ]] || { echo "Android SDK Platform 35 is required." >&2; exit 1; }
[[ -f "$cache/usb.aar" && ! -L "$cache/usb.aar" ]] || { echo "Run tools/direct-deps.sh app first." >&2; exit 1; }
(cd "$cache"; echo "9e9c0538ecb65e63585a49e0a4e7e36d7ac4d0b33e55f2f773297b0fa656f072  usb.aar" | shasum -a 256 -c -)
mkdir -p "$out"
work="$(mktemp -d "$out/compile.XXXXXXXX")"
unzip -p "$cache/usb.aar" classes.jar > "$work/usb.jar"
mkdir "$work/classes" "$work/dex" "$work/assets"
cp LICENSE "$work/assets/pokekana-MIT.txt"
cp PRIVACY.md "$work/assets/PRIVACY.md"
cp app/src/main/assets/*.txt "$work/assets/"
"$bt/aapt2" compile --dir app/src/main/res -o "$work/res.zip"
"$bt/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml \
    -A "$work/assets" --min-sdk-version 26 --target-sdk-version 35 -o "$work/base.apk" "$work/res.zip"
find app/src/main/java -name '*.java' | LC_ALL=C sort > "$work/files"
javac -encoding UTF-8 --release 8 -Xlint:-options -cp "$platform:$work/usb.jar" -d "$work/classes" @"$work/files"
jar cf "$work/app.jar" -C "$work/classes" .
"$bt/d8" --min-api 26 --release --lib "$platform" --output "$work/dex" "$work/app.jar" "$work/usb.jar"
python3 -B tools/direct-pack.py "$work"
"$bt/zipalign" -p -f 4 "$work/packed.apk" "$work/aligned.apk"

if [[ "$*" == --unsigned ]]; then
    apk="$out/pokekana-0.4.3-rc5-aligned-unsigned.apk"
    "$bt/zipalign" -c -p 4 "$work/aligned.apk"
    "$bt/aapt2" dump badging "$work/aligned.apk" > "$work/badging.txt"
    grep -F "package: name='dev.kanalink.pocket.direct' versionCode='13' versionName='0.4.3-rc5'" "$work/badging.txt"
    cp "$work/aligned.apk" "$work/for-signing.apk"
    mv -f "$work/for-signing.apk" "$apk"
    shasum -a 256 "$apk"
    exit 0
fi

vault="$HOME/.local/share/pokekana/signing"
# Per-user signing material. Never overwrite an old key or create one in the checkout.
python3 -B - "$vault" <<'PY'
import os, pathlib, sys
root = pathlib.Path.cwd().resolve()
vault = pathlib.Path(sys.argv[1])
if not vault.is_absolute() or vault.is_symlink() or root in vault.resolve().parents or root == vault.resolve():
    sys.exit("Set HOME to a private directory outside the checkout.")
vault.mkdir(mode=0o700, parents=True, exist_ok=True)
if vault.stat().st_uid != os.getuid() or vault.stat().st_mode & 0o077:
    sys.exit("The signing directory must be private (0700).")
for name in ("app.pass", "app.p12"):
    p = vault / name
    if p.is_symlink() or (p.exists() and (not p.is_file() or p.stat().st_uid != os.getuid() or p.stat().st_mode & 0o077)):
        sys.exit("Expected a private, regular signing file.")
PY
if [[ ! -e "$vault/app.p12" && ! -e "$vault/app.pass" ]]; then
    python3 -B - "$vault/app.pass" <<'PY'
import secrets, sys
with open(sys.argv[1], 'x', encoding='ascii') as f:
    f.write(secrets.token_hex(32) + '\n')
PY
    keytool -genkeypair -alias direct -keyalg RSA -keysize 3072 -dname "CN=Pokekana Local" -validity 10000 \
        -storetype PKCS12 -keystore "$vault/app.p12" -storepass:file "$vault/app.pass"
fi
[[ -f "$vault/app.pass" && -f "$vault/app.p12" ]] || { echo 'Missing key or password file. Restore your own backup.' >&2; exit 1; }
apk="$out/pokekana-0.4.3-rc5.apk"
"$bt/apksigner" sign --ks "$vault/app.p12" --ks-key-alias direct --ks-pass "file:$vault/app.pass" \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out "$work/signed.apk" "$work/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs "$work/signed.apk" > "$out/verified.txt"
"$bt/aapt2" dump badging "$work/signed.apk" > "$out/badging.txt"
grep -E "Verified using v[23] scheme" "$out/verified.txt"
grep -E '^package:|^uses-permission:|^launchable-activity:' "$out/badging.txt"
grep -Fq "package: name='dev.kanalink.pocket.direct' versionCode='13' versionName='0.4.3-rc5'" "$out/badging.txt"
grep -q "^launchable-activity: name='dev.kanalink.pocket.MainActivity'" "$out/badging.txt"
test "$(grep -c '^uses-permission:' "$out/badging.txt")" -eq 1
grep -q 'uses-permission: name=.android.permission.INTERNET' "$out/badging.txt"
"$bt/zipalign" -c -p 4 "$work/signed.apk"
mv "$work/signed.apk" "$apk"
shasum -a 256 "$apk"
