#!/usr/bin/env bash
# Moves the built-in Tailscale to the newest upstream releases: tailscale.com, gomobile
# (golang.org/x/mobile) and the Go toolchain the library is built with (the go line in go.mod,
# which CI and build-aar.sh follow). Run by .github/workflows/tailscale-update.yml every day;
# also fine to run by hand. Prints a one-line summary of what changed, or nothing.
set -euo pipefail
cd "$(dirname "$0")"
export GOTOOLCHAIN=auto GOFLAGS=-mod=mod

current() { go list -m -f '{{.Version}}' "$1"; }
old_go="$(go mod edit -json | sed -n 's/^\s*"Go": "\(.*\)",\?$/\1/p')"
old_ts="$(current tailscale.com)"
old_mobile="$(current golang.org/x/mobile)"

# The newest stable Go release, e.g. "go1.27.4".
latest_go="$(curl -fsSL 'https://go.dev/VERSION?m=text' | head -1)"
latest_go="${latest_go#go}"
if [ "$(printf '%s\n%s\n' "$old_go" "$latest_go" | sort -V | tail -1)" = "$latest_go" ]; then
  go mod edit -go="$latest_go"
fi

# Only these two move. Everything they depend on comes at the versions Tailscale itself
# requires (and tests with); go mod tidy may raise the go line if Tailscale needs newer.
go get tailscale.com@latest golang.org/x/mobile@latest >&2
go mod tidy >&2

new_go="$(go mod edit -json | sed -n 's/^\s*"Go": "\(.*\)",\?$/\1/p')"
new_ts="$(current tailscale.com)"
new_mobile="$(current golang.org/x/mobile)"

changes=()
[ "$old_ts" != "$new_ts" ] && changes+=("tailscale.com $old_ts → $new_ts")
[ "$old_go" != "$new_go" ] && changes+=("Go $old_go → $new_go")
[ "$old_mobile" != "$new_mobile" ] && changes+=("gomobile $old_mobile → $new_mobile")
if [ ${#changes[@]} -gt 0 ]; then
  (IFS=';'; echo "${changes[*]}" | sed 's/;/, /g')
fi
