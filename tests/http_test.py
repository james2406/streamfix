"""Shared public HTTP contract for the desktop JVM and the installed TV service."""
from contextlib import contextmanager
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import gzip
import json
import re
import hashlib
import time
import subprocess
import sys
import threading
import unittest

EDGE_PORT = 18788
ORIGIN = "http://127.0.0.1:18787"
MODE = sys.argv[1] if len(sys.argv) > 1 else "local"
LOGIN = "/player_api.php?username=demo&password=a%2Bb%26c"


def fixture(with_sei=False):
    # The encoder produces a known-good reference. Invert only the target order.
    params = "aud=1:repeat-headers=1:scenecut=0"
    if with_sei:
        params += ":pic-struct=1:slices=2"
    clean = subprocess.check_output([
        "ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=1920x1080:rate=25",
        "-t", "4", "-c:v", "libx264", "-preset", "veryfast", "-b:v", "7400k",
        "-g", "25", "-x264-params", params, "-an",
        "-f", "mpegts", "pipe:1"])
    bad = bytearray(clean)
    count = 0
    sei = rb"\x00\x00\x00?\x01\x06.+?" if with_sei else b""
    pattern = (rb"(\x00\x00\x00\x01\x09\x10)(\x00\x00\x00\x01\x67.+?\x00\x00\x00\x01\x68.+?)"
               rb"(?=" + sei + rb"\x00\x00\x00?\x01\x65)")
    for i in range(0, len(clean), 188):
        packet = clean[i:i+188]
        changed, n = re.subn(pattern, rb"\2\1", packet, flags=re.S)
        count += n
        bad[i:i+188] = changed
    assert count == 3, count
    return clean, bytes(bad)


CLEAN, BAD = fixture()
SEI_CLEAN, SEI_BAD = fixture(with_sei=True)
LIVE = "/live/demo/test/101.ts"
SEI_LIVE = "/live/demo/test/102.ts"
KEY = next(i for i in range(0, len(BAD), 188) if BAD[i:i+188] != CLEAN[i:i+188])
ARCHIVE = "/timeshift/demo/test/60/2000-01-01:00-00/101.ts"


class Handler(BaseHTTPRequestHandler):
    methods = []

    def parse_request(self):
        if not super().parse_request():
            return False
        self.methods.append(self.command)
        return True

    def log_message(self, *args):
        pass

    def reply(self, body, mime, status=200, **headers):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        for key, value in headers.items():
            self.send_header(key, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)


class Edge(Handler):
    def do_HEAD(self):
        self.reply(BAD, "video/mp2t", **{"Accept-Ranges": "bytes"})

    def do_GET(self):
        if self.path == "/edge/101.ts?token=sample":
            self.reply(BAD, "video/mp2t")
        elif self.path == "/edge/archive.ts" and self.headers.get("Range") == "bytes=0-187":
            self.reply(BAD[:188], "video/mp2t", 206,
                       **{"Content-Range": f"bytes 0-187/{len(BAD)}", "Accept-Ranges": "bytes"})
        elif self.path == "/edge/archive.ts" and self.headers.get("Range") == f"bytes={KEY-11}-{KEY+187}":
            self.reply(BAD[KEY-11:KEY+188], "video/mp2t", 206,
                       **{"Content-Range": f"bytes {KEY-11}-{KEY+187}/{len(BAD)}"})
        elif self.path == "/edge/archive.ts" and self.headers.get("Range") == f"bytes={KEY+37}-{len(BAD)-12}":
            self.reply(BAD[KEY+37:-11], "video/mp2t", 206,
                       **{"Content-Range": f"bytes {KEY+37}-{len(BAD)-12}/{len(BAD)}"})
        elif self.path == "/edge/archive.ts" and self.headers.get("Range") == "bytes=188-":
            start = 188
            self.reply(BAD[start:], "application/octet-stream", 206,
                       **{"Content-Range": f"bytes {start}-{len(BAD)-1}/{len(BAD)}"})
        else:
            self.send_error(404)


