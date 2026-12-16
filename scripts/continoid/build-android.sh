#!/bin/sh
# Builds the release APK (run on a GitHub-hosted runner or any Linux/macOS host with the Android SDK).
# Usage: CONTINOID_VERSION_NAME=... CONTINOID_BUILD_NUMBER=... scripts/continoid/build-android.sh [--unsigned] <output.apk>
# Signed (default): keystore CONTINOID_KEYSTORE (default ~/.config/continoid/continoid-release.jks) and the
# ANDROID_* passwords from CONTINOID_SIGNING_ENV (default ~/.config/continoid/android-signing.env).
# Secrets are loaded only into the Gradle process environment and never printed.
# --unsigned: build an unsigned release APK without local keystore secrets.
set -eu
. "$(dirname -- "$0")/common.sh"
. "$CONTINOID_ROOT/scripts/continoid/rust-env.sh"
. "$CONTINOID_ROOT/scripts/continoid/android-apk-check.sh"

UNSIGNED=0
[ "${1:-}" = --unsigned ] && { UNSIGNED=1; shift; }
OUTPUT=${1:?usage: build-android.sh [--unsigned] <output.apk>}
: "${CONTINOID_VERSION_NAME:?set CONTINOID_VERSION_NAME}"
: "${CONTINOID_BUILD_NUMBER:?set CONTINOID_BUILD_NUMBER}"
KEYSTORE=${CONTINOID_KEYSTORE:-$HOME/.config/continoid/continoid-release.jks}
SIGNING_ENV=${CONTINOID_SIGNING_ENV:-$HOME/.config/continoid/android-signing.env}
if [ $UNSIGNED = 0 ]; then
  [ -f "$KEYSTORE" ] || die "keystore not found at $KEYSTORE"
  [ -f "$SIGNING_ENV" ] || die "signing env not found at $SIGNING_ENV"
fi

# The Connect anywhere core is part of every APK (Gradle builds it with cargo-ndk).
sh "$(dirname -- "$0")/rust-toolchain.sh" android
PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
export PATH

if [ $UNSIGNED = 1 ]; then
  # No signing config at all, so Gradle writes app-release-unsigned.apk; nothing from the environment can sign it.
  (
    cd "$CONTINOID_ROOT/android"
    CONTINOID_VERSION_NAME="$CONTINOID_VERSION_NAME" CONTINOID_BUILD_NUMBER="$CONTINOID_BUILD_NUMBER" \
      env -u GH_TOKEN -u GITHUB_TOKEN -u CONTINOID_ANDROID_KEYSTORE -u CONTINOID_ANDROID_STORE_PASSWORD \
      -u CONTINOID_ANDROID_KEY_ALIAS -u CONTINOID_ANDROID_KEY_PASSWORD -u ANDROID_STORE_PASSWORD -u ANDROID_KEY_ALIAS \
      -u ANDROID_KEY_PASSWORD ./gradlew --console=plain :app:testDebugUnitTest :app:assembleRelease
  )
  APK="$CONTINOID_ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
else
  (
    cd "$CONTINOID_ROOT/android"
    set -a
    . "$SIGNING_ENV"
    set +a
    CONTINOID_ANDROID_KEYSTORE="$KEYSTORE" CONTINOID_VERSION_NAME="$CONTINOID_VERSION_NAME" CONTINOID_BUILD_NUMBER="$CONTINOID_BUILD_NUMBER" \
      env -u GH_TOKEN -u GITHUB_TOKEN ./gradlew --console=plain :app:testDebugUnitTest :app:assembleRelease
  )
  APK="$CONTINOID_ROOT/android/app/build/outputs/apk/release/app-release.apk"
fi
[ -f "$APK" ] || die "release APK was not produced"

if [ $UNSIGNED = 1 ]; then check_release_apk "$APK" unsigned; else check_release_apk "$APK" signed; fi

mkdir -p "$(dirname -- "$OUTPUT")"
cp "$APK" "$OUTPUT"
# Where and with what this was built, for the release provenance (release_tools.py reads it next to the APK).
{
  echo "host=$(hostname)"
  echo "os=$(uname -sr)"
  echo "java=$("${JAVA_HOME:+$JAVA_HOME/bin/}java" -version 2>&1 | head -n 1)"
} > "$OUTPUT.build-info" || true
echo "Android: $OUTPUT ($BADGING)"
