# Drex V2ray VPN

Standalone Android VPN client built with Kotlin and Jetpack Compose. It has no login, backend, or remote server-list API. Server profiles are bundled by the developer in `app/src/main/java/com/drex/v2rayvpn/ServerList.kt`; the app has no add, paste, or import screen.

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

## Configure bundled servers

Edit `ServerList.kt` before building. Replace the sample values with connection details for servers you control, and remove `placeholder = true` from each completed profile. Do not commit credentials for servers that should remain private.

## Release signing

Configure these repository Actions secrets for a production-signed release:

- `ANDROID_KEYSTORE_BASE64` — base64-encoded existing keystore
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The release workflow fails rather than publishing an unsigned APK when these secrets are missing. Keep the keystore and passwords out of the repository and issue tracker.
