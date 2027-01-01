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
    -framework CoreLocation \
    -framework IOKit \
    -framework Network \
    -framework ServiceManagement \
    -framework Security \
    -o "$APP_DIR/Contents/MacOS/ModemStatus"

# Generate macOS AppIcon.icns from our 512x512 store icon (rounded squircle mask for macOS)
SRC_ICON="$ROOT/android/store/icon_512x512.png"
if [ -f "$SRC_ICON" ]; then
    echo "==> Generating AppIcon.icns..."
    ICONSET="$ROOT/target/AppIcon.iconset"
    rm -rf "$ICONSET"
    mkdir -p "$ICONSET"
    for sz in 16 32 128 256 512; do
        sips -z "$sz" "$sz" "$SRC_ICON" --out "$ICONSET/icon_${sz}x${sz}.png" >/dev/null
        sz2=$((sz * 2))
        if [ "$sz2" -le 512 ]; then
            sips -z "$sz2" "$sz2" "$SRC_ICON" --out "$ICONSET/icon_${sz}x${sz}@2x.png" >/dev/null
        else
            cp "$SRC_ICON" "$ICONSET/icon_${sz}x${sz}@2x.png"
        fi
    done
    iconutil -c icns "$ICONSET" -o "$APP_DIR/Contents/Resources/AppIcon.icns"
    rm -rf "$ICONSET"
fi

echo "==> Code signing $APP_DIR..."
codesign --force --deep --sign "${MACOS_SIGN_IDENTITY:--}" "$APP_DIR"
codesign --verify --deep --strict "$APP_DIR"

ls -lh "$APP_DIR/Contents/MacOS/ModemStatus" "$APP_DIR/Contents/Resources/AppIcon.icns"
echo "==> Built $APP_DIR"
