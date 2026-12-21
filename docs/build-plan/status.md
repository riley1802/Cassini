# Cassini: what exists (as of Dec 17 2026)

Updated Dec 17 2026 against this repo's `main` (a5de653), the Dec 17
deploy of Nix-forge `main` (ef9f191) and Riley's own checks on the Fold.
Lines not changed since Dec 8 are marked (Dec 8). Recheck before you rely on any line here: things move.

## Dec 21 2026: cards on command are live (job 9)

- "Make me a card about X" in chat saves a request; the hub writes the card
  after the reply, from his unread FreshRSS items first, then a web search.
  PRs #54 to #57; hub pinned and deployed (Nix-forge #146, #147, #149),
  database at step 15.
- Release **v0.6.2** (code 15) is published: it adds the "Open card" button on
  the "card is ready" chat message. Not yet installed on the Fold.
- Checked live: a card for "Linux" was written, with no pop-up, and the ready
  message linked to it. That card predates the matching fix in #57, which has
  not had a live run. "Open card" has not been tapped on a device.
- Web search is down: SearXNG's Brave, DuckDuckGo and Startpage engines were
  blocked (too many requests, CAPTCHA) on Dec 20.
- FreshRSS has 104 starting feeds (Nix-forge #148).

## The app (`app/`)

Kotlin + Jetpack Compose. Package `dev.riley.cassini`, minSdk 31,
targetSdk 36, compileSdk 37. `versionName` 0.4.1 (code 10).

| Piece | State |
|---|---|
| Screens | Chat (no orb since #29: talk is the message-box mic, with mute/talk/end in the call row), Tasks, Cards, Schedule; drawer, sessions sheet, settings sheet. Look as Riley picked it (`docs/app-design.md`). |
| Add to chat | Camera, photos and files work: picks are copied into app storage and sent with the message. No storage or camera permissions. |
| Sign-in | First PIN, PIN, passkey (Credential Manager), lockout handling, resume token kept in memory only. The whole app sits behind sign-in. |
| Hub connection | One WebSocket to the hub (`data/hub`), typed chat through the hub. Messages the router sends to the phone get an honest note: the phone models aren't in the app yet. |
| Tasks | Real data through the hub: agent work plus Riley's own to-dos (add, tick with the ring, swipe left to delete, Undo for 5 s). Only his own to-dos can be deleted; any task can be ticked. |
| Schedule | Real data through the hub: items Riley adds (plus button: Reminder, Due date, Session) and the desktop's four timers as automatic runs. Swipe with Undo removes his items. Shows 7 days. |
| Schedule alerts | Phone alarms: reminders at their time, sessions 10 min early, due dates 8 PM the night before and 9 AM on the day, all-day items 9 AM. Desktop runs never alert. |
| Cards | Hourly cards from the hub. Cards took Make's place in the bottom bar (Riley, Dec 19 2026). |
| Settings | Groups: Account, Devices, Notifications, Voice, Flint's tools (an on/off switch per tool: web search, files and notes, homelab control, email search and read), Privacy, then Sign out. No Usage row. The switches are saved in the app only; nothing reads them yet. |
| Channels | Every chat and message carries a channel id; only "Everything" exists. |
| Voice | Tap to talk works end to end (#21, #26): audio streams to the hub's Nemotron speech-to-text, live words show while he talks, the text sends right away, and the reply is spoken sentence by sentence. A tap during a spoken reply stops it and listens. Riley tested the voice-jam fix on the Fold Dec 17: "they both work". Not yet seen on the Fold: the talk button during a spoken reply. The voice pill fits the 360 dp cover screen. |
| Chat | Markdown in replies, a status line per reply (#19), a hub connection dot banner (blue, then rose after 1 s, red after 3 s; rose and red not seen on the Fold yet), and pull down to load older messages from the hub (#28; tested by Riley Dec 17). |
| Phone models | Not in the app. |
| Brain dump | Nothing built; every detail decided. See `brain-dump.md`. |

Tests: 146 JVM unit tests and 107 hub pytest tests on `main` (counted by `@Test` and `def test_` lines Dec 17, not run). On-device Compose
tests in `app/src/androidTest` compile in CI; they have not been run on a
device or emulator by an agent yet.

## Releases

- `.github/workflows/build.yml` builds every push unsigned and runs the unit
  tests. When `main` has a `versionName` with no release yet, the desktop
  runner signs it and publishes GitHub Release `v<version>`.
- Latest release: **v0.4.1** (Dec 17), installed on the Fold Dec 17 (signed
  release, sign-in checked by Riley: "looks good").
- Next release happens when Riley says to raise the version. Agents don't.

## The backend (`backend/`)

| Folder | What | State |
|---|---|---|
| `hub/` | FastAPI async + Postgres/pgvector. Sign-in, chat, chat history, the queue to Minty's models with loading stages, Tasks, Schedule, voice. Protocol in `hub/PROTOCOL.md`. | Live on the desktop. |
| `router/` | SetFit (mpnet) message router: phone model or Minty. | Code here. |
| `voice/` | Chatterbox Turbo text-to-speech with Cassini's voice sample. | Live (spoken replies). |

### Live on the desktop (checked Dec 17)

- The desktop runs this repo's backend: Nix-forge pins it (#126 deployed Dec 17
  at ef9f191; "Deployed; system matches; no failed units").
- Hub at `wss://nixos.taile9f484.ts.net:8443/v1/ws` (tailnet only); health ok,
  `jarvis-hub` and `nemotron-speech` active.
- Speech-to-text: Nemotron Speech Streaming EN 0.6B under NeMo 3.0.0 on the
  RTX 3050, fp32, 3 GB cap, service `nemotron-speech` on port 8089.
- When the app signs in, the hub asks PolyStrata to load Auto's model (#20),
  skipped if another model is already loaded.
- Passkey file on Funnel, Postgres with pgvector, the release signing key and
  the signing runner (Dec 8).

## Models (Minty, PolyStrata)

PolyStrata on Minty (port 8090, tailnet) serves an OpenAI-compatible API and
loads one model at a time: Qwen4-35B-A3B (coding), Qwen3.6-35B-A3B (prose,
images, 128K) and Flint. The hub uses one model per chat mode (#16); Auto
uses Qwen3.6. Phone models picked but not in the app: Fast LFM3-1.7B, Smart
Nanbeige4.3-3B (Dec 15).

## Builders

The overnight build agent (Qwen Code on Minty) is **off** since Dec 16, at
Riley's ask. From Dec 17 he plans by day and builds by night himself, with
his local models on Minty and Gemini CLI. The guides in this folder apply to
any agent he hands a plan to.
