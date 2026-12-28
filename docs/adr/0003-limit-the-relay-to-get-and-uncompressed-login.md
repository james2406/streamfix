# Limit the relay to GET requests and uncompressed Xtream login responses

TiviMate 6.0.0 loaded a [new test playlist](../research/repair-policies.md#initial-xtream-playlist-setup-on-fire-tv) using GET alone. The [existing playlist refresh and playback test](../research/repair-policies.md#xtream-login-and-playlist-refresh-on-fire-tv) confirmed that the same method worked with the configured provider.

| Behaviour | Decision | Why |
| --- | --- | --- |
| GET login and server metadata rewriting | Keep | TiviMate used GET to authenticate. The rewritten server address routes playback through StreamFix. |
| Form POST | Remove | TiviMate sent credentials by GET during setup and refresh. Neither required reading a form or replaying it across redirects. |
| HEAD | Remove | TiviMate loaded the playlist, fetched the guide and played streams without a separate headers-only request. |
| Gzip login decompression | Remove | The provider honoured the request for uncompressed data during refresh. The synthetic provider also sent an uncompressed login during setup. |
| HTTP redirects | Keep | All five playback requests in the refresh test followed redirects to another server. |

The [HTTP tests](../../tests/http_test.py) check that the relay rejects HEAD and POST locally with HTTP 400 and requests uncompressed responses even when the client accepts gzip. A compressed successful login response cannot be rewritten, so the relay returns HTTP 502 with an empty body.

The setup test stopped before saving the playlist. The refresh and playback observations cover one real provider. Providers that require a different login method or compression fall outside this scope.
