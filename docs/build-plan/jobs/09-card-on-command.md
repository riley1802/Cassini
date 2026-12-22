# Job 9: Card on command

Needs jobs 2 and 4 (tool registry; the gaming check in `dreaming.py`) and the
Cards feature that is already on `main` (`cards.py`, PRs #50 and #51). Branch
the hub part off `main`; the app part off the hub branch.

## Goal

Riley says in chat "make me a card about Rust" and gets a card in the Cards
tab, written from his FreshRSS feeds first and from a web search when the feeds
have nothing on the topic. A short message in chat tells him when it is ready
and opens the card when tapped.

## Decided (Riley, Dec 19 2026, 10:52 to 11:10 AM; Dec 20 2026 where marked)

- How he asks (pick 1): in chat, "make me a card about Rust". A new chat tool,
  `make_card`, copying the pattern of `tools_feeds.py`, registered in
  `tools.py`.
- Source (pick 2): his FreshRSS feeds first, with the same 48 h lookback and
  the same candidate rules as `cards.py`. If the feeds have nothing on the
  topic, web search through the existing `tools_web.py` search. Full-page
  reading is blocked today (the hub has no Crawl4AI key), so web cards use
  search snippets only. The card's sources say so; page text is never faked.
- Where it lands (pick 1): saved to the Cards tab like hourly cards, plus a
  short line in chat linking to it. No pop-up, and it does not use the day's
  one 9+ pop-up slot.
- Model: the same as hourly cards (`cards_model` in `cards.py`, Qwen3.6).
- Gaming rule: while a game runs on Minty, no model call. The reply says it
  will make the card when he is done gaming.
- Reuse `cards.write_card` and `_ask_card_json`; no second card writer.
- Topic 1 (Dec 20, pick 1): how he gets from chat to the card. The tool runs
  inside the chat turn, and Minty runs one model job at a time, so the card is
  written after the reply. The reply says "On it". When the card is written,
  the hub adds a short chat message "Your card about <topic> is ready", and
  tapping it opens that card. This needs an app part.
- Topic 2 (Dec 20, pick 1): a request that cannot run yet is saved in
  Postgres. The watcher tries every minute, and makes the card once Minty is
  free. It survives hub restarts. After 12 h the hub gives up and posts one
  chat message saying it could not make the card.
- Topic 4 (Dec 20, pick 1): if another model is loaded (Smart or Flint mode),
  the request waits for it to unload on idle, like hourly cards. Nothing is
  swapped out without him. Auto and Fast use the cards model, so no wait.
- Topic 3 (Dec 20, pick 2): Undo on the chat reply. If the request is still
  waiting, Undo cancels it. If the card was already written, Undo archives it.
  Nothing is ever deleted.

## Where the code is

- Hub: new `hub/tools_cards.py` (copy `tools_feeds.py`; register in
  `tools.py` with `register_undo`). Request table: a new last step in
  `db.MIGRATIONS`. Writing the card: `hub/cards.py` (`write_card`,
  `_ask_card_json`, `minty_block_reason`). The loop: `CardWatcher` in
  `cards.py` (its `tick` already runs every `CASSINI_CARDS_WATCH_EVERY`
  seconds). Web fallback: `tools_web.py` (`web_search` with `read_top=0`).
  Posting its own chat message: `dreaming.py` line ~193 is the precedent.
  Protocol: `backend/hub/PROTOCOL.md`.
- App: `data/hub/HubProtocol.kt` (card `origin`, chat message that points at a
  card), `ui/chat/ChatScreen.kt` (an "Open card" row on that message),
  `ui/shell/JarvisApp.kt` (`cardsVm.openDeepById` already opens a card by id).
- Nix-forge: nothing for the code itself. The hub pin PR (phase 7) adds a short
  bullet to `docs/guides/jarvis-hub.md`.

## Steps

1. **Card origin and requests table.** One migration at the end of
   `db.MIGRATIONS`: add `cards.origin` (`hourly` default, or `command`), move
   the `UNIQUE (day, slot_hour)` rule so it only covers hourly cards (on-command
   cards can be many per day), and add `card_requests` (topic, chat, status
   `waiting`, `making`, `done`, `cancelled`, `gave_up`, `empty` (nothing found
   or the model's answer unusable; one chat message says so), card id, created
   and updated times). `get_card_slot` must only look at hourly cards, or an
   on-command card would block an hourly slot. Check: `tests/test_cards.py`
   still passes and a new test writes two on-command cards on one day.
2. **The `make_card` tool.** Takes `topic`. Saves a request, records one change
   (`card.request`) so the reply gets Undo, and returns right away so the reply
   can say "On it". It makes no model call inside the chat turn. Check: a test
   runs the tool and sees one waiting request and one change.
3. **Writing the card.** A request is handled by the cards watcher. Candidates
   come from FreshRSS first: unread, last 48 h, not used in the last 7 days
   (same rules as `write_card`), kept when the topic words appear in the title
   or text. If none, a web search with no page reading; each result becomes a
   candidate whose text is its snippet and whose source says "Web search,
   snippets only". The model call is `_ask_card_json`, with the same gaming and
   "Minty busy" checks (`minty_block_reason`). No `maybe_popup`. Check: tests
   for feed hit, feed miss then web hit, both empty, FreshRSS not set up.
4. **Waiting and giving up.** While the check says no, the request stays
   `waiting`. After 12 h it becomes `gave_up` and one chat message says so.
   The 12 h is a setting (`CASSINI_CARD_REQUEST_EXPIRY_HOURS`), not a number in
   code. Check: test with a fake hub where `is_gaming` is true asserts zero
   model calls and the request still waiting; a test with a fixed clock past
   12 h asserts the give-up message.
5. **The "ready" message.** When the card is written the hub broadcasts
   `cards.new` (so the Cards tab updates) and adds a chat message pointing at
   the card. Protocol text is written first in `PROTOCOL.md`. Check: test that
   the message is stored and broadcast with the card id.
6. **Undo.** `register_undo("card.request", ...)`: cancel when `waiting`,
   archive when a card exists. A request that is mid-write when Undo arrives
   ends up cancelled and its card, if any, archived. Check: tests for all three.
7. **App: open the card from chat.** The chat message with a card id (live
   `chat.reply` and `chat.history`) shows an "Open card" row with a TalkBack
   label; tapping opens the Cards tab on that card's full page, the same as a
   card pop-up notification does (`cardsVm.openDeepById`). Check: JVM test for the parser, Compose UI test compiled, then a run on
   the emulator.

## Tests

- Hub: `tests/test_card_requests.py` (new), plus the existing
  `tests/test_cards.py` unchanged. Includes the gaming rule: fake hub with
  `is_gaming` true, zero model calls, request still waiting.
- App: JVM tests for the chat message and card origin parsing; a Compose UI test
  for the "Open card" row (compiled by CI, run on the emulator for the screen).

## Not in this job

- Reading full web pages (no Crawl4AI key on the hub; web cards use snippets).
- A pop-up for these cards, or using the day's pop-up slot.
- The new card look: that is job 10.
- Cards from the chat history or from files.

## Open questions (ask Riley, don't pick)

None that block the build. First live cards (Dec 21 2026): matching now counts only
what the writer is shown (title, feed name, first 800 characters), title matches
first; a word further down once picked an off-topic item and the model made up
the link. Not tested on a device: a tap on "Open card" with a
real card (the row is covered by a Compose test that compiles in CI). Choices I made that Riley did not, for him to change
at "Looks right?": topic matching is by words in the title or text (not by the
model); an on-command card's label is "On request" with the topic he asked for;
asking again for a topic uses different articles because used sources are
skipped for 7 days.
