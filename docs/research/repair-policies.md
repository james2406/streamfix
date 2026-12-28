# Evidence for a media repair

StreamFix adopted [a scope and evidence rule for video repair](../adr/0001-limit-video-repair-to-misplaced-auds.md). The [untrunc example](https://github.com/anthwlock/untrunc/pull/286) illustrates all three evidence requirements. None of the guides reviewed requires all three for every change.

The strongest distinction is between a **reproducible failure** and a **saved recording**. A generated clip can demonstrate a real freeze on the affected device. A deliberately malformed packet can demonstrate a parsing error. Each test supports a different claim.

## Written guidance and tests

- **MediaMTX** requires [steps to reproduce a relay bug](https://github.com/bluenviron/mediamtx/blob/main/.github/ISSUE_TEMPLATE/bug.yml). A packet capture is recommended for problems involving external devices or software and remains optional. In [one H.264 regression](https://github.com/bluenviron/mediamtx/issues/5207#issuecomment-3592457886), a sample let the maintainer reproduce the failure. Without a sample from a second report, they kept the two cases separate.
- **Mutagen** [says every bug fix includes a regression test](https://github.com/quodlibet/mutagen/blob/main/docs/index.rst#L70-L72). Its [mid3iconv tests](https://github.com/quodlibet/mutagen/blob/main/tests/test_tools_mid3iconv.py#L10-L62) write deliberately ambiguous bytes into an MP3 tag, run the converter and check the saved text for each chosen encoding.
- **TSDuck** [asks contributors to test before submitting and recommends suite updates for new features](https://tsduck.io/docs/tsduck-contrib.html#_testing_your_code). Its [tsfixcc test](https://github.com/tsduck/tsduck-test/blob/master/tests/test-041.sh) checks binary output and logs with repair off and on. The [manual](https://github.com/tsduck/tsduck/blob/master/doc/user/commands/tsfixcc.adoc) warns that correcting continuity counters can hide packet loss without recovering missing video.

## Individual cases

- **untrunc** merged [a Sony recording fix](https://github.com/anthwlock/untrunc/pull/286). The contributor traced repeated corrupt frames to a frame-rate calculation that misplaced the audio boundary by 96 bytes per group of pictures. On the same recording, the recurring errors disappeared and audio and video durations matched. The truncated ending remained damaged.
- **dovi_tool**’s maintainer [asked for a reproducing clip](https://github.com/quietvoid/dovi_tool/discussions/262). It initially looked fine, then showed artifacts on a Fire TV Stick 4K Max. The maintainer attributed them to hardware decoding. The clip alone did not establish a Dolby Vision metadata fault.

## How small tools decide what to support

These projects handle different data, but face the same choice about which inputs deserve special treatment.

- **[json_repair contribution guide](https://github.com/mangiucugna/json_repair/blob/main/CONTRIBUTING.md)** asks for a problem that occurs in production. Contributors open an issue before changing the code and update unit tests with each change. This is the closest written rule to the one proposed for StreamFix.
- **[ftfy’s encoding decisions](https://ftfy.readthedocs.io/en/latest/encodings.html)** give a concrete reason to decline a repair. The author tried support for another text encoding (CP850), found no real examples it helped and saw it change text incorrectly. This records one decision.
- **[file-type](https://github.com/sindresorhus/file-type#readme)** identifies formats by byte patterns and explicitly limits what a match proves. Its [contribution checklist](https://github.com/sindresorhus/file-type/blob/main/.github/pull_request_template.md) asks for a sample, sources for the pattern and a judgement about false matches. A test can prove that a tool recognised a pattern without establishing that the entire file is valid.

## What counts as a captured failure?

A generated clip can reproduce a real device failure. In [Media3 issue #3648](https://github.com/androidx/media/issues/3648), the reporter compared two generated clips on a Fire TV Stick. The control played. The version with extra picture parameter sets failed after about 42 seconds. Software decoding succeeded on both. The [proposed workaround](https://github.com/androidx/media/pull/3655) reports results with and without the change on two devices. The author only claimed a reduction in decoder errors for a separate sample whose freeze they could not reproduce.

That example concerns a related decoder failure. It does not establish that StreamFix fixes that sample. The useful precedent is the test method. Record the observed failure and keep a way to repeat it. A generated clip can serve that purpose without storing provider video or credentials, consistent with the [StreamFix privacy requirements](../../SPEC.md).

## Proposed application to StreamFix

The review includes v1.0 repair behaviour and the [original application requirements](https://github.com/james2406/streamfix/blob/v1.0/SPEC.md). For each relay feature, setup option and diagnostic, identify which playback or operational need it serves, what evidence shows its usefulness and what would break if it were removed.

| Claim | Evidence that would support it |
| --- | --- |
| A repair prevents a playback freeze | Play the same input on the affected device with the repair off and on. Isolate the byte change and compare playback past the failure point. |
| A known repair misses a layout | Show an observed example the filter skips. Reproduce it in a test and compare the entire repaired output with a known good reference. |
| The filter violates an existing guarantee | Write a failing [packet test](../../tests/PacketTest.java) for the [specified behaviour](../../SPEC.md). For example, put the first IDR header just outside the packet or declared PES payload and check that every byte passes through unchanged. |
| A new exclusion prevents an incorrect repair | Show how the current repair causes harm or breaks an existing guarantee. An invalid H.264 reference flag alone establishes neither. |

[PR #1](https://github.com/james2406/streamfix/pull/1) reports hardware stalls before the repair and completed runs afterwards. [PR #4](https://github.com/james2406/streamfix/pull/4) shows that the filter restored the reference bytes with an intervening SEI. Its author explicitly left installed-service playback and MediaTek decoder testing open for that build. The [repair counter](../../README.md#set-up-on-the-tv) tells us how often the filter changed the stream. It cannot tell us whether the picture resumed.

The table suggests ways to test individual claims. Restoring the expected bytes alone cannot establish that an extension resolves a playback failure.

## Catch-up test results

On 2026-12-28, before the range handling changes, a temporary desktop test served both [generated streams](../../tests/http_test.py) through the catch-up URL. For each request, the test compared the relay output with the same bytes from the clean reference. It repeated the requests with one part of the [filter](../../src/tv/streamfix/Transport.java) disabled at a time. Both layouts gave the same results.

| Response | Original filter | Without short-range fallback | Without alignment search |
| --- | --- | --- | --- |
| Full recording | Repaired | Repaired | Repaired |
| Four packets starting at the affected packet | Repaired | Repaired | Repaired |
| From byte 57 to the end | Repaired | Repaired | Missed |
| 11 bytes followed by one complete affected packet | Repaired | Missed | Repaired |

“Missed” means the relay returned the original bytes with the misplaced AUD. The tests did not measure which ranges TiviMate requests or whether a missed repair causes a freeze on Fire TV.

### Desktop verification after simplifying detection

For [#8](https://github.com/james2406/streamfix/issues/8), `./test.sh` passed the packet suite and all 11 desktop HTTP tests. The packet tests verified the 563 and 564 byte boundary, each missing sync byte, a leading fragment and a trailing partial packet. Skipped responses recorded zero repairs.

The synthetic provider returned HTTP 206 with the expected `Content-Range` and `Content-Length` for all three seeks. From byte 188 the relay matched the clean reference. From byte 57 it preserved the entire original response. It also preserved a 199-byte range containing 11 leading bytes and one complete affected packet.

TiviMate [used byte ranges](#fire-tv-observations-on-2026-12-28) to seek and resume, so the relay still forwards them. The filter uses only the response bytes to decide whether to attempt repair.

### Checking the counters before the device test

We added temporary counters to a copy of the experimental 1.0.1 relay (local commit `3df378e`). The counters distinguish three events.

1. The player requests a byte range.
2. The response starts partway through a packet or ends before the normal sync check can run.
3. The filter actually repairs a keyframe using one of those two ways of finding packets.

The desktop packet suite and all ten HTTP tests passed. A separate check against the generated streams counted three repairs after the seek to byte 57 and one repair in the short response. The counters also detected the test provider's compressed login response, the form login request and the HEAD request.

### Fire TV observations on 2026-12-28

We ran TiviMate 6.0.0 on a Fire TV (AFTKRT) with the existing playlist and provider. A temporary copy of the 1.0.1 relay ran on the stick in place of the installed service. Its counters recorded totals without saving request paths, credentials or video.

The first run covered three recordings on different channels. We started playback, sought forwards and backwards, skipped repeatedly and paused and resumed. The player repeatedly buffered and retried. The first run includes these retries. We did not establish the cause.

After TiviMate relaunched, the installed service played two of those recordings at 25 and 50 fps. We repeated the test with the temporary relay and confirmed advancing frames on both recordings. Seeking outside the buffer triggered a new range request. After going to Home at 3:08 and reopening the recording, playback resumed near 3:00 and advanced.

| Catch-up measurement | Initial run with stalls | Repeat with advancing frames |
| --- | ---: | ---: |
| GET requests | 61 | 25 |
| Requests with a Range header | 20 | 8 |
| HTTP 206 responses with a nonzero, packet-aligned start | 20 | 8 |
| HTTP 200 responses | 41 | 17 |
| Responses that needed a search past the first byte for alignment | 0 | 0 |
| Responses that used the short-range fallback | 0 | 0 |
| Keyframe repairs with IDR directly after AUD | 44 | 44 |
| Keyframe repairs with one intervening SEI | 481 | 180 |

TiviMate used HTTP ranges for catch-up. Every response began at a packet boundary. Neither special case occurred with this provider in either run. We did not disable either check on the Fire TV. These observations cannot establish that removing a check is safe for other recordings or providers.

The relay also saw four GET responses outside catch-up, including the return to live TV. All four started on packet boundaries. This was limited coverage of live playback.

No HEAD, POST or login request reached the relay during either run. Login compression remains untested. The test used the existing playlist and did not force a new login.

### Fire TV verification after removing both range checks

On 2026-12-28 we compiled the working copies of `Transport`, `Relay`, `Request` and `XtreamLogin` unchanged. We ran them in a temporary process on the same Fire TV. The installed 1.0.1 APK stayed in place. Only the test harness needed Android-compatible replacements for two Java library methods.

The packet tests and all 11 HTTP tests passed on the stick. The generated inputs verified that an aligned seek received the repair and that short and unaligned responses passed through byte for byte.

With the existing provider, TiviMate played live TV at 50 fps and catch-up at 25 and 50 fps. On both recordings we skipped forwards repeatedly, sought backwards, went to Home and reopened the recording. Both resumed near the previous position and continued playing. The relay counted 31 requests, 248 keyframe repairs and zero request errors across the real playback session.

The decoder reported one dropped frame after the 50 fps recording resumed. We observed no sustained stalls in the playback samples. The checks lasted about a minute per recording, including navigation. We did not monitor every frame or test long-term stability.

## Xtream login and playlist refresh on Fire TV

On 2026-12-28 we selected **Update playlist** for the existing StreamFix playlist in TiviMate 6.0.0. The update indicator cleared and the last update time changed to 00:46 on the Fire TV clock. A temporary copy of the relay counted requests and responses by category. It retained no credentials, request paths or video.

| Action | Observed requests | Result |
| --- | --- | --- |
| Xtream login during refresh | 1 GET | HTTP 200. The provider confirmed authentication. StreamFix rewrote the server information and delivered the uncompressed response. |
| Playlist data and guide | 6 API GETs and 1 guide GET | All returned HTTP 200. No login, API or guide request needed a redirect. |
| Live playback | 2 GETs | Both followed HTTP 302 redirects to another server and returned HTTP 200. |
| Catch-up playback | 3 GETs | All followed HTTP 302 redirects to another server. Two returned HTTP 200 and one returned HTTP 206. |

Both playback samples advanced at 50 fps. The relay counted 13 requests, 113 keyframe repairs and zero request errors. The test establishes that this provider uses redirects for playback even though the playlist refresh used none.

We saw no HEAD request, form POST or gzip login response. The relay [requests uncompressed responses](../../src/tv/streamfix/Request.java) from the provider. The result covers one provider and an existing playlist.

## Initial Xtream playlist setup on Fire TV

On 2026-12-28 we used the Xtream Codes setup wizard in TiviMate 6.0.0 on the same Fire TV. A temporary desktop copy of StreamFix accepted only GET requests and had gzip login decompression disabled. We connected the wizard to that relay over an ADB reverse port using dummy credentials. A local test provider returned an uncompressed login response and offered one TV channel.

The wizard reported **Playlist loaded** and **Channels: 1**. The relay counted seven GET requests. One authenticated the test account. The other six fetched the categories and listings for live TV, movies and series. No HEAD or POST request reached the relay. The counts exclude connectivity checks and an initial input error that prevented the wizard from contacting the relay.

We stopped before the final save. This verifies login and playlist loading with GET alone for the tested TiviMate version. It does not cover requests after saving a new playlist. The test provider controlled compression, so this test cannot establish whether a real provider might send a gzip response.
