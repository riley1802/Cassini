# Building Cassini: guide for the overnight build agent

Cassini is Riley's own assistant: an Android app (this repo's `app/`) talking
to a hub on his NixOS desktop (`backend/`). From Dec 7 2026 it is built by
his overnight build agent, Qwen Code on Minty. That agent is off since
Dec 16; from Dec 17 Riley builds himself with local models on Minty and
Gemini CLI, handing an agent one plan at a time.

This folder is the agent's brief. Everything in it was written down from
Riley's decisions; anything he hasn't decided is marked **OPEN**.

| File | What it holds |
|---|---|
| [rules.md](rules.md) | How to work here: branches, PRs, tests, what never to touch |
| [status.md](status.md) | What exists today, and what is live vs only in the repo |
| [roadmap.md](roadmap.md) | The next pieces, in order, each with what "done" means |
| [open-picks.md](open-picks.md) | Riley's undecided choices; stop and ask at each one |
| [decisions.md](decisions.md) | Choices he made since Dec 8, with his words |
| [jobs/](jobs/README.md) | One plan per file, ready to hand to an agent (Dec 17: chat memory, first tools, Cassini's files, dreaming, knowledge base, vision and documents, email, Health tab) |
| [lanes.md](lanes.md) | How the jobs split between Gemini (agy) and Cursor, with a prompt for each |
| [brain-dump.md](brain-dump.md) | The brain-dump flow: record in the app, a daily hub job processes it |

Older context lives in [`../plan/cassini-plan.md`](../plan/cassini-plan.md)
(the full plan, approved Dec 1 2026; "Jarvis" there means Cassini),
[`../app-design.md`](../app-design.md) (look and feel) and
[`../../backend/hub/PROTOCOL.md`](../../backend/hub/PROTOCOL.md).

## How a night's work should go

1. Read `rules.md`, then `status.md` and `roadmap.md`.
2. Take the first roadmap piece that isn't done and doesn't wait on an OPEN
   pick or on Riley.
3. Work on a new branch, with tests, and open one pull request for that
   piece, with a description (see `rules.md`).
4. Write what you did, what you couldn't check, and any question for Riley
   to the run's log files, so the morning report can tell him.
5. If every piece left waits on Riley, build nothing. Write the questions
   down instead.
