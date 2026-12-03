"""The one thing Cassini puts on the public internet: the app's Digital Asset
Links file, which tells Google's servers that the Cassini app may use
passkeys for the desktop's tailnet name.

  python3 -I assetlinks.py --port 8097 --package dev.riley.cassini --cert AB:CD:...

Serves GET and HEAD /.well-known/assetlinks.json on 127.0.0.1 and nothing
else (404). Tailscale Funnel publishes this port alone on 443; the hub is on
another port and stays tailnet-only. The file holds only the app's package
name and its signing key's public fingerprint, both public by nature (they
ship inside every copy of the app)."""

import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PATH = "/.well-known/assetlinks.json"


def statement(package, certs):
    return json.dumps([{
        "relation": [
            "delegate_permission/common.handle_all_urls",
            "delegate_permission/common.get_login_creds",
        ],
        "target": {
            "namespace": "android_app",
            "package_name": package,
            "sha256_cert_fingerprints": [_colons(c) for c in certs],
        },
    }], indent=2).encode() + b"\n"


def _colons(cert):
    raw = bytes.fromhex(cert.replace(":", "").strip())
    if len(raw) != 32:
        raise ValueError(f"not a SHA-256 fingerprint: {cert!r}")
    return ":".join(f"{b:02X}" for b in raw)


def handler(body):
    class Handler(BaseHTTPRequestHandler):
        server_version = "assetlinks"
        sys_version = ""

        def _answer(self, send_body):
            # Exact path only: no redirects, no query strings, no other files.
            if self.path != PATH:
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "max-age=3600")
            self.end_headers()
            if send_body:
                self.wfile.write(body)

        def do_GET(self):  # noqa: N802
            self._answer(True)

        def do_HEAD(self):  # noqa: N802
            self._answer(False)

        def log_message(self, fmt, *args):  # one line per request in the journal
            print(f"{self.command} {self.path} -> {args[1] if len(args) > 1 else ''}",
                  flush=True)

    return Handler


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--host", default="127.0.0.1")
    p.add_argument("--port", type=int, default=8097)
    p.add_argument("--package", required=True)
    p.add_argument("--cert", action="append", required=True)
    a = p.parse_args()
    body = statement(a.package, a.cert)
    ThreadingHTTPServer((a.host, a.port), handler(body)).serve_forever()


if __name__ == "__main__":
    main()
