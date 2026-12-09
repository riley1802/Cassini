# Architecture sketch (Dec 9 2026)

**Plan only. Nothing here is built.** Changes from the research report's
sketch: the Cassini app replaces ntfy, the laptop and Surface get Compose
desktop apps, ActivityWatch is one central server, and the phone is watched by
the Android app itself.

```
 DEVICES (capture)                         DESKTOP HUB (NixOS)                         OUTPUTS (all inside Cassini apps)

 Minty ─ ActivityWatch watchers ──┐                                                 ┌─ Cassini Android app (Fold)
 Surface ─ ActivityWatch watchers ┤─► ActivityWatch server (central, tailnet only)   │    Now lane / Digest lane, resume card,
   (incl. browser-tab watcher)    │            │ hub polls every few seconds        │    wrap-up, guesses, check-ins, widgets
 atuin, git hooks, Claude logs ───┤            ▼                                    ├─ Cassini desktop apps (Minty, Surface)
 Fold ─ Cassini Android app ──────┘   FastAPI hub ──► Postgres                      │    same screens, tray notifications
   phone watcher: foreground app,     │   rules engine (no model): thresholds,      └─ voice (Chatterbox TTS)
   what is playing; voice notes,      │   escalation, ack-rate auto-pause
   listening-mode audio, check-ins    │   endpoints: next-step, resume, cowork,
                                      │   capture, session/elapsed
 Later: SwitchBot (Matter), Pico W,   ├─ schema `neuro`: events, prompts, acks,
 Galaxy Watch (Health Connect)        │   guesses (labelled guesses, never facts)
                                      ├─ schema `memory`: pgvector, small core profile
                                      ├─ desktop speech-to-text (word timestamps)
                                      └─ models on Minty through PolyStrata (phrasing,
                                         digests, nightly dreaming, 2-hourly guesses,
                                         weekly pattern report)
```

## Rules the design follows

- **One interrupting channel.** Everything that may interrupt Riley comes from
  the Cassini apps. Mattermost and other apps become pull-only. How a prompt
  reaches the phone while the app is closed is open (pick 12).
- **Rules decide timing; models write words.** No model picks when to prompt.
- **Escalation:** silent card, then default notification, then high priority
  after 20 minutes, then stop. Never more than two escalations, never a repeat
  inside 60 minutes, every prompt has "pause all for 2 hours".
- **Body and voice data** stay in the separate `neuro` schema and role, on the
  tailnet only, never in cloud prompts. Raw audio is deleted after 30 days.
- **Computed first, described second.** Patterns come from database queries;
  the model may only describe an effect seen at least 10 times, with counts.
- **Risk tiers** (from the earlier spec): R0 read; R1 memory and prompt edits
  need approval; R2 and R3 are never automated.

## Where each piece lives

| Piece | Lives in |
|---|---|
| Hub, router, voice, `neuro` migrations, ActivityWatch config, NixOS module definitions | This repo (`backend/`, module definitions to be added) |
| Android app, desktop apps, shared UI | This repo (`app/` today; shared, Android and desktop modules after rollout chunk 4) |
| Guides and plans | This repo (`docs/`); Nix-forge's `master-user-guide.md` links to them |
| Secrets, release signing key, which machine runs what, ports, users, GPU limits, the deploy | Nix-forge |
