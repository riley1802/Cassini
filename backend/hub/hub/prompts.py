"""Prompt files and prompt assembly for Cassini's Minty models (job 3)."""

from pathlib import Path

PROMPTS_DIR = Path(__file__).resolve().parents[1] / "prompts"


def load_system_prompt(path=None):
    target = Path(path) if path is not None else PROMPTS_DIR / "system.md"
    return target.read_text(encoding="utf-8").strip()
