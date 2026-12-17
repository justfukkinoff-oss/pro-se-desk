#!/usr/bin/env bash
# Builds the native Pro Se Desk APK with the Android SDK command line tools. No Gradle, no npm, no WebView.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
OUT="${1:-$ROOT/pro-se-desk.apk}"

# Find a JDK.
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
export JAVA_HOME="${JAVA_HOME:-$(cd "$JBIN/.." && pwd)}"
export PATH="$JBIN:$PATH"

# Find the Android SDK.
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ]; then
  for candidate in /tmp/android-tools/sdk /usr/local/lib/android/sdk "$HOME/Android/Sdk"; do
    if [ -f "$candidate/platforms/android-34/android.jar" ]; then SDK="$candidate"; break; fi
  done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "No Android SDK found. Set ANDROID_SDK_ROOT." >&2
  exit 1
fi

PLATFORM_JAR="$SDK/platforms/android-34/android.jar"
if [ ! -f "$PLATFORM_JAR" ]; then
  PLATFORM_JAR="$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$PLATFORM_JAR" ] || [ ! -f "$PLATFORM_JAR" ]; then
  echo "No Android platform installed. Install platforms;android-34 with sdkmanager." >&2
  exit 1
fi

BT="${ANDROID_BUILD_TOOLS:-34.0.0}"
if [ ! -x "$SDK/build-tools/$BT/aapt2" ]; then
  BT="$(ls "$SDK/build-tools" 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$BT" ] || [ ! -x "$SDK/build-tools/$BT/aapt2" ]; then
  echo "No Android build-tools installed. Install build-tools;34.0.0 with sdkmanager." >&2
  exit 1
fi
BT_DIR="$SDK/build-tools/$BT"

BUILD="$HERE/.build"
rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "1/6 Compiling resources..."
"$BT_DIR/aapt2" compile --dir "$HERE/app/src/main/res" -o "$BUILD/res.zip"

echo "2/6 Linking resources and manifest..."
"$BT_DIR/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$PLATFORM_JAR" \
  --manifest "$HERE/app/src/main/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  --java "$BUILD/gen" \
  --auto-add-overlay \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name 1.0.0

echo "3/6 Compiling Java..."
find "$HERE/app/src/main/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
if ! "$JBIN/javac" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$PLATFORM_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt" > "$BUILD/javac.log" 2>&1; then
  cat "$BUILD/javac.log"
  exit 1
fi
grep -v '^warning: \[options\]' "$BUILD/javac.log" || true

echo "4/6 Building classes.dex..."
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BT_DIR/d8" --release --lib "$PLATFORM_JAR" --min-api 26 --output "$BUILD/dex" @"$BUILD/classes.txt"
( cd "$BUILD/dex" && zip -q -j "$BUILD/unsigned.apk" classes.dex )

echo "5/6 Aligning and signing..."
"$BT_DIR/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
KS="$HERE/debug.keystore"
if [ ! -f "$KS" ] && [ -f "$HERE/debug.keystore.b64" ]; then
  base64 -d "$HERE/debug.keystore.b64" > "$KS"
fi
if [ ! -f "$KS" ]; then
  "$JBIN/keytool" -genkeypair -keystore "$KS" -storepass android -alias androiddebugkey -keypass android \
    -dname "CN=Pro Se Desk, OU=Android, O=Pro Se Desk, L=Atlanta, ST=Georgia, C=US" \
    -keyalg RSA -keysize 2048 -validity 10000 >/dev/null 2>&1
fi
"$BT_DIR/apksigner" sign --ks "$KS" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out "$OUT" "$BUILD/aligned.apk"
"$BT_DIR/apksigner" verify --verbose "$OUT" > "$BUILD/verify.txt"

echo "6/6 Done."
ls -lh "$OUT"
echo "SHA-256: $(sha256sum "$OUT" | awk '{print $1}')"
