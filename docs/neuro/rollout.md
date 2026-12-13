# 30-day rollout (rebuilt Dec 9 2026 around Riley's decisions)

**Plan only.** Nothing starts until Riley says go for that chunk, and a chunk
that needs an open pick stops there and asks (picks 12 to 17 in
`../build-plan/open-picks.md`; pick 1 and pick 2 there also gate this).

How to read it:

- **Night** = a build for the overnight agent (one PR, tests, a report). **You** =
  Riley's own time. Time estimates are estimates, not measurements.
- Every chunk that adds a service or anything on a device also writes its guide
  in this repo's `docs/` and a short entry in Nix-forge's `master-user-guide.md`
  pointing at it, in the same PR.
- Each chunk has a **Check**. A chunk is not done until the check ran and its
  real output is in the PR description. Say plainly what was only compiled.
- Anything needing root uses `pkexec`, never `sudo`.
- No orange or amber in any new screen, widget or status colour.

## Week 1: get the base live

| # | Who / time | What | Check |
|---|---|---|---|
| 1 | Night. Needs pick 1 | Desktop runs this repo's backend (roadmap 1.1). | Live hub answers Tasks and Schedule messages; Nix-forge's check runs the hub tests |
| 2 | Night. Needs pick 1 | Move the NixOS module definitions for hub, router and voice into this repo as flake outputs. Nix-forge imports them and supplies secrets, ports and machine values. | Desktop rebuilds from the pinned repo with no behaviour change |
| 3 | You, 30 min | Put the communication profile (`communication-profile.md`) into the hub's system prompt and the agent brief. | Three test prompts; each reply leads with the answer and ends in one action |
| 4 | Night | Restructure the repo into Gradle modules: shared UI, Android app, desktop app. No new features. | The 106 existing unit tests and the on-device test compile still pass; the Fold app looks identical |
| 5 | You, 1 hr. Riley raises the version | Release with sign-in; install on the Fold; set PIN and passkey (roadmap 1.2). | App signs in and chat reaches the live hub |
| 6 | Night | Desktop app for Minty and the Surface: PIN sign-in, chat, Tasks, Schedule. Same shared screens. | Signs in from Minty over Tailscale; a message sent there shows on the Fold |
| 7 | Night | ActivityWatch as one central server on the desktop; Minty and Surface report to it, including the browser-tab watcher; atuin and git hooks; Claude Code logs ingested. | Opening a new tab on Minty shows a row from that host in seconds |

## Week 2: prompts and capture

| # | Who / time | What | Check |
|---|---|---|---|
| 8 | Night | Separate `neuro` Postgres schema and role (events, prompts, acks, guesses). First confirm whether the disk is encrypted. | Row counts rise; the role cannot read other schemas |
| 9 | Night. Needs pick 12 | **Now** and **Digest** lanes in the Android app and the desktop tray. Buttons: done, snooze, pause 2 h. Acks write to the hub. | A test prompt breaks through Do Not Disturb; each button writes a row |
| 10 | You, 1 hr | Fold work mode that lets through only the Cassini app, calls and alarms. | A Mattermost message stays silent; a Cassini prompt gets through |
| 11 | Night | Resume card, and a text-only wrap-up screen. Scope widened Dec 13: see `decisions.md` item 16. Comes after the wake word (item 22). | A card appears after 15 min idle with last task, file, decision and next step |
| 12 | Night. Needs the speech-to-text pick in `../build-plan/brain-dump.md` | Record button: hold to talk, upload to the hub, transcribe on the desktop with per-word timestamps. | A 10-second clip returns text with word times in seconds |
| 13 | Night | Food and drink log with the optional voice note attached. | The transcript shows on the log entry |

## Week 3: widgets, phone watching, check-ins

| # | Who / time | What | Check |
|---|---|---|---|
| 14 | Night | Android widgets: "what's next" and one-tap quick log. One at a time. | On the Fold, tapping logs without opening the app |
| 15 | Night | Permanent at-a-glance status widget: a few lines, with each part's last check-in time. Stale shown without amber or orange. | Stop the hub; the widget flags stale |
| 16 | Night, plus 2 min of Riley's taps | Phone watcher in the Android app: foreground app and what is playing. Usage access and notification access are granted once in Settings. | Opening YouTube on the Fold writes an event with the title |
| 17 | Night | Start the 21-day check-ins (`observation-plan.md`). Riley writes his five questions first. | Three check-ins arrive in one day |
| 18 | Night | Ack-rate auto-pause: under 30% answered for 7 days pauses a prompt and proposes a change. | A simulated low rate pauses the prompt |

## Week 4: guessing, listening, review

| # | Who / time | What | Check |
|---|---|---|---|
| 19 | Night. Needs pick 13 | Quiet guess about every 2 hours, shown in the app with its evidence, never a notification. Corrections become memory. | A correction writes a row; no notification fires |
| 20 | Night | Listening mode: visible indicator, 30 or 60 minute chunks, desktop transcription, audio deleted after 30 days. | 5 minutes recorded with second-level word times; a delete test removes an old file |
| 21 | Night | Weekly review and pattern report: database queries compute the numbers first; the model only describes effects seen at least 10 times, with the counts. | Every claim in the report cites its count |
| 22 | You, 1 hr (day 30) | Review: keep, kill or rotate each prompt. Decide the backup question and the number of changes. | Decision table saved in `docs/neuro/` |

## Later (not scheduled)

1. Galaxy Watch through Samsung Health and Health Connect. Start with the 15
   minute test that last night's sleep and heart rate appear in Health Connect.
2. SwitchBot over Matter into Home Assistant (needs pick 14), then Pico W
   sensors and an ESP32 room node with printed enclosures.
3. Email triage across three accounts in n8n: rules first, then the local
   model, then a twice-daily digest.
4. Radicale with Tasks.org on the Fold and Super Productivity on desktops.
5. Pi-hole focus group toggled by n8n; notes system (SilverBullet or Trilium).
