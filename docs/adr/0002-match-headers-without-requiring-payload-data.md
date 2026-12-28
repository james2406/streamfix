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

An otherwise matching sequence can qualify even when the next start code immediately follows an SPS, PPS or SEI header. This reverses the [v1.0 decision to skip empty parameter sets](../../REVIEW.md#spec). The exact AUD requirement still applies.

## Catch-up playback

Catch-up is a core requirement. Live and catch-up playback use the same keyframe repair. Once the filter has 564 bytes, it checks for sync bytes at offsets 0, 188 and 376.

| Behaviour | Decision | Why |
| --- | --- | --- |
| Forward HTTP byte ranges | Keep | TiviMate used ranges when seeking and resuming playback. |
| Use `Content-Range` to repair a response too short for the normal sync check | Remove | The fallback repaired a generated test case but was never needed in the Fire TV test. Pass these short responses through unchanged. |
| Search past the first byte for a packet boundary | Remove | Every response in the Fire TV test started on a packet boundary. If the sync check fails, the whole response passes through unchanged. |

The [HTTP tests](../../tests/http_test.py) verify that aligned seeks still receive repairs and that short and unaligned ranges pass through unchanged. The same rules apply to live streams. A [desktop comparison](../research/repair-policies.md#catch-up-test-results) isolated the effect of each check.

The [Fire TV test](../research/repair-policies.md#fire-tv-observations-on-2026-12-28) confirmed that TiviMate requested byte ranges during catch-up. All 28 range responses started on packet boundaries. None used the short-range fallback.
