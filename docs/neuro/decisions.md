# Decisions, Dec 9 2026

Riley went through the research report one numbered part at a time, by voice,
and said yes or no to each. This file records what he decided. Quotes are his
words from that call. Anything not written here is not decided: see
`../build-plan/open-picks.md`.

## The idea

Cassini is not a chatbot he goes to talk to. It is a layer around his day that
does the noticing for him: it watches quietly (computer activity, shell
history, later room and body sensors), sends one short prompt when something
matters, hands him a card saying where he left off when he returns, and files
his rambles for him to approve later. He said he liked this concept.

## Report parts

| Part | Decision |
|---|---|
| 1 Foundations | Yes. He said the research matches his own experience. |
| 2 Local AI behaviour | Yes. |
| 3 Digital environment | Yes, with ntfy replaced by the Cassini app (below). |
| 4 Body sensing | Yes, with changes (below). |
| 5 Room and sensory load | Yes, minus the water scale. |
| 6 Routines | Yes. |
| 7 Self-observation | Yes, and it lives inside the Cassini app. |
| 8 Risks | Yes, with the emotional-topics and backup changes (below). |

## Changes and additions

1. **No ntfy.** He dislikes its UI. The Cassini app delivers every prompt,
   check-in, resume card and digest: "put as much of this in the Cassini app as
   possible so it's all in one spot... everything in its place". Two lanes
   stay: **Now** (needs him now) and **Digest** (twice a day). Alarms and calls
   can still break through on the phone. How a prompt reaches the phone while
   the app is closed is **open** (pick 12).
2. **Body sensing.**
   - The Galaxy Watch (Ultra) is pushed "way later down the line". Samsung's
     route is watch to Samsung Health to Health Connect, but Fold 7 owners
     report it not syncing, so a 15-minute check comes first whenever that
     work starts.
   - A SwitchBot hub over Matter for room temperature, and Pico W sensors
     served over a small web page, are wanted later. Everything must be hardware
     he already owns, local, and cost no money. Which SwitchBot hub he has is
     open (pick 14).
   - **No water-weighing scale.** Hunger is time since the last logged meal.
3. **Voice note on every food or drink log.** One tap logs it; an optional
   hold-to-talk note is transcribed and attached to that entry.
4. **Listening mode.** A toggle in the app. While on, it records continuously
   in 30 or 60 minute chunks, transcribes them on the desktop, and the nightly
   pass pulls out tasks, ideas and things worth remembering for him to approve.
   "A candid recording thing but just for me where I can just kind of ramble."
   - Raw audio kept for about a month, then deleted. Text kept.
   - Every transcribed word carries a timestamp to the second.
   - A persistent on-screen indicator while it is on. Android needs a
     foreground service of type microphone started while the app is visible,
     and does not allow starting one from a boot receiver.
5. **Widgets (Android home screen).** A "what's next" widget and a one-tap log
   button with voice note, added one at a time. Plus a **permanent at-a-glance
   widget** showing what Cassini is doing right now, a few lines: idle,
   listening on, a build running, waiting on his approval, and when each part
   last checked in. A stale reading must stand out **without amber or orange**.
6. **Wrap-up screen.** When he finishes work, Cassini offers a few prompts
   (what he worked on, what is still open, what is next) plus a ramble button
   that records and transcribes with timestamps. It becomes the next resume
   card. "I'm using Cassini as like a second brain helper contraption... to not
   have to keep everything in my brain, but still have it accurate and real
   time."
7. **Quiet guessing.** About every two hours Cassini guesses how he is doing
   from all its context, shows the guess in the app with the evidence behind
   it, and **never notifies**. He corrects wrong guesses. Guesses are stored as
   labelled guesses, never as facts; only his corrections become memory.
8. **Emotional topics.** No hard "one reflection then one action" cap. Cassini
   may stay in a real back-and-forth and uses judgement. Helping him work
   through something means clarifying what bothers him, naming options, and
   moving to a next step. When it sees circling with no new information it says
   so plainly and offers a decision or a break instead of cutting him off. It
   is a thinking partner, not therapy, and it does not store or label anything
   about his mental state unless he says it.
9. **Backups.** No Google Drive. He does not want to choose a backup yet. The
   one flag: voice recordings and memory will live on a single disk, so
   revisit once Cassini holds real data. A second drive or the Pi costs nothing
   and is not off-site.
10. **Self-observation.** The plan stays as written: 21 days, three check-ins a
    day, at most two changes at the end. He thinks two may be overwhelming; the
    number is revisited after he sees real results.

