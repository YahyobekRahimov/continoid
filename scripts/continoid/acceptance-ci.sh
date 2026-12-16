#!/bin/sh
# The upgrade acceptance and soak in one CI job (docs/acceptance-1.0.md), for Continoid CI's accept-* and soak-* tasks.
#
#   scripts/continoid/acceptance-ci.sh android|macos --out <dir> [--soak-minutes 20] [--no-accept] [--base <tag>]
#                               [--apk <stress apk of this revision>] [--app <debug app of this revision>]
#
# Accept: builds the older build from --base (default: the newest v* release tag before this revision) with this
# revision's test hooks laid over it (the Android stress source set; on the Mac the test instance's private pasteboard,
# for releases from before it), then runs the acceptance driver: a fresh install of the older build, set up and
# upgraded in place mid-file to this revision. Soak: --soak-minutes of mixed traffic against this revision (0 skips it).
# Android needs a running emulator with its lock held, as stress-android.sh; the Mac needs Xcode and Rust. Every
# file a run makes goes under --out (reports, snapshots, samples, graphs, logs); the job fails when any part fails.
set -eu
. "$(dirname -- "$0")/common.sh"
PLATFORM=${1:-}
[ "$PLATFORM" = android ] || [ "$PLATFORM" = macos ] || die "usage: acceptance-ci.sh android|macos --out <dir> [options]"
shift
OUT=""
SOAK=20
ACCEPT=1
BASE=""
APK=""
APP=""
while [ $# -gt 0 ]; do
  case $1 in
    --out) OUT=$2; shift 2 ;;
    --soak-minutes) SOAK=$2; shift 2 ;;
    --no-accept) ACCEPT=0; shift ;;
    --base) BASE=$2; shift 2 ;;
    --apk) APK=$2; shift 2 ;;
    --app) APP=$2; shift 2 ;;
    *) die "unknown option $1" ;;
  esac
done
[ -n "$OUT" ] || die "--out is needed"
mkdir -p "$OUT"
TMP=${RUNNER_TEMP:-${TMPDIR:-/tmp}}/continoid-acceptance-ci
rm -rf "$TMP"
mkdir -p "$TMP"
. "$CONTINOID_ROOT/scripts/continoid/rust-env.sh"

echo "== the scripted peer"
cargo build --release --locked -p continoid-client --example stress --manifest-path "$CONTINOID_ROOT/rust/Cargo.toml"
PEER="$TMP/stress"
cp "$CONTINOID_ROOT/rust/target/release/examples/stress" "$PEER"

# Versions for the upgrade check: the older build carries its tag's version and build 1, this revision a later version
# and build 2, so the upgrade is a real one. Without --accept both keep the dev version.
ACCEPT_BASE_VERSION=""; ACCEPT_HEAD_VERSION=""
build_versioned() { # <version or empty> <build number> <command...>
  version=$1; build=$2; shift 2
  if [ -n "$version" ]; then (export CONTINOID_VERSION_NAME="$version" CONTINOID_BUILD_NUMBER="$build"; "$@"); else "$@"; fi
}
build_android() { # <tree> <out apk>
  (cd "$1/android" && chmod +x gradlew && ./gradlew --no-daemon --console=plain :app:assembleStress)
  cp "$1/android/app/build/outputs/apk/stress/app-stress.apk" "$2"
}
build_mac() { # <tree> <out app>
  (cd "$1/macos" && ./build-app.sh)
  ditto "$1/macos/.build/debug/$(edition_value EDITION_MAC_APP_NAME).app" "$2"
}

