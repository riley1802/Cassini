# 21-day self-observation plan

**Plan only: nothing is built.** It starts at rollout chunk 17, once the
check-ins exist in the Cassini app. Riley said yes to this on Dec 9 2026 and
wants it inside the app.

**Purpose:** find the needs Riley does not notice, from data he already
generates, before adding more sensors or prompts. Measure first, change later.

## What is recorded

Passive, no effort from him:

- ActivityWatch: active window, idle time, browser tabs (Minty, Surface, desktop).
- Shell history with timestamps and durations (atuin) and git commit times.
- Claude Code session logs (timestamps of sessions starting and ending).
- Phone: foreground app and what is playing (the Cassini app's phone watcher).
- How long he takes to answer each prompt (acknowledgement latency).
- Later, when they exist: room presence and CO2, SwitchBot temperature, watch
  sleep and heart rate.

Active, one tap each, three times a day at random moments inside set windows,
in the Cassini app:

1. Energy, 1 to 5.
2. Body check, multi-select: hungry, thirsty, bathroom, fine.
3. Last meal: under 2 h, 2 to 5 h, over 5 h.

The body check doubles as interoception practice: each prompt is a cue to
check in. Food and drink logs, with optional voice notes, also feed the data.

## Write these on day 0, so the model cannot invent them

1. Does session length predict next-day start latency?
2. When does he actually start work (first commit or Claude session) relative
   to waking?
3. Do "thirsty" answers cluster after more than 3 hours at the desk?
4. Does CO2 above 1000 ppm coincide with shorter sessions? (only once a CO2
   sensor exists)
5. Which prompt types get answered fastest, and does answer time grow week over
   week? (habituation)

## Analysis rule

- Database queries compute the features and the numbers first.
- The model may only **describe** an effect that appears at least **10 times**
  and must state the real counts. Anything below that is "not enough data".
- A weekly three-bullet summary plus one proposed change; he approves or
  rejects with one tap.

## End of the 21 days

- Pick at most **two** changes. Riley thinks two may be overwhelming; the
  number stays at two for now and is revisited once he sees real results.
- **Stop rule:** if check-ins feel aversive (more than half ignored for three
  days), drop to one a day. That drop is itself a finding.
- Why habituation is designed in: in the HeartSteps trial, the effect of
  walking suggestions faded about 2% a day and was indistinguishable from zero
  by day 28 (Klasnja et al., Annals of Behavioral Medicine, 2019). A second
  study (Drink Less, JMIR mHealth and uHealth, 2023) found no significant fade.
  His own answer data will say which applies to him.
