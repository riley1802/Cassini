# Cassini: what exists (as of Dec 8 2026)

Checked against this repo's `main` (66bb1d0) and Nix-forge's `main` on
Dec 8 2026. Recheck before you rely on any line here: things move.

## The app (`app/`)

Kotlin + Jetpack Compose. Package `dev.riley.cassini`, minSdk 31,
targetSdk 36, compileSdk 37. `versionName` 0.3.0 (code 6).

| Piece | State |
|---|---|
| Screens | Chat (with voice orb), Tasks, Make, Schedule; drawer, sessions sheet, settings sheet. Look as Riley picked it (`docs/app-design.md`). |
| Add to chat | Camera, photos and files work: picks are copied into app storage and sent with the message. No storage or camera permissions. |
| Sign-in | First PIN, PIN, passkey (Credential Manager), lockout handling, resume token kept in memory only. The whole app sits behind sign-in. |
| Hub connection | One WebSocket to the hub (`data/hub`), typed chat through the hub. Messages the router sends to the phone get an honest note: the phone models aren't in the app yet. |
| Tasks | Real data through the hub: agent work plus Riley's own to-dos (add, tick with the ring, swipe left to delete, Undo for 5 s). Only his own to-dos can be deleted; any task can be ticked. |
| Schedule | Real data through the hub: items Riley adds (plus button: Reminder, Due date, Session) and the desktop's four timers as automatic runs. Swipe with Undo removes his items. Shows 7 days. |
| Schedule alerts | Phone alarms: reminders at their time, sessions 10 min early, due dates 8 PM the night before and 9 AM on the day, all-day items 9 AM. Desktop runs never alert. |
| Make | Sample data only. |
| Settings | Groups: Account, Devices, Notifications, Voice, Flint's tools (an on/off switch per tool: web search, files and notes, homelab control, email search and read), Privacy, then Sign out. No Usage row. The switches are saved in the app only; nothing reads them yet. |
| Channels | Every chat and message carries a channel id; only "Everything" exists. |
| Voice | The orb and the "Voice · 4:12" pill are UI only. No audio yet. |
| Phone models | Not in the app. |
| Brain dump | Nothing yet. See `brain-dump.md`. |

Tests: 106 JVM unit tests on `main` (last counted Dec 4). On-device Compose
tests in `app/src/androidTest` compile in CI; they have not been run on a
device or emulator by an agent yet.

## Releases

- `.github/workflows/build.yml` builds every push unsigned and runs the unit
  tests. When `main` has a `versionName` with no release yet, the desktop
  runner signs it and publishes GitHub Release `v<version>`.
- The only release is **v0.3.0** (Dec 2). It has **no sign-in and no hub
  connection**: everything since (PRs 1 to 8) is unreleased. Riley has v0.3.0
  on his Fold.
- Next release happens when Riley says to raise the version. Agents don't.

## The backend (`backend/`)

| Folder | What | State |
|---|---|---|
| `hub/` | FastAPI async + Postgres/pgvector. Sign-in, chat, the queue to Flint with its loading stages, Tasks, Schedule. Protocol in `hub/PROTOCOL.md`. | Code and tests here (all passing in CI on `main`). |
| `router/` | SetFit (mpnet) message router: phone model or Flint. | Code here. |
| `voice/` | Chatterbox Turbo text-to-speech with Cassini's voice sample. | Code here. |

**Important:** the desktop does not run this repo's backend yet. Nix-forge
still builds the hub from its own older copy in
`modules/services/jarvis-hub/`, which has no `schedule.py` and no Tasks or
Schedule handlers. So Tasks and Schedule only work against a hub built from
this repo (tests), not against the live hub. Switching Nix-forge to pin this
repo is roadmap step 1, and it waits on an open pick (how Nix-forge reads
this private repo).

### Live on the desktop (checked Dec 4)

- Hub at `wss://nixos.taile9f484.ts.net:8443/v1/ws` (tailnet only),
  `/v1/health` returns 200. Flint reports `not_configured`: the live hub has
  no Flint address set.
- Passkey file: Funnel serves only `/.well-known/assetlinks.json` (443 to
  127.0.0.1:8097), with the package `dev.riley.cassini` and the release key's
  fingerprint. A guard turns Funnel off if that file isn't what's served.
- Postgres with pgvector, the release signing key and the signing runner.

## Models (Minty, PolyStrata)

PolyStrata on Minty (port 8090, tailnet) serves an OpenAI-compatible API and
loads one model at a time: Qwen4-35B-A3B (coding; 256K, 512K and 1M
variants), Qwen3.6-35B-A3B (prose, image input, 128K), and Flint. Riley kept
Flint as an option on Dec 5. Which of these the hub calls is an open pick.

## The overnight build agent (the agent reading this)

Riley's picks so far (Dec 7 to 8): Qwen Code on Minty; a systemd timer on
Minty starts it; Qwen4 at 512K for building; after each task, Qwen3.6 at 128K
reads the run's log and result files and writes that task's report for
Riley. The timer itself is not built yet (Dec 8).
