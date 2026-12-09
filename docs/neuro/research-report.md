# AuDHD-adapted digital life for Riley: the research report (Dec 9 2026)

> **Read `decisions.md` first.** This report was written before Riley's
> decisions of Dec 9 2026. Where they differ, `decisions.md` wins: the Cassini
> app replaces ntfy (every "ntfy" below), the water scale is out, the Galaxy
> Watch is much later, and the laptop and Surface get Compose desktop apps.
> The report's four deliverables were rebuilt around the decisions and live in
> their own files: [communication profile](communication-profile.md),
> [architecture](architecture.md), [30-day rollout](rollout.md) and
> [self-observation plan](observation-plan.md). Bracketed numbers like [12]
> point to the source list at the end. Evidence grades are as in the brief:
> [peer-reviewed], [clinical guidance], [community/lived experience], [vendor
> claim], [unverified]. The report text is the research tool's output; items it
> marks "not re-checked" or "[unverified]" were not verified.

## TL;DR

- **What works best (evidence-ranked):** external prompts that break inertia,
  which autistic adults themselves describe as "no way out except from external
  intervention" [peer-reviewed]; body doubling (human or AI presence raised task
  speed in a 12-person ADHD study) [preprint][1]; and fewer, better-timed
  notifications. LLM-specific evidence for neurodivergent users is mostly
  qualitative or prototype-stage [peer-reviewed/preprint].
- **What backfires:** "neurotypical" verbose responses, sycophancy, rumination
  loops and over-nagging. In HeartSteps, walking suggestions first raised 30-min
  step counts by 167 steps, but the effect "diminished linearly over time at 2%
  per day" and was indistinguishable from zero by day 28 (Klasnja et al., Annals
  of Behavioral Medicine, 2019) [peer-reviewed]. Design for habituation, rotate
  surfaces, and require every surface to replace another.
- **What to do now:** install the communication profile; start ActivityWatch
  plus shell/git/Claude-log capture; collapse alerts into two lanes; build the
  "smallest next step + resume card" endpoint overnight; run a 21-day
  self-observation log before buying more sensors.

## Do first (ranked) and later (ranked)

Superseded by `rollout.md`. The original lists were:

1. Install the communication profile (30 min).
2. Turn on passive logging: ActivityWatch via the home-manager module on the
   desktop, the .deb on Minty, plus atuin shell history (1 hour).
3. Collapse alerts into two lanes and set a Fold work mode (1 hour).
4. Build the `/next-step` and `/resume` endpoints (1 overnight build plus 20 min review).
5. Start the 21-day self-observation log (20 min setup, then about 30 s/day).

Later: email triage (2 overnight builds plus 1 hour); room sensor node (an
afternoon); Gadgetbridge wearable (an afternoon); CalDAV stack (an afternoon);
an 8-week interoception practice block started only after baseline data exists
(10 min/day).

---

## 1. Foundations: what is actually known

**Key findings**

- **Co-occurrence is common and under-recognised.**
  - 44.8% of 165 adults with ADHD screened positive for autistic traits on the
    AQ-10 (Adamis et al., 2025) [peer-reviewed].[2]
  - A 2025 analysis of 1.9 million US health insurance claims found only 1.7% of
    adults with ADHD carry an autism identification, which the researchers say
    "may signal potential underdiagnosis" [peer-reviewed, reported by National
    Geographic].
  - In a 2025 BMC Health Services Research analysis of 2022 US commercial
    claims, 59.3% of autistic adults (and 52.3% of autistic children) had a
    co-existing ADHD diagnosis [peer-reviewed].
- **The AuDHD-specific mechanism literature is tiny.** A 2026 review of
  executive function and emotion regulation found only two AuDHD studies
  (Barnes 2025, Conner 2023), and they disagree [secondary summary of a
  peer-reviewed review].[3] Most "AuDHD is X" claims are **community/lived
  experience**.
- **The "novelty vs routine" tension is real in lived experience but untested as
  a construct** [community]. The design consequence is a hypothesis to test on
  yourself: fixed structure, rotating surface.

| Trait | Mechanism (brief) | Supports with evidence | Evidence strength |
|---|---|---|---|
| Autistic inertia (start/stop/switch) | Difficulty acting on intentions, "not within conscious control". Worsened by stress (Buckle et al., 2021, n=32) [peer-reviewed].[4] Inertia can also enable deep flow (Rapaport et al., 2023) [peer-reviewed][5] | External prompts; first-step scaffolds; transition warnings | Qualitative only; no intervention trials |
| Task initiation (ADHD) | Reward/activation deficit [clinical consensus] | Body doubling; smallest-next-step | VR study n=12: 8.49 bricks/min alone vs 10.82 (human double) vs 11.06 ("AI" double) [preprint][1] |
| Time blindness / prospective memory | ADHD differences in time estimation and reproduction [peer-reviewed; not re-checked] | Visible elapsed time; time-anchored cues; transition warnings | Mechanism moderate; tool-outcome evidence weak |
| Working memory | ADHD WM deficits are robust in meta-analyses [peer-reviewed; not re-checked] | Externalise everything: capture inbox, resume cards | Strong for deficit, weak for specific apps |
| Decision fatigue / analysis paralysis | "Resource depletion" theory failed large replications [peer-reviewed; not re-checked]. Choice overload is context-dependent | Fewer options, defaults, full comparison tables | Weak mechanism; the practical fix is low-risk |
| Rejection sensitivity ("RSD") | Not a validated diagnostic construct [community]. Emotional dysregulation in ADHD is well documented [peer-reviewed] | Neutral, non-evaluative system tone; no streak-shaming | Community-level for RSD itself |
| Autistic burnout | Chronic exhaustion, skill loss and reduced stimulus tolerance when demands exceed capacity (Raymaker et al., 2020) [peer-reviewed, qualitative] | Load tracking; reducing masking demands; recovery time | Qualitative; no RCTs |
| Masking / camouflaging | Linked to poorer mental health; measured by CAT-Q [peer-reviewed; not re-checked] | Private spaces where no masking is needed; AI that does not demand NT phrasing | Correlational |
| Sensory processing | AuDHD may combine seeking and avoiding. ASD+ADHD sensory-EF links differ from either alone (child data, n=120) [peer-reviewed][6] | Switchable "calm" profiles; controllable stim | Adult AuDHD data sparse |
| Interoception / alexithymia | Alexithymia, more than autism itself, tracks atypical interoception [peer-reviewed].[7] In autistic adults (n=33), emotional clarity, alexithymia and autism explained 61% of the variance in interoceptive confusion [peer-reviewed].[8] ADHD adults showed lower interoceptive accuracy [thesis][9] | External sensing; structured interoceptive training (see section 4) | Mechanism moderate; interventions pilot-level |