class Provider(Handler):
    def do_HEAD(self):
        if self.path == SEI_LIVE:
            self.reply(b"unavailable", "text/plain", 503, **{"Retry-After": "30"})
        else:
            self.do_GET()

    def edge_url(self, path):
        # The emulator reaches the host at 10.0.2.2, ADB reverse uses loopback.
        host = self.headers["Host"].split(":")[0]
        return f"http://{host}:{EDGE_PORT}{path}"

    def do_GET(self):
        if self.path == "/live/demo/test/continuous.ts":
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.end_headers()
            start = time.monotonic()
            sent = 0
            for _ in range(15):
                for i in range(0, len(BAD), 32768):
                    block = BAD[i:i+32768]
                    self.wfile.write(block)
                    sent += len(block)
                    time.sleep(max(0, start + sent * 4 / len(BAD) - time.monotonic()))
        elif self.path in ("/xmltv.php?guide=1", LOGIN + "&action=test", "/video", "/failed"):
            self.reply(BAD, "video/mp2t", 403 if self.path == "/failed" else 200)
        elif self.path == "/xmltv.php":
            self.reply(b"<tv>demo</tv>", "text/xml")
        elif self.path == LOGIN + "&action=get_live_streams":
            self.reply(b'[{"stream_id":101}]', "application/json")
        elif self.path == "/recursive":
            self.reply(b"", "text/plain", 302, Location="http://localhost:8787/xmltv.php")
        elif self.path.startswith(ARCHIVE + "?redirects="):
            remaining = int(self.path.split("=")[1]) - 1
            target = ARCHIVE + f"?redirects={remaining}" if remaining else self.edge_url("/edge/archive.ts")
            self.reply(b"", "text/plain", 302, Location=target)
        elif self.path == LIVE:
            self.reply(b"", "text/plain", 302, Location=self.edge_url("/edge/101.ts?token=sample"))
        elif self.path == SEI_LIVE:
            self.reply(SEI_BAD, "video/mp2t")
        elif self.path == ARCHIVE:
            self.reply(b"", "text/plain", 302, Location=self.edge_url("/edge/archive.ts"))
        elif self.path.startswith(LOGIN):
            if self.headers.get("Accept-Encoding") != "identity":
                self.send_error(406)
                return
            result = {"user_info": {"auth": 1}, "server_info": {
                "url": "cdn.invalid", "port": "8080", "server_protocol": "https",
                "http_port": "8080", "https_port": "443", "timezone": "UTC"}}
            if "&auth=0" in self.path:
                result["user_info"]["auth"] = 0
            data = json.dumps(result).encode()
            if "&unfamiliar=1" in self.path:
                data = b' { "server_info": null, "message": "denied" } '
            if "&invalid=1" in self.path:
                data = b"login unavailable"
            if "&limit=1" in self.path:
                data = data.ljust(1024 * 1024 + int("&over=1" in self.path))
            headers = {}
            if "&compress=1" in self.path:
                data = gzip.compress(data)
                headers["Content-Encoding"] = "gzip"
            if "&broken=1" in self.path:
                data = data[:-3]
            if "&unsupported=1" in self.path:
                headers["Content-Encoding"] = "br"
            if "&truncated=1" in self.path:
                self.send_response(200)
                for key, value in headers.items():
                    self.send_header(key, value)
                self.send_header("Content-Length", str(len(data) + 10))
                self.end_headers()
                self.wfile.write(data)
                return
            if self.headers.get("Range") == "bytes=0-15":
                headers["Content-Range"] = f"bytes 0-15/{len(data)}"
                self.reply(data[:16], "application/json", 206, **headers)
            else:
                status = 203 if "&status=203" in self.path else 200
                self.reply(data, "application/json", status, **headers)
        else:
            self.send_error(404)


def request(path, method="GET", body=None, **headers):
    conn = HTTPConnection("127.0.0.1", 28787 if MODE == "device" else 8787, timeout=10)
    headers.setdefault("Host", "127.0.0.1:8787")
    try:
        conn.request(method, path, body=body, headers=headers)
        response = conn.getresponse()
        # HTTPResponse.read() hides any stray bytes after HEAD headers.
        data = response.fp.read() if method == "HEAD" else response.read()
        return response.status, response.headers, data
    finally:
        conn.close()


