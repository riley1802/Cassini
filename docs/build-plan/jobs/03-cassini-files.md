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
   describing what Cassini does and its tools. Text comes from Riley's
   approved draft (still to be written; see Open questions). Check: pytest
   that the hub loads it.
3. **Prompt assembly.** Every Minty request starts with: system prompt,
   `soul.md`, the 75 core opinions, `user.md`, then job 1's 40 messages.
   Check: pytest on the exact assembled list with fake files.
4. **Opinions core.** Each opinion is one line, marked core or not. Keep core
   at most 75; job 1's search tool gains an `opinions` kind for the rest.
   Check: pytest that a 76th core opinion is refused until one is demoted.
5. **Edit tools.** `edit_user`, `edit_soul`, `edit_opinion` in the job 2
   registry. Each change shows in the reply with Undo (job 2), and Undo
   restores the previous version. Check: pytest per tool and per undo.

## Not in this job

- Nightly dreaming (job 4).
- Any GitHub or Pi sync of these files.

## Open questions (ask Riley, don't pick)

- System prompt text: Riley is to review a draft before it goes in.
- `user.md` starting text: from his working-with-riley skill plus additions;
  Riley is to review it. It is personal, so it is pasted into the database
  once, never committed here.
- How the first `soul.md` gets into the database: a seed from this file, or
  pasted once like `user.md`.
- Undo vs "forget": a Riley "forget" deletes outright with no history
  (`docs/plan/cassini-plan.md`, Memory). Confirm that still holds for these
  files.
