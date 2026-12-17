# Jobs: one plan per file

Each file here is one job an agent can build on its own branch, as one PR.
Read `../rules.md` first; it wins over anything in a job file.

Build them in this order. Each one needs the ones above it merged.

| # | File | What it builds |
|---|---|---|
| 1 | `01-chat-memory.md` | Only the last 40 messages go to the model; a search tool finds older ones |
| 2 | `02-first-tools.md` | Tasks, Schedule, web search, save memory, problems file, time; changes shown with Undo |
| 3 | `03-cassini-files.md` | System prompt in the repo; `user.md`, `soul.md`, `opinions.md` in the database with history |
| 4 | `04-dreaming.md` | Nightly dreaming with Qwen3.6 updates those files; morning summary with Undo |

Every job file has the same parts: Goal, Decided (Riley's words, dated),
Where the code is, Steps (each with why and how to check it), Tests, Not in
this job, and Open questions. If a step needs a choice that isn't written
here or in `../decisions.md`, stop that step and put the question in your
report, as `../rules.md` says.
