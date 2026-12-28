# StreamFix for Fire TV Stick

Build a small sideloadable companion APK for Fire OS 7 and 8 that runs on the stick alongside unmodified TiviMate. No NAS, root, transcoding, or patching the player. Preserve hardware decoding.

- D-pad setup for an Xtream Codes server origin. Keep username and password in TiviMate. Never persist or log request paths, credentials, or video. Give the user a local server address, a start/stop control and visible evidence that repairs are happening.
- Foreground service bound only to 127.0.0.1:8787. Accept GET requests only. Require a complete, uncompressed Xtream login response of at most 1 MiB. Return an empty HTTP 502 for compressed, partial (HTTP 206) or oversized successful login responses. Rewrite server metadata to loopback in other successful login bodies and preserve the upstream status, authentication and unrelated fields. Support API and guide requests, live and catch-up over MPEG-TS, upstream redirects and byte ranges. Pass other data through. Do not promise repair of HLS, direct links or encrypted streams.
- Forward single byte ranges for catch-up seeking and resume. Preserve the upstream status, `Content-Range` and `Content-Length` when supplied. For live and catch-up, require at least 564 bytes and sync byte `0x47` at response offsets 0, 188 and 376 before attempting repair. Otherwise pass the entire response through unchanged. Never infer alignment from `Content-Range` or scan for a later start. Preserve trailing partial packets.
- Repair a misplaced AUD only at the start of an error-free, unscrambled video PES payload. Require SPS, PPS, AUD (`09 10`), optionally one SEI, then the first IDR header. Everything through that header must fit in one complete 188-byte MPEG-TS packet and within any declared PES length. [NAL headers identify the order](docs/adr/0002-match-headers-without-requiring-payload-data.md), so the next start code may immediately follow an SPS, PPS or SEI header.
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
