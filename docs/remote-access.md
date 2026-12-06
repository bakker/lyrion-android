# Using the app away from home

The app needs to reach your Lyrion Music Server over the network. At home that just works. In the car or on mobile data, your phone is outside your home network, so it needs a secure way in.

Do not open LMS ports (9000, 3483) to the internet: LMS was not designed to be exposed publicly.

## Built-in Tailscale (easiest)

The app has Tailscale built in. It is **off by default**: turn it on under **Settings › Remote access** (or **Remote access** on the connect screen).

It carries **only this app's connections to your server**: the library and controls, live updates, artwork, the settings pages, and, for the phone player, the SlimProto connection and the music stream. It does **not** use Android's VPN, so it runs fine next to the official Tailscale app or any other VPN app.

### Set up

1. Install [Tailscale](https://tailscale.com/download) on the computer that runs LMS and log in. In the [admin console](https://login.tailscale.com/admin/machines), choose **Disable key expiry** for it, or it drops off the tailnet every 180 days.
2. In the app: **Settings › Remote access**, choose **Automatic** (recommended) or **Always**.
3. Tap **Log in to Tailscale** and log in with the same account. If your tailnet requires device approval, approve the new device in the admin console.
4. Under **Server's Tailscale address**, tap **Find server** and pick your server, or type its `100.x.y.z` address or machine name. Leave it empty if the address you connect with already is the Tailscale one.

### The three choices

- **Off**: the app uses the network as it is (home network, or your own VPN).
- **Automatic**: the app connects directly when the server answers (at home, or when the Tailscale app is on) and through the built-in Tailscale when it doesn't. It checks again when the phone switches networks.
- **Always**: always through the built-in Tailscale.

### Already using the Tailscale app?

Both work at the same time. Android allows only one VPN at a time, and the built-in Tailscale doesn't use one: it runs inside the app with its own network stack. Things to know:

- The app becomes **a second device** in your tailnet named after the player (for example `lyramp-galaxy-s23`, following the player name you set in LMS), with its own `100.x` address, next to the phone's Tailscale app.
- If you use **access controls (ACLs)**, allow that device to reach the server on TCP ports **9000** (web) and **3483** (player).
- If the Tailscale app is always on anyway, you don't need the built-in one: choose **Off**, or **Automatic**, which then simply connects directly.

### Battery, data and size

- The built-in Tailscale only starts when the app needs it, and Automatic stops it again once the server answers directly. Like the Tailscale app, while it runs it keeps a light connection to Tailscale's servers.
- When no direct path exists (some mobile networks), traffic goes through Tailscale's relays (DERP), which can be slower; lossless streams need about 1.4 Mbit/s.
- It adds about 7 MB to the download (per CPU type; each APK holds one).

### Your own control server (Headscale)

Under **Remote access**, tap **Use your own control server** and enter your Headscale URL. Changing it logs the phone out of the current tailnet.

### LMS settings pages over Tailscale

LMS shows its settings pages only to devices on its own network unless a login is required, so over Tailscale they answer 403. Turn on password protection (Server settings › Security), or switch off "Protect settings pages". The app shows these steps when it happens.

## The Tailscale app, WireGuard or another VPN

Any VPN that puts your phone on your home network works too: connect it, then use the server's VPN address (for Tailscale, the `100.x.y.z` IP or MagicDNS name such as `myserver.tailnet-name.ts.net`) with port `9000`, and leave Remote access off.

## Things to know

- Discovery (finding the server automatically) only works on the same local network. Over a VPN, enter the address by hand.
- Mobile data use depends on the format you stream. LMS can transcode to a lower bitrate per player (Server settings › File types / Player settings › Audio).
