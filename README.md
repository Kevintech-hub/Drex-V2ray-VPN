# Drex V2ray VPN

Standalone Android VPN client built with Kotlin and Jetpack Compose. It has no login or account system. On each app launch, it checks a public HTTPS JSON catalog in this repository and caches the last valid catalog for offline use. The UI has no add, paste, or import screen: users choose from developer-published server entries.

The client uses the AndroidLibXrayLite Xray core with Android's `VpnService` for VLESS, VMess, Trojan, Shadowsocks, and Xray's Hysteria 2 outbound. Hysteria 2 is provided by Xray here, not by the standalone Hysteria Go client.

## Build

The GitHub Actions workflow downloads the pinned AndroidLibXrayLite AAR, runs the unit tests, and builds a debug APK. Build artifacts are available from the workflow run. A release tag (`v*`) builds and publishes a release APK, but requires the signing secrets below.

To build locally, install JDK 17 and Android SDK 35, then download the pinned library and run:

```sh
mkdir -p app/libs
curl -fL https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.22/libv2ray.aar -o app/libs/libv2ray.aar
echo "6dd2e2a0d7a07713790b96109020667594db920153c5a0e924a7dbfa166330e0  app/libs/libv2ray.aar" | sha256sum --check
./gradlew testDebugUnitTest assembleDebug
```

## Update the server catalog

After users install a build that includes remote-catalog support, edit [`config/servers.json`](config/servers.json) in the repository to add, remove, or rename server rows. Increment `version` each time, commit the file to `main`, and the app will fetch it the next time users open the app with internet access. It validates and caches the catalog; if offline or the file is invalid it keeps using the last valid catalog. `protocol` selects the engine configuration (`VMESS`/`VLESS`/`TROJAN`/`SHADOWSOCKS` or `HYSTERIA2`); Hysteria 2 is Xray's UDP-based outbound here. “Free” availability depends on the server operator; this app does not provide or guarantee free servers.

Copy an existing object in `servers`, give it a unique `id`, and set its `name`, `country`, `protocol`, `host`, `port`, and `credential`. Use `protocol: "HYSTERIA2"` for Hysteria 2 / UDP entries; use `"VMESS"` for VMess/V2Ray entries. Optional fields include `method` (Shadowsocks), `network` (`tcp`, `ws`, or `grpc`), `tls`, `serverName`, `transportHost`, `path`, and `flow`.

The already-distributed preview APK does not contain this catalog-fetch feature, so it must first be replaced with a new APK. After that one-time app update, catalog edits arrive without another APK. Catalog updates change server entries and labels only. New app features, protocol support, and fixes to the app itself need a new APK; Android requires user approval to install APK updates. Catalog credentials are public and extractable. Use only server access details you are authorized to publish, and rotate any real credentials that were already shared publicly.

`ServerList.kt` remains a minimal bundled fallback for first launch or when no valid cached/remote catalog is available.

## Release signing

Configure these repository Actions secrets for a production-signed release:

- `ANDROID_KEYSTORE_BASE64` — base64-encoded existing keystore
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The release workflow fails rather than publishing an unsigned APK when these secrets are missing. Keep the keystore and passwords out of the repository and issue tracker.
