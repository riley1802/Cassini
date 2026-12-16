# Hand-off: rename Jarvis to Cassini

For Cursor. Riley decided on Dec 16 2026 to rename everything called Jarvis
to Cassini, and to have Cursor do it later. Nothing in this note has been
done. No rename PR is open.

Riley's rules still apply: `pkexec`, never `sudo`; nothing merges until he
says "merge"; no orange; ask him about any unsettled choice instead of
picking a default.

## What Riley decided

Asked Dec 16 2026, with the plan shown first:

1. **Scope:** "everything but have cursor do it later". The whole rename,
   not only what he sees. It is not to be done now.
2. **Database copy:** automatic one-shot. Nix-forge copies the `jarvis`
   database to `cassini` by itself. No manual steps on the desktop.
3. **Old database:** drop it after checking. The `jarvis` database is not
   kept long term. It is dropped only after Riley has seen the hub work on
   `cassini`, and in a later PR, never in the copy PR.
4. **Dated records:** leave as written. The plan, `lessons.md`, the voice
   run JSONs and similar are history. Do not rewrite them. Add one line
   somewhere findable saying Jarvis was Cassini's earlier name.

Not decided, ask Riley: the order of the PRs (a suggestion is below), and
whether the Kotlin package `dev.riley.jarvis` follows the rename (see
"Choices still open").

## What gets renamed

Counts are from Dec 16 and will drift. Search again.

### Cassini (about 111 files, 1000 mentions)

- **Kotlin package** `dev.riley.jarvis` (80 files under
  `app/src/main/kotlin/dev/riley/jarvis/`). `namespace` in
  `app/build.gradle.kts` is `dev.riley.jarvis`, and a comment there says it
  stays because it never leaves the build.
- **Classes and resources:** `JarvisApplication` (named in the manifest),
  `Theme.Jarvis`, `JarvisTask`, `JarvisIcons`, `jarvis_background` in
  `colors.xml`, the test tag `bubbleJarvis`.
- **Words the user sees:** the default voice name `"Jarvis"` in
  `Models.kt`, "Lets Jarvis answer questions..." in `SettingsSheet.kt`, the
  sample text in `FakeData.kt`.
- **Hub** (`backend/hub`): the 15 distinct `JARVIS_*` environment variables
  (`JARVIS_DB_DSN`, `_ROUTER_URL`, `_FLINT_URL`, `_FLINT_KEY_FILE`,
  `_FLINT_START_TIMEOUT`, `_FLINT_WATCH_EVERY`, `_MODE_MODELS`,
  `_AUTO_PHONE_MODEL`, `_WARM_ON_SIGN_IN`, `_RP_ID`, `_APP_CERTS`,
  `_SCHEDULE_TIMERS`, `_SYSTEMD_ANALYZE`, `_STT_URL`, `_TTS_URL`), the
  default DSN `postgresql:///jarvis?host=/run/postgresql` in `hub/app.py`,
  the docstrings in `hub/__init__.py` and `hub/db.py`, `tools/voice-check.py`,
  and the tests that set those variables.
- `backend/voice/server.py` (`server_version = "jarvis-voice"`).
- Docs that name things now: `docs/README.md` and `docs/build-plan/rules.md`.
  Dated records: see decision 4.

### Nix-forge (about 40 files, 320 mentions)

- **Modules and options:** `modules/services/jarvis-hub/jarvis-hub.nix` and
  `modules/services/jarvis-voice/` (with its `server.py`, `requirements.txt`
  and `voice.flac`), the options `my.services.jarvis-hub` and
  `my.services.jarvis-voice`, and `checks/jarvis-hub.nix` with
  `checks.jarvis-hub` in `flake.nix`.
- **Units and users:** `jarvis-hub.service`, `jarvis-voice.service`, the
  system users and groups `jarvis` and `jarvis-voice`.
- **Database:** the `jarvis` database and the `jarvis` role in the desktop's
  existing Postgres (the same server as Immich), and the DSN.
- **Host file:** `hosts/nixos/default.nix` (the enable lines and the
  passkey settings under `my.services.jarvis-hub`).
- **Workflows:** `.github/workflows/tts-check.yml` and `stt-check.yml`
  (service name, log paths).
- **Docs and skills:** `docs/guides/jarvis-hub.md`,
  `docs/guides/jarvis-voice.md`, `docs/guides/cassini-voice.md` (about 20 mentions),
  `docs/guides/nemotron-speech.md`,
  `docs/master-user-guide.md`, `nix-agent.md`, and
  `agent-skills/skills/desktop-ai-services`, `cassini-and-ledger-rush`.
