# Releasing

Releases are built and signed by GitHub Actions when a version tag is pushed.

## One-time setup: signing key

Every release must be signed with the same key, or Android refuses to update the app. Create it once and keep a backup somewhere safe (a password manager is fine).

```sh
keytool -genkeypair -v -keystore lyrion-release.jks -alias lyrion \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 lyrion-release.jks > lyrion-release.jks.b64   # macOS: base64 -i lyrion-release.jks
```

Add these repository secrets (GitHub → Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `lyrion-release.jks.b64` |
| `SIGNING_STORE_PASSWORD` | the keystore password |
| `SIGNING_KEY_ALIAS` | `lyrion` |
| `SIGNING_KEY_PASSWORD` | the key password |

Never commit the `.jks` file (it is in `.gitignore`).

## Making a release

```sh
git tag v0.1.0-beta.1   # a hyphen makes it a pre-release (beta)
git push origin v0.1.0-beta.1
```

The workflow runs the tests, builds `lyrion-android-<version>.apk`, and publishes a GitHub release with generated notes. Testers can follow releases automatically with [Obtainium](https://github.com/ImranR98/Obtainium) by adding the repository URL and enabling pre-releases.
