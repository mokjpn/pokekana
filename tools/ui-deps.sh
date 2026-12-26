#!/usr/bin/env bash
# Optional local JVM tests only. Nothing in build/ui-deps is packaged into the APK.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
offline=()
case "${1:-}" in
  '') ;;
  --offline) offline=(-o) ;;
  *) echo "Use $0 [--offline]" >&2; exit 2 ;;
esac
dir="$PWD/build/ui-deps"
mkdir -p "$dir"
mvn ${offline[@]+"${offline[@]}"} -B -q -f tests/ui-pom.xml \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath \
    "-Dmdep.outputFile=$dir/classpath"
artifact(){
    local pkg="$1" version="$2" sha="$3" target tmp
    target="$dir/$pkg-$version.jar"
    [[ ! -L "$target" ]] || exit 1
    if [[ ! -f "$target" ]]; then
        [[ "${#offline[@]}" == 0 ]] || { echo "Missing $pkg-$version" >&2; exit 1; }
        tmp="$(mktemp "$dir/.part.XXXXXXXX")"
        curl -q -fsS --proto '=https' --max-time 900 \
            "https://repo.maven.apache.org/maven2/org/robolectric/$pkg/$version/$pkg-$version.jar" -o "$tmp"
        echo "$sha  $tmp" | shasum -a 256 -c -
        mv -n "$tmp" "$target"
    fi
    echo "$sha  $target" | shasum -a 256 -c -
}
artifact android-all 15-robolectric-12650502 6c0670454f6fcee9f1b17aa393e81d71bf26e7e6ae7c5777ed3924b062191d5b
artifact android-all-instrumented 8.0.0_r4-robolectric-r1-i7 712196356bf61fbcb186f41135c33e6d3416be31543d7be120a33bc898cc1208
artifact android-all-instrumented 15-robolectric-13954326-i7 06c4c8602d6db7486266a982bc55834ed6dfebd62a0b88daca204139ecf142cb
artifact android-all-instrumented 16-robolectric-13921718-i7 16f1f751643d1d3d5592008846bbdfc1e57cff15e6ec303d26584de3b6ac25ec
