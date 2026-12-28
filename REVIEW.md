# StreamFix implementation review

The initial review compared `16da280` with `afde974` against the agreed [spec](SPEC.md). The following notes include the changes made after review.

## Standards

The repository has no separate coding standards. The reviewer found four maintainability concerns and no hard violations.

1. **Duplicate local-address checks.** Origin validation recognised `localhost:8787`, while redirect validation checked only `127.0.0.1:8787`. Both now call `Relay.isSelf`. A recursive redirect test previously received a relayed 400 response and now gets an immediate 502.
2. **Scattered preference keys.** Boot, the setup screen and the service repeated keys and defaults. The service now owns preference access.
3. **Mixed responsibilities.** The socket listener handled login decompression and metadata rewriting. The initial fix moved both operations to `XtreamLogin`. The #6 simplification later removed decompression. [ADR 0003](docs/adr/0003-limit-the-relay-to-get-and-uncompressed-login.md) restores it for complete successful logins.
4. **Unclear offsets.** The packet parser used the names `next` and `nal` for two different positions. The names `findStartCode` and `matchingNalHeader` now distinguish them.

## Spec

1. **Packet eligibility.** The spec requires the complete header sequence to start the video PES payload. The first implementation could rewrite a sequence beyond a declared PES end or accept empty parameter sets. The filter still honours nonzero PES lengths. The #6 suite accepted header-only matches. [ADR 0002](docs/adr/0002-match-headers-without-requiring-payload-data.md) now requires minimum sizes for parameter sets and SEI while allowing the IDR header at the payload boundary.
2. **Short byte ranges.** A range containing a complete packet could pass through unchanged when too short to detect three sync bytes. The initial fix used the Content-Range offset for short responses. [ADR 0002](docs/adr/0002-match-headers-without-requiring-payload-data.md#catch-up-playback) supersedes that decision. The test now verifies unchanged bytes for a range starting 11 bytes before a complete matching packet.
3. **Startup after reboot.** The original Start action enabled this automatically. The screen now offers a separate opt-in control, off by default. A real reboot was outside the device test.

Four standards concerns and three spec findings were addressed. The main risks were inconsistent redirect handling and changing bytes beyond the declared video payload.

## 1.0.1 review

The review compared `ac057be` with `23894d1` against [#6](https://github.com/james2406/streamfix/issues/6) and its four tickets. Commit `5c2a03d` addresses the code and documentation findings. See the [verification report](docs/research/1.0.1-verification.md) for the repeated device tests.

### Standards

The review identified three requirements and three maintainability concerns.

1. The filter checked TS scrambling but missed scrambling in the PES header. It now skips either kind, with tests for both layouts.
2. Partial login data could pass through without a rewrite. A 206 login now fails with an empty 502. Playback ranges retain their original semantics.
3. [ADR 0001](docs/adr/0001-limit-video-repair-to-misplaced-auds.md) now explains why one SEI leaves the same ordering defect and identifies the missing separate decoder control.
4. The HTTP tests share one assertion for range status, headers and bytes.
5. The packet fixtures share the before-and-after AUD ordering for the two layouts.
6. Named packet test groups separate recognition, scrambling, boundaries and fragmented reads.

### Spec

The review found five issues and no unrelated additions.

1. The Downloader link still serves v1.0 until publication. Setup instructions distinguish the signed build from the published release.
2. A second synthetic server now handles redirected live and catch-up requests.
3. The PES scrambling check addresses the requirement to leave scrambled data unchanged.
4. Only an actual `action=` parameter selects an API action. A login containing `transaction=` or a value containing `action=` still gets metadata rewriting and compression checks.
5. Complete successful login bodies now receive the rewrite even with a non-200 success status. Partial logins fail locally.

Of six standards findings, the most consequential was changing scrambled data. Of five spec findings, the main routing risk was bypassing login handling.

## Retry and compatibility review for [#11](https://github.com/james2406/streamfix/issues/11)

The review compared `39fcaa8` with `cdd3782`. The [verification report](docs/research/issue-11-verification.md) distinguishes the two playback runs from the final installed HTTP tests.

### Standards

Two violations of ADR 0003 were reproduced and fixed. A gzip trailer could hide a short HTTP body, so the reader now checks the underlying stream for completion. An invalid Content-Length could reach method selection, so request parsing now rejects it first. Three maintainability findings led to a shared method list for admission and Allow, a single size limit for both login encodings, and a clearer name and failure convention for the next start-code offset.

### Spec

The four findings included the short HTTP body and malformed request issues above. The relay now decodes each query parameter name separately so that an encoded action still bypasses login rewriting. The desktop contract checks the repair counter directly for guide, API action, provider error and unfamiliar video responses. The TV displays the total separately.

Both reviews identified incomplete gzip login handling as the main risk. All five standards findings and four spec findings were addressed.
