#!/bin/sh
# Builds the macOS app, DMG and ZIP (run on a Mac from a checkout or copy of the repository).
# Usage: CONTINOID_VERSION_NAME=... CONTINOID_BUILD_NUMBER=... scripts/continoid/build-macos.sh <output-dir>
# Signing: with CONTINOID_MAC_P12_FILE and CONTINOID_MAC_P12_PASSWORD_FILE set, the Continoid self-signed
# identity is imported into a throwaway keychain for this build only (the login keychain is not
# touched) and both files are deleted straight after the import. Otherwise the app is ad-hoc
# signed. Either way Sparkle trusts the EdDSA signature that release_tools.py adds to the appcast.
set -eu
. "$(dirname -- "$0")/common.sh"
. "$CONTINOID_ROOT/scripts/continoid/rust-env.sh"

OUTPUT=${1:?usage: build-macos.sh <output-dir>}
: "${CONTINOID_VERSION_NAME:?set CONTINOID_VERSION_NAME}"
: "${CONTINOID_BUILD_NUMBER:?set CONTINOID_BUILD_NUMBER}"
mkdir -p "$OUTPUT"
OUTPUT=$(cd "$OUTPUT" && pwd)

cd "$CONTINOID_ROOT/macos"

if [ -n "${CONTINOID_MAC_P12_FILE:-}" ]; then
  [ -f "$CONTINOID_MAC_P12_FILE" ] && [ -f "${CONTINOID_MAC_P12_PASSWORD_FILE:?set CONTINOID_MAC_P12_PASSWORD_FILE}" ] || die "signing files are missing"
  SIGN_KEYCHAIN=$(mktemp -d /tmp/continoid-sign.XXXXXX)/sign.keychain-db
  OLD_SEARCH_LIST=$(security list-keychains -d user | sed 's/^ *"//; s/"$//')
  cleanup_signing() {
    # Restore the user's search list (one entry per line, paths may contain spaces).
    printf '%s\n' "$OLD_SEARCH_LIST" | tr '\n' '\0' | xargs -0 security list-keychains -d user -s
    security delete-keychain "$SIGN_KEYCHAIN" 2>/dev/null || true
    rm -rf "$(dirname -- "$SIGN_KEYCHAIN")"
    rm -f "$CONTINOID_MAC_P12_FILE" "$CONTINOID_MAC_P12_PASSWORD_FILE"
  }
  trap cleanup_signing EXIT INT TERM
  KEYCHAIN_PASSWORD=$(openssl rand -hex 24)
  security create-keychain -p "$KEYCHAIN_PASSWORD" "$SIGN_KEYCHAIN"
  security set-keychain-settings "$SIGN_KEYCHAIN"  # no auto-lock during the build
  security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$SIGN_KEYCHAIN"
  security import "$CONTINOID_MAC_P12_FILE" -k "$SIGN_KEYCHAIN" -f pkcs12 -P "$(cat "$CONTINOID_MAC_P12_PASSWORD_FILE")" -T /usr/bin/codesign >/dev/null
  rm -f "$CONTINOID_MAC_P12_FILE" "$CONTINOID_MAC_P12_PASSWORD_FILE"
  # Lets codesign use the key without a GUI prompt (this works over ssh).
  security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$KEYCHAIN_PASSWORD" "$SIGN_KEYCHAIN" >/dev/null
  printf '%s\n' "$SIGN_KEYCHAIN" "$OLD_SEARCH_LIST" | tr '\n' '\0' | xargs -0 security list-keychains -d user -s
  CONTINOID_SIGNING_IDENTITY=$(security find-identity -p codesigning "$SIGN_KEYCHAIN" | awk '/"Continoid Code Signing"/ { print $2; exit }')
  [ -n "$CONTINOID_SIGNING_IDENTITY" ] || die "the signing identity did not import"
  export CONTINOID_SIGNING_IDENTITY
fi
# The Connect anywhere core goes into Contents/Frameworks (build-app.sh builds it with cargo).
sh "$CONTINOID_ROOT/scripts/continoid/rust-toolchain.sh" mac
PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
export PATH
# Disk: a cold release build peaked at 38.5 GiB on Continoid CI's work Mac (16 Nov) with a full index store and full
# debug info, building everything twice (release tests, then the app). Releases need neither the IDE index nor
# full debug info; line tables still symbolicate crash reports. Cargo skips incremental state and debug info.
SIZE_FLAGS="--disable-index-store -Xswiftc -gline-tables-only"
export CARGO_INCREMENTAL=0 CARGO_PROFILE_RELEASE_DEBUG=0 CARGO_PROFILE_DEV_DEBUG=0
# shellcheck disable=SC2086
swift test --build-system native -c release $SIZE_FLAGS --skip MacTrustRegistryTests
# The test bundle and test-only module builds are not part of the app; drop them before the packaging build.
find .build -maxdepth 3 \( -name '*PackageTests.xctest' -o -name '*Tests.build' -o -name '*PackageTests.product' \) -prune -exec rm -rf {} + 2>/dev/null || true
echo "after release tests: $(du -sh .build 2>/dev/null | cut -f1) in macos/.build"
for arch in arm64 x86_64; do
  CONTINOID_MAC_ARCH="$arch" CONTINOID_SWIFT_BUILD_FLAGS="$SIZE_FLAGS" OUTPUT_DIR="$OUTPUT" ./package-release.sh
done
echo "after packaging: $(du -sh .build 2>/dev/null | cut -f1) in macos/.build"

for arch in arm64 x86_64; do
  APP=".build/$arch-apple-macosx/release/$(edition_value EDITION_MAC_APP_NAME).app"
  PLIST="$APP/Contents/Info.plist"
  [ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$PLIST")" = "$(edition_value EDITION_APP_ID)" ] || die "wrong bundle id"
  [ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$PLIST")" = "$CONTINOID_BUILD_NUMBER" ] || die "wrong CFBundleVersion"
  [ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$PLIST")" = "$CONTINOID_VERSION_NAME" ] || die "wrong version"
  [ -f "$APP/Contents/Frameworks/libcontinoid_connect.dylib" ] || die "the app has no Connect anywhere core (Contents/Frameworks/libcontinoid_connect.dylib)"
  codesign --verify --deep --strict "$APP"
  lipo "$APP/Contents/MacOS/ContinoidMac" -verify_arch "$arch"
  if [ -n "${CONTINOID_SIGNING_IDENTITY:-}" ]; then
    LEAF=$(printf '%s' "$CONTINOID_SIGNING_IDENTITY" | tr 'A-F' 'a-f')
    codesign -d -r - "$APP" 2>&1 | grep -q "certificate leaf = H\"$LEAF\"" || die "designated requirement does not pin the signing certificate"
  fi
done
# Where and with what this was built, for the release provenance (release_tools.py reads it with the DMG and ZIP).
{
  echo "host=$(hostname)"
  echo "os=$(sw_vers -productName) $(sw_vers -productVersion)"
  echo "swift=$(swift --version 2>&1 | head -n 1)"
  echo "xcode=$(xcodebuild -version 2>&1 | head -n 1)"
} > "$OUTPUT/mac.build-info" || true
echo "macOS: $OUTPUT"
ls -l "$OUTPUT"
