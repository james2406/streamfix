# StreamFix for Fire TV Stick

Build a small sideloadable companion APK for Fire OS 7 and 8 that runs on the stick alongside unmodified TiviMate. No NAS, root, transcoding, or patching the player. Preserve hardware decoding.

- D-pad setup for an Xtream Codes server origin. Keep username and password in TiviMate. Never persist or log request paths, credentials, or video. Give the user a local server address, a start/stop control and visible evidence that repairs are happening.
- Run a foreground service on 127.0.0.1:8787. Support GET and allow HEAD only on original `/live/` and `/timeshift/` paths. Preserve the method through up to five validated redirects, including cross-server redirects. Return the final status and permitted headers for HEAD without a body or GET fallback. Reject malformed requests locally with 400 and disallowed known methods with an empty 405 and route-specific Allow.
- Request identity encoding. For successful Xtream logins accept complete identity or gzip documents up to 1 MiB decoded. Reject HTTP 206, decoding errors, unsupported encodings and excess data with an empty 502. Rewrite recognised server information to loopback, preserving status, authentication and other fields. Pass unfamiliar documents through decoded. Return uncompressed bytes with the correct length.
- Bypass repair for login, API actions, guide data and provider errors. For every other successful GET, identify MPEG-TS by its bytes. Preserve single ranges, status, Content-Range and Content-Length. Accumulate 564 bytes across reads and search offsets 0 through 187 for the first three sync bytes 188 bytes apart. Preserve leading and trailing fragments. Pass shorter or unsynchronised responses through unchanged. Never expand ranges or infer packet alignment from headers. A split packet may differ from uninterrupted playback.
- Repair a misplaced AUD only at the start of an error-free, unscrambled video PES payload. Require SPS, PPS, AUD (`09 10`), optionally one SEI, then the first IDR header. Everything through that header must fit in one complete 188-byte MPEG-TS packet and within any declared PES length. The IDR payload may continue elsewhere.
- Reject forbidden bits and contradictory reference flags. Require nonzero references for SPS, PPS and IDR and zero for AUD and SEI. Require at least 5, 3 and 3 bytes after the SPS, PPS and optional SEI headers respectively. Exclude trailing zero padding from these lengths and count internal zeros and stop bytes. [These checks](docs/adr/0002-match-headers-without-requiring-payload-data.md) establish plausibility without decoding.
- Move the AUD with its original three- or four-byte start code ahead of the parameter sets once per keyframe, regardless of the number of IDR slices. Preserve all other bytes, packet sizes, video, audio and timestamps. Stream incrementally with bounded memory.
- Verify with packet tests, HTTP integration tests and a synthetic Xtream server through the installed APK on a Fire TV Stick. Leave the existing playlist untouched. Supply a signed APK, source, build and setup instructions and explain validation limits.

## Application features

| Feature | Decision | Why |
| --- | --- | --- |
| Resume after reboot | Keep, off by default | The local playlist needs the relay to be running. Users can opt in to automatic startup. Selecting Stop prevents startup until they select Start again. |
| Requests, Keyframes repaired and Request errors | Keep all three | The counters show whether the relay accepted requests, whether it moved a misplaced AUD and whether it encountered request errors. They reset when the relay restarts. They cannot confirm playback on the TV. |
| Fire OS 7 support | Keep Android 9 (API 28) as the minimum | Older sticks can use the same APK as Fire OS 8 devices. On Android 9 the relay waits for the old listener to release the port before restarting. |

The [verification notes](README.md#test) distinguish Android 9 emulator checks from physical Fire OS 7 testing and a real reboot.

## Upgrade

Sign StreamFix 1.0.1 (`tv.streamfix`, version code 3) with the original release key. The code must exceed both public 1.0 (code 1) and experimental 1.0.1 (code 2). Verify each upgrade independently, preserving the provider origin, reboot preference and existing TiviMate playlist.
