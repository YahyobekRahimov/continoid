#!/bin/sh
# Source this before Rust commands: the owned runner isolates HOME, not its installed tools.
CONTINOID_RUST_TOOL_HOME=${CONTINOID_CI_HOST_HOME:-$HOME}
CARGO_HOME=${CARGO_HOME:-$CONTINOID_RUST_TOOL_HOME/.cargo}
RUSTUP_HOME=${RUSTUP_HOME:-$CONTINOID_RUST_TOOL_HOME/.rustup}

# Keep an explicit Cargo or an existing PATH choice ahead of the tool-home fallback.
CARGO_BIN=${CARGO:-$(command -v cargo || printf '%s' "$CARGO_HOME/bin/cargo")}
PATH=${PATH:-/usr/bin:/bin}
case ":$PATH:" in
  *":$CARGO_HOME/bin:"*) ;;
  *) PATH="$PATH:$CARGO_HOME/bin" ;;
esac
export CARGO_HOME RUSTUP_HOME PATH

# CI/release packaging requires the connection core. Use the same prerequisite installer as
# build-macos.sh and Android, without changing HOME or replacing an explicit Cargo choice.
continoid_prepare_macos_rust() {
  CONTINOID_MAC_RUST_REPO=$1
  CONTINOID_MAC_RUST_CONFIGURATION=${2:-debug}
  if [ "${CONTINOID_CONNECT_CORE:-}" = skip ]; then return 0; fi
  if [ "${CI:-}" != 1 ] && [ "$CONTINOID_MAC_RUST_CONFIGURATION" != release ]; then return 0; fi
  if [ ! -x "$CARGO_BIN" ]; then
    /bin/sh "$CONTINOID_MAC_RUST_REPO/scripts/continoid/rust-toolchain.sh" mac || return $?
    CARGO_BIN=${CARGO:-$(command -v cargo || printf '%s' "$CARGO_HOME/bin/cargo")}
  fi
  if [ ! -x "$CARGO_BIN" ]; then
    echo "error: Rust preparation did not provide executable Cargo for the connection core" >&2
    return 1
  fi
}

if [ -n "${CONTINOID_CI_CPU:-}" ]; then
  case "$CONTINOID_CI_CPU" in *[!0-9]*) echo "CONTINOID_CI_CPU must be a positive integer" >&2; return 2;; esac
  [ "${#CONTINOID_CI_CPU}" -le 3 ] && [ "$CONTINOID_CI_CPU" -gt 0 ] || { echo "CONTINOID_CI_CPU must be a positive integer" >&2; return 2; }
  CARGO_BUILD_JOBS=${CARGO_BUILD_JOBS:-$CONTINOID_CI_CPU}
  export CARGO_BUILD_JOBS
fi
