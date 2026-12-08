# Built-in Tailscale (tsbridge)

An optional, app-private Tailscale node, built on Tailscale's [tsnet](https://pkg.go.dev/tailscale.com/tsnet) (BSD-3-Clause, compatible with the app's GPL-3.0). It runs inside the app process with a userspace network stack (gVisor netstack) and does **not** use Android's `VpnService`, so it never takes the phone's VPN slot and runs next to the official Tailscale app.

The app reaches the server through 127.0.0.1 forwarders (`Forward`), so OkHttp, ExoPlayer, the WebView and SlimProto use it without knowing about Tailscale. See `app/.../remote/RemoteAccess.kt`.

Android specifics:

- Android denies apps the netlink socket Go's `net.Interfaces` uses, so the app passes the interface list from Java's `NetworkInterface` (`SetInterfaceSource`), leaving out VPN interfaces such as the Tailscale app's `tun0`.
- Android gives apps no netlink events either, so the app reports network changes (`NetworkChanged`).
- Built with `ts_omit_logtail`: nothing goes to Tailscale's log service. Other unused features are left out to save size (see `build-aar.sh`).

## Build

The Gradle build runs `build-aar.sh` when these sources change; it needs [Go](https://go.dev/dl/) (version in `go.mod`) and the Android NDK. It installs gomobile at the version pinned in `go.mod` and writes `app/libs/tsbridge.aar` (arm64 and armv7; the app is not built for x86 or x86_64).

## Test

```sh
go test ./...
```

The integration tests start a private control server and DERP relay (Tailscale's own test servers), a tailnet peer serving HTTP like LMS, and the bridge, and fetch from the peer through the bridge's forwarder. `TestShippedBuild` repeats this with the exact feature tags the Android library is built with.

## Staying current

The node is a security component, so it follows upstream closely. Every day the *Update built-in Tailscale* workflow runs `update.sh`, which moves `tailscale.com`, gomobile and the Go toolchain (the `go` line in `go.mod`) to their newest releases, then runs these tests and the app build and opens a pull request. Only those three are moved; everything else comes at the versions Tailscale itself requires.

The node registers in the tailnet under the LMS player name as a hostname (`TailnetName`), and is renamed when the player is renamed in LMS (`SetHostname`). A machine renamed by hand in the Tailscale admin console keeps that name.
