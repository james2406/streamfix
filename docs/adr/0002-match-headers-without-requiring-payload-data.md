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
| Require the first IDR header | Keep | It identifies the keyframe that follows the parameter sets. The filter can make this decision without reading the picture data. |
| Check the length or contents of SPS, PPS or SEI payloads | Omit | The headers identify the sequence. We found no evidence that inspecting the payloads prevents a playback failure or protects a packet boundary. |
| Validate H.264 reference flags separately | Omit | The flags do not locate the misplaced AUD. We found no evidence that rejecting a match on this basis prevents an incorrect repair. |

The NAL headers establish the order, and the start codes locate the bytes to move. The filter leaves the SPS, PPS and optional SEI intact, so it has no need to distinguish their payload data from padding or check trailing bits. The next start code can immediately follow any of those headers. This reverses the [v1.0 decision to skip empty parameter sets](../../REVIEW.md#spec). The exact AUD requirement still applies.

## Desktop verification for [#7](https://github.com/james2406/streamfix/issues/7)

On 2026-12-28, `./test.sh` passed the [packet suite](../../tests/PacketTest.java) and all 10 [HTTP tests](../../tests/http_test.py). Both layouts produced the expected bytes and one repair per affected keyframe. A second pass made zero repairs. The filter repaired packets when the first IDR header occupied the final byte of the TS packet or declared PES payload. Moving the header one byte beyond either limit left the input unchanged.

The relay restored both generated live streams byte for byte, including the stream with picture timing SEI and two slices per picture. These desktop tests verify the output bytes. Decoder recovery requires a separate playback test.

## Catch-up playback

Catch-up is a core requirement. Live and catch-up playback use the same keyframe repair. Once the filter has 564 bytes, it checks for sync bytes at offsets 0, 188 and 376.

| Behaviour | Decision | Why |
| --- | --- | --- |
| Forward HTTP byte ranges | Keep | TiviMate used ranges when seeking and resuming playback. |
| Use `Content-Range` to repair a response too short for the normal sync check | Remove | The fallback repaired a generated test case but was never needed in the Fire TV test. Pass these short responses through unchanged. |
| Search past the first byte for a packet boundary | Remove | Every response in the Fire TV test started on a packet boundary. If the sync check fails, the whole response passes through unchanged. |

The [HTTP tests](../../tests/http_test.py) verify that aligned seeks still receive repairs and that short and unaligned ranges pass through unchanged. The same rules apply to live streams. A [desktop comparison](../research/repair-policies.md#catch-up-test-results) isolated the effect of each check.

The [Fire TV test](../research/repair-policies.md#fire-tv-observations-on-2026-12-28) confirmed that TiviMate requested byte ranges during catch-up. All 28 range responses started on packet boundaries. None used the short-range fallback.
