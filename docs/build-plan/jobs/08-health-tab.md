# Job 8: the Health tab

Needs jobs 2, 3 and 4 (tool registry and Schedule tools; database files with
history and Undo; the 4 AM dreaming run). It does not need jobs 5-7. Build it
after job 4. While nothing is merged, branch it off job 4's branch
(`../lanes.md`, "Stacking"); once jobs 2-4 are merged, branch off `main`.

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
  the log shows a gap, timed around his Schedule. Not fixed times.
- Check-in gaps (Riley's later answer, Dec 17): check in after **3 hours with
  no food** and **2 hours with no water**. He may change these later, so they
  are settings the hub reads, not numbers buried in code.
- Check-in wording (Riley, Dec 18): the notification title is "Eaten since
  9:40 AM?" and the body is "No food logged for 3 hours." Water uses the same
  pattern. The time is when the last food (or water) was logged; the hours
  are the gap.
- Logging (3:28 PM, pick 3): Meal, Snack and Water buttons in the tab, plus
  anything he tells Cassini in chat gets logged. No food photos.
- Meds (3:39 PM): "yes, it should track them". Not routine: "random things I
  take here and there". So meds are logged when taken, with no schedule.
- Med button (Riley's later answer, Dec 17): the Health tab gets a **Med**
  button. It shows the meds he took recently (tap one to log it again) and a
  way to type a new med. Chat logging works too: "took 2 ibuprofen" is logged
  as a med. Still no schedule and no reminders.
- Med history (Riley, Dec 18, "Full history"): the Med sheet's recent list reads
  every med he ever logged from the hub, chat-logged ones included, newest
  first with no repeats (`health.meds.get` / `health.meds`, `PROTOCOL.md`). The
  phone's own short list is only a fallback when the hub can't be reached.
- Button layout (Riley's later answer, Dec 17): **Meal, Snack, Water and Med**
  stack vertically at the bottom right, above the Health tab's spot in the
  bottom bar. They show on the Health tab only.
- Tab icon (Riley's later answer, Dec 17): a plain heart, with an outline
  version (not selected) and a filled version (selected), added to
  `JarvisIcons` like the other tab icons.
- Schedule colour (Riley's later answer, Dec 17): health items in Schedule use
  **Phosphor, `#6BF178`**. It is close to the Ready green (`#4ADE80`, the
  `statusReady` and `online` colours in `Color.kt`), so check that a health
  item and a ready or online marker can't be told apart only by hue where
  they sit side by side; use the item's label and icon too. It is not orange
  or amber (`../rules.md`).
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
  (the Sessions button, `onOpenSessions`), icons in `ui/icons/JarvisIcons.kt`,
  colours in `ui/theme/Color.kt`, `ui/shell/JarvisApp.kt`
  (`Overlay.Sessions`), `ui/sessions/SessionsSheet.kt`, and the sample data in
  `data/FakeData.kt` / `data/Repositories.kt` / `data/Models.kt`
  (`SessionSummary`, `Computer`).
- Notifications: `app/.../alerts/AlertReceiver.kt` and `AlertScheduler.kt`
  already show Schedule alerts; reuse the channel code.
- Schedule: `backend/hub/hub/db.py` (`schedule_items` table and functions);
  Schedule tools from job 2 in `backend/hub/hub/tools.py`.
- Database files with history and Undo: `cassini_files` from job 3.
- Nightly run and the model queue: job 4, `backend/hub/hub/flint.py`.
- Protocol: `backend/hub/PROTOCOL.md` (change hub and app together).

## Steps

1. **Remove Sessions.** Delete the Sessions button, `Overlay.Sessions`,
   `SessionsSheet.kt` and their sample data. Why: the Health tab takes that
   spot and the sheet did nothing real. Check: JVM tests and UI tests compile
   with no Sessions references left (`grep -rn Sessions app/src`).
2. **Health tables.** Everything is in the database only (see "Health data"
   below). Undo uses the job 2 pattern.
   - `health_log`: kind (meal, snack, water, med, sleep, note), text, amount
     if given, `at`, `ended_at` (sleep only, empty otherwise), source (button,
     chat, health_connect).
   - `health_metrics`: the numbers Health Connect sends that aren't events:
     kind (steps, heart_rate), value, `start_at`, `end_at`, source. A record
     with the same kind, start, end and source replaces the old one, so
     sending the same batch twice changes nothing.
   - `health_plan_items`: day, kind, start, end, text, `schedule_item_id`,
     made_by (dreaming, rules, qwen).
   - `health_settings`: the check-in gaps (food 3 h, water 2 h at the start).
   Check: pytest for add, undo and list by day on each table, and for the
   repeat-batch case on `health_metrics`.
3. **Health profile.** A `health.md` file in `cassini_files` (job 3), with
   full history and Undo; empty at start (Riley fills it by talking; nothing
   personal is committed). Tools `read_health_profile` and
   `edit_health_profile` in the registry.
   **Marking Health tab messages:** `chat.send` gets an optional `surface`
   field (`"health"` from the Health tab; leaving it out means normal chat),
   documented in `PROTOCOL.md` and stored on each message. The hub loads the
   profile whenever the turn's `surface` is `health`, and never otherwise
   unless the tool was called. The Health tab's chat is its own chat, always
   sent with `surface: "health"`. Check: pytest that a normal chat request does
   NOT include the profile unless the tool was called, that a `surface:
   "health"` request always does, and that the surface is stored and returned
   with the message.
4. **Logging tools.** `log_health` (meal, snack, water, med with free text,
   **sleep** with a start and end or a length, note) and `list_health_log` in
   the registry, so chat anywhere can log ("had a burrito", "took 2
   ibuprofen", "slept 6 hours"). Meds have no schedule and no reminders. A
   sleep entry he types and a Health Connect sleep session both go in
   `health_log` as kind sleep; if both cover the same night, the typed one
   wins and the session is kept but marked as covered. Check: pytest with a
   fake model calling `log_health` for a meal, a med and a sleep entry.
5. **Health Connect on the phone.** Read steps, sleep sessions and heart rate
   with `androidx.health.connect:connect-client`, ask for read permission once
   in the Health tab, and send new records to the hub (new protocol message,
   documented in `PROTOCOL.md`). Steps and heart rate are stored in
   `health_metrics`, sleep sessions in `health_log`. No data means no error:
   the tab just shows nothing for that part. Check: JVM test with a fake
   Health Connect client; hub pytest for the new message, including sending
   the same batch twice.
6. **Day plan.** Nightly: the job 4 run also asks Qwen3.6 for today's plan
   (meals, water, breaks) from Schedule, Tasks, the health profile and the last
   days' log; items are saved in `health_plan_items` and mirrored into
   Schedule as **health items**. Schedule items get a `category` (empty for
   normal items, `health` for these) that the hub sends to the app, and the
   app draws `health` ones in Phosphor `#6BF178` with the same label and icon
   rules as other items. Each plan item and its Schedule item point at each
   other (`schedule_item_id` and a matching link on the Schedule row);
   editing, moving or deleting either one changes the other, and each change
   has Undo. Check: pytest with a fake model and a fake Schedule (create,
   edit from each side, delete from each side, Undo); app test that a `health`
   item gets the health colour and a normal one doesn't.
7. **Day re-plan.** When Schedule changes or the log falls behind the plan,
   hub rules shift the remaining items right away (no model); then a
   `BACKGROUND` job asks Qwen3.6 to refine when Minty is free (skipped when
   Minty is off or a game is running, as in job 4). Check: pytest for the rule
   shift (moved class, skipped lunch) and for the skip.
8. **Check-ins.** Hub rules spot gaps (no food logged for 3 hours, no water
   for 2 hours, read from `health_settings`), pick a time that doesn't land on
   a Schedule item, and send a check-in. Meals and snacks both count as food.
   Format of the notification:
   - Its own channel, "Health check-ins" (not the Schedule alerts channel), so
     he can mute it alone. Reuse the channel code in `AlertReceiver.kt`.
   - One notification per gap kind, replaced rather than stacked: a new food
     check-in replaces the earlier food one.
   - Wording (decided, see "Decided"): the title is a question with the time
     of the last log ("Eaten since 9:40 AM?"), the body says how long ("No
     food logged for 3 hours."). Water uses the same pattern ("Had water since
     11:10 AM?", "No water logged for 2 hours."). The hours are the gap, in
     whole hours. Never a diagnosis or advice.
   - Tapping it opens the Health tab. Nothing is logged by just tapping or
     dismissing it.
   - The hub sends a check-in message over the protocol (documented in
     `PROTOCOL.md`: kind, since-time, the gap length); the app builds the
     notification, so the wording lives in one place.
   Check: pytest for the gap rules with a fake clock (including a changed
   setting and a gap that falls on a Schedule item); app test for the
   notification channel, text and intent.
9. **The Health tab.** Replaces the Sessions button, with the plain heart icon
   (outline and filled versions added to `JarvisIcons`). Shows today's
   timeline (plan items and what was logged) and a chat that always has the
   health profile loaded (sent with `surface: "health"`). The **Meal, Snack,
   Water and Med** buttons stack vertically at the bottom right, above the
   tab's bottom-bar spot, on this tab only. Meal, Snack and Water log
   straight away. Med opens a small list of recent meds to tap, plus a field
   for a new one. Same design rules as the rest of the app (`../app-design.md`).
   Check: Compose UI tests compile; JVM tests for the view model (the Med
   list shows recent meds, newest first, with no repeats).

## Tests

- Hub: `nix-shell backend/hub/shell.nix --run 'cd backend/hub && python3 -m pytest -q'`.
- App: `gradle testDebugUnitTest`, and the androidTest sources compile.
- Say plainly in the PR what only compiled and what actually ran.

## Health data

Riley's health data stays in the database only: the health profile, the log,
the metrics, the plan, the check-in settings. None of it goes in this repo,
in a test, in a fixture, in a log line or in a PR description. Tests use
made-up values that are plainly fake ("test med", not a real drug and dose).

## Not in this job

- Food photos (3:28 PM: no photos).
- Med reminders or schedules (meds are taken "here and there"). The Med button
  only logs.
- Advice on doses or medical decisions.
- Buying or setting up a sleep watch.

## Open questions (ask Riley, don't pick)

None open. The gap lengths, the Med button, the Schedule colour, the tab icon
and the check-in wording are all answered and written under "Decided".
