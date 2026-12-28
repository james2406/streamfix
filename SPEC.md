# StreamFix for Fire TV Stick

Build a small sideloadable companion APK for Fire OS 7 and 8 that runs on the stick alongside unmodified TiviMate. No NAS, root, transcoding, or patching the player. Preserve hardware decoding.

- D-pad setup for an Xtream Codes server origin. Keep username and password in TiviMate. Never persist or log request paths, credentials, or video. Give the user a local server address, a start/stop control and visible evidence that repairs are happening.
- Foreground service bound only to 127.0.0.1:8787. Support normal Xtream login, API and guide, live and catch-up over MPEG-TS, including upstream redirects and byte range requests. Pass other data through. Do not promise repair of HLS, direct links or encrypted streams.
- Repair a misplaced AUD only at the start of an error-free, unscrambled video PES payload. Require SPS, PPS, AUD (`09 10`), optionally one SEI, then the first IDR header. Everything through that header must fit in one complete 188-byte MPEG-TS packet and within any declared PES length. [NAL headers identify the order](docs/adr/0002-match-headers-without-requiring-payload-data.md), so the next start code may immediately follow an SPS, PPS or SEI header.
- Move the AUD with its original three- or four-byte start code ahead of the parameter sets once per keyframe, regardless of the number of IDR slices. Preserve all other bytes, packet sizes, video, audio and timestamps. Stream incrementally with bounded memory.
- Verify with packet tests, HTTP integration tests and a synthetic Xtream server through the installed APK on a Fire TV Stick. Leave the existing playlist untouched. Supply a signed APK, source, build and setup instructions and explain validation limits.
