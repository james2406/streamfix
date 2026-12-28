"""Shared public HTTP contract for the desktop JVM and the installed TV service."""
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


class Provider(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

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
        elif self.path == "/xmltv.php":
            self.reply(b"<tv>demo</tv>", "text/xml")
        elif self.path == LOGIN + "&action=get_live_streams":
            self.reply(b'[{"stream_id":101}]', "application/json")
        elif self.path == "/recursive":
            self.reply(b"", "text/plain", 302, Location="http://localhost:8787/xmltv.php")
        elif self.path.startswith(ARCHIVE + "?redirects="):
            remaining = int(self.path.split("=")[1]) - 1
            target = ARCHIVE + f"?redirects={remaining}" if remaining else "/edge/archive.ts"
            self.reply(b"", "text/plain", 302, Location=target)
        elif self.path == "/edge/archive.ts" and self.headers.get("Range") == "bytes=0-187":
            self.reply(BAD[:188], "video/mp2t", 206,
                       **{"Content-Range": f"bytes 0-187/{len(BAD)}", "Accept-Ranges": "bytes"})
        elif self.path == LIVE:
            self.reply(b"", "text/plain", 302, Location="/edge/101.ts?token=sample")
        elif self.path == "/edge/101.ts?token=sample":
            self.reply(BAD, "video/mp2t")
        elif self.path == SEI_LIVE:
            self.reply(SEI_BAD, "video/mp2t")
        elif self.path == ARCHIVE and self.headers.get("Range") == f"bytes={KEY-11}-{KEY+187}":
            self.reply(BAD[KEY-11:KEY+188], "video/mp2t", 206,
                       **{"Content-Range": f"bytes {KEY-11}-{KEY+187}/{len(BAD)}"})
        elif self.path == ARCHIVE and self.headers.get("Range") in ("bytes=57-", "bytes=188-"):
            start = 188 if self.headers["Range"] == "bytes=188-" else 57
            self.reply(BAD[start:], "application/octet-stream", 206,
                       **{"Content-Range": f"bytes {start}-{len(BAD)-1}/{len(BAD)}"})
        elif self.path == LOGIN + "&compress=1":
            data = gzip.compress(b'{"server_info":{"url":"cdn.invalid"}}')
            if self.headers.get("Range") == "bytes=0-15":
                self.reply(data[:16], "application/json", 206,
                           **{"Content-Encoding": "gzip", "Content-Range": f"bytes 0-15/{len(data)}"})
            else:
                self.reply(data, "application/json", **{"Content-Encoding": "gzip"})
        elif self.path == LOGIN:
            if self.headers.get("Accept-Encoding") != "identity":
                self.send_error(406)
                return
            result = {"user_info": {"auth": 1}, "server_info": {
                "url": "cdn.invalid", "port": "8080", "server_protocol": "https",
                "http_port": "8080", "https_port": "443", "timezone": "UTC"}}
            self.reply(json.dumps(result).encode(), "application/json")
        else:
            self.send_error(404)

    def reply(self, body, mime, status=200, **headers):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        for key, value in headers.items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(body)


def request(path, method="GET", body=None, **headers):
    conn = HTTPConnection("127.0.0.1", 28787 if MODE == "device" else 8787, timeout=10)
    headers.setdefault("Host", "127.0.0.1:8787")
    try:
        conn.request(method, path, body=body, headers=headers)
        response = conn.getresponse()
        return response.status, response.headers, response.read()
    finally:
        conn.close()


class Contract(unittest.TestCase):
    def assert_video_matches(self, body, reference):
        self.assertEqual(hashlib.sha256(body).digest(), hashlib.sha256(reference).digest())

    def test_reject_compressed_login(self):
        status, _, body = request(LOGIN + "&compress=1")
        self.assertEqual((status, body), (502, b""))

    def test_partial_response_cannot_expose_compressed_login(self):
        status, _, body = request(LOGIN + "&compress=1", Range="bytes=0-15")
        self.assertEqual((status, body), (502, b""))

    def test_metadata_and_guide(self):
        self.assertEqual(request(LOGIN + "&action=get_live_streams")[2], b'[{"stream_id":101}]')
        self.assertEqual(request("/xmltv.php")[2], b"<tv>demo</tv>")
        self.assertEqual(request("/missing")[0], 404)

    def test_reject_head(self):
        self.assertEqual(request("/xmltv.php", "HEAD")[0], 400)

    def test_reject_form_login(self):
        status, _, body = request("/player_api.php", "POST", LOGIN.split("?")[1],
                                  **{"Content-Type": "application/x-www-form-urlencoded"})
        self.assertEqual((status, body), (400, b""))

    def test_reject_foreign_host_and_browser_requests(self):
        for headers in [{"Host": "other.invalid"}, {"Origin": "https://other.invalid"}]:
            self.assertEqual(request(LOGIN, **headers)[0], 400)
        for path in ["//other.invalid/", "http://other.invalid/"]:
            self.assertEqual(request(path)[0], 400)

    def test_redirect_back_to_relay_is_blocked(self):
        self.assertEqual(request("/recursive")[0], 502)

    def test_catch_up_range_survives_up_to_five_redirects(self):
        status, headers, body = request(ARCHIVE + "?redirects=5", Range="bytes=0-187")
        self.assertEqual(status, 206)
        self.assertEqual(headers["Content-Range"], f"bytes 0-187/{len(BAD)}")
        self.assertEqual(headers["Accept-Ranges"], "bytes")
        self.assertEqual(body, BAD[:188])
        self.assertEqual(request(ARCHIVE + "?redirects=6", Range="bytes=0-187")[0], 502)

    def test_live_redirect_and_video_repair(self):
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
        status, headers, body = request(ARCHIVE, Range=f"bytes={KEY-11}-{KEY+187}")
        self.assertEqual(status, 206)
        self.assertEqual(headers["Content-Range"], f"bytes {KEY-11}-{KEY+187}/{len(BAD)}")
        self.assertEqual(int(headers["Content-Length"]), 199)
        self.assertEqual(body, BAD[KEY-11:KEY+188])

    def test_unaligned_range_passes_through(self):
        status, headers, body = request(ARCHIVE, Range="bytes=57-")
        self.assertEqual(status, 206)
        self.assertEqual(headers["Content-Range"], f"bytes 57-{len(BAD)-1}/{len(BAD)}")
        self.assertEqual(int(headers["Content-Length"]), len(CLEAN)-57)
        self.assert_video_matches(body, BAD[57:])

    def test_aligned_range_seek_and_video_repair(self):
        status, headers, body = request(ARCHIVE, Range="bytes=188-")
        self.assertEqual(status, 206)
        self.assertEqual(headers["Content-Range"], f"bytes 188-{len(BAD)-1}/{len(BAD)}")
        self.assertEqual(int(headers["Content-Length"]), len(CLEAN)-188)
        self.assert_video_matches(body, CLEAN[188:])

    def test_login_preserves_auth_and_routes_playback_locally(self):
        status, _, body = request(LOGIN, **{"Accept-Encoding": "gzip"})
        self.assertEqual(status, 200)
        data = json.loads(body)
        self.assertEqual(data["user_info"], {"auth": 1})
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


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 18787), Provider) as provider:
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
                    unittest.main(argv=[sys.argv[0]], verbosity=2)
            finally:
                provider.shutdown()
                if process:
                    process.stdin.close()
                    process.wait(timeout=5)
