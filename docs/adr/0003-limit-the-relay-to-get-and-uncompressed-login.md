# Support HEAD for playback and keep Xtream login GET-only

TiviMate 6.0.0 loaded a [new test playlist](../research/repair-policies.md#initial-xtream-playlist-setup-on-fire-tv) using GET alone. The [existing playlist refresh and playback test](../research/repair-policies.md#xtream-login-and-playlist-refresh-on-fire-tv) confirmed that the same method worked with the configured provider.

| Behaviour | Decision | Why |
| --- | --- | --- |
| GET login and server metadata rewriting | Keep | TiviMate used GET to authenticate. The rewritten server address routes playback through StreamFix. |
| Form POST | Keep removed | TiviMate used GET during setup and refresh. Reconsider if a supported TiviMate workflow sends form POST requests. |
| HEAD for live and catch-up playback | Restore | A player can check a stream before requesting video. Forwarding the check lets the provider answer without starting a download. |
| HEAD for login, API actions and the guide | Leave unsupported | These routes remain GET-only. The provider's login response length can differ from the length after StreamFix rewrites the address. |
| Gzip login decompression | Restore | A provider that sends gzip despite our request for uncompressed data can prevent playlist setup or refresh. The standard library can decompress the login as we read it. |
| HTTP redirects | Keep | All five playback requests in the refresh test followed redirects to another server. |

## Redirects

Use Android's built-in HTTP client for provider requests. StreamFix checks each redirect before following it, including redirects to another server. Follow at most five redirects for GET and playback HEAD. Reject a sixth redirect, a missing destination, a URL with embedded credentials, a non-HTTP(S) destination, an HTTPS downgrade or a redirect back to the relay.

The [provider trial](../research/repair-policies.md#xtream-login-and-playlist-refresh-on-fire-tv) established the need to follow redirects. We chose five to bound repeated requests. The [HTTP tests](../../tests/http_test.py) cover both sides of that limit for GET and HEAD. Reconsider a third-party HTTP library if compatibility failures recur or the custom HTTP code becomes difficult to maintain.

## Which responses reach the video filter

Use the player's original request and the provider's final status. Pass provider error bodies, guide data (`/xmltv.php`) and API action responses (`/player_api.php` with an `action` parameter) through unchanged. Handle successful logins separately. These responses have a known purpose, so there is no reason to buffer their first 564 bytes to look for video.

For other successful GET responses, let the filter identify MPEG-TS from the bytes. An unfamiliar path or a redirect to a different server can still carry video. This keeps the list of recognised playback paths for HEAD from restricting GET repairs.

## Playback checks

Identify playback from the player's original request. The [tested routes](../../tests/http_test.py) start with `/live/` and `/timeshift/`. A redirect can change the path. Reuse the existing request checks and redirect limits, keeping HEAD on each hop. Return the provider's final status and permitted headers with no body. If the provider rejects HEAD, pass that result back. Do not retry with GET, invent an answer or run the video filter.

## Unsupported methods

Reject malformed requests locally with HTTP 400. For an otherwise valid request using a known method that the route does not allow, return [HTTP 405](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.6) without contacting the provider. Include `Allow: GET, HEAD` for live and catch-up playback and `Allow: GET` for other routes. This tells the client which methods it can use. Send no response body.

## Login responses

Continue requesting uncompressed responses. If a provider sends a complete, successful Xtream login response compressed with gzip, decompress it before rewriting the server address. Apply the same 1 MiB limit to the uncompressed document in both cases. Return the rewritten document uncompressed with its actual length. Preserve the upstream status, authentication result and unrelated fields.

Reject partial login responses (HTTP 206) because they can omit or split the server address. Return an empty HTTP 502 for partial responses, unsupported encodings, gzip decoding errors or documents over the limit. This decompression rule applies only to login. Playback ranges retain their upstream status and range headers.

After these checks, rewrite the server address only when the login document contains a `server_info` object. If StreamFix cannot parse the document or find that object, forward the decoded bytes unchanged. This preserves unfamiliar replies, including provider messages about failed authentication. If TiviMate can read an address that StreamFix missed, playback could bypass the relay. We have no observed example of that bypass.

The setup test stopped before saving the playlist. Both the synthetic provider and the one real provider tested sent uncompressed login responses. Gzip support is a compatibility precaution. The [HTTP tests](../../tests/http_test.py) cover both encodings at the decoded size limit and one byte over.
