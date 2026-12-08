# Brain dump

## What Riley wants (his words, Dec 4 2026)

> I just talk into like Discord or something and get all my thoughts out,
> and then like once a day it takes that whole file and condenses it down to
> list and then plans it and does everything like that and gets it ready to,
> like, I guess be implementation planned ready, but not actually like built
> anything ... Basically, I want somewhere where I can just yap and it'll get
> what I'm understanding and then go off and start jobs to research and
> search all those things and study up and make the plan files and make
> steps for me to follow and everything like that.

He dropped Discord the same day. Nothing of this exists yet (Dec 8).

## Decided (Dec 8 2026)

1. **Intake: the Cassini app.** A record button in the app; Riley talks,
   the dump goes to the hub. No outside service.
2. **Processor: a Cassini hub job.** Once a day, a job inside the hub on
   the desktop reads that day's dumps, condenses them into a list, researches
   each item, and writes plan files with steps for Riley to follow. It plans
   only: it never builds or changes anything.
3. **Research: local search services on the desktop.** A search service and
   a page reader run on the desktop, and the hub calls them over loopback.
   The hub itself stays locked to loopback and the tailnet (no open internet
   from the hub).

## The flow

```mermaid
flowchart LR
  A[Record button in Cassini] -->|audio| B[Hub stores the dump]
  B --> C[Speech to text on the desktop]
  C --> D[(Postgres: dump text, dated)]
  D -->|once a day| E[Hub job: condense to a list]
  E --> F[Research each item: local search + page reader]
  F --> G[Plan files with steps for Riley]
```

The boxes are the decided shape. The details inside them are open (below).

## Open (ask Riley, one at a time)

- **Search engine.** Being put to him now (Dec 8). Facts gathered: nixpkgs
  has a SearXNG NixOS module (`services.searx`); SearXNG's JSON output must
  be turned on in its settings; Brave's search API and Tavily are paid or
  metered outside services. Nix-forge's notes say SearXNG and Crawl4AI were
  removed on purpose and come back only if Riley asks; his "local search
  services" pick counts as that ask for search.
- **Page reader** (for example Crawl4AI). A separate question after the
  search engine.
- **Speech to text.** Which desktop model transcribes a dump: the live
  Nemotron Streaming ears, or the on-demand transcription service (Fluid
  Speech, in Nix-forge but off).
- **Which model does the condensing, research and writing**, and where it
  runs. Models on Minty load one at a time, and the overnight build agent
  uses Minty at night (see pick 2 in `open-picks.md`).
- **When the daily job runs**, so it doesn't collide with the overnight
  build or with dreaming (around 4 AM).
- **Where the plan files go and how Riley sees them**: in the app (a screen
  or chat), as files, as Tasks, or something else.
- **"start jobs to research"**: whether the job may start other agent work
  (for example hand research to the overnight agent) or only does its own
  research.
- **Recording details**: where the button sits, any length limit, whether a
  dump recorded with the desktop unreachable waits on the phone, and how
  long audio is kept after it's transcribed (raw transcripts are kept 30
  days in the memory plan; dumps aren't covered).

## What an agent can build before those answers

Nothing that needs one of the open details. Each piece above needs at least
one answer first, starting with the recording details and speech to text for
the intake, so ask those first if Riley wants intake built before the job.
