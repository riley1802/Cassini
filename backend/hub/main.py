"""Starts the Cassini hub: python3 -I main.py --host 127.0.0.1 --port 8093"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import uvicorn  # noqa: E402

from hub.app import create_app  # noqa: E402

if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--host", default="127.0.0.1")
    p.add_argument("--port", type=int, default=8093)
    a = p.parse_args()
    uvicorn.run(create_app(), host=a.host, port=a.port, log_level="info",
                ws="websockets-sansio", ws_ping_interval=20, ws_ping_timeout=20)