**Design implication:** inertia research says initiation and stopping are both
externally broken. Cassini's core job is therefore *interrupting state*, in both
directions, at the right time. Information display is secondary.

---

## 2. Adapting the local AI (Cassini)

**Key findings**

- **Carik et al. (arXiv 2410.06336; ACM)** analysed 61 neurodivergent subreddits
  and found 20 use cases in 5 themes [peer-reviewed].[10]
  - ADHD discussions centred on productivity (26.33%).[11]
  - Autistic discussions centred on interpersonal communication (34.67%).[10]
  - Key problems: "overly neurotypical LLM responses" and the limits of
    text-only interaction. Users share prompts as workarounds.[10]
- **Tether (arXiv 2509.01946)** is an early prototype with internal validation
  only [preprint]. It combines OS-level activity monitoring, RAG over ADHD
  resources and gamification. Despite the "local" framing, it sends prompts to
  Gemini's API. **Borrow:** activity-triggered nudges plus typed prompt templates
  (motivational nudge / task suggestion / emotional check-in).[12][13][14]
- **AI body doubling (arXiv 2509.12153)** was a within-subjects study with n=12
  ASRS-screened adults and 20-min VR sessions [preprint].[1]
  - Efficiency was higher with either double: alone vs "AI" p=.030, dz=-0.90.
    Human vs AI p=1.0.[1]
  - Objective accuracy did not differ; perceived accuracy and sustained
    attention did.[1]
  - **The "AI" was a Wizard-of-Oz human operator.** That supports *presence*, not
    LLM autonomy.[1]
- **"Not Just Me and My To-Do List" (arXiv 2603.17258)** used 22 interviews plus
  a 20-person speed-dating study of 13 AI concepts [preprint]. Task management
  for ADHD adults is "relationally and affectively co-constructed". Tools that
  assume linear time and consistent self-regulation fail. **Borrow:** design for
  rhythms and for "ideal vs actual" plans.[15][16][17]
- **On-device voice framework (arXiv 2507.06864)** is conceptual [preprint]. It
  senses tab churn, app focus and inactivity with rules-based, interpretable
  on-device models, and makes no telemetry. **Borrow:** interpretable rules
  first, ML later.[18][19]
- **System-prompt adaptation may stay at surface level.** A 2026 measurement
  framework (arXiv 2605.00113) distinguishes surface from structural change in
  neurodivergence-prompted responses [preprint].[20] Test your profile with a
  fixed eval set; don't trust the vibe.
- **Backfires** [mixed grades]: verbosity and NT phrasing [peer-reviewed,
  Carik]; sycophancy and rumination amplification (NeuroDock ships detectors for
  both, plus hyperfocus) [vendor/project claim]; over-nagging and habituation
  [peer-reviewed, HeartSteps]; dependency and shame from streaks [community].

**How Cassini should behave (rules)**

1. **Initiation:** one physical action of 2 minutes or less, phrased as a verb
   plus object ("open essay.md, paste the prompt"). Never a list.
2. **Body doubling:** "co-work" mode. A 25 to 50 min session with a declared
   task, check-ins at most every 15 min with one short question, and silence
   otherwise.
3. **Time:** warnings at T-10 and T-2 before transitions. An elapsed-time
   readout on request and in the panel.
4. **Resume:** on return after more than 15 min idle, show one card: last task,
   last file or branch, last decision, next step.
5. **Capture:** voice or text dump, with no categorisation demanded. The nightly
   "dreaming" pass files it and asks you to approve.
6. **Decisions:** 2 to 4 options in a table with numbers and sources, plus a
   recommended default.
7. **Ambiguous speech:** if the request is not fully literal, restate it as
   intent plus the action it would take, and ask yes/no. Never execute on a
   question.
8. **Output:** answer first, one topic, end with one next action.

**Model placement**

