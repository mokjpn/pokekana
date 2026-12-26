#!/usr/bin/env bash
# Run all four BASIC listings with an isolated Java peer.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/fast-test
javac --release 8 -Xlint:-options -encoding UTF-8 -d build/fast-test \
  app/src/main/java/dev/kanalink/pocket/core/*.java tests/FastHost.java tests/FastTest.java
java -ea -cp build/fast-test dev.kanalink.pocket.core.FastTest
for terminal in PB2 AI2 E5 VX4; do
  KANALINK_TERMINAL="$terminal" python3 -B tests/pb2.py
done
