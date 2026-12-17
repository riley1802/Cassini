# Job 1: chat memory (40-message window + search tool)

## Goal

Today the app keeps one chat id forever (`ChatIdStore` in
`app/.../data/hub/HubChatRepository.kt`), and every Minty reply resends the
whole chat: `ask_flint` in `backend/hub/hub/app.py` calls
`Store.history(chat_id, before=mid)`, which reads every message in the chat.
Replies get slower as the chat grows and will pass the model's context limit.

After this job, only the last 40 messages go to the model. Older messages,
Tasks and Schedule are reached through a search tool the model calls.

## Decided (Riley, Dec 17 2026)

- Window: "40" messages, a fixed count (11:28 AM).
- Older messages: the model searches for them with a tool, "kind of how you
  work" (11:27 AM).
- Search method: "Both" (11:30 AM). Postgres keyword search now; meaning
  search with EmbeddingGemma-300m added later through the same tool, results
  merged. (1:44 PM: harrier-oss-v1-0.6b replaces EmbeddingGemma-300m; see
  `05-knowledge-base.md`.) Only keyword search is in this job.
- What it searches: "Chat plus data" (11:31 AM): chat messages, Tasks and
  Schedule.
- What Riley sees: "Show and cite" (11:31 AM): the status line reads
  "Searching old messages" while the tool runs, and an answer that used old
  messages carries a small tag like "from Dec 3".
- Later, not here: email search and notes search as their own separate tools.
- If a model ignores `tool_calls` (12:49 PM, pick 1): still build the
  40-message window (step 2), skip the search tool steps (3 to 5), and report
  which model failed with its raw reply. Riley picks the fix from those
  results. Don't build a workaround.
- Where the tag goes (12:51 PM, pick 1): "from Dec 3" goes at the front of the
  existing faded caption line under the reply (the `replySteps` line in
  `ChatScreen.kt`), same size and color. No new UI piece.

## Where the code is

- `backend/hub/hub/app.py`: `ask_flint` builds the message list.
- `backend/hub/hub/db.py`: `Store.history`, `messages` table, schema steps
  in `migrate`.
- `backend/hub/hub/flint.py`: `Flint._answer` streams from PolyStrata
  `/v1/chat/completions`; it sends no `tools` today.
- `backend/hub/PROTOCOL.md`: the WebSocket protocol (change both sides
  together, per `rules.md`).
- App status line: the chat screen already shows loading/thinking/writing
  stages from `flint.stage` events.

## Steps

1. **Check tool calls work through PolyStrata.** Why: nothing in the hub uses
   tools yet, and nobody has checked that PolyStrata passes `tools` and
   returns `tool_calls` for Qwen3.6, Qwen4 and Flint. How: a small script
   under `backend/hub/tools/` that sends one request with one dummy tool to
   each model and prints the raw reply. Check: paste the output in the PR. If
   any model does not return `tool_calls`, do step 2 only, skip steps 3 to
   5, and report which model failed (see Decided).
2. **Window.** Replace `Store.history` use in `ask_flint` with a query that
   returns only the last 40 messages before `mid`, oldest first, done in SQL
   (`ORDER BY created_at DESC, id DESC LIMIT 40`, then reversed), not by
   reading the whole chat. Check: a pytest that adds 100 messages and asserts
   exactly 40 are sent, the newest 40.
3. **Keyword search in Postgres.** Add a schema step with a generated
   `tsvector` column and GIN index on `messages.text`, and the same for task
   titles/notes and schedule item titles/details. Check: pytest that finds a
   message by a word in it and does not find it by an unrelated word.
4. **The `search_history` tool.** One tool the model can call, with a query
   and an optional kind (messages, tasks, schedule). It returns a short list:
   each hit's kind, date and text, newest first, capped at 10. Run the tool
   loop in `flint.py`: when the model returns `tool_calls`, run the tool, add
   the result, ask again, until it answers in text (cap the loop at 5 rounds).
   Check: pytest with a fake PolyStrata that calls the tool once, then answers.
5. **Status line and citation.** While the tool runs, emit a `flint.stage`
   with stage `searching`; the app shows "Searching old messages". When the
   answer used tool results, the `chat.reply` carries the dates of the hits it
   used, and the app puts "from Dec 3" (one date, or the oldest if several)
   at the front of the existing `replySteps` caption line under the reply,
   same style. Update `PROTOCOL.md`. Check: hub pytest for the events, app
   JVM test for the tag text, Compose test that the tag renders.

## Tests

Hub pytest and app JVM tests as in `rules.md`. Existing tests stay green.

## Not in this job

- Meaning search (Harrier, job 5) and its service.
- Email search, notes search.
- Any other tool (that's job 2).
- The phone's own models (not in the app yet).

## Open questions (ask Riley, don't pick)

- None left (settled Dec 17, 12:49-12:51 PM). If a new choice comes up while
  building, stop and ask Riley.
