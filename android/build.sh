#!/usr/bin/env bash
set -euo pipefail

ANDROID_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$ANDROID_DIR/.." && pwd)"
cd "$ANDROID_DIR"

export PATH="$HOME/.cargo/bin:$PATH"

if [ -z "${JAVA_HOME:-}" ] && [ -d "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" ]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n1)"
PLATFORM_JAR="$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n1)"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n1)}"

if [ -z "$BUILD_TOOLS" ] || [ -z "$PLATFORM_JAR" ]; then
    echo "Error: Android SDK not found under $SDK (set ANDROID_HOME)." >&2
    exit 1
fi
if [ -z "$NDK" ]; then
    echo "Error: Android NDK not found under $SDK/ndk (set ANDROID_NDK_HOME)." >&2
    exit 1
fi

HOST_TAG="darwin-x86_64"
[ "$(uname -s)" = "Linux" ] && HOST_TAG="linux-x86_64"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"

BUILD_DIR="$ANDROID_DIR/build"
CLASSES_DIR="$BUILD_DIR/classes"
DEX_DIR="$BUILD_DIR/dex"
LIB_DIR="$BUILD_DIR/lib"

rm -rf "$BUILD_DIR"
mkdir -p "$CLASSES_DIR" "$DEX_DIR" "$BUILD_DIR/gen" "$LIB_DIR/arm64-v8a"

echo "==> Building Rust modem-status-ffi for aarch64-linux-android (16 KB page-aligned)..."
(
    cd "$ROOT"
    export CC_aarch64_linux_android="$TOOLCHAIN/aarch64-linux-android30-clang"
    export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/aarch64-linux-android30-clang"
    export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
    cargo build --release -p modem-status-ffi --target aarch64-linux-android
)
cp "$ROOT/target/aarch64-linux-android/release/libmodem_status_ffi.so" "$LIB_DIR/arm64-v8a/"

VERSION_CODE="$(git -C "$ROOT" rev-list --count HEAD 2>/dev/null || echo 1)"
VERSION_NAME="$(git -C "$ROOT" describe --tags --abbrev=0 2>/dev/null | sed 's/^v//' || true)"
[ -n "$VERSION_NAME" ] || VERSION_NAME="0.2.0"

echo "==> Compiling resources and linking manifest with aapt2 (v$VERSION_NAME / $VERSION_CODE, targetSdk 35)..."
"$BUILD_TOOLS/aapt2" compile --dir res -o "$BUILD_DIR/res.zip"
"$BUILD_TOOLS/aapt2" link \
    --manifest AndroidManifest.xml \
    -I "$PLATFORM_JAR" \
    --min-sdk-version 30 \
    --target-sdk-version 35 \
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

echo "==> Packaging APK (classes.dex + 16 KB aligned libmodem_status_ffi.so)..."
(cd "$DEX_DIR" && zip -q "$BUILD_DIR/unaligned.apk" classes.dex)
(cd "$BUILD_DIR" && zip -q -0 "$BUILD_DIR/unaligned.apk" lib/arm64-v8a/libmodem_status_ffi.so)
"$BUILD_TOOLS/zipalign" -f -P 16 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk" 2>/dev/null \
    || "$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

KEYSTORE="${KEYSTORE:-$ROOT/debug.keystore}"
KEYSTORE_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"

if [ ! -f "$KEYSTORE" ]; then
    echo "==> Generating debug keystore..."
    keytool -genkeypair -v -keystore "$KEYSTORE" \
        -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" \
        -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Modem Status Debug,O=Bitzero,C=US" >/dev/null 2>&1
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

# --- Build Play Store Android App Bundle (.aab) ---
if [ "${SKIP_AAB:-0}" = "1" ]; then
    ls -lh "$ROOT/modem-status.apk"
    exit 0
fi

BUNDLETOOL_JAR="${BUNDLETOOL_JAR:-$HOME/.cache/bundletool-all-1.18.1.jar}"
if ! command -v bundletool >/dev/null 2>&1 && [ ! -f "$BUNDLETOOL_JAR" ]; then
    echo "==> Downloading bundletool 1.18.1..."
    mkdir -p "$(dirname "$BUNDLETOOL_JAR")"
    curl -sSL "https://github.com/google/bundletool/releases/download/1.18.1/bundletool-all-1.18.1.jar" -o "$BUNDLETOOL_JAR"
fi

echo "==> Building Play Store AAB (modem-status.aab)..."
"$BUILD_TOOLS/aapt2" link \
    --proto-format \
    --manifest AndroidManifest.xml \
    -I "$PLATFORM_JAR" \
    --min-sdk-version 30 \
    --target-sdk-version 35 \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    -o "$BUILD_DIR/proto.apk" \
    "$BUILD_DIR/res.zip"

BASE_DIR="$BUILD_DIR/base"
mkdir -p "$BASE_DIR/manifest" "$BASE_DIR/dex" "$BASE_DIR/lib/arm64-v8a"
unzip -q "$BUILD_DIR/proto.apk" -d "$BASE_DIR/raw"
mv "$BASE_DIR/raw/AndroidManifest.xml" "$BASE_DIR/manifest/AndroidManifest.xml"
mv "$BASE_DIR/raw/resources.pb" "$BASE_DIR/resources.pb"
[ -d "$BASE_DIR/raw/res" ] && mv "$BASE_DIR/raw/res" "$BASE_DIR/res"
rm -rf "$BASE_DIR/raw"
cp "$DEX_DIR/classes.dex" "$BASE_DIR/dex/classes.dex"
cp "$LIB_DIR/arm64-v8a/libmodem_status_ffi.so" "$BASE_DIR/lib/arm64-v8a/"
(cd "$BASE_DIR" && zip -q -r "$BUILD_DIR/base.zip" .)

rm -f "$ROOT/modem-status.aab"
if command -v bundletool >/dev/null 2>&1; then
    bundletool build-bundle --modules="$BUILD_DIR/base.zip" --output="$ROOT/modem-status.aab"
else
    java -jar "$BUNDLETOOL_JAR" build-bundle --modules="$BUILD_DIR/base.zip" --output="$ROOT/modem-status.aab"
fi

echo "==> Signing AAB..."
jarsigner -sigalg SHA256withRSA -digestalg SHA-256 \
    -keystore "$KEYSTORE" -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" \
    "$ROOT/modem-status.aab" "$KEY_ALIAS" >/dev/null

ls -lh "$ROOT/modem-status.apk" "$ROOT/modem-status.aab"
