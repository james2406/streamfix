# Limit the relay to GET requests and uncompressed Xtream login responses

TiviMate 6.0.0 loaded a [new test playlist](../research/repair-policies.md#initial-xtream-playlist-setup-on-fire-tv) using GET alone. The [existing playlist refresh and playback test](../research/repair-policies.md#xtream-login-and-playlist-refresh-on-fire-tv) confirmed that the same method worked with the configured provider.

| Behaviour | Decision | Why |
| --- | --- | --- |
| GET login and server metadata rewriting | Keep | TiviMate used GET to authenticate. The rewritten server address routes playback through StreamFix. |
| Form POST and HEAD | Remove | Setup, refresh, guide requests and playback all worked with GET. |
| Gzip login decompression | Remove | The provider honoured the request for uncompressed data. If a provider sends a compressed login anyway, the relay returns HTTP 502 because it cannot rewrite the server address. |
| HTTP redirects | Keep | All five playback requests in the refresh test followed redirects to another server. |

These observations cover one provider. A provider that requires a different login method or compression falls outside this scope.