## Devices and structure

11. **Compose desktop apps** for Minty (Linux) and the Surface, chosen over a
    web client. Compose Multiplatform supports Android, Windows 10+ and Linux.
    This means restructuring the repo into a shared UI module plus Android and
    desktop modules. The Fold keeps the Android app. Widgets stay Android-only.
12. **Live activity from the laptop and Surface** streams to the desktop through
    **ActivityWatch**: one central server on the desktop, with Minty and
    Surface reporting to it, including browser tabs through the official
    ActivityWatch web watcher. He wants Cassini to know as soon as he opens a
    new Chrome tab or starts a video.
13. **Phone activity** is watched by the Cassini Android app itself (foreground
    app and what is playing), not by ActivityWatch, which cannot report from
    Android to a remote server. Needs two one-time grants in Android Settings
    (usage access, notification access). Browser tab URLs on the phone are not
    available this way.
14. **This repo is the source of truth for everything Cassini.** "I want the
    Cassini repo to be the source of truth for absolutely everything in the
    Cassini realm." That means the code, the NixOS module definitions, the
    database migrations, the guides and these plans live here. Nix-forge keeps
    only: secrets and the release signing key, which machine runs what, ports,
    users and GPU limits, and the deploy that pins this repo.

## Not decided (so do not build on it)

See picks 12 to 17 in `../build-plan/open-picks.md`.

## Dec 13 2026

Riley answered three questions in a typed chat with Claude. These add to the
Dec 9 decisions above. Still plan only.

15. **What goes wrong most.** Coming back to a project without knowing where he
    left off, and losing ideas when away from his computers. Both "happen all
    the time". Drifting into another task happens too but bothers him less.
16. **Resume card.** Made wherever he stops, with or without a wrap-up. It
    works out what he or the AI did and flags work left unfinished. Concise but
    complete, short, structured, easy to scan. He can then talk back and forth
    with Cassini about the project. Each "unfinished" flag shows its evidence
    (for example "edited, never tested"); Claude suggested this and he approved.
17. **Idea capture by voice.** Ideas hit while driving, out and about, and in
    bed or the shower. By default Cassini saves the idea and leaves him alone.
    It talks it through only when he explicitly asks, or when it is **very**
    sure he wants to. After a talk it saves a short summary plus his original
    words. It attaches the idea to the matching project; if unsure which, the
    idea goes to an inbox instead of being guessed.
18. **Project priority.** 1 Cassini, 2 OpenHands, 3 the *arr stack, 4 the
    status page, 5 the tycoon game. Only the tycoon game is one he would be fine
    never finishing.
19. **Purpose.** For his own benefit and maybe a few very close friends and his
    partner, not a career. The point is to make day-to-day life more
    streamlined and fitted to him and to help with the autism and ADHD he is
    pretty sure he has: a Jarvis, limited to what can practically be done well.

20. **Wake word moved up.** Hands-free capture (17) needs it, so the whole
    wake word part of Cassini is now more important and moves earlier. A strong
    foundation still comes first. This changes the priority of the Dec 1 "later
    goal" (`../plan/cassini-plan.md` item 14). The reliability bar there has not
    changed. Its place in the build order: item 22.
21. **How the project should feel.** His words: "The wake word is now more
    important as well, that whole part of Cassini needs to be moved up but I
    still want to make sure I have a strong foundation of Cassini to build out
    on, I really want this project to stay very transparent and solid and
    organized and I just dont want to feel overwhelmed by Cassini, the goal is
    to help, not cause anxiety".
22. **Wake word order (Riley chose "C").**
    1. The basics first: Cassini running on the desktop, sign-in on the phone,
       real replies, tap to talk.
    2. Alongside the basics, an early test on his Fold: does it hear "Cassini"
       reliably? Check false triggers, missed calls and battery drain.
    3. Then the hands-free wake word.
    4. The resume card (16) comes after the wake word.

    The test is not started. Pass marks: item 23.
23. **Wake word test pass marks.** Over 16 hours of listening:

    | Measure | Must meet | Also try for |
    |---|---|---|
    | False wake-ups | 1 or 2 a day (about one per 10 hours) | |
    | Missed calls | at most 1 in 20 | about 1 in 35 |
    | Extra battery | about 5%; about 10% only if 5% is proven not possible | |

    - Test on his Fold, both in the car and in a quiet room.
    - Riley decides when 5% is ruled out, after seeing the measured numbers.
