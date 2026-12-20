#!/usr/bin/env bash
# Only this step downloads artifacts. No network is needed in either build or test.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
mkdir -p build/deps
cd build/deps
fetch(){
    local file="$1" url="$2" hash="$3" tmp
    if [[ -L "$file" ]]; then echo "Refusing a symlink: $file" >&2; exit 1; fi
    if [[ ! -f "$file" ]]; then
        tmp="$(mktemp "./$file.part.XXXXXXXX")"
        curl -q -fLsS --proto '=https' --proto-redir '=https' --max-time 120 --output "$tmp" "$url"
        echo "$hash  $tmp" | shasum -a 256 -c -
        mv -n "$tmp" "$file"
    fi
    echo "$hash  $file" | shasum -a 256 -c -
}
case "${1:-all}" in
  all|app|test) ;;
  *) echo "Use $0 [all|app|test]" >&2; exit 2 ;;
esac
if [[ "${1:-all}" != test ]]; then
    fetch usb.aar 'https://jitpack.io/com/github/mik3y/usb-serial-for-android/3.9.0/usb-serial-for-android-3.9.0.aar' 9e9c0538ecb65e63585a49e0a4e7e36d7ac4d0b33e55f2f773297b0fa656f072
fi
if [[ "${1:-all}" != app ]]; then
    fetch android-json.jar 'https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar' dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79
fi
