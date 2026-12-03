# Using the app away from home

The app needs to reach your Lyrion Music Server over the network. At home that just works. In the car or on mobile data, your phone is outside your home network, so it needs a secure way in.

**Recommended: a VPN.** Do not open LMS ports (9000, 3483) to the internet: LMS was not designed to be exposed publicly.

## Tailscale (easiest)

1. Install [Tailscale](https://tailscale.com) on the machine running LMS and sign in.
2. Install the Tailscale app on your phone and sign in with the same account.
3. In the Lyrion app, enter the server's Tailscale address (the `100.x.y.z` IP, or its MagicDNS name such as `myserver.tailnet-name.ts.net`) and port `9000`.
4. Keep Tailscale connected on the phone (it can be set to always on).

The local player (phase 3) also needs TCP port 3483 to the server; Tailscale carries that as well.

## WireGuard or another VPN

Any VPN that puts your phone on your home network works the same way: use the server's LAN address in the app while the VPN is on.

## Things to know

- Discovery (finding the server automatically) only works on the same local network. Over a VPN, enter the address by hand.
- Mobile data use depends on the format you stream. LMS can transcode to a lower bitrate per player (Server settings → File types / Player settings → Audio).
