# Job 2: Cassini's first tools

Needs job 1 merged (it adds the tool loop).

## Goal

Give the Minty models (Qwen3.6, Qwen4, Flint) a first set of tools so Cassini
can act in its own environment, not only answer.

## Decided (Riley, Dec 17 2026)

- First batch: "All of them" (11:36 AM):
  1. Tasks: add, update, finish.
  2. Schedule: add or move items.
  3. Web search: SearXNG + Crawl4AI (picked for the brain dump, see
     `../brain-dump.md`).
  4. Save memory: Cassini stores a fact it judges important (Dec 1 auto-save
     idea, `docs/plan/cassini-plan.md` item 13).
  5. Problems file: Cassini writes down what Riley complains about, for the
     self-fix loop (`../decisions.md`, "Problems file").
  6. Time and date: the current time in Canyon, TX (America/Chicago).
- Who approves changes: "Do it, show undo" (11:37 AM). Reading is always
  free. Changes to Tasks, Schedule, memory and the problems file happen right
  away; the reply shows what changed, with an Undo button.
- Problems file approval (Dec 16, "When I complain"): Cassini logs the
  complaint and asks "Want me to fix this tonight?". His yes approves that
  night's job; the PR still waits for his "merge".

## Where the code is

- `backend/hub/hub/db.py`: `add_task`, `set_task_status`, `add_schedule_item`
  and friends already exist; reuse them.
- `backend/hub/hub/app.py`: `task.changed`, `schedule.changed` broadcasts.
- Tool loop: from job 1, in `backend/hub/hub/flint.py`.

## Steps

1. **Tool registry.** One module, `backend/hub/hub/tools.py`, where each tool
   has a name, a JSON schema, whether it changes anything, and a function.
   Job 1's `search_history` moves here. Check: pytest lists the registry and
   validates every schema.
2. **Time and date.** Returns the current date and time in America/Chicago.
   Check: pytest with a frozen clock.
3. **Tasks and Schedule.** Wrap the existing store functions. Every change
   writes a row to a new `tool_changes` table (what changed, before, after,
   which message) and broadcasts the usual `task.changed` /
   `schedule.changed`. Check: pytest per tool.
4. **Undo.** The `chat.reply` lists the changes made while answering. The app
   shows each as one line ("Added task: ...") with an Undo button. Undo sends
   a new protocol message; the hub restores the "before" from
   `tool_changes`. Update `PROTOCOL.md`. Check: hub pytest for undo of each
   kind; app JVM + Compose tests for the line and button.
5. **Save memory.** Store a fact in a `memories` table (text, when, from which
   message), searchable by job 1's tool. Shown with Undo like any change.
   Check: pytest.
6. **Problems file.** A `problems` table (complaint text, when, status). After
   logging, Cassini asks "Want me to fix this tonight?" in its reply.
   Check: pytest that a logged complaint appears with status `waiting`.
7. **Web search.** Calls SearXNG for results and Crawl4AI to read a page. If
   either service is not running on the desktop, stop this step and report;
   setting them up is a Nix-forge change (paired PR, pick 8). Check: pytest
   with both faked; a real run only if they exist.

## Tests

Hub pytest and app tests as in `rules.md`.

## Not in this job

- Email and notes search.
- `user.md`, `soul.md`, `opinions.md` (job 3).
- Running problems-file fixes at night (part of the one-brain work, later).

## Open questions (ask Riley, don't pick)

- Save memory vs `user.md` (job 3): does a saved fact go to the memories table,
  into `user.md`, or both?
- Whether SearXNG and Crawl4AI are running on the desktop yet (check, don't
  assume).
