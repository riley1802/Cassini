"""Typed chat with the Cassini hub from a terminal, with nothing to install
(Python's standard library only). Riley's test before the app, Dec 15 2026.

    python3 backend/hub/chat.py                 asks for the PIN, then the chat
    python3 backend/hub/chat.py --mode smart    Auto, Fast, Smart or Flint
    python3 backend/hub/chat.py --url wss://nixos.taile9f484.ts.net:8443/v1/ws

It signs in with the PIN (never shown or saved; the first time, when no PIN
exists yet, it asks for a new one twice and sets it), then each line you type is
one message. It prints every stage the hub reports, with the time since you
pressed Enter, then the answer as it arrives. An empty line or Ctrl-D ends it.
"""

import argparse
import base64
import getpass
import json
import os
import socket
import ssl
import struct
import sys
import time
import uuid
from urllib.parse import urlsplit

URL = "wss://nixos.taile9f484.ts.net:8443/v1/ws"
LABELS = {"queued": "Queued", "starting": "Starting", "server_up": "Server up",
          "loading": "Loading model", "ready": "Ready", "thinking": "Thinking",
          "searching": "Searching old messages", "writing": "Writing"}


class WebSocket:
    """Just enough of RFC 6455 for the hub: text frames, ping, close."""

    def __init__(self, url, timeout=30.0):
        u = urlsplit(url)
        port = u.port or (443 if u.scheme == "wss" else 80)
        sock = socket.create_connection((u.hostname, port), timeout=timeout)
        if u.scheme == "wss":
            sock = ssl.create_default_context().wrap_socket(sock, server_hostname=u.hostname)
        self.sock, self.buf = sock, b""
        key = base64.b64encode(os.urandom(16)).decode()
        path = (u.path or "/") + (f"?{u.query}" if u.query else "")
        self.sock.sendall((f"GET {path} HTTP/1.1\r\nHost: {u.hostname}:{port}\r\nUpgrade: websocket\r\n"
                           f"Connection: Upgrade\r\nSec-WebSocket-Key: {key}\r\n"
                           "Sec-WebSocket-Version: 13\r\n\r\n").encode())
        head = self._until(b"\r\n\r\n").decode(errors="replace")
        if " 101 " not in head.split("\r\n", 1)[0]:
            raise ConnectionError("the hub did not accept the connection: " + head.split("\r\n", 1)[0])

    def _until(self, end):
        while end not in self.buf:
            self._more()
        head, _, self.buf = self.buf.partition(end)
        return head

    def _more(self):
        data = self.sock.recv(65536)
        if not data:
            raise ConnectionError("the hub closed the connection")
        self.buf += data

    def _take(self, n):
        while len(self.buf) < n:
            self._more()
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def _frame(self, opcode, payload):
        mask = os.urandom(4)
        n = len(payload)
        head = bytes([0x80 | opcode])
        if n < 126:
            head += bytes([0x80 | n])
        elif n < 65536:
            head += bytes([0x80 | 126]) + struct.pack("!H", n)
        else:
            head += bytes([0x80 | 127]) + struct.pack("!Q", n)
        self.sock.sendall(head + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(payload)))

    def send(self, obj):
        self._frame(0x1, json.dumps(obj).encode())

    def recv(self):
        """The next JSON message from the hub."""
        parts = []
        while True:
            b0, b1 = self._take(2)
            n = b1 & 0x7F
            if n == 126:
                n = struct.unpack("!H", self._take(2))[0]
            elif n == 127:
                n = struct.unpack("!Q", self._take(8))[0]
            payload = self._take(n)
            opcode = b0 & 0x0F
            if opcode == 0x9:  # ping
                self._frame(0xA, payload)
            elif opcode == 0x8:
                raise ConnectionError("the hub closed the connection")
            elif opcode in (0x1, 0x0):
                parts.append(payload)
                if b0 & 0x80:
                    return json.loads(b"".join(parts))

    def close(self):
        try:
            self._frame(0x8, b"")
            self.sock.close()
        except OSError:
            pass


PIN_LENGTH = 4


def pin_problem(pin):
    """Why this isn't a PIN the hub takes, or None if it is."""
    if len(pin) == PIN_LENGTH and pin.isascii() and pin.isdigit():
        return None
    return (f"That wasn't {PIN_LENGTH} digits. If you used the number pad, check Num Lock "
            "(with it off, the keys send arrows).")


def ask_pin(prompt, read=getpass.getpass):
    """Asks until the answer is 4 digits, so a typo never reaches the hub."""
    while True:
        pin = read(prompt)
        problem = pin_problem(pin)
        if problem is None:
            return pin
        print(problem)


def main():
    p = argparse.ArgumentParser(description="Typed chat with the Cassini hub.")
    p.add_argument("--url", default=URL)
    p.add_argument("--mode", default="auto", choices=["auto", "fast", "smart", "flint"])
    a = p.parse_args()

    t0 = time.monotonic()
    ws = WebSocket(a.url)
    ready = ws.recv()
    print(f"connected in {(time.monotonic() - t0) * 1000:.0f} ms; models on Minty: {ready.get('flint')}")
    if (ready.get("auth") or {}).get("pin_set") is False:
        print("No PIN is set yet. Pick a 4-digit PIN.")
        while True:
            pin = ask_pin("New PIN: ")
            if pin == ask_pin("Same PIN again: "):
                break
            print("Those didn't match. Start again.")
        ws.send({"type": "auth.pin.first", "pin": pin})
    else:
        ws.send({"type": "auth.pin", "pin": ask_pin("PIN: ")})
    ok = ws.recv()
    if ok.get("type") != "auth.ok":
        sys.exit(f"sign-in failed: {ok.get('reason')} {ok.get('text', '')}".strip())
    print(f"signed in. Mode: {a.mode}. Type a message (empty line ends).")

    chat_id = None
    while True:
        try:
            text = input("\nyou> ").strip()
        except EOFError:
            break
        if not text:
            break
        msg = {"type": "chat.send", "client_id": str(uuid.uuid4()), "text": text, "mode": a.mode}
        if chat_id:
            msg["chat_id"] = chat_id
        t0 = time.monotonic()
        ws.send(msg)
        mid, writing = None, False
        while True:
            ev = ws.recv()
            kind = ev.get("type")
            ms = (time.monotonic() - t0) * 1000
            if kind == "chat.ack" and ev.get("client_id") == msg["client_id"]:
                mid, chat_id = ev["message_id"], ev["chat_id"]
                print(f"  [{ms:6.0f} ms] sent to {ev.get('model') or ev.get('route')}")
                if ev.get("route") == "phone":
                    print("  this mode is answered on the phone, which this script can't do")
                    break
            elif kind == "flint.stage" and ev.get("message_id") == mid:
                stage = LABELS.get(ev["stage"], ev["stage"])
                if ev["stage"] == "queued":
                    stage += ", you're next" if ev.get("position") == 1 else f" (#{ev.get('position')})"
                print(f"  [{ms:6.0f} ms] {stage}")
            elif kind == "chat.delta" and ev.get("message_id") == mid:
                if not writing:
                    print("cassini> ", end="")
                    writing = True
                print(ev.get("text", ""), end="", flush=True)
            elif kind == "chat.reply" and ev.get("reply_to") == mid:
                print(f"\n  [{ms:6.0f} ms] done ({ev.get('model', ev.get('author'))})")
                break
            elif kind == "chat.error" and (ev.get("message_id") == mid or ev.get("client_id") == msg["client_id"]):
                print(f"\n  [{ms:6.0f} ms] error: {ev.get('text')}")
                break
    ws.close()


if __name__ == "__main__":
    main()
