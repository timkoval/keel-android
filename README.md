# keel-android

Android companion app for [Keel](https://github.com/timkoval/keel). Phone-first,
with `:keel-core` and `:keel-wire` kept JVM-only so a future Wear OS module can reuse them.

## Modules

- `keel-wire` — pure Kotlin Postcard 1.0 codec, Keel wire v7 framing, auth handshake,
  golden binary vector tests, and a TLS postcard socket client.
- `keel-core` — board ranking/filtering/search, permit placement, and card action eligibility rules.
- `app` — Jetpack Compose phone UI: QR/manual pairing, board, card detail (Facts/Plan/Jobs/Talk/Rest),
  calendar, settings, and in-app APK self-update.

## Build

Requires JDK 17 and the Android SDK (`local.properties` is gitignored):

```bash
printf 'sdk.dir=%s\n' '/path/to/android-sdk' > local.properties
./gradlew :keel-wire:test :keel-core:test :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`
(package `dev.keel.app`, version 0.1.0). Debug builds allow cleartext `tcp://`
for emulator testing; release builds require `tls://`.

## Host setup

On the Keel host, enable `[remote]` in `~/.config/keel/config.toml`:

```toml
[remote]
enabled = true
wire_bind = "127.0.0.1:7432"
host_name = "desk"
pair_wire = "tls://desk.tailnet.ts.net:7432"
pair_ota = "https://desk.tailnet.ts.net:8445"
apk = "/path/to/keel-android/app/build/outputs/apk/debug"
```

Expose the ports through Tailscale Serve (never Funnel):

```bash
sudo tailscale serve --bg --tls-terminated-tcp=7432 tcp://127.0.0.1:7432
sudo tailscale serve --bg --https=8445 http://127.0.0.1:7431
```

Run `keel pair` on the host and scan the QR with the app (or paste the JSON).
The pairing carries `wire`, `ota`, and the remote token. In-app updates verify
SHA-256 before handing the APK to Android's installer via FileProvider.

## Release signing

Create one persistent keystore outside git and reference it from `local.properties`
or environment variables so in-place updates keep working across machines:

```
KEEL_STORE_FILE=/home/you/.config/keel/android-release.jks
KEEL_STORE_PASSWORD=...
KEEL_KEY_ALIAS=keel
KEEL_KEY_PASSWORD=...
```

Then bump `versionCode`/`versionName` in `app/build.gradle.kts` and run
`./gradlew :app:assembleRelease`. Keel's OTA endpoint serves the release APK
(and reads sibling `output-metadata.json`) without a daemon restart.
