# Two lanes: Gemini (agy) and Cursor

Riley, Dec 17 2026, 3:39 PM: have Cursor work on part of it and Gemini work on
part of it, "split it down the middle".

The jobs depend on each other (see `jobs/README.md`), so the split follows the
dependencies. Every rule in `rules.md` holds for both lanes: one branch and
one PR per job, never merge, never push to `main`, never touch secrets, never
change `versionName`/`versionCode`, stop and report on any choice that isn't
written down.

## The split

| Lane | Agent | Repo | Jobs, in order |
|---|---|---|---|
| G | Gemini CLI (agy) | Cassini | 1 (finish PR #33), 2, 3, 4, 8 |
| C | Cursor | Nix-forge, then Cassini | Nix-forge halves of 5, 6, 7; then the hub and app halves of 5, 6, 7 |

Why this way:

- Job 2 (tool registry) is needed by everything after it, so lane G builds it
  first, right after job 1.
- Jobs 3, 4 and 8 build on each other (files, then dreaming, then the Health
  tab's nightly plan), so they stay in one lane.
- Jobs 5, 6 and 7 build on each other (knowledge-base index, then documents
  into it, then email into it), so they stay in the other lane.
- Lane C starts with the Nix-forge services (embedding and re-ranker, OCR,
  mail sync). Those don't need job 2, so Cursor has work from the start.

## Stacking

Nothing is merged until Riley says "merge", so later jobs build on the earlier
branches:

- Lane G: `job2-...` branches off `job1-chat-memory`; job 3 off job 2; job 4
  off job 3; job 8 off job 4.
- Lane C (Cassini part): job 5 branches off lane G's job 2 branch once it is
  pushed; job 6 off job 5; job 7 off job 6. If job 2 isn't pushed yet, do the
  Nix-forge halves first and wait for it.
- Each PR still targets `main`. Its description names the branch it sits on.
- Both lanes add tools to `backend/hub/hub/tools.py`. Keep each job's tools in
  its own module and register them with one line each, so the two lanes'
  branches merge with as little conflict as possible.

## Where each lane stops on its own

- Any open question in a job file: write it in the report, move to the next
  step that doesn't need the answer.
- Lane C, job 7 step 1 (sign-in check) and the mail accounts: Riley's account
  details and passwords are agenix secrets that only he adds. Build the module
  with no accounts filled in, and say in the report which secrets he needs to
  add. Nix-forge is public: no addresses or account names in it.
- Real model runs: the hub's PolyStrata key is root-only on the desktop.
  Use fakes in tests, and say in the report which model checks were not run.

## Prompt for lane G (Gemini, agy)

```
You are building Cassini (repo riley1802/Cassini, checkout ~/duet-work/Cassini). Read docs/build-plan/rules.md first; it wins over everything else. Then read docs/build-plan/lanes.md: you are lane G.

Your jobs, in order, one branch and one PR each, each stacked on the one before:
1. Job 1 is on branch job1-chat-memory (PR #33). Run the hub tests there. If they fail, fix them on that branch and push. If they pass, leave it.
2. Job 2: docs/build-plan/jobs/02-first-tools.md, branch job2-first-tools off job1-chat-memory.
3. Job 3: jobs/03-cassini-files.md, branch off job 2.
4. Job 4: jobs/04-dreaming.md, branch off job 3.
5. Job 8: jobs/08-health-tab.md, branch off job 4.

For each job: do the steps in order, commit after each step, run its checks, push, open the PR into main with the Before/After/How/Tested description, then start the next job. Hub tests: nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'. App tests: gradle testDebugUnitTest.

When a step needs a choice that isn't written in the job file or docs/build-plan, don't pick: write the question with 2 or 3 options in the PR description and go on with the steps that don't need it. Never merge, never push to main, never touch secrets or versionName/versionCode, use pkexec and never sudo. At the end, list every PR, what ran, what only compiled, and every open question.
```

## Prompt for lane C (Cursor)

```
You are building parts of Cassini across two repos: riley1802/Nix-forge (checkout ~/duet-work/Nix-forge on the desktop) and riley1802/Cassini (checkout ~/duet-work/Cassini). Read Cassini's docs/build-plan/rules.md first; it wins over everything else. Then read docs/build-plan/lanes.md: you are lane C.

Part 1, Nix-forge (PRs into the staging branch, one PR per job, each with a concise section in master-user-guide.md and its own full guide in docs/, written in the same PR):
1. Job 5 step 1 (docs/build-plan/jobs/05-knowledge-base.md): the embedding (harrier-oss-v1-0.6b, Q8 GGUF) and re-ranker (Qwen3-Reranker-0.6B) llama.cpp servers on the desktop CPU, tailnet only.
2. Job 6 step 3 (jobs/06-vision-and-documents.md): the MiniCPM-OCR service.
3. Job 7 step 2 (jobs/07-email.md): mbsync + goimapnotify + the 15-minute backup timer. Nix-forge is public: no account names or addresses. Leave the accounts as agenix secrets Riley adds himself, and list exactly which ones in the PR.

Part 2, Cassini: once lane G has pushed branch job2-first-tools, build the rest of job 5, then job 6, then job 7, one branch and one PR each, job 5 off job2-first-tools, job 6 off job 5, job 7 off job 6. Put each job's tools in their own module with a one-line registration in backend/hub/hub/tools.py.

For each job: commit after each step, run its checks, push, open the PR with the Before/After/How/Tested description. Hub tests: nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'. When a step needs a choice that isn't written down, don't pick: put the question with 2 or 3 options in the PR description and continue with steps that don't need it. Never merge, never push to main or staging directly, never touch secrets or versionName/versionCode, use pkexec and never sudo. At the end, list every PR, what ran, what only compiled, and every open question.
```
