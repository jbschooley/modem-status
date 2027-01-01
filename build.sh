#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

# Auto-detect JDK if JAVA_HOME is not set
if [ -z "${JAVA_HOME:-}" ] && [ -d "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" ]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

# Auto-detect Android SDK
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n1)"
PLATFORM_JAR="$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n1)"

if [ -z "$BUILD_TOOLS" ] || [ -z "$PLATFORM_JAR" ]; then
    echo "Error: Android SDK not found under $SDK (set ANDROID_HOME)." >&2
    exit 1
fi

BUILD_DIR="$ROOT/build"
CLASSES_DIR="$BUILD_DIR/classes"
TEST_CLASSES_DIR="$BUILD_DIR/test-classes"
DEX_DIR="$BUILD_DIR/dex"

if [ "${1:-}" = "test" ]; then
    rm -rf "$TEST_CLASSES_DIR"
    mkdir -p "$TEST_CLASSES_DIR"
    javac --release 11 -cp "$PLATFORM_JAR" -d "$TEST_CLASSES_DIR" \
        src/tech/bitzero/modemstatus/Json.java \
        src/tech/bitzero/modemstatus/Http.java \
        src/tech/bitzero/modemstatus/ModemSnapshot.java \
        src/tech/bitzero/modemstatus/ModemProvider.java \
        src/tech/bitzero/modemstatus/Profile.java \
        src/tech/bitzero/modemstatus/TriggerMatcher.java \
        src/tech/bitzero/modemstatus/providers/NetgearAirCardProvider.java \
        src/tech/bitzero/modemstatus/providers/InseegoMiFiProvider.java \
        src/tech/bitzero/modemstatus/providers/GlInetProvider.java \
        src/tech/bitzero/modemstatus/providers/QuectelUsbProvider.java \
        src/tech/bitzero/modemstatus/providers/DemoProvider.java \
        test/tech/bitzero/modemstatus/ProviderTest.java
    java -cp "$TEST_CLASSES_DIR:$PLATFORM_JAR" tech.bitzero.modemstatus.ProviderTest
    exit 0
fi

rm -rf "$BUILD_DIR"
mkdir -p "$CLASSES_DIR" "$DEX_DIR" "$BUILD_DIR/gen"

VERSION_CODE="$(git rev-list --count HEAD 2>/dev/null || echo 1)"
VERSION_NAME="$(git describe --tags --abbrev=0 2>/dev/null | sed 's/^v//' || true)"
[ -n "$VERSION_NAME" ] || VERSION_NAME="0.1.0"

echo "==> Compiling resources and linking manifest with aapt2 (v$VERSION_NAME / $VERSION_CODE)..."
"$BUILD_TOOLS/aapt2" compile --dir res -o "$BUILD_DIR/res.zip"
"$BUILD_TOOLS/aapt2" link \
    --manifest AndroidManifest.xml \
    -I "$PLATFORM_JAR" \
    --min-sdk-version 30 \
    --target-sdk-version 34 \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    --java "$BUILD_DIR/gen" \
    -o "$BUILD_DIR/unaligned.apk" \
    "$BUILD_DIR/res.zip"

echo "==> Compiling Java sources..."
find src "$BUILD_DIR/gen" -name '*.java' > "$BUILD_DIR/sources.txt"
javac --release 11 -cp "$PLATFORM_JAR" -d "$CLASSES_DIR" @"$BUILD_DIR/sources.txt"

echo "==> Converting bytecode to DEX..."
"$BUILD_TOOLS/d8" --min-api 30 --lib "$PLATFORM_JAR" --output "$DEX_DIR" \
    $(find "$CLASSES_DIR" -name '*.class')

echo "==> Adding classes.dex and aligning APK..."
(cd "$DEX_DIR" && zip -q "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

KEYSTORE="${KEYSTORE:-$ROOT/debug.keystore}"
KEYSTORE_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"

if [ ! -f "$KEYSTORE" ]; then
    echo "==> Generating debug keystore..."
    keytool -genkeypair -v -keystore "$KEYSTORE" \
        -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" \
        -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Modem Status Debug,O=BitZero,C=US" >/dev/null 2>&1
fi

echo "==> Signing APK..."
"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-pass "pass:$KEYSTORE_PASS" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:$KEYSTORE_PASS" \
    --out "$ROOT/modem-status.apk" \
    "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify "$ROOT/modem-status.apk"
ls -lh "$ROOT/modem-status.apk"
