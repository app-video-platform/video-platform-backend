#!/usr/bin/env python3
"""Check the 100 MiB media proxy boundary without signing in or creating objects."""
import argparse
import json
import socket
import ssl
import urllib.error
import urllib.parse
import urllib.request


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, new_url):
        return None


def preflight(host, port, authority, path, mime, size):
    with socket.create_connection((host, port), timeout=15) as raw:
        with ssl.create_default_context().wrap_socket(raw, server_hostname=host) as connection:
            connection.sendall((f"POST {path} HTTP/1.1\r\nHost: {authority}\r\n"
                                f"Content-Type: {mime}\r\nContent-Length: {size}\r\n"
                                "Expect: 100-continue\r\nConnection: close\r\n\r\n").encode())
            data = b""
            while b"\r\n\r\n" not in data:
                chunk = connection.recv(4096)
                if not chunk or len(data) + len(chunk) > 16384:
                    raise RuntimeError("Missing or oversized HTTP response headers")
                data += chunk
            return int(data.split(b"\r\n", 1)[0].split()[1])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", help="HTTPS API origin, without credentials or a path")
    arguments = parser.parse_args()
    origin = urllib.parse.urlsplit(arguments.base_url)
    if (origin.scheme != "https" or not origin.hostname or origin.username or origin.password
            or origin.path not in ("", "/") or origin.query or origin.fragment):
        parser.error("Use an HTTPS origin without credentials, path, query or fragment")
    fixture = "00000000-0000-4000-8000-000000000020"
    thumbnail = "/api/products/image?productId=" + fixture
    gallery = "/api/products/" + fixture + "/media/gallery"
    promo = "/api/products/" + fixture + "/media/promo-video"
    checks = [(1048577, thumbnail, "image/png", (100, 401, 403)),
              (1048577, gallery, "image/png", (100, 401, 403)),
              (104857600, promo, "video/mp4", (100, 401, 403)),
              (104857601, promo, "video/mp4", (413,))]
    success = True
    for size, path, mime, expected in checks:
        status = preflight(origin.hostname, origin.port or 443, origin.netloc,
                           path, mime, size)
        passed = status in expected
        success = success and passed
        print(json.dumps({"check": "headers-only", "route": path, "content_length": size, "status": status,
                          "expected": expected, "body_sent": 0, "passed": passed}))
    request = urllib.request.Request(arguments.base_url.rstrip("/") + gallery,
                                    data=b"x" * 1048577, headers={"Content-Type": "image/png"}, method="POST")
    try:
        with urllib.request.build_opener(NoRedirect()).open(request, timeout=30) as response:
            status = response.status
    except urllib.error.HTTPError as response:
        status = response.code
        response.close()
    passed = status in (401, 403)
    print(json.dumps({"check": "unauthenticated-body", "route": gallery, "bytes": 1048577, "status": status,
                      "expected": [401, 403], "passed": passed}))
    return 0 if success and passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
