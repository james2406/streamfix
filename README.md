# StreamFix

A small companion for TiviMate on a Fire TV Stick running Fire OS 7 or 8. It repairs misplaced H.264 access unit delimiters in live TV and catch-up. The video still uses the player's hardware decoder. No NAS, root access or media storage permission is needed.

## What changed in 1.1.0

StreamFix now also repairs keyframes with one supplemental enhancement information (SEI) unit between the misplaced delimiter and the first picture slice. The SEI and all slices stay intact. The same repair applies after a catch-up seek.

After an unaligned retry, StreamFix [keeps the leading fragment and resumes repair at the next complete packet](docs/adr/0002-match-headers-without-requiring-payload-data.md#catch-up-playback). Responses shorter than 564 bytes pass through unchanged. The relay also accepts [playback HEAD checks and gzip login responses](docs/adr/0003-limit-the-relay-to-get-and-uncompressed-login.md).

## Install on Fire TV

**[Download StreamFix 1.1.0](https://github.com/james2406/streamfix/releases/download/v1.1.0/StreamFix.apk)** or use the [Downloader code](https://aftv.news/1413222) for the [latest published APK](https://github.com/james2406/streamfix/releases/latest/download/StreamFix.apk).

Open **Downloader** on your Fire TV Stick, enter **1413222** and select **Go**. When the download finishes, select **Install**.

**Updating an existing installation.** Install the signed 1.1.0 APK (version code 4) over 1.0 or a test build with version code 2 or 3. Keep the existing app and its data in place. Reopen StreamFix, check the saved server and **Resume after reboot** setting, then select **Start** if stopped. Keep using your existing local playlist.

## Why the picture can freeze while audio continues

[AndroidX Media3 issue #3648](https://github.com/androidx/media/issues/3648) documents a MediaTek decoder hang on Fire TV when an H.264 sample ends with a parameter set intended for the next picture. [Media3 PR #3655](https://github.com/androidx/media/pull/3655) proposes removing redundant trailing parameter sets before decoding.

StreamFix works earlier in the playback path. For matching MPEG-TS packets, it moves the access unit delimiter (AUD) ahead of the parameter sets (SPS and PPS) so the player groups them with the upcoming keyframe. All encoded pictures and parameter sets are preserved.

## Set up on the TV

Your Xtream provider must support GET. StreamFix asks for uncompressed data and accepts complete plain or gzip login responses up to 1 MiB after decompression. It returns an empty HTTP 502 for partial, oversized, incorrectly compressed or unsupported successful logins. A reply that cannot be parsed or lacks a server information object passes through decoded. In that case the address may still point directly at the provider.

The player can use HEAD to check live and catch-up streams. The relay forwards the provider’s answer without starting a download. Login, API actions and the guide require GET. Unsupported methods such as POST receive HTTP 405. [Tests with TiviMate 6.0.0](docs/adr/0003-limit-the-relay-to-get-and-uncompressed-login.md) covered setup with a test playlist and refresh with one real provider.

1. Open **StreamFix**. Use the remote’s D-pad to enter the original Xtream **server** including the scheme and port, for example `https://provider.example:8443`. Use only the server, without a path, username or password. Select **Start** and check for **Running**. This confirms that the listener started. The provider is contacted only when a client makes a request.
2. In TiviMate, add a separate **Xtream Codes** playlist. Enter **`http://127.0.0.1:8787`** as the server and use the existing username and password there. Give the playlist a distinct name. Keep the original available for rollback. Select **MPEG-TS** for live output and keep the default hardware decoder.
3. Play the affected channel from the new playlist, then try catch-up. Use a single playback session if your provider limits connections. Check that the picture keeps moving after a seek. Reopen StreamFix to check the counters. Opening the app may interrupt playback.
4. To revert, switch to the original playlist and select **Stop** in StreamFix. Stop prevents automatic startup until you select **Start** again, even if **Resume after reboot** stays checked. The server stays saved in app-private preferences. Clear StreamFix app data to forget it.

**Running in the background.** Start enables a foreground service. Select **Resume after reboot** to request automatic startup if the service was running. This option is off by default. If the OS stops the app, or after an APK update or force-stop, reopen it and select Start. **Restart** closes current playback connections. Check the **Running** indicator before using the local playlist.

### Reading the counters

All three reset when the relay restarts.

- **Requests** counts accepted requests, including playlist and guide traffic. Requests rejected locally with HTTP 400 or 405 do not count.
- **Keyframes repaired** counts misplaced delimiters moved. Zero can mean clean video, a different format or playback bypassing StreamFix. A rising count cannot confirm that the decoder recovered.
- **Request errors** counts upstream HTTP errors and failures before a response begins. This counter does not diagnose midstream stalls or decoder errors.

## Troubleshooting after standby

If several channels freeze or repeatedly buffer after the stick wakes, press **Home** on the Fire TV remote. Check that the TV is showing the stick’s HDMI input, then reopen TiviMate and try the same channel. In [one Fire OS 8 test](docs/research/1.1.0-verification.md#playback-after-standby), audio output had also stalled outside TiviMate. Playback recovered after these steps.

If you’re watching catch-up, note your position before leaving. TiviMate chooses where playback resumes. StreamFix forwards the requested range and saves no viewing position. **Resume after reboot** starts the relay only.

## Scope and privacy

- The listener binds to IPv4 loopback on this stick. Other apps on the same stick can use loopback. Only use this setup on a trusted device. A different app could bind the port while StreamFix is stopped. Keep the original provider's HTTPS scheme if available. HTTP provider traffic is unencrypted.
- StreamFix sees account details in transit and forwards requests to the configured server. It saves only the server origin, enabled state and reboot preference. There is no request log, media file, external analytics or remote management API. The provider and TiviMate still handle account data normally.
- StreamFix rewrites the server address in the Xtream login response to `http://127.0.0.1:8787`. API actions and guide data pass through unchanged.
- The relay follows up to five HTTP redirects internally and rejects HTTPS downgrades and redirects back to itself. For playback it forwards single-range requests and the upstream status and range headers. No caching, transcoding, ad filtering or extra upstream playback session.
- Guide data, API actions and provider errors bypass repair. For other successful GETs outside login, StreamFix looks for three MPEG-TS sync bytes 188 bytes apart, starting anywhere in the first 188 bytes. If the first 564 bytes are unavailable or no match is found, the entire response passes through unchanged. Leading and trailing fragments stay intact. A packet split by a seek or retry can differ from uninterrupted playback. StreamFix never expands a range to rebuild that packet.
- The filter repairs video PES payloads that start with `SPS → PPS → AUD (09 10) → IDR` or `SPS → PPS → AUD (09 10) → SEI → IDR`. Everything through the first IDR header must fit in the same TS packet and within any declared PES length. Contradictory headers and impossibly short parameter sets or SEI units are skipped. Only the delimiter moves, to just before the SPS. SEI metadata and all picture slices stay in place. Each matching keyframe counts as one repair. Repair is not guaranteed for split headers, other NAL orders, HLS, direct CDN links, DRM, provider URLs with a path prefix, cookie-based authentication or providers requiring other custom headers. Unrelated freezes can still occur.

## Build and install

Use the same APK for Fire OS 7 and 8. The minimum is [Fire OS 7 (Android 9, API 28)](https://developer.amazon.com/docs/fire-tv/fire-os-7). Fire OS 6 and earlier are unsupported.

Use a JDK with Java 11 compilation support (tested with Android Studio JBR 25), Android SDK platform 36, Build Tools 36.0.0, Bash, awk, openssl and zip. Set `JAVA_HOME` and `ANDROID_HOME` if needed. Defaults match Android Studio on macOS. No Gradle or third-party APK libraries are required.

For an update, check that the original `key.p12` and `pass` are present in `~/.android/streamfix/` or the directory set by `STREAMFIX_KEYS` **before building**. If the key is missing, the build generates a new identity for local use. An APK signed with that key cannot update the published app. Keep the key and password private, backed up and outside the checkout.

```sh
./build.sh
```

### Verify the release APK

Run these checks before installing a release build. Set `V1_APK` to the path of the signed v1.0 APK.

```sh
source env.sh
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/36.0.0"
"$tools/aapt2" dump badging out/StreamFix.apk | head -3
"$tools/apksigner" verify --verbose --print-certs "${V1_APK:?Set V1_APK}"
"$tools/apksigner" verify --verbose --print-certs out/StreamFix.apk
```

Expect `tv.streamfix`, version name `1.1.0`, version code `4` and minimum API `28`. Both signatures must verify with one signer and the same SHA-256 certificate digest.

### Install with ADB

Replace `YOUR_DEVICE` with the authorised ADB serial. After each upgrade, check the installed version name and code in the last command’s output.

```sh
adb -s YOUR_DEVICE install --no-incremental -r out/StreamFix.apk
adb -s YOUR_DEVICE shell am start -n tv.streamfix/.MainActivity
adb -s YOUR_DEVICE shell dumpsys package tv.streamfix
```

## Test

`./test.sh` runs the packet tests and desktop HTTP integration suite. It needs Python 3, FFmpeg with libx264, curl and shasum. It downloads a checksum-pinned JVM JSON library to stand in for Android's bundled org.json. FFmpeg generates two four-second 1080p25 test streams locally. The second includes picture timing SEI and two slices per picture. The tests deliberately misplace three delimiters in each stream and check that the relay restores the original bytes.

On the Android 9 emulator, 1.1.0 passed all 19 HTTP checks. In-place upgrades from public 1.0 (code 1), 1.0.1 (codes 2 and 3) and experimental 1.0.2 (code 3) preserved the saved server and **Resume after reboot** setting.

The [Fire TV retry checks](docs/research/issue-11-verification.md) and [original playback tests](docs/research/1.0.1-verification.md) used 1.0.1 test builds. The compiled code and resources in 1.1.0 match the 1.0.1 build at `de46e12` byte for byte.

For a separate device test, use an unconfigured StreamFix installation. Replace YOUR_DEVICE with the authorised ADB serial. The first command checks the Android API level. Expect `28` on Fire OS 7. The test provider on port 18787 redirects live and catch-up requests to a second server on port 18788. Remove all three mappings after the test.

```sh
adb -s YOUR_DEVICE shell getprop ro.build.version.sdk
adb -s YOUR_DEVICE reverse --no-rebind tcp:18787 tcp:18787
adb -s YOUR_DEVICE reverse --no-rebind tcp:18788 tcp:18788
adb -s YOUR_DEVICE forward --no-rebind tcp:28787 tcp:8787
# Enter http://127.0.0.1:18787 in StreamFix and select Start.
# Select Restart several times. Check for Running after each restart, then press Home.
python3 tests/http_test.py device
python3 tests/http_test.py soak
# Select Stop in StreamFix.
adb -s YOUR_DEVICE forward --remove tcp:28787
adb -s YOUR_DEVICE reverse --remove tcp:18788
adb -s YOUR_DEVICE reverse --remove tcp:18787
```

On the Android Studio emulator, skip all `adb reverse` commands and use `http://10.0.2.2:18787` as the test provider. This reaches the host directly. Keep the `adb forward` mapping for the test client.

Automatic startup after reboot was tested on the Android 9 emulator. A physical Fire OS 7 stick and recovery after a Fire TV reboot remain unverified. The synthetic HTTP client tests leave TiviMate untouched. Testing the decoder requires a separate playback check in TiviMate.
