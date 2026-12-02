# Cassini docs

Everything about Cassini lives in this repo, except the pieces that run on
the desktop and are deployed by Nix-forge (listed below).

## In this repo

- `plan/cassini-plan.md`: the whole Cassini plan, approved Dec 1 2026, with
  Riley's decisions in his own words. The file says "Jarvis" in older parts;
  that means Cassini.
- `app-design.md`: the app's look and feel, as Riley picked it.
- `research/desktop-asr-vision-models.md`: the speech-to-text and vision
  model research for the desktop (Dec 1 2026).
- `voice/`: the voice tests that chose Chatterbox Turbo (`comparison.md`,
  the sample clips and each run's measurements).
- The Android app itself (`app/`), its build and its signed releases
  (`.github/workflows/build.yml`).

## Still in Nix-forge (riley1802/Nix-forge)

These run on the desktop, so Nix-forge builds and deploys them. Whether
their code moves here is Riley's call; until then, Nix-forge is the source
for them.

| Piece | Where in Nix-forge | What it is |
|---|---|---|
| Hub | `modules/services/jarvis-hub/` (code, tests, `PROTOCOL.md`), `checks/jarvis-hub.nix` | The app's server: sign-in, chat, Flint |
| Message router | `modules/services/message-router/` | Picks the phone's model or Flint for each message |
| Voice | `modules/services/jarvis-voice/` | Chatterbox Turbo text-to-speech |
| Ears | `modules/services/nemotron-speech.nix` | Live speech-to-text |
| Transcription | `modules/services/fluid-speech.nix` | On-demand speech-to-text, off for now |
| Signing key | `modules/services/cassini-signing-key/` | Encrypted key; stays in Nix-forge |
| Release runner | `modules/services/cassini-release/` | Signs releases on the desktop |

The signing key and the runner stay in Nix-forge for good: the key is a
secret and the runner is part of the desktop's setup.
