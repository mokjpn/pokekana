#!/usr/bin/env bash
# Native-graphics Android tests. Takes only pre-resolved SDK and test artifacts (docs/TESTING.md).
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
: "${ANDROID_ALL:=$PWD/build/ui-deps/android-all-15-robolectric-12650502.jar}"
: "${ROBOLECTRIC_DEPS:=$PWD/build/ui-deps}"
: "${UI_CLASSPATH:=$PWD/build/ui-deps/classpath}"
test -f "$ANDROID_ALL" && test -f "$UI_CLASSPATH"
for version in 8.0.0_r4-robolectric-r1-i7 15-robolectric-13954326-i7 16-robolectric-13921718-i7; do
    test -f "$ROBOLECTRIC_DEPS/android-all-instrumented-$version.jar" || { echo "Missing $version" >&2; exit 1; }
done
out=build/ui
mkdir -p "$out"
testing="$(mktemp -d "$PWD/$out/run.XXXXXXXX")"
mkdir -p "$testing/com/android/tools"
echo "Local test output: $testing"
apk="$PWD/build/direct/pokekana-0.4.3-rc5-aligned-unsigned.apk"
# Use only intermediate jars corresponding to this unsigned build.
compile=
for candidate in "$PWD"/build/direct/compile.*; do
    if [[ -f "$candidate/aligned.apk" ]] && cmp -s "$apk" "$candidate/aligned.apk"; then compile=$candidate; fi
done
[[ -n "$compile" ]] || { echo 'Build first with ./tools/direct-build.sh --unsigned' >&2; exit 1; }
cp="$testing:$compile/app.jar:$compile/usb.jar:$ANDROID_ALL"
IFS=: read -r -a jars < <(cat "$UI_CLASSPATH";printf '\n')
for file in "${jars[@]}"; do
    [[ -f "$file" ]] || { echo 'Missing test dependency' >&2; exit 1; }
    if [[ "$file" == *.aar ]]; then
        jar="$testing/$(basename "$file").jar"
        unzip -p "$file" classes.jar > "$jar"
        cp="$cp:$jar"
    else
        cp="$cp:$file"
    fi
done
cat > "$testing/com/android/tools/test_config.properties" <<CONFIG
android_merged_manifest=$PWD/app/src/main/AndroidManifest.xml
android_resource_apk=$apk
android_merged_assets=$compile/assets
android_merged_resources=$PWD/app/src/main/res
android_custom_package=dev.kanalink.pocket.direct
CONFIG
javac -encoding UTF-8 -d "$testing" -cp "$cp" tests/{UiFixture,UsbHarness,AndroidFlowTest,ConsentTest,PlanTest,SearchTest}.java
suites=()
for name in "$@"; do
    case "$name" in AndroidFlowTest|ConsentTest) suites+=("dev.kanalink.pocket.$name");; *) exit 2;; esac
done
if [[ ${#suites[@]} == 0 ]]; then suites=(dev.kanalink.pocket.{AndroidFlowTest,ConsentTest}); fi
java -ea -Xmx2800m -Drobolectric.dependency.dir="$ROBOLECTRIC_DEPS" -Drobolectric.offline=true \
    -Dtest.output="$testing" -cp "$cp" org.junit.runner.JUnitCore "${suites[@]}"
