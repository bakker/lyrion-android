# Privacy

The app talks only to the Lyrion Music Server you connect it to. It has no analytics, no ads and no tracking, and sends nothing to the developers on its own.

## Remote access (built-in Tailscale)

Off by default. When you turn it on, the app joins your Tailscale network as its own device, so it also talks to Tailscale's coordination server (or your own Headscale server, if you set one) and, when no direct path exists, to Tailscale's relay servers. That is what any Tailscale device does; see [Tailscale's privacy policy](https://tailscale.com/privacy-policy). Your music and server traffic is end-to-end encrypted between the phone and your server. The app is built without Tailscale's log upload, so no logs go to Tailscale. Logging out (Settings › Remote access) removes the device's keys from the phone.

## Bug reports and crashes

- When the app crashes, the stack trace and the app's recent log are saved **on your device only**.
- On the next start the app asks whether you want to report it. Nothing is sent unless you choose to.
- **Report a bug** shows the full report before sending. You can edit it, and turn the log off.
- Reports are sent by opening a GitHub issue in your browser (public), or by sharing the text with an app of your choice (for example e-mail).

### What a report contains

- App version and build type (debug, beta, release)
- Android version and device model
- LMS version and the models of your players (for example "SqueezeLite", "Squeezebox Touch")
- Connection type (Wi-Fi, mobile data, VPN)
- Optionally, the app's own recent log (never other apps' logs)
- Optionally, screenshots you pick yourself. The app sees only the pictures you pick, and passes on a copy without the photo's hidden details, such as location

### What is removed before sending

IP addresses, your server's host name, user name and password, MAC addresses (player IDs), e-mail addresses and Tailscale host names are replaced with placeholders such as `<ip>`. Please still check the preview, since free text you type yourself is sent as written, and screenshots are sent as they are.

GitHub accepts pictures only on its own page. So when you open a report with screenshots as a GitHub issue, the app saves copies of them in your gallery (Pictures/LyrAMP), and you attach them there yourself.
