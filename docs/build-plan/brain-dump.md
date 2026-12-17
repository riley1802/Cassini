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

He dropped Discord the same day. Nothing of this is built yet (checked Dec 17).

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

## Details (all decided Dec 8 to Dec 16 2026)

| Detail | His pick |
|---|---|
| Search engine and page reader | SearXNG + Crawl4AI on the desktop (Dec 8), both enabled. The hub calls them over loopback. |
| Speech to text | "Fluid Speech" (Dec 16, 12:18 AM): Fluid Speech Pro (parakeet.cpp, Nix-forge `services/fluid-speech.nix`, off today). His reason: "better transcription accuracy". |
| Where it runs | "3050, 2 GB" (Dec 16, 12:20 AM): on the RTX 3050 beside Nemotron (3,072 MiB cap), capped at 2,048 MiB. First build step: measure its real VRAM before setting the cap. |
| Model that condenses, researches and writes | "Qwen3.6" (Dec 16, 12:20 AM), on Minty through the hub's central model queue (`decisions.md`). |
| When the daily job runs | "8 AM" Central (Dec 16, 12:22 AM). Waits if a Steam game is open on Minty. With the central queue, it waits its turn behind his live chat. |
| Where plans go | "Add to Tasks button" (Dec 16, 12:24 AM): each morning's plan is a document in Make, with a chat line linking to it. Each plan has an "Add to Tasks" button that turns its steps into his own to-dos (owner riley) only when he taps it. |
| Starting other work | "yes it can research by itself, i have to aprove overnight jobs" (Dec 16, 12:26 AM): the job researches on its own; anything for an overnight agent needs his approval (for example a "Research tonight" button). |
| Record button | "2 and 3" (Dec 16, 12:41 AM): long-press the tap-to-talk control starts a dump, plus a home screen widget and a Quick Settings tile. The widget needs the cover-screen check. Note: the orb was removed from Chat on Dec 17 (#29); talk is now the message-box mic, so the long-press moves there. Confirm with Riley. |
| Length | "15-minute cap" (Dec 16, 12:42 AM): recording stops at 15:00. The hub cuts audio into chunks for Fluid Speech; parakeet.cpp's one-pass length is untested. |
| Desktop unreachable | "Wait on phone" (Dec 16, 12:43 AM): the dump saves on the phone and uploads when the hub is back; the app shows "N dumps waiting"; no expiry. |
| Audio kept | "30 days" (Dec 16, 1:22 AM): audio kept 30 days after transcription, same as the transcript, then both expire. |

## What an agent can build now

Everything above is decided. One detail to confirm first: where the
long-press lives now that the orb is gone.