class Contract(unittest.TestCase):
    def assert_video_matches(self, body, reference):
        self.assertEqual(hashlib.sha256(body).digest(), hashlib.sha256(reference).digest())

    def test_gzip_login(self):
        self.assert_local_login(LOGIN + "&compress=1", 200)
        self.assert_local_login(LOGIN + "&status=203&compress=1", 203)

    def test_decoded_login_limit(self):
        for suffix in ("", "&compress=1"):
            path = LOGIN + suffix + "&limit=1"
            self.assert_local_login(path, 200)
            status, _, body = request(path + "&over=1")
            self.assertEqual((status, body), (502, b""))

    def test_preserve_unfamiliar_logins_and_authentication_failures(self):
        for suffix in ("", "&compress=1"):
            self.assert_local_login(LOGIN + suffix + "&auth=0", 200, auth=0)
            for query, expected in [("&invalid=1", b"login unavailable"),
                                    ("&unfamiliar=1", b' { "server_info": null, "message": "denied" } ')]:
                status, headers, body = request(LOGIN + suffix + query)
                self.assertEqual((status, body), (200, expected))
                self.assertIsNone(headers["Content-Encoding"])
                self.assertEqual(int(headers["Content-Length"]), len(expected))

    def test_incomplete_or_unsupported_login(self):
        for suffix in ("&truncated=1", "&compress=1&truncated=1", "&compress=1&broken=1",
                       "&unsupported=1"):
            with self.subTest(suffix=suffix):
                status, _, body = request(LOGIN + suffix)
                self.assertEqual((status, body), (502, b""))

    def test_reject_partial_login(self):
        for path in (LOGIN, LOGIN + "&compress=1"):
            with self.subTest(path=path):
                status, _, body = request(path, Range="bytes=0-15")
                self.assertEqual((status, body), (502, b""))

    def test_only_action_parameter_selects_api(self):
        for suffix in ("&transaction=42", "&note=action=get_live_streams"):
            with self.subTest(suffix=suffix):
                self.assert_local_login(LOGIN + suffix, 200)
            with self.subTest(suffix=suffix, compressed=True):
                self.assert_local_login(LOGIN + suffix + "&compress=1", 200)
        for key in ("action", "%61ction"):
            status, _, body = request(LOGIN + "&" + key + "=get_live_info")
            self.assertEqual(status, 200)
            self.assertEqual(json.loads(body)["server_info"]["url"], "cdn.invalid")

    def repair_count(self):
        process.stdin.write(b"?")
        process.stdin.flush()
        return int(process.stdout.readline())

    def test_only_successful_unclassified_gets_receive_video_repair(self):
        for path, code in [("/xmltv.php?guide=1", 200), (LOGIN + "&action=test", 200),
                           ("/failed", 403), ("/video", 200)]:
            with self.subTest(path=path):
                if MODE == "local":
                    before = self.repair_count()
                status, _, body = request(path)
                self.assertEqual(status, code)
                if MODE == "local":
                    self.assertEqual(self.repair_count() - before, 3 if path == "/video" else 0)
                self.assert_video_matches(body, CLEAN if path == "/video" else BAD)

    def test_metadata_and_guide(self):
        self.assertEqual(request(LOGIN + "&action=get_live_streams")[2], b'[{"stream_id":101}]')
        self.assertEqual(request("/xmltv.php")[2], b"<tv>demo</tv>")
        self.assertEqual(request("/missing")[0], 404)

    def test_playback_head(self):
        for path, hops in [(LIVE, 2), (ARCHIVE, 2), (ARCHIVE + "?redirects=5", 6)]:
            Handler.methods.clear()
            status, headers, body = request(path, "HEAD")
            self.assertEqual((status, body), (200, b""))
            self.assertEqual(headers["Accept-Ranges"], "bytes")
            self.assertEqual(int(headers["Content-Length"]), len(BAD))
            self.assertEqual(Handler.methods, ["HEAD"] * hops)
        self.assertEqual(request(ARCHIVE + "?redirects=6", "HEAD")[0], 502)
        Handler.methods.clear()
        status, headers, body = request(SEI_LIVE, "HEAD")
        self.assertEqual((status, headers["Retry-After"], body), (503, "30", b""))
        self.assertEqual(Handler.methods, ["HEAD"])

    def test_disallowed_methods_stay_local(self):
        Handler.methods.clear()
        for path in (LOGIN, LOGIN + "&action=test", "/xmltv.php", "/video"):
            status, headers, body = request(path, "HEAD")
            self.assertEqual((status, headers["Allow"], body), (405, "GET", b""))
        status, headers, body = request("/player_api.php", "POST", LOGIN.split("?")[1],
                                        **{"Content-Type": "application/x-www-form-urlencoded"})
        self.assertEqual((status, headers["Allow"], body), (405, "GET", b""))
        for path in (LIVE, ARCHIVE):
            status, headers, body = request(path, "POST")
            self.assertEqual((status, headers["Allow"], body), (405, "GET, HEAD", b""))
        self.assertEqual(request(LOGIN, "POST", Host="foreign.invalid")[0], 400)
        self.assertEqual(request("//invalid", "HEAD")[0], 400)
        for length in ("invalid", "-1", "1, 2"):
            self.assertEqual(request(LOGIN, "POST", **{"Content-Length": length})[0], 400)
        self.assertEqual(Handler.methods, [])

    def test_reject_foreign_host_and_browser_requests(self):
        for headers in [{"Host": "other.invalid"}, {"Origin": "https://other.invalid"}]:
            self.assertEqual(request(LOGIN, **headers)[0], 400)
        for path in ["//other.invalid/", "http://other.invalid/"]:
            self.assertEqual(request(path)[0], 400)

    def test_redirect_back_to_relay_is_blocked(self):
        self.assertEqual(request("/recursive")[0], 502)

    def assert_playback_range(self, path, requested, expected_range, reference):
        status, headers, body = request(path, Range="bytes=" + requested)
        self.assertEqual(status, 206)
        self.assertEqual(headers["Content-Range"], f"bytes {expected_range}/{len(BAD)}")
        self.assertEqual(int(headers["Content-Length"]), len(reference))
        self.assert_video_matches(body, reference)
        return headers

    def test_catch_up_range_survives_up_to_five_redirects(self):
        headers = self.assert_playback_range(ARCHIVE + "?redirects=5", "0-187", "0-187", BAD[:188])
        self.assertEqual(headers["Accept-Ranges"], "bytes")
        self.assertEqual(request(ARCHIVE + "?redirects=6", Range="bytes=0-187")[0], 502)

    def test_live_redirect_to_second_server_and_video_repair(self):
        started = time.monotonic()
        status, headers, body = request(LIVE)
        self.assertEqual(status, 200)
        self.assert_video_matches(body, CLEAN)
        self.assertEqual(headers["Content-Type"], "video/mp2t")
        print(f"Live reference matched {len(body)} bytes in {time.monotonic()-started:.2f}s")

    def test_live_sei_and_multiple_idr_slices(self):
        status, _, body = request(SEI_LIVE)
        self.assertEqual(status, 200)
        self.assert_video_matches(body, SEI_CLEAN)

    def test_short_range_passes_through(self):
        span = f"{KEY-11}-{KEY+187}"
        self.assert_playback_range(ARCHIVE, span, span, BAD[KEY-11:KEY+188])

    def test_unaligned_retry_preserves_fragment_and_repairs_later_keyframes(self):
        span = f"{KEY+37}-{len(BAD)-12}"
        expected = BAD[KEY+37:KEY+188] + CLEAN[KEY+188:-11]
        self.assert_playback_range(ARCHIVE, span, span, expected)

    def test_aligned_seek_and_video_repair_on_second_server(self):
        self.assert_playback_range(ARCHIVE, "188-", f"188-{len(BAD)-1}", CLEAN[188:])

    def test_login_preserves_auth_and_routes_playback_locally(self):
        self.assert_local_login(LOGIN, 200)
        self.assert_local_login(LOGIN + "&status=203", 203)

    def assert_local_login(self, path, expected_status, auth=1):
        status, headers, body = request(path, **{"Accept-Encoding": "gzip"})
        self.assertEqual(status, expected_status)
        self.assertEqual(int(headers["Content-Length"]), len(body))
        self.assertIsNone(headers["Content-Encoding"])
        data = json.loads(body)
        self.assertEqual(data["user_info"], {"auth": auth})
        info = data["server_info"]
        self.assertEqual((info["http_port"], info["https_port"]), ("8787", "0"))
        self.assertEqual((info["url"], info["port"], info["server_protocol"], info["timezone"]),
                         ("127.0.0.1", "8787", "http", "UTC"))