| Job | Where | Why |
|---|---|---|
| Prompt timing, escalation, thresholds | No model: rules in the hub | Interpretable, zero tokens, matches the 2507.06864 design |
| STT/TTS, intent routing | Desktop: Nemotron STT on the RTX 3050, Chatterbox on the 1660 Super, router on the CPU (Riley's Dec 2 decisions) | Latency; GPUs are separate 6 GB pools, not 12 GB |
| Prompt phrasing variation, email classification, digests, nightly dreaming | Qwen 35B-A3B on Minty (batch, overnight) | Private data stays local; batch tolerates latency |
| Coding, architecture, hard planning | Cloud Claude (Claude Code) | Quality per token; no body or memory data in prompts |
| Overnight builds | Qwen Code + Qwen4 on Minty | Already his pattern |

**Memory design**

- **Store:** what worked (strategy to outcome), energy/time-of-day patterns,
  transition costs, preferred phrasing, recurring blockers, sensory triggers he
  confirmed, and acknowledgement latencies.
- **Never store or infer:** diagnoses or clinical labels, mood scores inferred
  from voice or text without consent, third-party personal data from email, raw
  audio (superseded: raw audio is kept 30 days by Riley's choice, then deleted),
  or location trails.
- **Protect:** a separate Postgres schema and role, and full-disk LUKS (the spec
  still lists LUKS status as unknown). Exclude body data from cloud prompts.
  Apply the same R0 to R3 risk tiers the AI-SYSTEM-SPEC defines; memory edits are
  R1 and need approval.

**Catalog: assistants and apps**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity, last activity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| NeuroDock | Time sense, task fractionation, memory, guardrails (rumination/hyperfocus/sycophancy) as MCP servers[21][22] | [vendor/project claim] | Desktop/Minty (Claude Code) | Self (also a hosted MCP) | Created May 2026, last push Sep 14 2026, ~10 stars, AGPL-3.0. Young, single maintainer[23] | Not packaged (pip/npm) | 1 h | Heuristic detectors may nag; npm/PyPI churn | github.com/tlennon-ie/neurodock |
| SheepCat | Interval check-ins ("what did you do?"), local LLM summaries[24][25] | [community] | Desktop | Self | Python/Tkinter; v1.3 adds Jira/ADO push. AGPL plus commercial licence[24][26] | No; Docker-first | 1 h | Hourly popups habituate; Ollama-only docs | github.com/Chadders13/SheepCat-TrackingMyWork |
| Kin-CRM | Relationship upkeep for AuDHD/RSD | [community] | Desktop | Self | MIT, Docker+SQLite; last commit not verified | No | 1 h | Upkeep typing | github.com/ock666/Kin-CRM[27] |
| Nudge | Ambiguous: 6 or more repos share the name; best match is an Electron ADHD companion | [unverified] | Desktop | Self (cloud LLM) | MIT; activity not verified | No | n/a | n/a | github.com/thatsjet/nudge-app[28] |
| RICK | **Could not be identified; do not adopt** | n/a | n/a | n/a | n/a | n/a | n/a | n/a | n/a |
| Apollo (archived) | **Ambiguous**: Antman1526/Apollo is an active (Aug 2026) llama.cpp+FastAPI workspace; an Apollo hackathon entry repo was archived Mar 29 2026[29][30] | [unverified] | n/a | n/a | n/a | n/a | n/a | Borrow the memory-provenance idea only | github.com/Antman1526/Apollo |
| Tether | Activity-triggered nudges, gamification | [preprint] | Desktop | Cloud LLM | Prototype; no public release verified | No | n/a | Gemini dependency | arXiv 2509.01946[12] |
| Goblin.tools / Tiimo / Finch / Inflow | Task breakdown, visual planning, self-care pet, CBT-style course | [vendor claim] | Phone/web | Hosted, proprietary, no self-host | Active (not verified) | No | 5 min | Novelty decay; data leaves device | Use as idea sources; Cassini replicates breakdown locally |
| Focusmate | Human body doubling | [vendor claim] + body-doubling literature | Any | Hosted | Active | No | 10 min | Scheduling friction | **Hosted is genuinely better**: no self-hosted human pool exists[1] |

---

## 3. Digital environment, per device

**Key findings**

- **Consolidate.** The homelab already routes routine messages to Mattermost and
  failures to ntfy (Homelab Map). The report proposed making ntfy the only
  interrupting channel and Mattermost pull-only; **Riley chose the Cassini app
  instead of ntfy** (see `decisions.md`). Habituation data argues for fewer,
  more meaningful pushes [peer-reviewed].
- **Email:** no mature self-hosted LLM triage tool exists. Repos are 2026
  single-author projects and mostly Ollama-centric; vjsyong/mail-triage (MIT)
  accepts any LLM endpoint.[31][32][33][34] **Build it in n8n**: rules first,
  then llama-server with a JSON schema, then IMAP labels, then a twice-daily
  digest.
- **Notes (not Obsidian):** SilverBullet (plain Markdown, agent-writable) or
  Trilium (a NixOS `services.trilium-server` module exists).[35] SilverBullet
  fits "agents write, I read" better [unverified packaging].
- **Calendar/tasks without Google:** Radicale CalDAV, DAVx5 and Tasks.org on the
  Fold, and Super Productivity on desktop/Minty. Tasks.org is GPL-3.0; F-Droid
  v15.14.1 was added Nov 23 2026; it supports CalDAV/DAVx5.[36][37]
- **Dashboards:** keep exactly two surfaces. Homepage (infra, already designed
  with the "one widget, real data first" rule) and a Cassini "Now" card. The
  Homepage plan's build rule is the best anti-abandonment rule in the stack;
  apply it everywhere.

**Per-device settings (verify names on your versions)** [unverified unless noted]

- **NixOS/KDE Plasma 6:**
  - Notifications, per-app settings, and DND auto-on in full-screen/screen-share.
  - Animation speed set to Instant (reduced motion).
  - Colour-blindness correction filter, Night Light, and "Shake cursor to find".
  - Activities: "Study", "Build" and "Wind-down", each with its own widgets and
    pinned apps. This is the workspace-level structure-plus-novelty lever.
  - KDE Connect (`programs.kdeconnect.enable = true;`) for Fold to desktop
    clipboard and notifications.
- **Minty/Cinnamon:** Do Not Disturb applet, "Reduce animations" toggle in
  Effects, the KDE Connect app.
- **Fold 7 (One UI 8):**
  - Modes and Routines: a "Work" mode triggered by home Wi-Fi plus evening, with
    only the prompt app, calls and alarms allowed.
  - Reduce animations, Extra dim, grayscale Bedtime mode, notification history.
  - Per-app channels in each app's notification categories.
- **Surface:** client only (RustDesk/Tailscale). No notifications. (Riley later
  chose a Compose desktop app for it.)
- **Pi 4B:** Pi-hole groups with a "focus" blocklist toggled by n8n through the
  API (friction against distraction sites without browser upkeep).

**Time awareness and hard stops**

- Panel elapsed-time readout from Cassini (`/session/elapsed`).
- An ActivityWatch query flags 90+ minutes in one category, and Cassini sends a
  single "still on X?" prompt.
- A systemd user timer locks the session at the chosen hour unless snoozed
  (`loginctl lock-session`). Make it snoozable once, so autonomy is preserved.

**Catalog: digital environment**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity, last activity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| ActivityWatch | Passive time/app logging, hyperfocus detection | [community]; used in research | Desktop, Minty, Fold | Self | v0.14.0 Oct 6 2026, v0.14.1 Oct 10, 0.14.3 assets Nov 2026. MPL-2.0. Tauri build has experimental native Wayland[38][39][40] | pkg `activitywatch`; **home-manager `services.activitywatch`** (verified) | 30 min | Wayland window titles may be missing on Plasma; check the Tauri build | github.com/ActivityWatch/activitywatch[41][42] |
| Super Productivity | Tasks, timeboxing, Flowtime breaks, CalDAV import[43][44] | [community] | Desktop, Minty, Fold widget | Self/local | v20.2.0 Nov 28 2026; very active[45] | pkg likely `super-productivity` [unverified] | 30 min | Feature sprawl invites tinkering | github.com/super-productivity/super-productivity |
| Tasks.org | Phone tasks/reminders via CalDAV | [community] | Fold | Self (CalDAV) | v15.14.1 Nov 23 2026; GPL-3.0 | n/a | 20 min | Reminder overload | tasks.org[37][46] |
| Vikunja | Web kanban/tasks, CalDAV | [community] | Desktop | Self | AGPL [unverified]; active | `services.vikunja` [unverified] | 1 h | A third task surface; pick it *or* Super Productivity | vikunja.io |
| Radicale | CalDAV/CardDAV | [community] | Desktop | Self | Long-standing | `services.radicale` [unverified] | 30 min | None significant | github.com/Kozea/Radicale |
| SilverBullet / Trilium | Notes and knowledge | [community] | Desktop | Self | Trilium continues as TriliumNext | `services.trilium-server` (verified; known port-option bug #6825) | 1 h | Another surface; vault sprawl | github.com/TriliumNext/Trilium[47][48][49] |
| mail-triage (vjsyong) | LLM email classification | [community] | Desktop | Self | MIT, single mailbox, "used daily by its author"[31] | No (container) | 2 h | Single-mailbox scope; there are 3 accounts | github.com/vjsyong/mail-triage |
| FreshRSS | RSS | [community] | Desktop | Self | Planned in the homelab map | `services.freshrss` [unverified] | 30 min | Infinite feed | n/a |
| n8n + llama-server triage (build) | 3-account triage plus digest | n/a | Desktop + Minty | Self | To be built | `services.n8n` | 2 nights | Outlook IMAP needs OAuth2 [unverified]; misclassification | n/a |

---

## 4. Body sensing and interoception tech

**Key findings**

- **Wrist stress detection works in the lab and degrades in daily life.**
  - In the lab, a Garmin Forerunner 55 reached AUROC up to 0.961 for
    mental-arithmetic stress, comparable to a Polar H10 chest strap (0.954)
    [preprint].[50]
  - In free-living conditions, one algorithm's balanced accuracy was 0.73
    against a permutation-chance level of about 0.63. PPG was too noisy to
    measure HRV in 38.9% of minutes [preprint].[51]
  - Lab validation shows HR is reliable and daytime HRV is inconsistent (2026
    JMIR) [peer-reviewed].[52]
  - **Use HR/HRV as a weak, personal-baseline signal, never as a "you are
    stressed" verdict.**
- **Open ecosystem.**
  - Gadgetbridge (cloudless) rates Bangle.js 2 as highly supported with no
    vendor pairing (about 83 GBP).[53]
  - Amazfit Bip 6 (about $80) needs a one-time Zepp key.[53]
  - Gadgetbridge 0.86 added Polar H10 support and weekly/monthly stress
    views.[54]
  - Its Sleep as Android integration passes R-R intervals only from
    HRV-capable watches. [community/vendor listings][55]
  - **Riley's watch is a Galaxy Watch Ultra, which Gadgetbridge does not
    support.** The route is Samsung Health to Health Connect (see
    `decisions.md`); it is deferred.
- **mmWave presence.** The LD2450 tracks moving targets well, but **a still or
  sleeping person can drop out**. An ESPHome maintainer (Mar 2026) says this is
  a sensor hardware/firmware limitation [community].[56][57][58] Sitting-too-long
  detection needs an LD2410-class still-target sensor, or should be fused with
  keyboard/mouse activity from ActivityWatch.[59]
- **CO2.** A 15-study meta-analysis (Fan et al., Building and Environment, 2023)
  found complex-task performance dropped at an additional 1000 to 1500 ppm
  (pooled SMD -2.044, 95% CI -2.620 to -1.467) and recommends under 1000 ppm and
  at most 120 min exposure for complex cognitive work [peer-reviewed].
  **Conflict:** pure-CO2 chamber studies found no effect up to 2100 ppm, and a
  large 2026 simulated-flight study found effects in only 2 of 8 domains
  [peer-reviewed].[60][61] Treat CO2 as a cheap ventilation cue, not a cognition
  meter.
- **Habituation.**
  - HeartSteps suggestion effects (initially +167 steps in the 30 min after a
    suggestion) "diminished linearly over time at 2% per day" and were "no longer
    distinguishable from zero by the 28th day" (Klasnja et al., 2019)
    [peer-reviewed].
  - In Drink Less (Bell et al., JMIR mHealth uHealth, 2023; 350 new users), a
    notification raised the chance of opening the app within an hour 3.52-fold,
    falling to about 1.3x over 24 h, and "the effect of the notification did not
    change significantly over time" [peer-reviewed].
  - Habituation is real but not universal. **Context-triggered prompts beat fixed
    schedules on relevance**, and varying wording and timing is a reasonable
    (untested) countermeasure.
- **Interoception training.**
  - An 8-week online autistic-adult pilot (n=10) showed non-significant
    improvements on all measures, with good acceptability [peer-reviewed
    pilot].[62]
  - Mindfulness-based interventions improved interoception but did not beat
    controls in a review [thesis-level synthesis].[63]
  - In ADHD, body-scan meditation changed interoception similarly in ADHD and
    non-ADHD adults [thesis].[9]
  - An RCT of heartbeat-feedback interoceptive training (ADIE; Quadt et al.,
    EClinicalMedicine, 2021; N=121, 6 sessions) concluded that "ADIE can reduce
    anxiety in autistic adults" [peer-reviewed].
  - Overall: low-to-moderate evidence. Run it as an n-of-1 experiment.

**Proxy map (what can stand in for what)**

| Need | Best proxy | Accuracy reality |
|---|---|---|
| Hunger | Time since last logged meal (one-tap) plus clock plus falling HR variability (weak) | No sensor detects hunger; schedule anchors win |
| Thirst | Weighted bottle coaster (HX711 load cell) giving grams drunk per hour. **Riley rejected this.** | Direct and accurate (DIY) |
| Fatigue / sleep debt | Wearable sleep duration vs 7-day mean; late-night keyboard activity | Sleep duration decent; staging weak |
| Stress | HR above personal baseline while sedentary | Weak in free-living (see above) |
| Sitting too long | ActivityWatch input activity plus still-target radar | Good with fusion |
| Bathroom | Time since last bathroom-zone presence (radar in hallway) | Proxy only |

**Orchestration rules**

- **Context-triggered prompts first**, with one schedule anchor per meal.
- **Escalation:** silent card, then default notification, then high priority
  after 20 min, then stop. Never more than 2 escalations, and no repeats inside
  60 min.
- **Acknowledgement:** buttons in the prompt (done / snooze 15 / not now) post to
  the hub. Voice acks go through Cassini.
- **Autonomy:** every prompt carries a "pause all for 2 h" button, and prompts
  are framed as information ("water: 150 ml since 6 pm"), not commands.
- **Privacy:** body data stays in a separate Postgres schema on the LUKS volume
  and is never in cloud prompts. Gadgetbridge exports stay on Tailscale only.

**Catalog: sensing**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| Gadgetbridge | Cloudless wearable sync, HR/sleep/stress | [community] | Fold | Self | Active (Codeberg)[64] | n/a | 30 min | Export is manual or intent-based; does not support Galaxy Watch | codeberg.org/Freeyourgadget/Gadgetbridge |
| Bangle.js 2 (about 83 GBP) | Hackable watch; custom vibration prompts | [community] | Wrist | Self | Active | n/a | 1 h | Optical HR quality modest | banglejs.com |
| Polar H10 | Accurate HRV for calibration sessions | [peer-reviewed] lab-grade | Chest | Self via Gadgetbridge | Mature | n/a | 15 min | Not wearable all day | n/a |
| LD2450 / LD2410 + ESP32 | Presence, sitting time, room zones | [community] | Room | Self (ESPHome) | `ld2450` component in ESPHome[65] | `services.home-assistant` | 2 h | Still-person dropout (LD2450) | esphome.io |
| SCD4x CO2 sensor | Ventilation cue | [peer-reviewed, conflicting] for cognition | Room | Self | Mature | ESPHome | 1 h | Alarm fatigue if the threshold is too low | n/a |
| Load-cell coaster (DIY) | Hydration (rejected by Riley) | none (DIY) | Desk | Self | n/a | ESPHome `hx711` | An afternoon | Mug vs bottle confusion | n/a |

---

## 5. Physical environment and sensory load

**Key findings**

- **Background TV.**
  - Irrelevant *speech* disrupts verbal work such as essays more than non-speech
    sound. This is the long-standing irrelevant-speech effect [peer-reviewed; not
    re-checked].
  - For writing, swap the TV for non-verbal content (game footage, nature video)
    or brown noise. Keep TV for coding or building, where it likely serves as
    arousal regulation [community].
- **Noise for ADHD:** white/pink noise shows small benefits in some ADHD studies
  [peer-reviewed; not re-checked]. Brown noise specifically is [community].
- **Lighting:** use flicker-free (high-frequency or DC-driven) LED and 2700 to
  3000 K in the evening. Light at night delays circadian phase, which compounds
  night-owl drift [peer-reviewed; not re-checked]. HA-controlled lamps can shift
  warm automatically after 22:00.
- **Machine noise and RGB:** set fan curves (desktop and Minty) and turn RGB off
  or put it on a single static colour. RGB can serve as a status light, but
  **no orange or amber** (Riley's rule): use another colour pair.
- **CO2:** a dorm-sized bedroom with a closed door often exceeds 1000 ppm at
  night [community]. Put the sensor where you work and where you sleep.

**From-scratch room layout (December move)**

1. Desk facing a wall or window with the TV *behind or beside* you, not in your eyeline.
2. One "landing strip" by the door: keys, bottle dock, NFC tag ("home").
3. A dedicated stim zone: fidgets within reach, a weighted lap pad.
4. A sensor node at desk height, aimed at the chair; a second at the bed for sleep.
5. Cable trays printed and mounted at build time. Retrofitting never happens.

**3D-printable (Adventurer 5M, PLA/PETG)**

- Vented ESP32 sensor enclosures (LD2410/LD2450 + SCD4x).
- A Pico W USB-HID macro pad with keys for brain-dump, "I'm stuck", co-work start
  and break.
- Print-in-place fidgets, a headphone hook, under-desk cable trays, and NFC tag
  stands for one-tap context switches.
- (The load-cell bottle coaster housing in the original list is dropped.)

**Catalog: physical**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| ANC headphones + brown noise | Auditory overload; focus | [community] for brown noise | Body | n/a | Mature | n/a | 0 | Ear fatigue | n/a |
| Flicker-free warm lamps via HA | Sensory load, circadian | [peer-reviewed; not re-checked] | Room | Self | Mature | HA | 1 h | Automation surprises | n/a |
| Pico W macro pad | Less typing, one-press capture | none | Desk | Self | To be built (CircuitPython HID) | n/a | An afternoon | Keys forgotten after week 3 | n/a |
| Printed sensor enclosures | Sensing durability | none | Room | Self | To be built | n/a | 2 h | Radar through plastic: test the material | n/a |
| Fidgets / weighted lap pad | Regulation | [community] | Body | n/a | n/a | n/a | 0 | Lost or ignored | n/a |

---

## 6. Routines and structure

**Key findings**

- **Rhythm over schedule:** a fixed *sequence* of anchors (wake, water, food,
  first task) beats clock times for irregular sleepers [community]. This matches
  the "rhythms" design implication of 2603.17258 [preprint].
- **Novelty decay.** The dashboard was removed and re-added about 10 times. Treat
  that as data: surfaces die, structure survives. Rules:
  1. No new surface unless it replaces one.
  2. Each surface answers exactly one question.
  3. Rotate the skin every 4 weeks (theme, voice, prompt wording) while keeping
     the data and flows identical.
  4. Add one widget at a time, and only once it shows real data. This is the
     Homepage rule.
- **Night owl:** ADHD is associated with delayed circadian timing
  [peer-reviewed; not re-checked]. Anchor *wake time* more than bedtime. "Talk by
  day, build by night" works only if *the agent* builds at night and you sleep.
  Read build results the next afternoon, and never wait up for builds.
- **Shutdown ritual (3 min, Cassini-led):** "Where did you stop? What's the next
  step? Anything to dump?" This writes the resume card used the next session.
- **Weekly review (15 min, Sunday afternoon):** Cassini presents the week's
  patterns (from section 7) as 3 bullets plus 1 proposed change. Approve or
  reject with one tap each.
- **Essays and deadlines:**
  - Each deadline goes into CalDAV with automatic backward milestones: outline at
    T-7d, draft at T-4d, edit at T-1d.
  - Cassini co-work sessions per milestone.
  - Dictated first drafts via Cassini speech-to-text. Speaking is hard for you,
    so dictate *fragments*, not prose, and let the 35B model assemble them.

**Catalog: routines**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| Cassini shutdown ritual | Transitions, context restore | [community] | Any | Self | To be built | n/a | 1 night | Skipped when tired: make it 3 questions max | n/a |
| Backward-planned deadlines (CalDAV) | Time blindness | [clinical consensus] | Fold, desktop | Self | Radicale | `services.radicale` | 1 h | Milestones ignored without co-work | n/a |
| 4-week skin rotation | Novelty decay | [unverified] hypothesis | All | Self | n/a | n/a | 30 min/month | Rotation becomes tinkering | n/a |
| Weekly 3-bullet review | System decay, pattern awareness | [community] | Fold | Self | To be built | n/a | 1 night | Becomes a report you skip | n/a |

---

## 7. Discovering needs you don't know about

**Key findings**

- **Instruments are screening, not diagnosis.** Use them to *find dimensions to
  measure*, not to label.
  - TAS-20: scores of 61 or more indicate alexithymia [peer-reviewed].[66]
  - Other free instruments [unverified hosting]: AQ (50 items), RAADS-R (80),
    ASRS v1.1 (18; Part A 6), CAT-Q (25), TAS-20 (20), MAIA-2 (37), Glasgow
    Sensory Questionnaire (42).
  - The Adult/Adolescent Sensory Profile is proprietary.
- **Riley already generates rich data:**
  - shell history (atuin, with timestamps and durations)
  - git commit timestamps
  - Claude Code session logs (JSONL with timestamps in `~/.claude/`)
  - ActivityWatch
  - prompt acknowledgement latency
  - HA presence and CO2 (later)
  - calendar
- **Local-model analysis must be anti-apophenic.** Compute features in SQL first.
  The LLM may only *describe* pre-computed effects that pass a minimum count
  (n of 10 or more occurrences) and must report the numbers. Otherwise a 35B
  model will happily invent patterns.

**Catalog: discovery tools**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| atuin | Shell timestamps/durations | [community] | Desktop, Minty | Self (sync optional) | Active | `programs.atuin` (home-manager) [unverified] | 15 min | Sync server is hosted unless self-run | n/a |
| ActivityWatch | App/window time | [community] | All | Self | v0.14.x 2026 | HM module (verified) | 30 min | Wayland gaps | n/a |
| MAIA-2 / TAS-20 | Interoception and alexithymia baseline | [peer-reviewed] | Any | n/a | Validated | n/a | 20 min | Self-report bias in alexithymia | n/a |
| Postgres feature views + Qwen weekly summary | Pattern surfacing | none | Desktop + Minty | Self | To be built | n/a | 2 nights | Spurious patterns: gate with counts | n/a |

---

## 8. Risks and failure modes

**Key findings**

- **Over-automation:** every automated prompt needs an off-switch and an owner
  metric, the ack rate. If acks fall below 30% for 7 days, the prompt auto-pauses
  and Cassini proposes a change. That turns habituation into a signal instead of
  noise.
- **AI dependency and masking:** Carik et al. report users worry about others'
  perceptions of their LLM use and about NT-biased output [peer-reviewed].[67][10]
  Rule: Cassini drafts in *your* voice and never "corrects" you toward NT social
  norms unless asked.
- **Rumination:** the report capped reflective or emotional exchanges at one
  reflection plus one action. **Riley changed this** (see `decisions.md`):
  more room and discretion, with circling detection. Evidence quality for "AI
  therapy" chatbots is low and mixed [unverified this session]. Cassini is not
  that.
- **Privacy:** body data, memory and email are the highest-sensitivity classes.
  The spec's data classes ("derived sensitive = same class as source") are
  correct; apply them to embeddings of body data too.
- **Conflicts in the existing stack:**
  - Backups go to Google Drive (Homelab Map) while Riley is de-Googling. The
    report said restic encryption makes it acceptable as an off-site copy;
    **Riley rejected Google Drive** and has not chosen a replacement.
  - The Oct 7 AI-SYSTEM-SPEC (Rust core, Qdrant, Caddy) conflicts with the
    current FastAPI + pgvector + Tailscale serve direction. Pick one and update
    the spec, or overnight agents will build against the wrong one. (This repo
    already builds on FastAPI and Postgres.)

**Catalog: risk controls**

| Item | Addresses | Evidence | Device | Self/hosted | Maturity | NixOS | Setup | Failure modes | Link |
|---|---|---|---|---|---|---|---|---|---|
| Ack-rate auto-pause | Notification fatigue | [peer-reviewed] habituation data | Hub | Self | To be built | n/a | 1 night | Threshold tuning | n/a |
| NeuroDock guardrail | Rumination/sycophancy/hyperfocus | [vendor claim] | Claude Code | Self | Young (2026) | No | 30 min | False positives | github.com/tlennon-ie/neurodock |
| Separate `neuro` schema + role, LUKS | Body/memory privacy | [clinical-grade practice] | Desktop | Self | Postgres | `services.postgresql` | 1 h | Key loss | n/a |
| Focusmate | Body doubling | [community] | Any | Hosted | Active | n/a | 10 min | Hosted, but no self-hosted equivalent | focusmate.com |

---

## Found that you didn't ask about

1. **The desktop GPUs are two separate 6 GB pools, not 12 GB.** The
   AI-SYSTEM-SPEC already says so; plan model placement accordingly.
2. **Measure ack latency as an interoception proxy.** How long Riley takes to
   notice and respond to body prompts is a trackable number that should shrink
   if training works.
3. **A thirst sensor exists if you build it.** A load-cell coaster gives direct
   intake data; no wearable does. (Riley declined it.)
4. **NFC tags as context switches.** Tapping the phone on a desk tag starts a
   "work" event, needs no typing, and gives a clean timestamp.
5. **Interoception training is an OT specialty.** The pilot used *The
   Interoception Curriculum* (Mahler), which could be adapted to self-paced use
   [peer-reviewed pilot].[68][69]
6. **Focusmate-style human doubling has no self-hosted equivalent.** It's the one
   hosted tool with a mechanism behind it.

## Open questions and evidence conflicts

- **CO2 and cognition:** the meta-analysis finds large effects at 1000 to 1500
  ppm, while rigorous pure-CO2 studies find none up to 2100 ppm.[70][60]
  Unresolved; use CO2 for ventilation only.
- **Notification habituation:** strong in HeartSteps, absent in Drink Less.[71][72]
  Likely context-dependent; the ack data will tell.
- **AI vs human body double:** the AI arm was a human operator.[1] Whether an
  actual local LLM double works is untested.
- **AuDHD as a distinct profile:** the two AuDHD EF-emotion studies disagree;
  most design advice remains lived experience.[3]
- **Tool identity:** "RICK", "Nudge" and "Apollo (archived)" could not be pinned
  to one project. If you have the URLs, re-check them before adopting.
- **Packaging:** several nixpkgs/NixOS module names above are marked
  [unverified]. Confirm them on search.nixos.org before the overnight agent
  writes modules.

*This is design guidance, not medical advice.*

## Sources

1. https://arxiv.org/pdf/2509.12153
2. https://lifebylogic.com/glossary/audhd/
3. https://neurodiversity.directory/transdiagnostic-mechanisms-adhd-autism/
4. https://www.autism360.com/autistic-inertia/
5. https://www.researchgate.net/publication/374347965_'I_live_in_extremes'_A_qualitative_investigation_of_Autistic_adults'_experiences_of_inertial_rest_and_motion
6. https://www.ncbi.nlm.nih.gov/pmc/articles/PMC11201769/
7. https://www.researchgate.net/publication/403229201_Interoceptive_processing_and_alexithymia_in_autism_towards_a_new_hierarchy_in_clinical_interventions
8. https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10136046/
9. https://kclpure.kcl.ac.uk/ws/portalfiles/portal/314849000/2024_Goz_Tebrizcik_Burcu_1664284_ethesis.pdf
10. https://dl.acm.org/doi/pdf/10.1145/3701194
11. https://vtechworks.lib.vt.edu/server/api/core/bitstreams/b88bc9d1-4711-457e-a836-b8b8f96d1963/content
12. https://arxiv.org/abs/2509.01946
13. https://arxiv.org/pdf/2509.01946
14. https://arxiv.org/html/2509.01946
15. https://arxiv.org/abs/2603.17258
16. https://arxiv.org/pdf/2603.17258
17. https://www.alphaxiv.org/abs/2603.17258
18. https://arxiv.org/html/2507.06864
19. https://www.researchgate.net/publication/393539154_Toward_Neurodivergent-Aware_Productivity_A_Systems_and_AI-Based_Human-in-the-Loop_Framework_for_ADHD-Affected_Professionals
20. https://arxiv.org/pdf/2605.00113
21. https://github.com/tlennon-ie/neurodock
22. https://github.com/topics/neurodivergent
23. https://awesomeclaudeplugins.com/tlennon-ie/neurodock
24. https://github.com/Chadders13/SheepCat-TrackingMyWork
25. https://domainrank.app/item/sheepcat-tracking-my-work
26. https://news.ycombinator.com/item?id=47501731
27. https://github.com/ock666/Kin-CRM
28. https://github.com/thatsjet/nudge-app
29. https://github.com/Antman1526/Apollo
30. https://github.com/microsoft/AI_Agents_Hackathon/issues/681
31. https://github.com/vjsyong/mail-triage
32. https://github.com/MundaPlus/MundaMail
33. https://www.laserlloyd.com/projects/openclaw-email-local-llm-email-assistant/
34. https://github.com/rogdooley/MailTriage
35. https://docs.triliumnotes.org/user-guide/setup/server/installation/nixos
36. https://tasks.org/
37. https://fdroid.gitlab.io/fdroid-website/en/packages/org.tasks/
38. https://github.com/orgs/ActivityWatch/discussions/1518
39. https://docs.activitywatch.net/en/latest/changelog.html
40. https://github.com/ActivityWatch/activitywatch/releases
41. https://github.com/nix-community/home-manager/blob/master/modules/services/activitywatch.nix
42. https://github.com/NixOS/nixpkgs/issues/97379
43. https://newreleases.io/project/github/super-productivity/super-productivity/release/v18.6.0
44. https://whatsnew.fyi/product/super-productivity/compare/19...20
45. https://whatsnew.fyi/product/super-productivity/releases/v20.2.0
46. https://www.thewebisfree.com/listing/tasks-org/
47. https://mynixos.com/options/services.trilium-server
48. https://docs.triliumnotes.org/user-guide/setup/desktop/nix-flake
49. https://github.com/TriliumNext/Trilium/issues/6825
50. https://arxiv.org/html/2505.05694
51. https://arxiv.org/pdf/2504.21242
52. https://biomedeng.jmir.org/2026/1/e101911/PDF
53. https://computingforgeeks.com/best-smartwatch-gadgetbridge/
54. https://gadgetbridge.org/blog/release-0_86_01/
55. https://gadgetbridge.org/basics/integrations/sleep-as-android/
56. https://community.home-assistant.io/t/having-issues-with-hlk-ld2450-only-see-moving-targets-no-presence/1004773
57. https://github.com/esphome/esphome/issues/14450
58. https://www.lukaswojcik.com/blog/en/smart-home/tutorials-en-smart-home/tutorial-setting-up-ld2450-radar-zones-in-esphome-and-home-assistant/
59. https://community.home-assistant.io/t/hlk-ld2450-initial-experiments-to-connect-to-homeassistant/578878?page=20
60. https://discovery.ucl.ac.uk/id/eprint/10180048/1/1-s2.0-S0360132323009940-main.pdf
61. https://epub.ub.uni-muenchen.de/136044/1/1-s2.0-S1438463926000696-main.pdf
62. https://pmc.ncbi.nlm.nih.gov/articles/PMC13279365/
63. https://discovery.ucl.ac.uk/id/eprint/10215182/1/Thesis_submission_volume1_OMahony_without%20sig.pdf
64. https://codeberg.org/Freeyourgadget/Gadgetbridge
65. https://jrattechworks.com/building-a-mmwave-radar/
66. https://www.nature.com/articles/s41598-024-70299-5
67. https://arxiv.org/pdf/2410.06336
68. https://onlinelibrary.wiley.com/doi/10.1155/oti/4437761
69. https://researchexperts.utmb.edu/en/publications/autistic-adult-online-interoception-feasibility-pilot-program/
70. https://www.sciencedirect.com/science/article/pii/S036013232300358X
71. https://academic.oup.com/abm/article/53/6/573/5091257
72. https://www.researchgate.net/publication/369710744_How_Notifications_Affect_Engagement_With_a_Behavior_Change_App_Results_From_a_Micro-Randomized_Trial
