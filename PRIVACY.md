# Privacy

The app talks only to the Lyrion Music Server you connect it to. It has no analytics, no ads and no tracking, and sends nothing to the developers on its own.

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

### What is removed before sending

IP addresses, your server's host name, user name and password, MAC addresses (player IDs), e-mail addresses and Tailscale host names are replaced with placeholders such as `<ip>`. Please still check the preview, since free text you type yourself is sent as written.
