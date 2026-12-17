#!/usr/bin/env bash
# Runs the shared core tests on a desktop JVM. It starts local mock provider and MCP servers.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JBIN="$JAVA_HOME/bin"
elif command -v javac >/dev/null 2>&1; then
  JBIN="$(dirname "$(command -v javac)")"
else
  JBIN="$(ls -d /tmp/android-tools/jdk-17*/bin 2>/dev/null | head -1 || true)"
fi
if [ -z "${JBIN:-}" ] || [ ! -x "$JBIN/javac" ]; then
  echo "No JDK found. Set JAVA_HOME to a JDK 17 or newer." >&2
  exit 1
fi
OUT="$HERE/.test-classes"
rm -rf "$OUT"
mkdir -p "$OUT"
find "$HERE/app/src/main/java/com/prosedesk/app/core" -name '*.java' > "$HERE/.test-sources.txt"
echo "$HERE/tools/CoreTest.java" >> "$HERE/.test-sources.txt"
"$JBIN/javac" -encoding UTF-8 -d "$OUT" @"$HERE/.test-sources.txt"
"$JBIN/java" -cp "$OUT" CoreTest
rm -f "$HERE/.test-sources.txt"
