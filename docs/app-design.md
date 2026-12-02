# Cassini app design

Riley's picks for how the app looks and behaves (Dec 1-2 2026).

## Look

- Looks and moves like the Claude Duet app, with Cassini's own name and
  icon. No Claude or Anthropic name or logo anywhere.
- Palette: Chrome. Box corners 6 dp. Buttons and the bottom bar: Chamfer
  (cut corners). The whole UI is 8% larger than the reference.
- Accent: heat-tinted titanium, one token in `ui/theme/Color.kt`.
- Icon: Silver tile.
- Add to chat: an edged button with a white plus.
- No orange. Riley dislikes it. Two colours sit near it today and are due
  for review in the styling pass: the amber "needs input" status colour
  (#FBBF24) and the gold end of the titanium gradient (#D9A54B).

## Behaviour

- Voice call: a quiet pill in the header, "like someone handing me a note":
  mute on the left, waveform and "Voice · 4:12" in the middle, end call on
  the right.
- Settings: a switch for each of Flint's tools; no Usage row; Rules later.
- Drawer: one "Everything" channel, built so more can be added.
- Tabs: Chat, Tasks, Make, Schedule.
- Schedule tab (layout A): a "Next up" card with a live countdown, then the
  rest grouped by day (automatic runs, planned sessions, due dates,
  reminders).
- Per-chat model switch: Auto, Fast, Smart, Flint; Auto by default.
- The name "Cassini" comes from one string, `app_name` in
  `app/src/main/res/values/strings.xml`; every screen reads it from there.

## Later

- A full styling pass so it looks like a finished app, not a prototype.
- Connect to the hub with PIN and passkey sign-in (the app still runs on
  sample data).
