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

## 10. Colours close to orange
Riley picked the titanium accent, but its gradient ends in gold `#D9A54B`,
and "needs input" is amber `#FBBF24`. Both are near orange, which he
dislikes. To raise with him in the styling polish pass; don't change them
before.

## 11. Profiles for other people
A parked idea (Dec 1): "This is just a concept. I don't actually know if I
want to do this." Don't build. The hub stays single-user.
