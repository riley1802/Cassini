# Riley's decisions since Dec 8 2026

Moved here from Riley's planning notes on Dec 17 2026. Quoted lines are his
words. These close picks that `open-picks.md` used to list as open. Where a
decision changes `roadmap.md`, the roadmap points here.

## Closed open picks

| Pick | Decided | His answer |
|---|---|---|
| 1. How Nix-forge reads this repo | Dec 15 | Done: Nix-forge pins this repo (Nix-forge #118, #126). |
| 2. Which model the hub calls | Dec 15 | One model per chat mode through PolyStrata on Minty (this repo #16). Auto uses Qwen3.6. |
| 3. What counts as Cassini starting work | Dec 16, 12:09 AM | "if is it like a planned non trivial thing it goes on there": a task on Tasks when Cassini writes a plan of 2+ steps or Riley hands it a job outright. One-shot answers, single lookups and quick tool calls stay in chat only. |
| 4. Fold test of the phone models | Dec 16, 10:44 AM | "With tap to talk": the speed and memory test of LFM3-1.7B (Fast) and Nanbeige4.3-3B (Smart) runs over adb from the desktop during a tap-to-talk Fold test, while the phone is plugged in. This is his OK for that test. Earlier bench results were never found, so it counts as not done. |
| 5. Brain-dump details | Dec 16 | All decided: see `brain-dump.md`. |
| 6. Testing on a real device (voice) | Dec 15, 11:59 PM | "Hub test + checklist": a desktop script streams a recorded clip into the hub like the phone, checks words come back and audio is spoken back, then repeats with the stream cut midway to prove the clip fallback, on every build. Riley proves the phone mic with a ~5-tap checklist on the Fold. |
| 7. What Make holds | Dec 16, 12:11 AM | "Cassini's creations": artifacts are documents, diagrams and lists Cassini makes when he asks, saved on the hub, viewable on any device. Templates are saved prompts he reruns with one tap. |
| 8. Agents and Nix-forge | Dec 16, 12:16 AM | "Paired PRs": when a Cassini piece needs a Nix-forge change, the agent opens both PRs, each linking the other. Nothing merges until he says "merge". |
| 9. Cover screen check | Dec 16, 10:45 AM | "Add to Fold test": one adb screenshot of the app on the cover screen during the Fold test, checking the four bottom tabs and the voice pill. Dec 16: the voice pill fits at 360 dp. |
| 10. Colours near orange | Dec 16 | Done (rose and sky blue). |
| 12. Prompts to a closed app | Dec 16, 12:12 AM | "Always-on": the app keeps a background hub connection over Tailscale as a foreground service with a permanent notification, using a notification-only token that can't read anything else. Battery cost on the Fold not measured yet. |
| 13. Model for the 2-hourly guesses | Dec 16, 10:42 AM | "Qwen3.6", through the hub's central model queue like every other job (see below). |
| 14. SwitchBot hub | Dec 16, 10:52 AM | "Use the Hub 2": he already owns one (Matter bridge, up to 8 bridged devices). No purchase. |
| 15. Backups | Dec 16, 12:13 AM | "No backups yet": no backup of the hub database for now, on purpose. No agent builds one. |

## New direction (Dec 16)

- **Cassini is its own entity.** His words: "i want cassini to be like its
  own entity, like jarvis, but not jarvis, mine". His pick "both": one
  consistent character (personality, voice, knows him) AND the one brain that
  runs all the work. The brain dump, the overnight agent, a day agent and the
  guesses become Cassini's jobs.
- **Problems file (self-fix loop).** His words: "i can have it have a probmel
  file that it reads at night and fixes stuff that i complain to cassini about
  cassini". Approval, his pick "When I complain": Cassini logs the complaint
  to the problems file and asks "Want me to fix this tonight?". His yes
  approves that night's job; the PR still waits for his "merge".
- **Central model queue.** His words: "i want there to be a cenetral queue
  for tasks and everything that uses the model so no overlap and effecent
  schedueling then possable". Confirmed shape ("That's right"):
  1. Everything that wants a Minty model asks one queue first; nothing talks
     to PolyStrata directly.
  2. One job at a time, grouping jobs on the same model to switch as little
     as possible.
  3. His live chat always goes first; background jobs wait their turn instead
     of running at fixed times.
  Where (his pick "Hub"): widen `backend/hub/hub/flint.py`'s priority queue to
  every model and every user of Minty, including agents and Cursor, which ask
  the hub before using Minty.
- **Rename Jarvis to Cassini everywhere.** His pick "Rename after voice": its
  own job after tap to talk (now merged). Includes copying the `jarvis`
  Postgres database to `cassini` (PIN, keys, history) and the stt/tts check
  jobs. Draft PR #23 holds the plan. Still open inside it: the Kotlin package,
  the voice folder name and PR order. Risk: copied tables owned by the
  `jarvis` role. On Dec 17 he said "Nothing now" for the rename.

## Dec 17 2026, midday

Chat memory, first tools, Cassini's files (system prompt, `user.md`,
`soul.md`, `opinions.md`) and dreaming were decided with Riley on Dec 17
between 11:27 AM and 12:16 PM. Each decision, in his words, is in the job
file that builds it: `jobs/01-chat-memory.md` to `jobs/04-dreaming.md`.
Dreaming now runs on Qwen3.6, not Flint, and edits the files itself with
Undo instead of asking first.

## Dec 19 and 20 2026: cards on command, web search and feeds

The card decisions, in his words, are in `jobs/09-card-on-command.md`: ask in
chat; feeds first, then web snippets; no pop-up; a follow-up message that opens
the card; a waiting request is saved and dropped after 12 h; Undo cancels or
archives; with Smart or Flint loaded it waits.

- Web search blocked by CAPTCHAs (Dec 20, pick 3): leave web search as it is
  and add a lot more feeds. No CAPTCHA bypass tool was installed.
- Feeds (Dec 20, pick 1): about 4 more in every category.

## Still open

See `open-picks.md`: 11 (profiles, parked), 16 (after the 21 days),
17 (passkeys on desktop apps, "Decide later").
