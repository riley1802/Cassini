# Job 8: the Health tab

Needs jobs 2, 3 and 4 merged (tool registry and Schedule tools; database
files with history and Undo; the 4 AM dreaming run).

## Goal

A Health tab in the app that plans Riley's day around meals, water and
breaks, logs what he actually ate, drank, slept and took, and checks in when
the log shows a gap. Its own chat always knows his health profile; normal
chat looks it up only when needed.

## Decided (Riley, Dec 17 2026)

- Idea (11:22 AM): instead of body nudges, "a full separate Health tab";
  talking there uses health and autism info to help plan his day, eat and
  drink water.
- Main job (3:26 PM, pick 4, "All of it"): day planner (meals, water, breaks
  placed around his Schedule), check-ins (ate / drank / slept, logged), and a
  quick log of what he actually did so the plan adjusts.
- Where the info comes from (3:27 PM, pick 3): what he tells Cassini or logs,
  plus Android Health Connect on the phone (steps, sleep, heart rate when
  something writes it), plus his Tasks and Schedule.
- Sleep watch (3:39 PM): he doesn't normally wear one to sleep, "but I want
  the option to, so leave it in there". Health Connect sleep data is read
  when it exists; nothing breaks when it doesn't.
- Check-ins (3:28 PM, pick 3, "Cassini decides"): a phone notification when
  the log shows a gap (for example no food since breakfast, or no water for a
  while), timed around his Schedule. Not fixed times.
- Logging (3:28 PM, pick 3): Meal, Snack and Water buttons in the tab, plus
  anything he tells Cassini in chat gets logged. No food photos.
- Meds (3:39 PM): "yes, it should track them". Not routine: "random things I
  take here and there". So meds are logged when taken, with no schedule.
- Health profile (3:29 PM, pick 3 changed by Riley): a separate health
  profile in the database (never in this public repo). The Health tab's chat
  "always" has it loaded. Normal chat gets it only "if I ask it to, or if
  something in the context deems it necessary": a tool call, not loaded with
  every message. Cassini can add to it with Undo, like `user.md`.
- Day plan display (3:33 PM, pick 3): a timeline of today in the Health tab,
  and the same items in Schedule marked as health items in their own colour
  (not orange or amber, see `../rules.md`). Editing one changes the other.
- Layout (3:33 PM): "replace the sessions button with the health tab and the
  day plan". The Sessions sheet (3:36 PM, "Yes, drop it") is deleted: it only
  showed sample data and its rows did nothing.
- When the plan is made (3:37 PM, pick 3): a draft during the 4 AM dreaming
  run (Qwen3.6), redone when Schedule changes or the log falls behind.
- Who redoes it during the day (3:37 PM, pick 3): rules on the hub shift the
  rest of the day right away (no model); Qwen3.6 refines it when Minty is
  free. Same pattern as email triage (job 7).

## Where the code is

- Bottom bar: `app/src/main/kotlin/dev/riley/jarvis/ui/shell/BottomBar.kt`
  (the Sessions button, `onOpenSessions`), `ui/shell/JarvisApp.kt`
  (`Overlay.Sessions`), `ui/sessions/SessionsSheet.kt`, and the sample data in
  `data/FakeData.kt` / `data/Repositories.kt` / `data/Models.kt`
  (`SessionSummary`, `Computer`).
- Notifications: `app/.../alerts/AlertReceiver.kt` and `AlertScheduler.kt`
  already show Schedule alerts; reuse the channel code.
- Schedule: `backend/hub/hub/db.py` schedule functions; Schedule tools from
  job 2 in `backend/hub/hub/tools.py`.
- Database files with history and Undo: `cassini_files` from job 3.
- Nightly run and the model queue: job 4, `backend/hub/hub/flint.py`.
- Protocol: `backend/hub/PROTOCOL.md` (change hub and app together).

## Steps

1. **Remove Sessions.** Delete the Sessions button, `Overlay.Sessions`,
   `SessionsSheet.kt` and their sample data. Why: the Health tab takes that
   spot and the sheet did nothing real. Check: JVM tests and UI tests compile
   with no Sessions references left (`grep -rn Sessions app/src`).
2. **Health tables.** `health_log` (kind: meal, snack, water, med, sleep,
   note; text; amount if given; at; source: button, chat, health_connect) and
   `health_plan_items` (day, kind, start, end, text, schedule_item_id, made_by:
   dreaming, rules, qwen). Undo uses the job 2 pattern. Check: pytest for add,
   undo and list by day.
3. **Health profile.** A `health.md` file in `cassini_files` (job 3), with
   full history and Undo; empty at start (Riley fills it by talking; nothing
   personal is committed). Tools `read_health_profile` and
   `edit_health_profile` in the registry. Check: pytest that normal chat
   requests do NOT include the profile unless the tool was called, and that
   Health tab requests always do.
4. **Logging tools.** `log_health` (meal, snack, water, med with free text,
   note) and `list_health_log` in the registry, so chat anywhere can log ("had
   a burrito", "took an ibuprofen"). Meds have no schedule and no reminders.
   Check: pytest with a fake model calling `log_health`.
5. **Health Connect on the phone.** Read steps, sleep sessions and heart rate
   with `androidx.health.connect:connect-client`, ask for read permission once
   in the Health tab, and send new records to the hub (new protocol message,
   documented in `PROTOCOL.md`). No data means no error: the tab just shows
   nothing for that part. Check: JVM test with a fake Health Connect client;
   hub pytest for the new message.
6. **Day plan.** Nightly: the job 4 run also asks Qwen3.6 for today's plan
   (meals, water, breaks) from Schedule, Tasks, the health profile and the last
   days' log; items are saved in `health_plan_items` and mirrored into
   Schedule as health items, linked both ways. Check: pytest with a fake model
   and a fake Schedule.
7. **Day re-plan.** When Schedule changes or the log falls behind the plan,
   hub rules shift the remaining items right away (no model); then a
   `BACKGROUND` job asks Qwen3.6 to refine when Minty is free (skipped when
   Minty is off or a game is running, as in job 4). Check: pytest for the rule
   shift (moved class, skipped lunch) and for the skip.
8. **Check-ins.** Hub rules spot gaps (no meal logged for a long stretch, no
   water for a while), pick a time that doesn't land on a Schedule item, and
   send a check-in; the app shows it as a notification that opens the Health
   tab. Check: pytest for the gap rules with a fake clock; app test for the
   notification intent.
9. **The Health tab.** Replaces the Sessions button. Shows today's timeline
   (plan items and what was logged), the Meal / Snack / Water buttons, and a
   chat that always has the health profile loaded. Same design rules as the
   rest of the app (`../app-design.md`). Check: Compose UI tests compile; JVM
   tests for the view model.

## Tests

- Hub: `nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'`.
- App: `gradle testDebugUnitTest`, and the androidTest sources compile.
- Say plainly in the PR what only compiled and what actually ran.

## Not in this job

- Food photos (3:28 PM: no photos).
- Med reminders or schedules (meds are taken "here and there").
- Advice on doses or medical decisions.
- Buying or setting up a sleep watch.

## Open questions (ask Riley, don't pick)

- The gap lengths for check-ins (how long without food, without water).
- Whether the Health tab gets a Med button too, or meds are logged by chat
  only.
- The health items' colour in Schedule.
- What the tab icon is.
