# nix-shell backend/hub/shell.nix --run 'python3 backend/hub/tools/tool-call-check.py'
"""Check that PolyStrata passes `tools` and returns `tool_calls` for each Minty model.

Reads the PolyStrata API key at run time from ~/.config/polystrata/api-key
(never printed, logged, or stored). Sends one chat completion request with
one dummy tool to Qwen3.6, Qwen4, and Flint, and prints each raw reply.
"""

import json
import os
import sys
from pathlib import Path

import httpx

DEFAULT_URL = "https://rileys-minty.taile9f484.ts.net:8090"
DEFAULT_KEY_FILE = Path.home() / ".config" / "polystrata" / "api-key"
MODELS = [
    ("Qwen3.6", "qwen3.6-35b-a3b-ud-q3_k_m"),
    ("Qwen4", "qwen4-35b-a3b-ista-iq3xxs-q8t"),
    ("Flint", "flint-40b-a2.5b-ud-q3_k_xl"),
]

TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "get_weather",
            "description": "Get the current weather for a city.",
            "parameters": {
                "type": "object",
                "properties": {
                    "city": {"type": "string", "description": "City name"},
                },
                "required": ["city"],
            },
        },
    }
]


def load_key(path: Path) -> str:
    if not path.is_file():
        print(f"Missing PolyStrata key file: {path}", file=sys.stderr)
        raise SystemExit(2)
    key = path.read_text(encoding="utf-8").strip()
    if not key:
        print(f"Empty PolyStrata key file: {path}", file=sys.stderr)
        raise SystemExit(2)
    return key


def redact(text: str, key: str) -> str:
    return text.replace(key, "[REDACTED]") if key else text


def check_model(client: httpx.Client, base_url: str, key: str, label: str, model: str) -> bool:
    body = {
        "model": model,
        "messages": [
            {
                "role": "user",
                "content": "What is the weather in Canyon, Texas? Use the get_weather tool.",
            }
        ],
        "tools": TOOLS,
        "stream": False,
    }
    headers = {"Authorization": f"Bearer {key}"}
    print(f"=== {label} ({model}) ===")
    try:
        r = client.post(f"{base_url}/v1/chat/completions", json=body, headers=headers)
    except httpx.HTTPError as e:
        print(f"HTTP error: {redact(str(e), key)}")
        return False

    raw = redact(r.text, key)
    print(f"HTTP {r.status_code}")
    print(raw)

    if r.status_code != 200:
        return False
    try:
        data = r.json()
        msg = data["choices"][0]["message"]
        tool_calls = msg.get("tool_calls")
    except (ValueError, KeyError, IndexError, TypeError):
        tool_calls = None

    ok = isinstance(tool_calls, list) and len(tool_calls) > 0
    print(f"tool_calls: {'YES' if ok else 'NO'}")
    print()
    return ok


def main() -> int:
    key_path = Path(os.environ.get("POLYSTRATA_KEY_FILE", DEFAULT_KEY_FILE))
    key = load_key(key_path)
    base_url = (os.environ.get("CASSINI_FLINT_URL") or os.environ.get("JARVIS_FLINT_URL", DEFAULT_URL)).rstrip("/")

    all_ok = True
    with httpx.Client(timeout=httpx.Timeout(10.0, read=300.0), trust_env=False) as client:
        for label, model in MODELS:
            if not check_model(client, base_url, key, label, model):
                all_ok = False
    return 0 if all_ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
