# Shared helpers for scripts/continoid/*.sh (sourced, not executed).
CONTINOID_ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
CONTINOID_PROPERTIES="$CONTINOID_ROOT/continoid-edition.properties"

edition_value() {
  case "$1" in
    ANDROID_CERT_SHA256|ANDROID_UPLOAD_CERT_SHA256|ANDROID_TEST_CERT_SHA256)
      value=$(printenv "$1" || true)
      ;;
    *) value= ;;
  esac
  [ -n "$value" ] || value=$(sed -n "s/^$1=//p" "$CONTINOID_PROPERTIES" | tail -n 1)
  [ -n "$value" ] || { echo "continoid-edition.properties is missing $1" >&2; exit 1; }
  printf '%s' "$value"
}

die() { echo "error: $*" >&2; exit 1; }

# KEY's value in a KEY=value file such as a job's release.env, without a carriage return: files written on Windows
# may end their lines with CRLF.
env_value() {
  tr -d '\r' < "$1" | sed -n "s/^$2=//p" | tail -n 1
}
