# Retry and compatibility checks for [#11](https://github.com/james2406/streamfix/issues/11)

On 28 December 2026 we compared the filter at `39fcaa8` with the revised filter. **Both runs presented frames past 45 seconds.** This recording reproduced the unaligned retry and the loss of later repairs on the baseline. It did not reproduce the earlier freeze.

## Controlled retry

1. Generate five minutes of 1280×720 testsrc2 with libx264 at 25 and 50 fps. Use one-second GOPs, the veryfast preset, 1750k bitrate, 2200k maximum, 3000k buffer and the [HTTP fixture](../../tests/http_test.py) encoder parameters and packet substitution. Use direct IDR at 25 fps and picture timing SEI with two slices at 50 fps. These files were originally muxed with silent 48 kHz stereo AAC, then remuxed with video stream copy and audio removed. Earlier uncut AAC trials stalled separately.
2. Keep the same recording for both runs. Find packet 13 among the packets changed by the substitution. In the clean packet find the end of the six-byte delimiter including its start code. Use that position as the first byte omitted. Encoding can change the absolute offset.
3. Put a temporary server between TiviMate and the desktop relay. Advertise the full length and close the connection at that cut **after** repair. Keep the provider available for exact range requests. Ignore the player's initial tail probe and reopen from zero. Record the actual retry. Compare the returned fragment with the original and the following packets with the clean and misordered references.
4. Sample the most recent presentation timestamp on TiviMate's SurfaceFlinger video surface about every two seconds. Compare with device uptime and the playing state start time. A last frame older than five seconds while playing indicates a stall even if the historical frame rate looks normal.

On the Fire TV Stick AFTKRT, TiviMate 6.0.0 used the MediaTek hardware AVC decoder. Both 25 fps runs started at minute zero. The packet began at 2,988,636 and the player retried at 2,988,673 in both runs. The cut was 37 bytes into the packet. Each filter passed the remaining 151 bytes through unchanged.

| Filter | Later repairs in complete retry | Last sampled frame relative to playing start |
| --- | ---: | ---: |
| `39fcaa8` | 0 | 46.44 s |
| Revised | 286 | 50.56 s |

Separate complete byte comparisons also passed at 50 fps, with a cut at 3,003,713. The old filter passed through both suffixes unchanged. The new filter restored every later affected packet in each. The join can still differ from an uninterrupted repair.

The earlier 25 fps experiment described in [#11](https://github.com/james2406/streamfix/issues/11) froze around 19 seconds in three matched runs with a different generated file. That cut was at 2,993,937. Earlier interruptions **before** the on-stick filter produced packet-aligned retries. We did not repeat those upstream cuts. Neither the controlled cut nor repair totals establish how often normal playback stalls.

## Installed service

The signed APK remained 1.0.1 (3), minimum API 28. Its SHA-256 on disk and on the AFTKRT matched `b59223fc88832a3ec842729ccff8703d686bba0dedf2e3d885a0fccb434a063f`. The packet suite passed. The desktop relay and both installed services passed the 19 [HTTP checks](../../tests/http_test.py). A separate desktop HTTPS origin redirected GET and HEAD to an HTTP listener. Both returned 502 and the listener received neither request.

- The Android 9 arm64 emulator retained the synthetic origin and enabled boot preference over an in-place update. Start and three restarts produced a foreground listener. After Stop and reboot it stayed down. After Start and reboot it came back. Physical Fire OS 7 and a physical stick reboot remain untested.
- On Fire OS 8 the HTTP checks produced 46 accepted requests, 14 repairs and 14 request errors, including deliberate failures. Restart reset all three to zero.

## Playback build and cleanup

We ran the TiviMate sessions on the candidate at `cdd3782`. Review then tightened HTTP completion checks for gzip, decoded API parameter names and rejected malformed Content-Length values. The only video filter change after playback was a helper rename and comment. We repeated the desktop, installed HTTP, counter reset and emulator reboot checks on the final build above.

- TiviMate loaded and refreshed a separate synthetic playlist and requested its XMLTV guide. A temporary loopback endpoint routed the controlled cuts through the desktop relay and the following playback checks through the installed service. Live previews presented new frames on both channels. On both recordings repeated forward skips reached minute two and rewind returned to minute one. After Home and reopening the player, Play resumed at about 69 and 67 seconds respectively. Subsequent samples showed advancing timestamps near 25 and 50 fps. There were presentation gaps during navigation. The later service totals included one request error that we could not attribute to a particular action.
- We removed the test playlist and ADB mappings, verified the original server and reboot preference after reopening StreamFix and left the foreground service running. The existing playlists were unchanged.
