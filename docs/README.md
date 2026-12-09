# Cassini docs

Everything about Cassini lives in this repo, except the pieces that run on
the desktop and are deployed by Nix-forge (listed below).

## In this repo

- `build-plan/`: the brief for the overnight build agent: rules, what's built,
  the roadmap, Riley's open picks and the brain-dump flow. Start there.
- `plan/cassini-plan.md`: the whole Cassini plan, approved Dec 1 2026, with
  Riley's decisions in his own words. The file says "Jarvis" in older parts;
  that means Cassini.
- `neuro/`: the plan for adapting Cassini, his devices and his rooms to
  his brain (Dec 9 2026). **Plan only: nothing in it is built.** Start with
  `neuro/README.md`; `neuro/decisions.md` is what Riley decided.
- `app-design.md`: the app's look and feel, as Riley picked it.
- `research/desktop-asr-vision-models.md`: the speech-to-text and vision
  model research for the desktop (Dec 1 2026).
- `voice/`: the voice tests that chose Chatterbox Turbo (`comparison.md`,
  the sample clips and each run's measurements).
- The Android app itself (`app/`), its build and its signed releases
  (`.github/workflows/build.yml`).

## The backend

The code for the desktop pieces (the hub, the message router and the voice)
is in [`backend/`](../backend/README.md). The plan is for Nix-forge
(riley1802/Nix-forge) to pin this repo and deploy that code, with its
modules holding only how each piece runs on the desktop. That switch hasn't
happened yet (Dec 8 2026): the desktop still runs Nix-forge's own older copy
of the hub, router and voice.

## Only in Nix-forge

These are desktop setup with no code of their own, so they stay there.

| Piece | Where in Nix-forge | What it is |
|---|---|---|
| Hub, router and voice setup | `modules/services/jarvis-hub/`, `message-router/`, `jarvis-voice/` | How each runs on the desktop |
| Ears | `modules/services/nemotron-speech.nix` | Live speech-to-text |
| Transcription | `modules/services/fluid-speech.nix` | On-demand speech-to-text, off for now |
| Signing key | `modules/services/cassini-signing-key/` | Encrypted key |
| Release runner | `modules/services/cassini-release/` | Signs releases on the desktop |
