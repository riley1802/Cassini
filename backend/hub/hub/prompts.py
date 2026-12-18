"""Prompt files, opinions parsing, and prompt assembly for Cassini's Minty models (job 3)."""

from pathlib import Path

PROMPTS_DIR = Path(__file__).resolve().parents[1] / "prompts"
MAX_CORE_OPINIONS = 75
CORE_PREFIX = "[core] "


def load_system_prompt(path=None):
    target = Path(path) if path is not None else PROMPTS_DIR / "system.md"
    return target.read_text(encoding="utf-8").strip()


def load_soul_seed(path=None):
    target = Path(path) if path is not None else PROMPTS_DIR / "soul-seed.md"
    return target.read_text(encoding="utf-8").strip()


def parse_opinions(raw):
    """Parses opinions.md into [(is_core, text), ...]."""
    entries = []
    for line in (raw or "").splitlines():
        stripped = line.strip()
        if not stripped:
            continue
        if stripped.startswith(CORE_PREFIX):
            text = stripped[len(CORE_PREFIX):].strip()
            if text:
                entries.append((True, text))
        else:
            entries.append((False, stripped))
    return entries


def format_opinions(entries):
    lines = []
    for is_core, text in entries:
        clean = " ".join(text.splitlines()).strip()
        if not clean:
            continue
        lines.append(f"{CORE_PREFIX}{clean}" if is_core else clean)
    return "\n".join(lines)


def core_opinions_block(raw, limit=MAX_CORE_OPINIONS):
    core = [text for is_core, text in parse_opinions(raw) if is_core][:limit]
    return "\n".join(f"- {line}" for line in core)


def assemble_messages(system_prompt, soul_text, core_opinions_text, user_text, history, *,
                      extra_sections=None, opinions_label="opinions.md (core)"):
    """Assembles the exact Minty message list: system prompt -> soul.md -> core opinions -> user.md -> history."""
    sections = [system_prompt.strip()]
    if soul_text and soul_text.strip():
        sections.append(f"## soul.md\n\n{soul_text.strip()}")
    if core_opinions_text and core_opinions_text.strip():
        sections.append(f"## {opinions_label}\n\n{core_opinions_text.strip()}")
    if user_text and user_text.strip():
        sections.append(f"## user.md\n\n{user_text.strip()}")
    for title, body in extra_sections or ():
        if body and body.strip():
            sections.append(f"## {title}\n\n{body.strip()}")
    messages = [{"role": "system", "content": "\n\n".join(sections)}]
    for author, text in history:
        messages.append({"role": "user" if author == "riley" else "assistant", "content": text})
    return messages


async def build_chat_messages(store, system_prompt, history, *, extra_sections=None):
    soul = await store.get_cassini_file("soul.md")
    opinions = await store.get_cassini_file("opinions.md")
    user = await store.get_cassini_file("user.md")
    return assemble_messages(
        system_prompt,
        soul,
        core_opinions_block(opinions),
        user,
        history,
        extra_sections=extra_sections,
    )
