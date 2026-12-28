# Which checks a keyframe repair needs

A [keyframe repair](../../GLOSSARY.md) moves the misplaced AUD ahead of the SPS and PPS. The [original playback tests](https://github.com/james2406/streamfix/pull/1) showed that changing the order restored playback. Under [ADR 0001](0001-limit-video-repair-to-misplaced-auds.md), each check needs a reason tied to that repair.

## Repair decisions

| Behaviour | Decision | Why |
| --- | --- | --- |
| Preserve every byte except for moving the AUD | Keep | Changing the order is sufficient. The encoded pictures, audio, timestamps and packet sizes must stay intact. |
| Identify MPEG-TS packets | Keep | The filter needs to locate complete 188-byte packets before it can read their headers. |
| Respect the packet boundary and the declared video payload length | Keep | Bytes beyond either boundary could make an incomplete sequence appear to match. |
| Require the sequence at the start of a video PES payload | Keep | Similar bytes in audio, metadata or the middle of a picture must pass through unchanged. |
| Require the exact AUD bytes `09 10` | Keep | These bytes identify the delimiter seen in the affected streams. Accepting other values would extend the repair to unverified cases. |
| Require the IDR header | Keep | Its last byte can coincide with the packet or declared PES boundary. The slice data may continue elsewhere. |
| Check NAL headers and minimum sizes | Restore | Header-only matches can lack the required settings. Reject contradictions visible without decoding. |

For SPS, PPS and IDR require a nonzero reference field. Require zero for AUD and SEI. Reject the forbidden bit on every unit. Count at least five bytes after the SPS header, three after the PPS header and three after an optional SEI header. Count internal zeros and the stop byte. Ignore trailing zero padding when measuring and preserve it in the output.

The [packet tests](../../tests/PacketTest.java) vary the reference field and forbidden bit independently for each unit.

## Desktop verification for [#7](https://github.com/james2406/streamfix/issues/7)

On 2026-12-28, `./test.sh` passed the [packet suite](../../tests/PacketTest.java) and all 11 [HTTP tests](../../tests/http_test.py). Both layouts produced the expected bytes and one repair per affected keyframe. A second pass made zero repairs. The filter repaired packets when the first IDR header occupied the final byte of the TS packet or declared PES payload. Moving the header one byte beyond either limit left the input unchanged.

The relay restored both generated live streams byte for byte, including the stream with picture timing SEI and two slices per picture. These desktop tests verify the output bytes. Decoder recovery requires a separate playback test.

## Catch-up playback

Catch-up is a core requirement. Live and catch-up playback use the same streaming filter. Wait for 564 bytes across as many network reads as needed. If the response ends sooner, forward it unchanged, even if it contains a complete affected packet. Otherwise search the first 188 possible starting positions for three sync bytes 188 bytes apart. Preserve the leading fragment, repair eligible complete packets and leave any partial tail intact. If the search fails, pass the response through unchanged.

| Behaviour | Decision | Why |
| --- | --- | --- |
| Forward HTTP byte ranges | Keep | TiviMate used ranges when seeking and resuming playback. |
| Use `Content-Range` to repair a response too short for the normal sync check | Keep removed | The fallback restored reference bytes but assumed packet alignment at byte zero of the recording. The short-response trials in [#11](https://github.com/james2406/streamfix/issues/11) found no playback improvement. We accept missed repairs on short responses to keep one way of identifying packets. |
| Search past the first byte for a packet boundary | Restore | TiviMate retried partway through a packet in a controlled interruption test. Skipping repair for the rest of the response caused a reproducible freeze. |
| Expand HTTP ranges to reconstruct partial packets | Omit | Resuming repair at the next complete packet prevented the observed freeze. Reconstructing the join would also require interpreting and rewriting range responses. |

### Evidence and implementation status

The [HTTP tests](../../tests/http_test.py) compare a redirected retry with the original fragment and the repaired suffix. The [device comparison](../research/issue-11-verification.md) measures frame presentation separately from the byte comparison. A [desktop comparison](../research/repair-policies.md#catch-up-test-results) isolated the effect of each earlier check.

The [Fire TV test](../research/repair-policies.md#fire-tv-observations-on-2026-12-28) confirmed that TiviMate requested byte ranges during catch-up. All 28 range responses started on packet boundaries. None used the short-range fallback.
