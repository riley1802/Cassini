"""Jarvis's voice: Chatterbox Turbo behind an OpenAI-style speech endpoint.

Run by modules/services/jarvis-voice/jarvis-voice.nix:

  server.py --host 127.0.0.1 --port 8092 --voice voice.flac --revision SHA --ffmpeg PATH

Endpoints:
  POST /v1/audio/speech   {"input": "...", "response_format": "mp3"} -> audio
                          (model and voice are accepted and ignored: there is one
                          of each; speed is not supported)
                          response_format: mp3 (default), wav, flac, opus, aac,
                          pcm (raw 24 kHz 16-bit mono, as OpenAI's pcm)
  GET  /v1/models         the one model, "chatterbox-turbo"
  GET  /health            200 once the model is loaded, 503 before

Each reply carries X-Generation-Seconds (time spent making the audio) and
X-Audio-Seconds (length of the audio). One request is spoken at a time.
"""

import argparse
import io
import json
import re
import subprocess
import sys
import threading
import time
import traceback
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

REPO = "ResembleAI/chatterbox-turbo"
MODEL_ID = "chatterbox-turbo"
MAX_INPUT = 4096  # characters, as OpenAI's limit
# One generate call makes at most 1000 speech tokens (40 s), so longer input
# is spoken in pieces of whole sentences, each up to this many characters.
CHUNK_CHARS = 350

CONTENT_TYPES = {
    "mp3": "audio/mpeg",
    "wav": "audio/wav",
    "flac": "audio/flac",
    "opus": "audio/ogg",
    "aac": "audio/aac",
    "pcm": "audio/L16; rate=24000; channels=1",
}
FFMPEG_ARGS = {
    "mp3": ["-c:a", "libmp3lame", "-b:a", "128k", "-f", "mp3"],
    "flac": ["-c:a", "flac", "-f", "flac"],
    "opus": ["-c:a", "libopus", "-b:a", "64k", "-f", "ogg"],
    "aac": ["-c:a", "aac", "-b:a", "128k", "-f", "adts"],
}

state = {"model": None, "error": None}
lock = threading.Lock()


def chunks(text):
    """Whole sentences, grouped up to CHUNK_CHARS; a longer sentence is cut at commas or spaces."""
    sentences = re.split(r"(?<=[.!?])\s+", " ".join(text.split()))
    out, cur = [], ""
    for s in sentences:
        while len(s) > CHUNK_CHARS:
            cut = max(s.rfind(", ", 0, CHUNK_CHARS), s.rfind(" ", 0, CHUNK_CHARS))
            cut = cut if cut > 0 else CHUNK_CHARS
            piece, s = s[: cut + 1].strip(), s[cut + 1 :].strip()
            if cur:
                out.append(cur)
                cur = ""
            out.append(piece)
        if cur and len(cur) + 1 + len(s) > CHUNK_CHARS:
            out.append(cur)
            cur = s
        else:
            cur = f"{cur} {s}".strip()
    if cur:
        out.append(cur)
    return [c for c in out if c]


def speak(text):
    import numpy as np
    import torch

    model = state["model"]
    parts = []
    gap = np.zeros(int(model.sr * 0.15), dtype=np.float32)
    with lock:
        t = time.perf_counter()
        for i, piece in enumerate(chunks(text)):
            wav = model.generate(piece).squeeze(0).numpy().astype(np.float32)
            if i:
                parts.append(gap)
            parts.append(wav)
        torch.cuda.synchronize()
        seconds = time.perf_counter() - t
    audio = np.concatenate(parts) if parts else np.zeros(1, dtype=np.float32)
    return audio, model.sr, seconds


def encode(audio, sr, fmt, ffmpeg):
    import numpy as np
    import soundfile as sf

    pcm = (np.clip(audio, -1.0, 1.0) * 32767).astype("<i2").tobytes()
    if fmt == "pcm":
        return pcm
    if fmt == "wav":
        buf = io.BytesIO()
        sf.write(buf, audio, sr, subtype="PCM_16", format="WAV")
        return buf.getvalue()
    cmd = [ffmpeg, "-loglevel", "error", "-f", "s16le", "-ar", str(sr), "-ac", "1", "-i", "pipe:0"]
    return subprocess.run(cmd + FFMPEG_ARGS[fmt] + ["pipe:1"], input=pcm, capture_output=True, check=True).stdout


