# Rules for any agent building Cassini

These come from Riley. Quoted lines are his words. They win over anything
else in this repo, including the plan.

## Decisions are his

- "treat everything as this is my intention... ask before assuming anything."
  If something isn't written down as decided, it isn't decided.
- "Don't let it decide things for me." When a piece needs a choice that isn't
  in `status.md`, `roadmap.md` or the plan, stop that piece. Write the
  question, with 2 or 3 options and the facts behind each, into your report.
  `open-picks.md` lists the ones already known.
- "one topic, let me decide on that one topic", then the next. Ask one
  question per report, the one that unblocks the most.
- Don't change something he decided (look, names, protocol, sign-in rules)
  unless he asks.

## What this project must stay

Riley, Dec 13 2026: "the goal is to help, not cause anxiety."

- **Foundation first.** Build something solid before building out on it.
- **Transparent.** He can see what Cassini is doing, why, and what was changed.
- **Organized.** Everything has one obvious place.
- **Not overwhelming.** If a piece adds noise, chores or worry, say so and
  propose a smaller version.

## Git and GitHub

- Never push to `main`. Work on a new branch per piece and open a pull
  request into `main`.
- Never merge. Riley merges when he says "merge".
- "Always give me a description for GitHub stuff." Every PR gets a
  description: a "Before:" paragraph, an "After:" paragraph, then a short
  "How" paragraph, then what you tested and what you couldn't.
- Never change `versionName` or `versionCode` in `app/build.gradle.kts`.
  Raising the version on `main` makes the desktop sign and publish a release.
  That is Riley's call.
- Never add, read or move secrets. Keys, tokens and passwords live in
  Nix-forge (encrypted) and on the machines, never in this repo.
- Never rewrite history on a branch you didn't make, and never force-push.

## Quality

- "not vibe coded slop"; "solid, easy to use, intuitive"; "sophisticated but
  not... needlessly complex"; "separate and modular, but well integrated".
- Only well-known libraries. Name each new dependency in the PR description
  with why it was needed.
- Every change comes with tests. App: JVM unit tests (`gradle
  testDebugUnitTest`) and, for screens, Compose UI tests under
  `app/src/androidTest` (they must at least compile; CI compiles them). Hub:
  pytest (`nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3
  -m pytest -q'`).
- Never claim something works without a test or a real run that shows it.
  In the report, say plainly what was only compiled and what actually ran.
- Keep the existing tests passing. Don't skip, disable or weaken a test to
  get a green build.
- The hub protocol is `backend/hub/PROTOCOL.md`. Change it only together with
  both sides (hub and app) and their tests, in the same PR.

## Look and feel

- "I kind of despise the color orange." No orange anywhere, warnings
  included. Amber and gold are close to orange: don't add more of them.
- Keep the picked design (`../app-design.md`): Chrome palette, the titanium
  accent as the one `CurrentAccent` token, 6 dp box corners, chamfered
  buttons, everything scaled by `UiScale = 1.08`.

## Machines

- Riley's machines: the NixOS desktop (hub, Postgres, ASR, voice, release
  signing) and Minty (Linux Mint laptop; PolyStrata serves the local models,
  one at a time).
- "pkexec for pseudo privileges, always." Never `sudo`.
- Desktop setup is changed only through Nix-forge (riley1802/Nix-forge) pull
  requests, never by hand on the machine.
- Nothing on the desktop listens outside the tailnet except the passkey file
  (`/.well-known/assetlinks.json` on Funnel). Don't open anything else.

## Names you'll see

- App name: Cassini. Package id `dev.riley.cassini`. The Kotlin namespace and
  source folders still say `dev.riley.jarvis`: leave them; renaming is churn
  with no gain and isn't decided.
- Hub service on the desktop: `jarvis-hub`. Older docs say "Jarvis"; it
  means Cassini.
- Flint: the big model on Minty that the hub hands hard requests to.
