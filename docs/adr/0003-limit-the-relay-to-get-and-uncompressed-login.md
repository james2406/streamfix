# Limit the relay to GET requests and uncompressed Xtream login responses

TiviMate 6.0.0 loaded a [new test playlist](../research/repair-policies.md#initial-xtream-playlist-setup-on-fire-tv) using GET alone. The [existing playlist refresh and playback test](../research/repair-policies.md#xtream-login-and-playlist-refresh-on-fire-tv) confirmed that the same method worked with the configured provider.

| Behaviour | Decision | Why |
| --- | --- | --- |
| GET login and server metadata rewriting | Keep | TiviMate used GET to authenticate. The rewritten server address routes playback through StreamFix. |
| Form POST | Remove | TiviMate sent credentials by GET during setup and refresh. Neither required reading a form or replaying it across redirects. |
| HEAD | Remove | TiviMate loaded the playlist, fetched the guide and played streams without a separate headers-only request. |
| Gzip login decompression | Remove | The provider honoured the request for uncompressed data during refresh. The synthetic provider also sent an uncompressed login during setup. |
| HTTP redirects | Keep | All five playback requests in the refresh test followed redirects to another server. |

The [HTTP tests](../../tests/http_test.py) check that the relay rejects HEAD and POST locally with HTTP 400 and requests uncompressed responses even when the client accepts gzip.

The relay needs the full login document to rewrite the server address. A partial response (HTTP 206) can omit or split that address. The relay returns an empty HTTP 502 for partial or compressed successful logins and limits login buffering to 1 MiB. Larger successful logins also receive an empty HTTP 502. Other successful login bodies keep their status, authentication and unrelated fields. Playback ranges still pass through with their upstream status and range headers.

The setup test stopped before saving the playlist. The refresh and playback observations cover one real provider. Providers that require a different login method or compression fall outside this scope.
