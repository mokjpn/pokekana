#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/core-test
javac --release 8 -Xlint:-options -encoding UTF-8 -d build/core-test app/src/main/java/dev/kanalink/pocket/core/*.java tests/CoreTest.java
java -ea -cp build/core-test dev.kanalink.pocket.core.CoreTest