class Handler(BaseHTTPRequestHandler):
    server_version = "jarvis-voice"

    def send(self, code, body, ctype="application/json", headers=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def error(self, code, message):
        self.send(code, {"error": {"message": message, "type": "invalid_request_error"}})

    def do_GET(self):
        if self.path == "/health":
            if state["model"] is not None:
                self.send(200, {"status": "ok", "model": MODEL_ID})
            else:
                self.send(503, {"status": "loading" if state["error"] is None else "failed", "error": state["error"]})
        elif self.path == "/v1/models":
            self.send(200, {"object": "list", "data": [{"id": MODEL_ID, "object": "model", "owned_by": "resemble-ai"}]})
        else:
            self.error(404, "not found")

    def do_POST(self):
        if self.path != "/v1/audio/speech":
            return self.error(404, "not found")
        if state["model"] is None:
            return self.error(503, "model is still loading")
        try:
            length = int(self.headers.get("Content-Length", "0"))
            req = json.loads(self.rfile.read(length) or b"{}")
        except Exception:
            return self.error(400, "body must be JSON")
        text = req.get("input")
        fmt = req.get("response_format", "mp3")
        if not isinstance(text, str) or not text.strip():
            return self.error(400, "input is required")
        if len(text) > MAX_INPUT:
            return self.error(400, f"input is over {MAX_INPUT} characters")
        if fmt not in CONTENT_TYPES:
            return self.error(400, f"response_format must be one of {', '.join(CONTENT_TYPES)}")
        try:
            audio, sr, seconds = speak(text)
            body = encode(audio, sr, fmt, self.server.ffmpeg)
        except Exception as e:
            traceback.print_exc()
            return self.error(500, f"{type(e).__name__}: {e}")
        audio_s = len(audio) / sr
        print(f"spoke {len(text)} chars: {audio_s:.2f} s of audio in {seconds:.2f} s", flush=True)
        self.send(200, body, CONTENT_TYPES[fmt], {
            "X-Generation-Seconds": f"{seconds:.3f}",
            "X-Audio-Seconds": f"{audio_s:.3f}",
        })

    def log_message(self, fmt, *args):
        pass


def load(args):
    try:
        import torch
        from huggingface_hub import snapshot_download
        from chatterbox.tts_turbo import ChatterboxTurboTTS

        torch.manual_seed(1234)
        patterns = ["*.safetensors", "*.json", "*.txt", "*.pt", "*.model"]
        try:
            path = snapshot_download(REPO, revision=args.revision, allow_patterns=patterns, local_files_only=True)
        except Exception:
            print("downloading the model weights", flush=True)
            path = snapshot_download(REPO, revision=args.revision, allow_patterns=patterns)
        t = time.perf_counter()
        model = ChatterboxTurboTTS.from_local(path, "cuda")
        model.prepare_conditionals(args.voice)
        model.generate("Hello.")  # warm-up
        torch.cuda.synchronize()
        state["model"] = model
        print(f"ready on {torch.cuda.get_device_name(0)} after {time.perf_counter() - t:.1f} s", flush=True)
    except Exception as e:
        traceback.print_exc()
        state["error"] = f"{type(e).__name__}: {e}"
        # Exit so systemd restarts it; the HTTP server would otherwise
        # answer 503 for ever.
        sys.stdout.flush()
        import os

        os._exit(1)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--host", default="127.0.0.1")
    p.add_argument("--port", type=int, default=8092)
    p.add_argument("--voice", required=True)
    p.add_argument("--revision", required=True)
    p.add_argument("--ffmpeg", required=True)
    args = p.parse_args()

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.ffmpeg = args.ffmpeg
    threading.Thread(target=load, args=(args,), daemon=True).start()
    print(f"listening on {args.host}:{args.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
