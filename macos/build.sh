#!/usr/bin/env bash
set -euo pipefail

MACOS_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$MACOS_DIR/.." && pwd)"
export PATH="$HOME/.cargo/bin:$PATH"

ARCH="${MACOS_ARCH:-$(uname -m)}"
case "$ARCH" in
    arm64|aarch64) RUST_TARGET="aarch64-apple-darwin"; SWIFT_TARGET="arm64-apple-macos13.0" ;;
    x86_64)        RUST_TARGET="x86_64-apple-darwin";  SWIFT_TARGET="x86_64-apple-macos13.0" ;;
    *)             echo "Unsupported arch: $ARCH" >&2; exit 1 ;;
esac

echo "==> Building Rust modem-status-ffi ($RUST_TARGET)..."
(cd "$ROOT" && MACOSX_DEPLOYMENT_TARGET=13.0 cargo build --release -p modem-status-ffi --target "$RUST_TARGET")

APP_DIR="$ROOT/ModemStatus.app"
rm -rf "$APP_DIR"
mkdir -p "$APP_DIR/Contents/MacOS" "$APP_DIR/Contents/Resources"

VERSION_NAME="$(git -C "$ROOT" describe --tags --abbrev=0 2>/dev/null | sed 's/^v//' || echo '0.2.0')"
sed "s|<string>0.2.0</string>|<string>${VERSION_NAME}</string>|" "$MACOS_DIR/Info.plist" > "$APP_DIR/Contents/Info.plist"

echo "==> Compiling native Swift menu-bar app ($SWIFT_TARGET)..."
swiftc \
    -O \
    -target "$SWIFT_TARGET" \
    -import-objc-header "$ROOT/ffi/include/modem_status_ffi.h" \
    "$MACOS_DIR"/Sources/*.swift \
    "$ROOT/target/$RUST_TARGET/release/libmodem_status_ffi.a" \
    -framework AppKit \
    -framework SwiftUI \
    -framework CoreWLAN \
    -framework IOKit \
    -framework Network \
    -framework ServiceManagement \
    -framework Security \
    -o "$APP_DIR/Contents/MacOS/ModemStatus"

ls -lh "$APP_DIR/Contents/MacOS/ModemStatus"
echo "==> Built $APP_DIR"
