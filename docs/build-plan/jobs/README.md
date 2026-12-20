# Jobs: one plan per file

Each file here is one job an agent can build on its own branch, as one PR.
Read `../rules.md` first; it wins over anything in a job file.

Build them in this order. Jobs 1-7 each need the ones above them merged.
Job 8 needs only jobs 2, 3 and 4 (not 5-7). `../lanes.md` splits the jobs
between two agents.

| # | File | What it builds |
|---|---|---|
| 1 | `01-chat-memory.md` | Only the last 40 messages go to the model; a search tool finds older ones |
| 2 | `02-first-tools.md` | Tasks, Schedule, web search, save memory, problems file, time; changes shown with Undo |
| 3 | `03-cassini-files.md` | System prompt in the repo; `user.md`, `soul.md`, `opinions.md` in the database with history |
| 4 | `04-dreaming.md` | Nightly dreaming with Qwen3.6 updates those files; morning summary with Undo |
| 5 | `05-knowledge-base.md` | Saved web lookups as files; Harrier embeddings, Qwen3 re-ranker, `search_knowledge` |
| 6 | `06-vision-and-documents.md` | Pictures to Qwen4/Qwen3.6; MiniCPM-OCR document flow saved into the knowledge base |
| 7 | `07-email.md` | Local copy of all mail, search, triage notifications, attachments, drafts on request |
| 8 | `08-health-tab.md` | Health tab: day plan, health log, check-ins, health profile; replaces Sessions |
| 9 | `09-card-on-command.md` | "Make me a card about X" in chat: card from his feeds, else web snippets, saved to Cards |

Every job file has the same parts: Goal, Decided (Riley's words, dated),
Where the code is, Steps (each with why and how to check it), Tests, Not in
this job, and Open questions. If a step needs a choice that isn't written
here or in `../decisions.md`, stop that step and put the question in your
report, as `../rules.md` says.
