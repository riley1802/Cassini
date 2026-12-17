# Cassini roadmap: the next pieces, in order

The order follows Riley's build order from the plan (Dec 1): section 1 is
the hub, typed chat, sign-in and both phone models; section 2 is voice end
to end plus real data on the app screens, Tasks first. Brain dump came
later (Dec 8).

Each piece says whether an agent can start it alone. "Waits" means stop and
ask: see `open-picks.md`. The order of pieces inside a section is a
suggestion, not Riley's decision; when two pieces are both free, ask him
which first only if it matters.

## Section 1: hub, typed chat, sign-in, phone models

### 1.1 Desktop runs this repo's backend
- **Status: DONE (Nix-forge #118, #126; deployed Dec 17).**
- What: Nix-forge stops building its own copy of the hub, router and voice
  and pins this repo instead, in one Nix-forge PR. The same PR sets the
  hub's `JARVIS_SCHEDULE_TIMERS` (JSON list of `{unit, label, on_calendar}`
  read from the timers `lidarr-drive`, `message-router-train`,
  `restic-backups-desktop` and `nix-gc`) and adds `pkgs.systemd` to the
  hub's path, which the Schedule code needs.
- Done when: the live hub answers Tasks and Schedule messages, its tests run
  in Nix-forge's check, and the deploy is green.
- Waits: on pick 1 in `open-picks.md` (how Nix-forge reads this private
  repo), and Riley merges Nix-forge PRs.

### 1.2 A signed release with sign-in
- **Status: DONE (v0.4.1 on the Fold Dec 17).**
- What: raise `versionName` so the desktop signs a release with PRs 1 to 8
  in it. Then Riley installs it, sets his first PIN and adds a passkey.
- Waits: Riley says when. Agents never raise the version.

### 1.3 The hub talks to a real model
- **Status: DONE (#16: one model per chat mode through PolyStrata).**
- What: the live hub reports Flint `not_configured`. Point it at a model
  served by PolyStrata on Minty, so typed chat gets real answers with the
  real loading stages and the queued state (plan items 10 and 17).
- Waits: pick 2 (which model, and how it shares Minty with the overnight
  agent).

### 1.4 Speed check
- **Status: NOT CONFIRMED. `backend/hub/tests/test_speed.py` exists; no real numbers recorded in this folder.**
- What: the plan says that once the hub is built, run a profiler on it and
  fix any slow part. The target is Riley's: open the app and know "within
  200 milliseconds" that it's connected and the model is ready. Measure
  connect-to-`ready` and sign-in round trips against a hub built from this
  repo, then fix what's slow.
- Can start alone: yes, against a local hub in tests. Report real numbers.

### 1.5 Both phone models
- **Status: UNBLOCKED for the Fold test (decisions.md, pick 4). Smart is now Nanbeige4.3-3B, not Spark-X2.6-4B.**
- What: LFM3-1.7B (fast) and Spark-X2.6-4B (smart) on the phone. Each chat
  has a switch: Auto (the desktop router picks; default for new chats),
  Fast, Smart, Flint. When the desktop can't be reached, the phone model
  always tries to help, and what it can't handle waits in a queue for up to
  12 hours (plan item 7).
- Waits: the plan says each model first gets a speed and memory test on the
  Fold, and that test needs Riley's OK (pick 4). Riley also said on Dec 4
  that this build waits until later.

## Section 2: voice end to end and real data

### 2.1 Agent tasks
- **Status: UNBLOCKED (decisions.md, pick 3).**
- What: plan item 15. When Cassini sends work off, it shows a line in chat
  and a task in Tasks that can be expanded to see what the agent did. The
  hub already has a `task_events` table (added, status, deleted) but no
  message to read them, and the app has no expand view.
- Waits: pick 3 (what counts as Cassini starting work).

### 2.2 Brain dump
- **Status: UNBLOCKED: all details decided in `brain-dump.md`; confirm where the long-press lives now the orb is gone.**
- What: a record button in the app; dumps go to the hub; a daily hub job
  turns them into plans. See `brain-dump.md`.
- Waits: pick 5. The shape is decided, but every piece needs at least one
  open detail first.

### 2.3 Voice end to end
- **Status: TAP TO TALK DONE (#21, #26). Wake word and resume card not started.**
- What: plan item 14. Tap to talk; audio streams to the desktop's live
  speech-to-text (Nemotron Streaming); the reply is spoken with Chatterbox
  Turbo (`backend/voice`); whichever device was tapped last gets the mic and
  the reply. Always-listening with the "Cassini" / "Hey Cassini" wake word
  is a later goal, only once it's very reliable.
- Dec 13: Riley moved the wake word up in priority, after a strong foundation.
  Order (his pick): sections 1.1 to 1.3, then tap to talk, then the wake
  word, then the resume card. An early wake word reliability test on the Fold
  runs alongside the basics (not started). See `../neuro/decisions.md`
  items 20 to 22.
- Waits: nothing in the plan is open for tap to talk itself, but check
  pick 6 (how the agent tests on a real device) before claiming it works.

### 2.4 Make with real data
- **Status: UNBLOCKED (decisions.md, pick 7: Cassini's creations + saved prompts).**
- What: the Make tab is sample data. What it should hold for real isn't
  decided.
- Waits: pick 7.

## Section 3: Cassini as one brain (decided Dec 16; see `decisions.md`)

Order inside this section is not decided. Ask Riley.

### 3.1 Central model queue in the hub
- What: every job that wants a Minty model asks the hub's queue first;
  one job at a time, grouped by model; his live chat always first.
- Can start: yes. Widen `backend/hub/hub/flint.py`.

### 3.2 Problems file (self-fix loop)
- What: a complaint about Cassini goes to a problems file; Cassini asks
  "Want me to fix this tonight?"; his yes files that night's job; the PR
  waits for "merge".
- Can start: mostly. Which agent does the night fix is open now that the
  overnight agent is off.

### 3.3 Cassini's character
- What: one consistent personality and voice that knows him, used by every
  job.
- Waits: nothing written down yet about what the character is. Ask Riley.

### 3.4 Always-on connection
- What: foreground service with a permanent notification keeps the hub
  connection over Tailscale; notification-only token (decisions.md, pick 12).
- Can start: yes. Measure the Fold battery cost and report it.

### 3.5 Rename Jarvis to Cassini everywhere
- What: draft PR #23's plan.
- Waits: Riley said "Nothing now" (Dec 17); open details inside it.

## Later plan items (not started; each needs Riley's go)

- Memory: Postgres + pgvector; facts saved live during a conversation; a
  small core profile loads every time, the rest is searched when needed;
  "forget" deletes outright. Dreaming every night around 4 AM Central; it
  changes only harmless facts itself and suggests the rest. Raw transcripts
  kept 30 days. (Plan, "Memory and dreaming".)
- Attachments: non-text files go in a dated folder, linked to a database
  row (plan item 11).
- Email subagent (plan item 6).
- Flint's tools, each behind its switch in Settings (plan items 15 and 18).
- Phone control by the phone model (plan item 8).
- A Rules screen in Settings: "later goal once the system is more stable".
- Profiles for other people: a parked idea, not a plan.
- The neuro plan (Dec 9 2026): prompts, widgets, wrap-up, listening mode,
  quiet guesses, the 21-day observation, Compose desktop apps for Minty and
  Surface, and ActivityWatch. Plan only; the 22 chunks are in
  `docs/neuro/rollout.md`. Not started, and each chunk needs Riley's go.
  Picks 12 to 17 in `open-picks.md` block parts of it.
- A full styling polish pass on every screen, so it looks finished. A
  standing goal; it waits on Riley's go.
