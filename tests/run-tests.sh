#!/usr/bin/env bash
# Plain Java tests for the shared core. No Android SDK needed.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/tmp/jdk}"
BUILD="$HERE/.build"

rm -rf "$BUILD"
mkdir -p "$BUILD"
"$JAVA_HOME/bin/javac" --release 11 -encoding UTF-8 \
  -d "$BUILD" \
  "$ROOT"/app/src/main/java/com/buffy/storagevault/core/*.java \
  "$HERE"/src/com/buffy/storagevault/tests/*.java
"$JAVA_HOME/bin/java" -cp "$BUILD" com.buffy.storagevault.tests.TestMain
