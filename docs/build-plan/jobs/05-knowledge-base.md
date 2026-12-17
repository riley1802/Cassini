# Job 5: knowledge base (saved lookups, meaning search, re-ranker)

Needs jobs 1 and 2 merged (tool loop, tool registry, web search tool).

## Goal

When Cassini web-searches something, it keeps what it found as a file, so it
can answer from that file next time instead of searching again. Riley's
words (Dec 17, 1:09 PM): when Cassini looks something up "and I tell it
that's the right information... I want it to save it as a file so it can
reference that material later without having to web search."

This job also adds the meaning-search stack (embeddings + re-ranker) that
jobs 6 and 7 reuse.

## Decided (Riley, Dec 17 2026)

- Where (1:10 PM, "Folder + index"): saved lookups are markdown files in a
  knowledge-base folder on the desktop. Postgres holds only the search index.
  Riley can open and edit the files.
- When it saves (1:19 PM, "Save everything"): every web lookup is saved.
  Riley saying "that's right" (or similar) marks it trusted.
- Untrusted files are deleted after "30 days" (1:21 PM). Trusted ones stay.
- File contents (1:27 PM, "Parts it used"):
  - A header: the question in Riley's words, source links, saved date,
    status (untrusted / trusted, with the confirm date), and "deletes on"
    (30 days out; removed from the header once trusted).
  - Cassini's short answer.
  - The sections of each page it pulled the answer from, each with its link.
- Chunking (1:39 PM): one chunk per section. The answer is one chunk, and each
  page section is one chunk. Every chunk carries the file's question.
- Embedding model (1:44 PM): **harrier-oss-v1-0.6b** (Microsoft, MIT, 32K
  context). It replaces EmbeddingGemma-300m everywhere, including job 1's
  "meaning search later". EmbeddingGemma 2 comes later, as a separate media
  index (images, audio, video), not in this job.
- Where it runs (1:44 PM, "CPU"): desktop CPU, Q8 GGUF, llama.cpp. Measure
  speed against mail volume (job 7). Move to a GPU only if it can't keep up.
- Re-ranker (1:48 PM, "Qwen3 0.6B"): **Qwen3-Reranker-0.6B** (Apache 2.0), on
  the desktop CPU next to Harrier. If results are weak, try
  jina-reranker-v3.5 next. Don't switch without results to show Riley.
- Search (1:50 PM, "Own tool"): a `search_knowledge` tool, separate from
  `search_history`. Cassini checks it before doing a web search.

## Where the code is

- Tool registry and tool loop: `backend/hub/hub/tools.py` and `flint.py`
  (jobs 1 and 2).
- Web search tool: job 2 (SearXNG + Crawl4AI).
- Database: `backend/hub/hub/db.py`, schema steps in `migrate`. pgvector is
  the chosen vector store (`docs/plan/cassini-plan.md`, item 13).
- Services on the desktop (embedding and re-ranker servers, folder location)
  are deployed by Nix-forge, so this job has a Nix-forge half.

## Steps

1. **Embedding and re-ranker services.** Why: everything below needs them.
   How: a Nix-forge PR adding two llama.cpp servers on the desktop CPU
   (Harrier Q8 GGUF with embeddings on, Qwen3-Reranker-0.6B with rerank on),
   each with a fixed model hash and a guide section (Riley's Dec 5 guide
   rule). Check: curl each one, paste the output in the PR, and record
   embedding speed in chunks per second.
2. **File format and writer.** A module that writes a lookup file in the
   format above and parses it back. Check: pytest round-trips a file, and a
   hand-edited file still parses.
3. **Save on every web lookup.** After the web search tool answers, the hub
   writes the file (status untrusted, deletes-on +30 days). Check: pytest
   with a fake search result writes one file with the right header.
4. **Index.** A schema step with a pgvector table: one row per chunk (file
   path, section, text, embedding, file status). A watcher re-indexes a file
   when Riley edits it. Check: pytest indexes a file and finds a chunk by
   meaning with a fake embedder.
5. **Trust and expiry.** A `mark_trusted` tool Cassini calls when Riley
   confirms. It updates the header and the index row, with Undo like job 2's
   changes. A daily job deletes untrusted files past their date and their
   index rows. Check: pytest for both, with a fixed clock.
6. **`search_knowledge` tool.** Embed the query, take the top 30 chunks by
   vector distance, re-rank, and return the best 5 with file path, status and
   date. The system prompt tells Cassini to try it before web search and to
   say when an answer comes from an untrusted file. Check: pytest with fakes;
   one real run on the desktop, pasted in the PR.

## Tests

Hub pytest as in `../rules.md`. The real services are checked by a run on
the desktop, pasted in the PR, not in CI.

## Not in this job

- EmbeddingGemma 2 and the media index.
- Email (job 7) and documents (job 6). They reuse this index, but they're
  built there.
- Meaning search over chat history (job 1's tool gets it later).

## Open questions (ask Riley, don't pick)

- The folder's path on the desktop.
- What counts as Riley confirming. Is it only clear words like "that's
  right", or should Cassini ask "save this as trusted?" when it isn't sure?
