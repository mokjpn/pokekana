#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
cache="$PWD/build/deps"
(cd "$cache";echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  android-json.jar" | shasum -a 256 -c -)
src=app/src/main/java/dev/kanalink/pocket
out=build/plan-test
mkdir -p "$out"
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$cache/android-json.jar" -d "$out" "$src"/core/*.java \
    "$src"/Plan{,Callback,Net,Stream,Search,Account}.java "$src"/DirectClient.java \
    tests/PlanTest.java tests/CallbackTest.java tests/SearchTest.java tests/PlanHost.java tests/DisplayTest.java
export DIRECT_TEST_CP="$out:$cache/android-json.jar"
java -ea -cp "$DIRECT_TEST_CP" dev.kanalink.pocket.PlanTest
java -ea -cp "$DIRECT_TEST_CP" dev.kanalink.pocket.SearchTest
java -ea -cp "$DIRECT_TEST_CP" dev.kanalink.pocket.DisplayTest
if [[ "$#" = 1 && "$1" = "--loopback" ]]; then
    java -ea -cp "$DIRECT_TEST_CP" dev.kanalink.pocket.CallbackTest
fi
for terminal in PB2 AI2 E5 VX4; do
  KANALINK_TERMINAL="$terminal" python3 -B tests/pb2_direct.py
done