if [ $ACCEPT = 1 ]; then
  if [ -z "$BASE" ]; then
    # Shallow CI checkouts (depth 1) carry no tags and no history, so no tag is reachable from HEAD: unshallow
    # (the repository is small), then fetch the release tags.
    if [ "$(git -C "$CONTINOID_ROOT" rev-parse --is-shallow-repository)" = true ]; then
      git -C "$CONTINOID_ROOT" fetch --quiet --unshallow origin 2>/dev/null || true
    fi
    git -C "$CONTINOID_ROOT" fetch --quiet --tags --force origin 'refs/tags/v*:refs/tags/v*' 2>/dev/null || true
    BASE=$(git -C "$CONTINOID_ROOT" tag --merged HEAD --list 'v[0-9]*' --sort=-creatordate | while read -r t; do
      [ "$(git -C "$CONTINOID_ROOT" rev-list -n 1 "$t")" = "$(git -C "$CONTINOID_ROOT" rev-parse HEAD)" ] || { echo "$t"; break; }
    done)
  fi
  [ -n "$BASE" ] || die "no release tag before this revision (pass --base)"
  ACCEPT_BASE_VERSION=${BASE#v}
  ACCEPT_HEAD_VERSION="$ACCEPT_BASE_VERSION.accept"   # later than the base in version order (one more pre-release field)
  echo "== the older build: $BASE (as $ACCEPT_BASE_VERSION build 1; this revision as $ACCEPT_HEAD_VERSION build 2)"
  git -C "$CONTINOID_ROOT" fetch --quiet origin "refs/tags/$BASE:refs/tags/$BASE" 2>/dev/null || true
  git -C "$CONTINOID_ROOT" worktree add --detach "$TMP/base" "$BASE" >/dev/null
  trap 'git -C "$CONTINOID_ROOT" worktree remove --force "$TMP/base" 2>/dev/null || true' EXIT
  echo "$BASE" > "$OUT/base.txt"
fi

STATUS=0
if [ "$PLATFORM" = android ]; then
  if [ -z "$APK" ]; then
    APK="$TMP/new.apk"
    build_versioned "$ACCEPT_HEAD_VERSION" 2 build_android "$CONTINOID_ROOT" "$APK"
  fi
  if [ $ACCEPT = 1 ]; then
    # This revision's control receiver over the older app: the older app's code, this revision's test commands.
    rm -rf "$TMP/base/android/app/src/stress"
    cp -R "$CONTINOID_ROOT/android/app/src/stress" "$TMP/base/android/app/src/stress"
    build_versioned "$ACCEPT_BASE_VERSION" 1 build_android "$TMP/base" "$TMP/base.apk"
    STRESS_WORK="$TMP/accept" sh "$CONTINOID_ROOT/scripts/continoid/stress-android.sh" --driver accept --apk "$TMP/base.apk" --new-apk "$APK" \
      --peer "$PEER" --out "$OUT/accept" --mid 192M || STATUS=1
  fi
  if [ "$SOAK" -gt 0 ]; then
    STRESS_WORK="$TMP/soak" sh "$CONTINOID_ROOT/scripts/continoid/stress-android.sh" --driver soak --apk "$APK" --peer "$PEER" --out "$OUT/soak" \
      --minutes "$SOAK" --max-file 64M || STATUS=1
  fi
else
  [ "$(uname -s)" = Darwin ] || die "macos runs on a Mac"
  if [ -z "$APP" ]; then
    APP="$TMP/new/Continoid.app"
    mkdir -p "$TMP/new"
    build_versioned "$ACCEPT_HEAD_VERSION" 2 build_mac "$CONTINOID_ROOT" "$APP"
  fi
  if [ $ACCEPT = 1 ]; then
    if ! grep -q 'clipboard-text' "$TMP/base/macos/Sources/ContinoidMac/Pairing.swift"; then
      # Releases from before the test instance had a pasteboard of its own (1.0 Beta 12 and older).
      git -C "$TMP/base" apply --3way "$CONTINOID_ROOT/scripts/continoid/testdata/acceptance/mac-test-pasteboard.patch"
    fi
    mkdir -p "$TMP/old"
    build_versioned "$ACCEPT_BASE_VERSION" 1 build_mac "$TMP/base" "$TMP/old/Continoid.app"
    STRESS_MAC_BID=com.continoid.app.test.accept STRESS_MAC_PORT=42498 STRESS_MAC_SERVICE=_continoidac._tcp STRESS_WORK="$TMP/accept" \
      sh "$CONTINOID_ROOT/scripts/continoid/stress-mac.sh" --driver accept --app "$TMP/old/Continoid.app" --new-app "$APP" --peer "$PEER" \
      --out "$OUT/accept" --proxy-port 42493 --mid 192M || STATUS=1
  fi
  if [ "$SOAK" -gt 0 ]; then
    STRESS_MAC_BID=com.continoid.app.test.soak STRESS_MAC_PORT=42495 STRESS_MAC_SERVICE=_continoidsk._tcp STRESS_WORK="$TMP/soak" \
      sh "$CONTINOID_ROOT/scripts/continoid/stress-mac.sh" --driver soak --app "$APP" --peer "$PEER" --out "$OUT/soak" --proxy-port 42492 \
      --minutes "$SOAK" --max-file 256M || STATUS=1
  fi
fi
echo "== acceptance $PLATFORM: $([ $STATUS = 0 ] && echo passed || echo FAILED) (files in $OUT)"
exit $STATUS
