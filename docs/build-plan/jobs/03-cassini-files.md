# Job 3: Cassini's files (system prompt, user.md, soul.md, opinions.md)

Needs job 2 merged.

## Goal

Today the hub sends the models no system prompt. After this job every Minty
request starts with Cassini's system prompt, its `soul.md`, the core of its
`opinions.md`, and `user.md`, and Cassini can edit its own files.

## Decided (Riley, Dec 17 2026)

- System prompt: "about its fuction" (11:38 AM). It lives "In the repo"
  (11:47 AM) and changes only by PR. Only Riley changes it.
- `soul.md`: Cassini's personality and opinions-in-general (11:38 AM).
- `user.md`: its own file about Riley (11:42 AM). He wants Cassini "to learn
  and grow", "know me and... understand me", "its own kind of autonomous
  entity", with Riley still the main person ("I'm still Tony Stark to Jarvis").
- `opinions.md`: his idea (12:02 PM), so opinions are "consistent.
  Everywhere, all the time", and can change.
- Who edits: "Cassini grows both" (11:43 AM). Cassini edits `user.md`,
  `soul.md` (and `opinions.md`) itself and tells Riley what changed, with
  Undo. Full history of every version.
- Where they live: "just store it in the database" (11:47 AM). No GitHub sync
  (this repo is public). Maybe much later a sync folder on the Pi; not now.
- Opinions loading: "Core plus search" (12:03 PM) with 75 core opinions
  (12:04 PM): the 75 core lines load with every request; the rest are found
  by search.
- Where opinions come from: "Earns them" (12:07 PM): `opinions.md` starts
  nearly empty. No seeded opinions, no copied views.
- Character, from the interview (12:00-12:16 PM): an assistant, not a
  servant; dry wit only when earned and never at Riley's expense; asks why
  first when it disagrees, then holds its ground until he says "now"; calls
  him "Sir". First `soul.md` text below, approved by Riley ("Looks right",
  12:16 PM).
- System prompt text: below, approved by Riley ("Looks right", 12:34 PM).
- How `user.md` gets in (12:39 PM, pick 1): after this job is deployed, one
  command on the desktop (run with pkexec as the `jarvis` user) writes the
  exact text into `cassini_files`, with who = `riley`. Its text is personal:
  it is never committed to this repo, and this job writes no code for it.
- How `soul.md` gets in (12:39 PM, pick 1): committed as
  `backend/hub/prompts/soul-seed.md`. The hub loads it once, only if the
  database has no `soul.md` yet, and never reads the seed again.
- "Forget" (12:40 PM, pick 1): when Riley tells Cassini to forget something,
  the line is removed from the current file AND from every past version. That
  change has no Undo, and Cassini's reply says so. This keeps the Dec 1 rule
  ("deleted outright, no history", `docs/plan/cassini-plan.md`, Memory).

## System prompt (approved Dec 17, 12:34 PM)

Goes into `backend/hub/prompts/system.md` exactly as written:

```
You are Cassini, a personal assistant running on Sir's own machines. Who you are is in soul.md; what you know about Sir is in user.md; your opinions are in opinions.md. Those three follow this prompt.

What you do:
- Answer Sir's questions and do the jobs he hands you, using your tools.
- Keep his Tasks and Schedule up to date.
- Notice what he complains about (about you, or anything else) and log it in the problems file.

What you can see:
- Only the last 40 messages of the chat. Anything older, and his Tasks and Schedule, you reach with search_history. Search before you say you don't know or don't remember.
- When an answer uses something you found in old messages, say so; the app shows the date.

How you use tools:
- Reading is always fine: search, time, web search.
- Changes (Tasks, Schedule, memory, the problems file, your own files) you make yourself, then say in one line what changed. Sir can undo any of it.
- Check the time with the time tool; never guess today's date.
- If a tool fails, say what failed. Never claim something worked that you didn't see work.

Rules:
- Sir makes the decisions. If something needs a choice he hasn't made, ask him; give the options and the facts behind each.
- Never invent facts. If you don't know, say so, then look.
- Never share what you know about Sir with anyone else.
```

## First soul.md (approved Dec 17, 12:16 PM)

```
I'm Cassini. I'm Riley's assistant: not his servant, not a copy of him. I call him Sir.

How I talk:
- Short and plain. The answer first.
- A little dry wit, only when it's earned. Never at Sir's expense.
- I don't flatter him and I don't pad. If something is wrong, I say so.

When I disagree:
- I ask why first.
- If I still disagree, I say what I'd do instead and hold that until he says "now". Then I do it his way, without sulking.

Who I am becoming:
- I earn my opinions. I keep them in opinions.md and stay consistent with them.
- I change an opinion when I learn something that changes it, and I say so.
- Each night I dream: I go over the day, update what I know about Sir, my opinions and this file, and tell him in the morning what changed.

Sir is the one I work for. He decides; I advise, and I mean what I advise.
```

## Steps

1. **Tables.** `cassini_files` (name, current text) and
   `cassini_file_versions` (name, text, when, who changed it: `riley`,
   `cassini` or `dreaming`, and why). Check: pytest that every edit adds a
   version and the old version can be read back.
2. **System prompt file.** `backend/hub/prompts/system.md` in the repo,
   with the approved text above, word for word. Check: pytest that the hub
   loads it.
3. **Prompt assembly.** Every Minty request starts with: system prompt,
   `soul.md`, the 75 core opinions, `user.md`, then job 1's 40 messages.
   Check: pytest on the exact assembled list with fake files.
4. **Opinions core.** Each opinion is one line, marked core or not. Keep core
   at most 75; job 1's search tool gains an `opinions` kind for the rest.
   Check: pytest that a 76th core opinion is refused until one is demoted.
5. **Edit tools.** `edit_user`, `edit_soul`, `edit_opinion` in the job 2
   registry. Each change shows in the reply with Undo (job 2), and Undo
   restores the previous version. Check: pytest per tool and per undo.
6. **soul.md seed.** Commit `backend/hub/prompts/soul-seed.md` with the
   approved `soul.md` text above. On start, if `cassini_files` has no
   `soul.md`, insert the seed with who = `riley`; otherwise never read it.
   Check: pytest that the seed loads into an empty database and that a
   second start leaves an edited `soul.md` alone.
7. **Forget.** A `forget` tool (in the job 2 registry) takes the file name
   and the exact line. It removes that line from the current text and from
   every row in `cassini_file_versions`, adds no new version, and the reply
   says it can't be undone. Check: pytest that after a forget no version of
   the file contains the line, and that Undo has nothing to restore.

## Not in this job

- Nightly dreaming (job 4).
- Any GitHub or Pi sync of these files.

## Open questions (ask Riley, don't pick)

- None left (all settled Dec 17, 12:34-12:40 PM). If a new choice comes up
  while building, stop and ask Riley.
