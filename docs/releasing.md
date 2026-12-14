# Releasing

Releases are built and signed by GitHub Actions when a version tag is pushed.

## One-time setup: signing key

Every release must be signed with the same key, or Android refuses to update the app. Create it once and keep a backup somewhere safe (a password manager is fine).

```sh
keytool -genkeypair -v -keystore lyramp-release.jks -alias lyramp \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 lyramp-release.jks > lyramp-release.jks.b64   # macOS: base64 -i lyramp-release.jks
```

Add these repository secrets (GitHub → Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `lyramp-release.jks.b64` |
| `SIGNING_STORE_PASSWORD` | the keystore password |
| `SIGNING_KEY_ALIAS` | `lyramp` |
| `SIGNING_KEY_PASSWORD` | the key password |

Never commit the `.jks` file (it is in `.gitignore`).

## One-time setup: nightly signing key

The nightly APK is signed with its own key, also kept only in repository secrets, so nobody else can build an APK that installs over it (and inherits its saved server password and Tailscale login). Keep it separate from the release key.

```sh
keytool -genkeypair -v -keystore lyramp-nightly.jks -alias lyramp-nightly \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 lyramp-nightly.jks > lyramp-nightly.jks.b64   # macOS: base64 -i lyramp-nightly.jks
```

| Secret | Value |
| --- | --- |
| `NIGHTLY_KEYSTORE_BASE64` | contents of `lyramp-nightly.jks.b64` |
| `NIGHTLY_STORE_PASSWORD` | the keystore password |
| `NIGHTLY_KEY_ALIAS` | `lyramp-nightly` |
| `NIGHTLY_KEY_PASSWORD` | the key password |

Without these secrets, builds of `main` fail before publishing the nightly. Other builds (branches, pull requests from forks) are signed with a throwaway debug key.

## Making a release

```sh
git tag v0.1.0-beta.1   # a hyphen makes it a pre-release (beta)
git push origin v0.1.0-beta.1
```

The workflow runs the tests, builds `lyrion-android-<version>.apk`, and publishes a GitHub release with generated notes. Testers can follow releases automatically with [Obtainium](https://github.com/ImranR98/Obtainium) by adding the repository URL and enabling pre-releases.
