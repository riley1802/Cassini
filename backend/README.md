# Cassini backend

The code for the parts of Cassini that run on the NixOS desktop. This repo is
where the code lives. Nothing here runs on its own.

Not live yet (Dec 8 2026): Nix-forge (riley1802/Nix-forge) still builds the
desktop's hub, router and voice from its own older copy. The plan is for it
to pin this repo and build, configure and deploy this code instead; see
`docs/build-plan/roadmap.md`, step 1.1.

| Folder | What it is | Its NixOS module in Nix-forge |
|---|---|---|
| `hub/` | The app's server: sign-in (PIN, passkey), chat, the queue to Flint, Tasks and Schedule. `PROTOCOL.md` is the app-to-hub protocol. | `modules/services/jarvis-hub/` |
| `router/` | Picks the phone's model or Flint for each message (SetFit). `examples.toml` is its training data. | `modules/services/message-router/` |
| `voice/` | Chatterbox Turbo text-to-speech, with Cassini's voice sample. | `modules/services/jarvis-voice/` |

Ports, users, secrets, GPU limits and schedules are set in those modules, not
here. Secrets never go in this repo.

## Tests

The hub's tests start a throwaway Postgres, a fake Flint and a fake router on
loopback, then run the real hub against them:

```
nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'
```

GitHub runs them on every push that touches `backend/`
(`.github/workflows/backend.yml`). Until Nix-forge pins this repo, its
pre-deploy check runs the tests of its own copy, not these.

### Speed check

`hub/tests/test_speed.py` measures the hub round trips behind the app's
200 ms target (build plan item 1.4): connect-to-`ready`, a PIN sign-in, a
resume, and a ping, against the real hub on loopback. Run it with `-s` to
see the numbers:

```
nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest tests/test_speed.py -s -q'
```

Its asserts are deliberately loose (best of many runs, loopback only):
they catch a real regression in the hub's connect path, not timing noise
or the network round trips over Tailscale.
