# Cassini hub WebSocket protocol

One WebSocket per app, `wss://nixos.taile9f484.ts.net:8443/v1/ws`, over
the tailnet only (Tailscale Serve; nothing outside the tailnet reaches it).
Every frame is one JSON object with a `type`. Ids are UUID strings.

## On connect

The hub sends `ready` straight away, from state it already holds:

```json
{"type": "ready", "hub": "ok", "flint": "asleep", "auto_phone_model": "fast",
 "auth": {"signed_in": false, "pin_set": true, "pin_locked_until": null,
          "passkey": {"on": true, "count": 1}},
 "server_ms": 0.4}
```

Then the app signs in. Until it has, the hub answers only `ping` and the
`auth.*` messages below; anything else gets `error` with
`"reason": "sign_in_first"`, and no events (chat, Flint's state) are sent
to that connection.

A sign-in lasts until the app closes. `auth.ok` carries a `resume_token`:
keep it in memory only (never on disk, so closing the app ends it), and on
a reconnect send `auth.resume` with it before anything else. If it comes
back `resume_expired`, show the sign-in screen. The hub forgets a token
that hasn't been used for 24 hours. Send `auth.signout` to end it early.

## Signing in

| app sends | fields | hub answers |
|---|---|---|
| `auth.pin.first` | `pin` (4 digits) | only while no PIN exists (`pin_set: false`): sets it and signs in, `auth.ok`. Once a PIN exists: `auth.fail` `pin_set` |
| `auth.pin` | `pin` | `auth.ok`, or `auth.fail` |
| `auth.resume` | `token` | `auth.ok` with `resumed: true` and the same token, or `auth.fail` `resume_expired` |
| `auth.signout` | | `auth.signed_out`; the token stops working |
| `auth.passkey.start` | | `auth.passkey.options` with `options`: pass it as `requestJson` to Credential Manager's `GetPublicKeyCredentialOption` |
| `auth.passkey.finish` | `credential`: the JSON object Credential Manager returned (`PublicKeyCredential.authenticationResponseJson`, parsed) | `auth.ok`, or `auth.fail` |

Adding a passkey (signed in only, usually right after the PIN on the phone):

| app sends | fields | hub answers |
|---|---|---|
| `passkey.add.start` | | `passkey.add.options` with `options`: pass it as `requestJson` to `CreatePublicKeyCredentialRequest` |
| `passkey.add.finish` | `credential` (`registrationResponseJson`, parsed), optional `name` (e.g. "Fold 7") | `passkey.added` with `id`, `name`; or `auth.fail` |

Each `*.start` gives one challenge, good for 5 minutes and one `*.finish`.

`auth.ok`: `{"type": "auth.ok", "method": "pin" | "passkey", "resumed": false, "resume_token": "..."}`.

`auth.fail`: `{"type": "auth.fail", "for": <the message type>, "reason": ...}`
with, by reason:

| reason | extra fields | meaning |
|---|---|---|
| `wrong_pin` | `tries_left` | wrong PIN; after 10 in a row the PIN locks |
| `locked` | `locked_until` (ISO time), `tries_left: 0` | 10 wrong tries: locked for 15 minutes, even for the right PIN. Then 10 fresh tries |
| `bad_pin` | `text` | not 4 digits; not counted as a try |
| `no_pin` | `text` | no PIN set yet: use `auth.pin.first` |
| `pin_set` | `text` | `auth.pin.first` after a PIN exists |
| `passkey_off` | `text` | the hub has no app signing key set yet; use the PIN |
| `no_passkeys` | `text` | no passkey added yet; sign in with the PIN and add one |
| `resume_expired` | `text` | the resume token is unknown, signed out, or unused for 24 hours: sign in again |
| `passkey_failed` | `text` | the passkey answer didn't check out (wrong app signature, no fingerprint, unknown key, old challenge) |

Passkeys need the app signed with one fixed key whose SHA-256 fingerprint
the hub knows (`passkey.appCertSha256` in jarvis-hub.nix); the relying party
is `nixos.taile9f484.ts.net`, and Google checks it against
`https://nixos.taile9f484.ts.net/.well-known/assetlinks.json`.

`flint` is one of `ready`, `asleep`, `loading`, `busy`, `unreachable`,
`not_configured`, `unknown`. It changes later as `flint.state` events.

## Models on Minty (Dec 15 2026)

The models run under PolyStrata on Minty (port 8090), which holds one model
at a time. The hub's `CASSINI_MODE_MODELS` (the older name `JARVIS_MODE_MODELS` still works; every hub setting has moved from `JARVIS_` to `CASSINI_` the same way) names a model for each chat mode;
Riley's picks: **Auto** and **Fast** Qwen3.6 (prose), **Smart** Qwen4,
**Flint** Flint. A mode with a model is answered by the hub on Minty, so its
`route` is `flint`: the name now means "the hub's model on Minty", whichever
model that is (the `model` field says which). A mode left out keeps its old
way: the phone for Fast and Smart, the router for Auto.

`loading` is real here too: the hub reads PolyStrata's `/v1/status`, and a
mode whose model is not the loaded one shows Loading model while PolyStrata
switches. An answer with no text is sent as `chat.error`.

## App to hub

| type | fields | meaning |
|---|---|---|
| `chat.send` | `client_id` (the app's own id for this message, for resends), `text`, optional `chat_id` (omit for a new chat), optional `mode`, optional `channel` (`"everything"` default, or `"health"`) | one of Riley's messages |
| `chat.history` | optional `before`, optional `limit` (1 to 100, default 30), optional `id`, optional `channel` (`"everything"` default, or `"health"`) | a page of older messages for that channel, answered with `chat.history`. `before` is a time with a zone ("2026-12-17T01:02:03Z": where the app's own list starts) or the `next` of an earlier page. Without it, the newest messages come back |
| `chat.mode` | `chat_id`, `mode` | the per-chat switch |
| `phone.reply` | `reply_to` (the hub's id of Riley's message), `model` (`fast`/`smart`), `text` | the phone model's answer |
| `tasks.list` | | answered with `tasks` |
| `task.add` | `client_id`, `title` (up to 500 characters), optional `note` (up to 2000) | one of Riley's own to-dos; answered with `task.ack` |
| `task.done` | `id`, optional `done` (default `true`) | tick a task done; `done: false` puts it back as it was before it was ticked |
| `task.delete` | `id` | delete one of Riley's own to-dos (`owner: riley`); an agent's task can't be deleted |
| `schedule.list` | optional `days` (1 to 62, default 7) | answered with `schedule`: today and the next `days - 1` days |
| `schedule.add` | `client_id`, `kind` (`session`/`due`/`reminder`), `title`, `date` (`YYYY-MM-DD`), optional `time` (`HH:MM`, 24-hour), optional `detail` | answered with `schedule.ack` |
| `schedule.delete` | `id` | delete an added item; automatic runs can't be deleted |
| `tool.undo` | `id` (change id from `chat.reply`'s `changes`) | undo a change Cassini made while answering; restores the `before` state from `tool_changes` and broadcasts `tool.undone` |
| `health.sync` | `records`: list of `{kind` (`steps`/`sleep`/`heart_rate`), `external_id`, `title`, optional `detail`, `value`, `unit`, `date`, `time`, `logged_at}` | idempotently import Health Connect readings from the phone (`source: health_connect`) |
| `health.get` | optional `date` (`YYYY-MM-DD`, default today) | request a day's Health plan, logged items, and check-ins; answered with `health.day` |
| `health.log.add` | `client_id`, `kind` (`meal`/`snack`/`water`/`med`/`note`), `title`, optional `detail`, `value`, `unit`, `date`, `time` | log a quick health button entry from the app; answered with `health.log.ack` and broadcasts `health.day` |
| `health.meds.get` | optional `limit` (1 to 20, default 8) | the meds ever logged, newest first, one per name (ignoring case), whoever logged them (button, chat or sync); answered with `health.meds` |
| `cards.list` | | answered with `cards`: active cards, newest first |
| `cards.archive` | `id` | archive one card (nothing is deleted); broadcasts `cards.changed` |
| `cards.archived` | optional `before`, optional `limit` (1 to 50, default 20) | a page of archived cards, newest first; answered with `cards.archive` |
| `cards.deep` | `id` | returns the cached deep page, or writes it; sends `cards.deep.progress` then `cards.deep` |
| `ping` | optional `t` | answered with `pong` and the same `t` (also before sign-in) |

`mode` is `auto`, `fast`, `smart` or `flint`. A new chat starts on `auto`.
A `chat.send` with a `mode` also sets the chat's switch; without one, the
chat's own switch is used.

`task.add` and `schedule.add` are safe to resend with the same `client_id`,
like `chat.send`: the answer comes back with `"duplicate": true`.

For Undo after a delete, the app holds the delete for a few seconds and
sends `task.delete` only once Undo has passed; the hub keeps no undo of its own.

Resending a `chat.send` with the same `client_id` (after a dropped
connection) is safe: the hub answers the same `chat.ack` with
`"duplicate": true` and does nothing again.

## Hub to app

| type | fields | meaning |
|---|---|---|
| `chat.history` | `channel` (`"everything"` / `"health"`), `messages` (oldest first: `id`, `chat_id`, `author`, `text`, `at`, and `card_id` on a message that points at a card), `next` (pass it as `before` for the page before; null when there is nothing older), `id` when the request had one | one page of that channel's stored messages |
| `chat.ack` | `client_id`, `chat_id`, `channel`, `message_id`, `route` (`phone`/`flint`), `model` (`fast`/`smart` for the phone; for `flint`, the model on Minty, e.g. `qwen3.6-35b-a3b-ud-q3_k_m`, or null), `route_by` (`router`/`riley`) | stored, and where it goes. `route: phone` means: answer it on the phone with `model`, then send `phone.reply` |
| `chat.message` | as `chat.ack` plus `text` | another device sent a message |
| `flint.stage` | `message_id`, `channel`, `stage`, (`position` when queued), `model` (when the mode names one) | see below |
| `chat.delta` | `message_id`, `channel`, `text` | the next piece of Flint's answer |
| `chat.reply` | `chat_id`, `channel`, `reply_to` (null for hub-initiated messages such as the morning dreaming summary), `message_id`, `author` (`flint`/`phone-fast`/`phone-smart`/`dreaming`), `text`, `model` (the model on Minty that wrote it, when the mode names one), optional `dates` (`YYYY-MM-DD` dates of old hits used to answer, when the search tool found any), optional `changes` (list of `{id, kind, summary, undone}` for tool mutations made while answering or dreaming), optional `card_id` (the message points at a card: the "ready" message for a card asked for in chat; the app shows an Open card row) | a finished answer or hub-initiated summary, to every connected device |
| `tool.undone` | `id`, `kind`, `summary` | a change from `chat.reply`'s `changes` was undone, to every connected device |
| `chat.mode` | `chat_id`, `mode` | a chat's switch changed |
| `flint.state` | `state` | Flint's state changed |
| `chat.error` | `text`, `channel`, and `client_id` or `message_id`, `chat_id` | something went wrong; `text` is written to be shown to Riley as is |
| `tasks` | `items`: tasks | every task not deleted: all open ones, and those done in the last 14 days, newest change first |
| `task.ack` | `client_id`, `task`, (`duplicate`) | the to-do is stored, to the device that added it |
| `task.changed` | `task` | a task was added on another device, or its status changed, to every device |
| `task.deleted` | `id` | to every device |
| `schedule` | `from`, `to` (dates), `automatic` (`ok`/`unavailable`/`off`), `items`: schedule items | items in date order; on each day, ones with no time first |
| `schedule.ack` | `client_id`, `item`, (`duplicate`) | stored, to the device that added it |
| `schedule.changed` | `item` | added on another device |
| `schedule.deleted` | `id` | to every device |
| `health.synced` | `count`, `entries` | confirms `health.sync` records were stored or updated idempotently |
| `health.day` | `date`, `plan` (planned items), `logs` (logged items), `checkins` | today's (or requested date's) health plan, logged items, and check-ins |
| `health.log.ack` | `client_id`, `entry` | confirms `health.log.add` was stored (`source: button`) |
| `health.meds` | `meds` (newest first: `title`, `last_at`) | the answer to `health.meds.get`: the Med sheet's list. Undone (deleted) entries are not counted |
| `health.checkin` | `id`, `kind` (`meal`/`water`), `title`, `body`, `date`, `sent_at` | a spaced health check-in alert when food or water hasn't been logged for the configured gap and no non-health Schedule item is active |
| `cards` | `items`: cards, `freshrss` (`ok` / `not_set_up`) | active cards, newest first |
| `cards.changed` | `card` | a card was archived, to every device |
| `cards.archive` | `items`: cards, `next` (pass it as `before` for the next page; null when there is nothing older) | one page of archived cards |
| `cards.new` | `card` | a new card was written, to every device |
| `cards.popup` | `id`, `title`, `summary`, `score` | a card scored 9 or 10 and is the one pop-up for this America/Chicago calendar day |
| `cards.deep.progress` | `id`, `stage` (`writing`) | the hub is writing the deep page |
| `cards.deep` | `id`, `markdown` (or null), `cached`, optional `error`, optional `gaming` | the deep page, or why it couldn't be written. `gaming: true` means a game is running on Minty and no model was loaded |
| `error` | `for`, `client_id`, `id` (when the message had one), `text`, (`reason: sign_in_first` before sign-in) | the app sent something the hub can't take; `text` can be shown as is |

## Flint's stages

In order, each one only when the hub saw it happen:

| stage | seen when | show |
|---|---|---|
| `queued` | another job is using Flint (`position` 1 is "you're next") | Queued, you're next |
| `starting` | the hub is asking Minty for Flint | Starting |
| `server_up` | llama-server on Minty answered | Server up |
| `loading` | llama-server said the model was asleep or still loading | Loading model |
| `ready` | the first piece of the answer arrived | Ready |
| `thinking` | Flint is reasoning (the reasoning text isn't sent) | Thinking |
| `searching` | Flint called `search_history` and the hub is searching | Searching old messages |
| `writing` | Flint is writing; `chat.delta` follows | (the text itself) |

When Flint is already loaded, `loading` is skipped. If Minty doesn't
answer within 30 s, `chat.error` says so.

## Tasks

A task:

```json
{"id": "uuid", "title": "Buy milk", "note": null, "status": "todo",
 "owner": "riley", "by": "riley",
 "created_at": "2026-12-03T20:30:00+00:00", "updated_at": "...", "done_at": null}
```

`owner` is whose work it is: `riley` for his own to-dos, or an agent's id
(`flint`, `hub`, ...) for work an agent is doing. `by` is who added it.
Riley adds his own to-dos from the app; agents' tasks are added by the
hub's own code, not over the socket.

| status | shown as |
|---|---|
| `todo` | one of Riley's to-dos, not done yet |
| `needs_input` | an agent needs Riley's answer |
| `ready_for_review` | an agent's work is ready for Riley to look at |
| `working` | an agent is on it |
| `waiting` | waiting on someone else |
| `done` | done |

## Schedule

An item:

```json
{"id": "uuid", "kind": "reminder", "title": "Voice samples", "detail": null,
 "date": "2026-12-04", "time": "15:15", "by": "riley"}
```

`date` and `time` are Riley's local time (the hub's time zone), as the app
shows them. `time` is null for an all-day item, such as a due date.

`kind` is `session` (a planned session), `due` (a due date), `reminder`, or
`automatic`: one run of a timed job on the desktop. Automatic runs aren't
stored; the hub asks systemd when each timer it is set to show fires next
(`CASSINI_SCHEDULE_TIMERS`). Their `id` is `run:<unit>:<date>T<time>`, they
carry `unit` (the timer's name) and `by: desktop`, and only runs still to
come are listed. `automatic` on `schedule` is `off` when no timers are set,
and `unavailable` when one couldn't be read; the rest are still listed.

## Cards

A card:

```json
{"id": "uuid", "day": "2026-12-19", "slot_hour": 15, "slot_label": "3 PM",
 "topic": "homelab", "status": "active", "title": "...", "summary": "...",
 "source_items": [{"title": "...", "url": "https://...", "feed": "...", "published": "..."}],
 "deep_page": null, "notable": false, "score": 7, "origin": "hourly",
 "created_at": "2026-12-19T21:00:00+00:00", "archived_at": null}
```

`day` is the card day in America/Chicago: midnight (hour 0) belongs to the
day that started at 10 AM. `status` is `active` or `archived`. Archive never
deletes. `score` is 1 to 10 from the same model call that wrote the card.
A card pops up (`cards.popup`) only if `score` is 9 or 10, and at most once
per America/Chicago calendar day. The hub stores that day's pop-up so a
restart cannot send a second one.

`origin` is `hourly` (one per day and hour) or `command` (asked for in chat; any
number per day). A `command` card has `slot_label` "On request", `topic` is what
Riley asked for, its `score` never pops up and never uses the day's pop-up, and
its `slot_hour` is just the local hour it was written.

### Cards on command

"Make me a card about Rust" in chat runs the `make_card` tool, which saves a
request and returns at once (no model call inside the chat turn; Minty runs one
model job at a time). The reply carries one change (`kind` `card.request`) with
Undo. The cards watcher then works on waiting requests, oldest first, on its
usual tick:

1. If a game is running on Minty, or another model is loaded, nothing is
   called; the request stays `waiting`.
2. His unread FreshRSS items from the last 48 h (not used in any card in the last
   7 days) whose title or text contain every word of the topic. If there are
   none, a web search; each result's snippet is the only text (no page is read),
   and the card's source `feed` says "Web search (snippets only)".
3. The same writer as hourly cards picks and writes the card. The hub sends
   `cards.new`, then a `chat.reply` (`author` `flint`, `reply_to` null) with
   `card_id` set: "Your card about Rust is ready: ...".
4. Nothing found, or the model's answer unusable: one `chat.reply` says why and
   the request ends (`empty`). After `CASSINI_CARD_REQUEST_EXPIRY_HOURS` (12) of
   waiting, one `chat.reply` says the hub stopped trying (`gave_up`).

Undo (`tool.undo`) cancels a request that has not produced a card, or archives
the card (`cards.changed`) if it was already written. Nothing is deleted.

`freshrss` on `cards` is `not_set_up` when `CASSINI_FRESHRSS_PASSWORD_FILE` is
unset; the hub then writes no cards.

## Voice

Tap to talk. The phone streams Opus to the hub; the hub streams it to
speech-to-text and speaks the reply back on the device that tapped last.
`CASSINI_STT_URL` (default `http://127.0.0.1:8089`) and `CASSINI_TTS_URL`
(default `http://127.0.0.1:8092`).

One signed-in session has one voice device: the connection that sent the
latest `voice.start`. A `voice.clip` claims it too, because that turn
replaces a stream the phone already lost. A later `voice.start` from
another device moves it. `voice.say` goes only to that connection. Every
device still gets the text (`chat.ack`, `chat.message`, `chat.delta`,
`chat.reply`).

Binary WebSocket frames after `voice.start`, and before `voice.stop`, are
that turn's Opus packets, in order. They are the raw packets (no Ogg),
16 kHz mono, the same bytes the phone's encoder produced.

### App to hub

| type | fields | meaning |
|---|---|---|
| `voice.start` | `client_id`, optional `chat_id`, optional `mode`, optional `channel` (`"everything"` default, or `"health"`) | starts a turn. This connection becomes the voice device |
| `voice.stop` | `client_id` | he tapped again, or about 3 s of silence on the phone |
| `voice.clip` | `client_id`, optional `chat_id`, optional `mode`, optional `channel` (`"everything"` default, or `"health"`), `packets` (list of base64 Opus packets, the whole turn) | sent after a dropped stream, on reconnect, instead of the stream. This connection becomes the voice device |
| `voice.text` | `client_id`, `text`, optional `chat_id`, optional `mode`, optional `channel` (`"everything"` default, or `"health"`) | a turn the phone already transcribed itself (on-device speech-to-text). This connection becomes the voice device, and the hub handles `text` like `chat.send` with this `client_id` (same `chat.ack`, routing, duplicate handling), and speaks the reply here. No audio goes to the hub and speech-to-text on the desktop is not used |
| `voice.hush` | | tapped the orb while it was talking. Stop speaking now |

`client_id` is the same kind of id as `chat.send`: resending a turn with
the same `client_id` is safe. The hub answers the same `chat.ack` with
`"duplicate": true` and does not transcribe or answer again.

### Hub to app

| type | fields | meaning |
|---|---|---|
| `voice.partial` | `client_id`, `text` | live words. They may change as he keeps talking |
| `voice.final` | `client_id`, `text` | the transcript. Then the hub handles `text` exactly like `chat.send` with this `client_id` (same `chat.ack`, routing, duplicate handling) |
| `voice.say` | `message_id` (the reply's), `seq` (0, 1, 2, …), `audio` (base64 Ogg Opus of one sentence), `last` (true on the final sentence) | spoken reply, only to the voice device, one sentence at a time |
| `voice.error` | `client_id` when known, `text` (shown to Riley as is), `reason` | the turn or the voice failed. `reason` is `busy`, `stt_down`, `tts_down` or `empty` |

The reply is cut into sentences as it arrives (Flint's `chat.delta`, or a
whole `phone.reply`). A sentence ends at `.` `!` or `?` followed by a space
or the end of the reply. Decimals (`3.5`) and `Mr.` `Dr.` `e.g.` `i.e.` do
not end one. A code block is not spoken: the hub says "I put the code on
screen." once instead. `voice.hush` stops further `voice.say` for that reply
and drops sentences still queued. The text reply keeps going.

| what happened | hub sends | chat message |
|---|---|---|
| speech-to-text is busy (`error: busy`) | `voice.error` `reason: busy` | nothing |
| speech-to-text is down, not ready, or no final within 10 s | `voice.error` `reason: stt_down` | nothing |
| the final text is empty | `voice.error` `reason: empty` | nothing |
| no audio packet for 20 s after `voice.start` | `voice.error` `reason: empty`, and the hub closes its speech-to-text stream | nothing |
| a second `voice.start` or `voice.clip` on the connection, or the connection closing, before `voice.stop` | the earlier turn is ended and its speech-to-text stream closed | nothing |
| the voice service is down or refuses a sentence | the text reply as usual (`chat.delta` / `chat.reply`), and `voice.error` `reason: tts_down` once | the reply is stored and sent |
