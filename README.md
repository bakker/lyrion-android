<img src="docs/images/lyramp-icon.png" width="96" align="right" alt="LyrAMP icon: a lyre">

# LyrAMP

*Lyrion Android Music Player.* A native Android controller and player for [Lyrion Music Server](https://lyrion.org) (LMS, formerly Squeezebox Server / Logitech Media Server), with Android Auto support.

> **Status: early development.** Phase 1 (foundations) is in progress. Nothing is ready for daily use yet.

## Try it

The latest development build is always at **[lyrion-android-nightly.apk](https://github.com/bakker/lyrion-android/releases/download/nightly/lyrion-android-nightly.apk)** (rebuilt on every change to `main`; allow installs from unknown sources). Expect rough edges.

## Goals

- **Controller** with the depth of [lms-material](https://github.com/CDrummond/lms-material): browse the library, apps and radio, control every player, manage the queue, sync groups and player settings.
- **Local player**: the phone itself becomes a Squeezebox-style player (SlimProto), like squeezelite.
- **Android Auto**: browse and play from the car screen, with search and voice.
- Free and open source (GPL-3.0-or-later), no proprietary libraries, F-Droid friendly.

## Roadmap

1. Foundations: project setup, server discovery, connection, bug reporting, CI
2. Controller MVP: players, now playing, queue, library, search, live updates
3. Local player: SlimProto on Media3/ExoPlayer, gapless, sync groups
4. Android Auto: browse tree, search, voice, player switching
5. lms-material parity: plugins and apps, settings, alarms, random mix, tablets, widgets
6. Polish and release: translations, F-Droid, optional Play Store

## Using it away from home

LMS has no built-in remote access. The app can reach your server through **Tailscale built into the app** (Settings › Remote access, off by default). It carries only the app's own connections and doesn't use Android's VPN, so it runs next to the Tailscale app or any other VPN. Your own VPN works too. See [docs/remote-access.md](docs/remote-access.md).

## Reporting bugs

Use **Report a bug** in the app: it collects version and device details and the app's recent log, lets you add screenshots and review and edit everything, and opens a prefilled GitHub issue. Personal details are removed first; see [PRIVACY.md](PRIVACY.md). You can also [open an issue](../../issues/new/choose) directly.

## Building

Requirements: JDK 17 or newer, the Android SDK with the NDK (Android Studio sets these up), and [Go](https://go.dev/dl/) for the built-in Tailscale (the build runs `tailscale/build-aar.sh` itself; see [tailscale/README.md](tailscale/README.md)).

```sh
./gradlew :core:test          # unit tests for the LMS client (plain JVM, no Android needed)
./gradlew :app:assembleDebug  # debug APKs (one per CPU type) in app/build/outputs/apk/debug/
(cd tailscale && go test ./...)  # built-in Tailscale, tested against a private test tailnet
```

Project layout:

| Module | What it holds |
| --- | --- |
| `core` | Pure Kotlin LMS client: discovery, JSON-RPC, models, diagnostics. No Android dependencies. |
| `app` | The Android app: Jetpack Compose UI, Media3 services (later phases). |
| `tailscale` | Go: the optional built-in Tailscale node ([tsnet](https://pkg.go.dev/tailscale.com/tsnet), BSD-3-Clause), bound for Android with gomobile. |

## Credits

Built on what the LMS community made possible, with thanks to:

- [Lyrion Music Server](https://github.com/LMS-Community/slimserver) and the LMS community
- [lms-material](https://github.com/CDrummond/lms-material) by Craig Drummond, the reference for features and UX
- [Squeeze Client](https://github.com/maniac103/squeezeclient) by Danny Baumann (GPL-3.0): the local player (SlimProto and ExoPlayer code) is ported from it, with credit in each file
- [squeezelite](https://github.com/ralph-irving/squeezelite) and [Squeezer](https://github.com/kaaholst/android-squeezer)
- [Tailscale](https://github.com/tailscale/tailscale) (BSD-3-Clause): the built-in remote access uses its tsnet library

Code reused from other projects keeps its original copyright notice.

## License

[GNU General Public License v3.0 or later](LICENSE).

This is an independent community project, not affiliated with the Lyrion Music Server project.
