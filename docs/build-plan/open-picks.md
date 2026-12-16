# Open picks: choices Riley has NOT made

Every item here is **OPEN**. Don't build anything that depends on one.
When you reach one, put it to Riley in your report: one question, the
options, and the facts behind each. A "lean" below is only what an earlier
helper suggested; it is not his decision.

When he answers, move the answer into `status.md` or `roadmap.md` (with his
words and the date) and delete it here.

## 1. How Nix-forge reads this private repo (blocks roadmap 1.1)
Both the desktop's deploy (Comin, as root) and Nix-forge's CI runner build
the flake, so both need to read this repo.
- A: a fine-grained GitHub token, this repo only, Contents read, in Nix's
  `access-tokens`. It expires on a date he picks; renewing means making a
  new one.
- B: a read-only SSH deploy key for this repo, kept encrypted in Nix-forge
  like Comin's own key. No expiry. Riley pastes the public half into this
  repo's Settings > Deploy keys once.
- Lean (Dec 3): B, because it matches how Comin already reads Nix-forge.

## 2. Which model the hub calls, and how it shares Minty (blocks 1.3)
PolyStrata on Minty loads one model at a time: Flint, Qwen4 (coding) and
Qwen3.6 (prose, images). The overnight agent uses Qwen4 at 512K and
Qwen3.6 at 128K at night, so a chat to the hub at night would swap models
under it. Open: which model the hub uses for hard requests, and what happens
to a hub request while the overnight agent holds Minty (wait in the queue,
swap, or answer "busy").

## 3. What counts as Cassini starting work (blocks 2.1)
- 1: every answer Flint gives.
- 2: only messages Riley sends off as a task (a button in chat).
- 3: only tool work (nothing shows until Flint has tools).

## 4. Phone models: the Fold test (blocks 1.5)
The plan says each phone model gets a speed and memory test on the Fold
first, and that test needs Riley's OK. He also said (Dec 4) the phone-model
build waits until later.

## 5. Brain-dump details (blocks parts of 2.2)
Listed in `brain-dump.md` under "Open".

## 6. How the overnight agent tests on a real device
The emulator and the Fold (by USB) are on the desktop, driven with
mobile-mcp and Maestro (set up Dec 3 to 4, and being wired for Qwen Code on
Qwen3.6). The overnight agent runs on Minty. Not decided: whether the
overnight agent runs on-device tests at all, and how. Also not checked:
whether Minty has JDK 21, Gradle 9.9.2 and the Android SDK for local builds;
GitHub builds and unit-tests every push anyway.

## 7. What Make holds for real (blocks 2.4)
Make is sample data (templates and artifacts). Nothing decided.

## 8. Whether the overnight agent works in Nix-forge
Roadmap 1.1 and any new hub setting are Nix-forge changes. Not decided
whether the overnight agent opens Nix-forge PRs or leaves that to Riley's
other helpers.

## 9. Cover screen check
Not checked on the Fold's cover screen: the four bottom tabs (about 55 dp
each; "Schedule" is about 52 dp wide) and the voice pill (fits only as
"Voice · 4:12", assuming a 360 dp wide cover). Needs a look on the real
phone.

## 10. Colours close to orange (decided Dec 16)
Riley picked both replacements himself from three options each: the gold
end of the titanium gradient `#D9A54B` became rose `#E58BB5`, and "needs
input" amber `#FBBF24` became sky blue `#38BDF8`. He kept the accent mid
tone `#A4808E` (the old purple-gold midpoint) as it was. Done in the styling
pass; nothing left open here.

## 11. Profiles for other people
A parked idea (Dec 1): "This is just a concept. I don't actually know if I
want to do this." Don't build. The hub stays single-user.

## 12. How prompts reach the phone while the app is closed (blocks neuro rollout chunk 9)
Riley chose the Cassini app instead of ntfy (Dec 9 2026). But the app only
holds a hub connection while it is open, and the sign-in resume token is
memory-only. Open: how a prompt gets to a closed app.
- A: a persistent foreground connection (an always-on notification in the
  shade; the app stays connected over Tailscale).
- B: phone alarms only (the app schedules its own local alarms from rules the
  hub sends ahead of time; no live push).
- C: a separate small push app or service just for waking the app.
Either way the app needs a notification-only token that can't read anything
else. Nothing decided; see `docs/neuro/architecture.md`.

## 13. Which model writes the 2-hourly guesses, and how it shares Minty (blocks neuro rollout chunk 19)
Same Minty sharing problem as pick 2: PolyStrata loads one model at a time
and the overnight agent holds it at night. Open: which model writes the quiet
labelled guesses, and whether they wait, swap or are skipped at night.

## 14. Which SwitchBot hub (blocks the later room-sensing chunks)
Hub 2, Hub 3 and Hub Mini Matter-enabled can act as Matter bridges. Open: which
one, and whether to buy it at all yet. No cost beyond Riley's time and effort
was his rule (Dec 9 2026). Pico W sensors come after.

## 15. Backups
Riley rejected Google Drive (Dec 9 2026) and said he doesn't know if he wants
any backup option right now. Open: whether to back up at all, and where.

## 16. How many changes at the end of the 21-day observation
The plan says at most two. Riley said two may be a little overwhelming and
that he may revisit it. Open until he has seen real results.

## 17. Passkeys on the Compose desktop apps
The Minty and Surface apps use a PIN only until this is decided. Open:
whether to add passkeys, and how.
