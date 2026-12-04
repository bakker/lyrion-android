#!/usr/bin/env bash
# Builds the embedded Tailscale node (tsbridge) as an Android library with gomobile.
# Usage: build-aar.sh <output.aar>
# Needs Go (version from go.mod), ANDROID_HOME, and an NDK (ANDROID_NDK_HOME, or the newest
# one under $ANDROID_HOME/ndk). The Gradle build runs this when the Go sources change.
set -euo pipefail
cd "$(dirname "$0")"
OUT="$(realpath -m "${1:?output .aar path}")"

# Features the app never uses are left out: smaller library, and nothing is uploaded to
# Tailscale's log service (ts_omit_logtail).
TAGS="ts_omit_logtail,ts_omit_ssh,ts_omit_taildrop,ts_omit_drive,ts_omit_webclient,ts_omit_kube,\
ts_omit_aws,ts_omit_tap,ts_omit_tpm,ts_omit_capture,ts_omit_relayserver,ts_omit_clientupdate,\
ts_omit_appconnectors,ts_omit_advertiseexitnode,ts_omit_advertiseroutes,ts_omit_bird,ts_omit_serve,\
ts_omit_syspolicy,ts_omit_wakeonlan,ts_omit_doctor,ts_omit_posture,ts_omit_netlog,ts_omit_acme,\
ts_omit_portlist,ts_omit_c2n,ts_omit_conn25"

if [ -z "${ANDROID_NDK_HOME:-}" ] && [ -d "${ANDROID_HOME:-}/ndk" ]; then
  ANDROID_NDK_HOME="$(ls -d "$ANDROID_HOME"/ndk/* | sort -V | tail -1)"
  export ANDROID_NDK_HOME
fi

if ! command -v go >/dev/null; then
  echo "Go is needed to build the built-in Tailscale (see tailscale/README.md)." >&2
  exit 1
fi

# gomobile and gobind at the version pinned in go.mod.
BIN="$(pwd)/.bin"
GOBIN="$BIN" go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
export PATH="$BIN:$PATH"

mkdir -p "$(dirname "$OUT")"
gomobile bind \
  -target=android/arm64,android/arm,android/amd64 \
  -androidapi 26 \
  -javapkg=io.github.bakker.lyrion.tailscale \
  -tags "$TAGS" \
  -trimpath \
  -ldflags="-s -w" \
  -o "$OUT" \
  .
rm -f "${OUT%.aar}-sources.jar"
echo "Built $OUT"
