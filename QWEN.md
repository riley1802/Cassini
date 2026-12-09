# Cassini: start here (for build agents)

This file is read by Qwen Code when it works in this repo. Other coding
agents should read it too.

Before you change anything, read these, in order:

1. `docs/build-plan/rules.md`: Riley's rules for any agent working here. They win
   over everything else in this repo.
2. `docs/build-plan/status.md`: what is built, what is live on the desktop and
   what is not.
3. `docs/build-plan/roadmap.md`: the next pieces, in order.
4. `docs/build-plan/open-picks.md`: choices Riley has NOT made yet. If a piece
   needs one of them, stop and ask. Never pick for him.
5. `docs/build-plan/brain-dump.md`: the brain-dump flow (record button in the app,
   daily hub job).
6. `docs/plan/cassini-plan.md`: the whole approved plan with Riley's own
   words. When it and `docs/build-plan/` disagree, `docs/build-plan/` is newer.
7. `backend/hub/PROTOCOL.md`: the app-to-hub WebSocket protocol.
8. `docs/neuro/README.md`: the neuro-support plan (Dec 9 2026). **Plan only;
   nothing in it is built or approved to build.** Read it so your work does
   not clash with it, and don't start any of it without Riley's go.
