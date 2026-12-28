# StreamFix implementation review

The initial review compared `16da280` with `afde974` against the agreed [spec](SPEC.md). The following notes include the changes made after review.

## Standards

The repository has no separate coding standards. The reviewer found four maintainability concerns and no hard violations.

1. **Duplicate local-address checks.** Origin validation recognised `localhost:8787`, while redirect validation checked only `127.0.0.1:8787`. Both now call `Relay.isSelf`. A recursive redirect test previously received a relayed 400 response and now gets an immediate 502.
2. **Scattered preference keys.** Boot, the setup screen and the service repeated keys and defaults. The service now owns preference access.
3. **Mixed responsibilities.** The socket listener handled login decompression and metadata rewriting. The initial fix moved both operations to `XtreamLogin`. [ADR 0003](docs/adr/0003-limit-the-relay-to-get-and-uncompressed-login.md) later removed decompression.
4. **Unclear offsets.** The packet parser used the names `next` and `nal` for two different positions. The names `findStartCode` and `matchingNalHeader` now distinguish them.

## Spec

1. **Packet eligibility.** The spec requires the complete header sequence to start the video PES payload. The first implementation could rewrite a sequence beyond a declared PES end or accept empty parameter sets. The filter still honours nonzero PES lengths. [ADR 0002](docs/adr/0002-match-headers-without-requiring-payload-data.md) supersedes the v1.0 decision to skip empty parameter sets. The packet suite now accepts header-only matches and still rejects matches beyond the declared payload.
2. **Short byte ranges.** A range containing a complete packet could pass through unchanged when too short to detect three sync bytes. The initial fix used the Content-Range offset for short responses. [ADR 0002](docs/adr/0002-match-headers-without-requiring-payload-data.md#catch-up-playback) supersedes that decision. The test now verifies unchanged bytes for a range starting 11 bytes before a complete matching packet.
3. **Startup after reboot.** The original Start action enabled this automatically. The screen now offers a separate opt-in control, off by default. A real reboot was outside the device test.

Four standards concerns and three spec findings were addressed. The main risks were inconsistent redirect handling and changing bytes beyond the declared video payload.
