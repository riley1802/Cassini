# Job 4: dreaming (nightly)

Needs job 3 merged.

## Goal

Each night Cassini goes over the day and updates `user.md`, `soul.md` and
`opinions.md`, then tells Riley in the morning what changed.

## Decided

- Nightly dreaming around 4 AM Central (Dec 1, "Every night, around 4 AM").
  If Minty is off or MX Bikes is open, skip that night ("Skip to next night").
- File updates happen in dreaming: "I want that dreaming phase to include
  this, and I want it nightly" (Dec 17, 12:08 PM).
- Model: "qwen 3.6 to be the dreaming model", not Flint (Dec 17, 12:09 PM).
  This replaces Dec 1's "Flint can run the sweep".
- Rules: "today's rules win for dreaming" (Dec 17, 12:09 PM). Dreaming edits
  the files itself, keeps full history, and shows the changes in the morning
  with Undo. This replaces Dec 1's "suggest, Riley approves each one". A
  "forget" from Riley still deletes outright.
- Opinions are earned (Dec 17, "Earns them"); dreaming is where most of them
  form.
- Runs through the hub's model queue as a background job, so live chat goes
  first (`../decisions.md`, central model queue).

## Steps

1. **Nightly job.** A hub job at about 4 AM America/Chicago, queued at
   `BACKGROUND` priority in `flint.py` with Qwen3.6. It skips when Minty is
   unreachable or an MX Bikes process is running on Minty, and logs why.
   Check: pytest with a fake clock and fake Minty states.
2. **The dream.** Give Qwen3.6 the day's messages, `user.md`, `soul.md` and
   `opinions.md`, and the edit tools from job 3. Each change is stored as a
   version with `who = dreaming` and a one-line why. Check: pytest with a fake
   model that edits one opinion.
3. **Morning summary.** The next time Riley opens the app, Cassini's first
   message lists what dreaming changed, one line each, with Undo per line.
   Check: hub pytest + app tests for the message and Undo.

## Not in this job

- Fixing problems-file items at night.
- Brain-dump planning at 8 AM.

## Open questions (ask Riley, don't pick)

- Morning summary: first app open, or a fixed time.
- How long a dream may run before it stops.