def soak():
    conn = HTTPConnection("127.0.0.1", 28787, timeout=10)
    try:
        start = time.monotonic()
        conn.request("GET", "/live/demo/test/continuous.ts", headers={"Host": "127.0.0.1:8787"})
        response = conn.getresponse()
        assert response.status == 200 and not response.headers.get("Content-Length")
        for i in range(15):
            assert response.read(len(CLEAN)) == CLEAN
            seconds = time.monotonic() - start
            print(f"{i+1}/15 blocks verified after {seconds:.2f}s", flush=True)
            assert seconds < 4 * (i+1) + 5
        assert response.read() == b""
    finally:
        conn.close()


@contextmanager
def edge_server():
    with ThreadingHTTPServer(("127.0.0.1", EDGE_PORT), Edge) as edge:
        threading.Thread(target=edge.serve_forever, daemon=True).start()
        try:
            yield
        finally:
            edge.shutdown()


if __name__ == "__main__":
    with edge_server(), ThreadingHTTPServer(("127.0.0.1", 18787), Provider) as provider:
        if MODE == "origin":
            provider.serve_forever()
        else:
            process = None
            if MODE == "local":
                process = subprocess.Popen(["java", "-cp", "out/tests:out/json.jar",
                                            "tv.streamfix.LocalServer", ORIGIN],
                                           stdin=subprocess.PIPE, stdout=subprocess.PIPE)
                assert process.stdout.readline() == b"Ready\n"
            threading.Thread(target=provider.serve_forever, daemon=True).start()
            try:
                if MODE == "soak":
                    soak()
                else:
                    unittest.main(argv=[sys.argv[0], *sys.argv[2:]], verbosity=2)
            finally:
                provider.shutdown()
                if process:
                    process.stdin.close()
                    process.wait(timeout=5)