- **Note on `JARVIS_SCHEDULE_TIMERS`:** Nix-forge PR #125 sets it. It must
  be renamed with the other variables.

### Do not rename

- `applicationId` is already `dev.riley.cassini`. Leave it. Changing it
  would make Android treat the app as a different app, and it would break
  the passkey setup (the signing certificate list in Nix-forge,
  `passkey.appCertSha256`, and the RP id `nixos.taile9f484.ts.net`).
- The hub's model client is still called Flint in its code. That is a
  separate name and not part of this.
- Port numbers (8093, 8092, 8089, 8443) and the age secret
  `cassini-hub-polystrata` (already named Cassini).

## How the database copy should work

Riley chose an automatic one-shot. Suggested shape, for Cursor to check:

1. Add `cassini` to `services.postgresql.ensureDatabases` and a `cassini`
   role to `ensureUsers`, next to the `jarvis` ones.
2. A oneshot systemd unit, ordered after `postgresql-setup.service` and
   before the hub, with the hub stopped while it runs:
   `CREATE DATABASE cassini TEMPLATE jarvis`, then skip on every later run
   if `cassini` already has tables. It must be safe to run twice.
3. The hub then runs as the `cassini` system user and connects over the
   local socket (peer auth).

Things that can go wrong:

- **Ownership.** A database made with `TEMPLATE` keeps its tables owned by
  the old `jarvis` role. The hub, as `cassini`, may then lack permission.
  The copy step needs a `REASSIGN OWNED BY jarvis TO cassini` or an
  `ALTER ... OWNER` pass. Test that the hub can write.
- **Connections.** `TEMPLATE` copy fails if anything is connected to the
  source database. The hub must be stopped first.
- **Postgres restart.** The module header already says a change to
  `ensureDatabases` or `ensureUsers` restarts Postgres, and Immich with it,
  for a few seconds on that deploy. Say so in the PR.
- **Passkeys.** Registered credentials live in the database, keyed by the
  RP id, which is unchanged. They should survive the copy. Check by signing
  in from the phone after deploy.
- **Rollback.** Until the old database is dropped, rolling the hub back to
  the old pin and DSN works. Keep that path open until Riley says it is
  checked.

## State directory and the voice service

`jarvis-voice` keeps several GB (Python venv, model weights) in
`/var/lib/jarvis-voice-tts`. Two older, unused folders also exist:
`/var/lib/jarvis-voice` and `/var/lib/jarvis-voice-samples`. Renaming the
unit and user does not force renaming that folder. Moving or re-downloading
it is the expensive part, and it once failed on a noexec mount (see
`lessons.md`). Ask Riley whether the folder name may stay as it is.

## Suggested order (not decided)

The hub reads its settings from `JARVIS_*` names, and Nix-forge sets them,
so the two repos cannot change names at the same moment.

1. **Cassini PR:** rename the code. Have the hub read `CASSINI_*` and fall
   back to `JARVIS_*`, so the deployed hub keeps working until Nix-forge
   catches up.
2. **Nix-forge PR (pin and settings):** move the Cassini pin, rename the
   variables, units, users and options, add the database and the one-shot.
3. **Later PR:** drop the `JARVIS_*` fallback, and (only after Riley has
   checked) drop the old `jarvis` database and role.

Each PR gets a description. Nothing merges until Riley says "merge".

## Choices still open, ask Riley

- Should the Kotlin package `dev.riley.jarvis` follow the rename? It never
  leaves the build, but a rename touches all 80 files and the
  `dev.riley.jarvis.SCHEDULE_ALERT` alert action in
  `alerts/AlertReceiver.kt`. If an alarm is already scheduled under the old
  action name, it might not fire until the app re-registers it. Check
  `RestoreAlertsReceiver` before changing that string.
- May the voice state folder name stay `jarvis-voice-tts`?
- The order above.

## How to check it worked

- Cassini: `./gradlew assembleDebug testDebugUnitTest` (Gradle 9.9.2,
  JDK 21) and the hub tests.
- Nix-forge: `nix build .#checks.x86_64-linux.jarvis-hub` (renamed by then).
  One test, `test_speed.py::test_ping_round_trip`, has failed once on a
  port clash and passed on a re-run.
- After deploy: `systemctl status` for the hub, `curl -s
  http://127.0.0.1:8093/v1/health`, then sign in on the Fold and open
  Schedule.
- Formatting: Nix-forge CI uses `nixpkgs#nixfmt`. `nix fmt` in the repo
  rewrites unrelated code; do not use it.
