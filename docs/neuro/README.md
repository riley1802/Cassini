# Neuro-support layer: the plan (Dec 9 2026)

**Status: plan only. Nothing here is built.** Riley's words (Dec 9 2026): "don't
implement anything yet." No agent starts any piece of this until Riley says go
for that piece. Each piece also waits on the open picks listed in
`../build-plan/open-picks.md` (picks 12 to 17).

What this is: a layer on top of Cassini that works as an outside helper for
Riley's executive function (he identifies as AuDHD, not formally diagnosed;
low interoception). It notices things through logs and sensors, decides when
to prompt him with plain rules, and delivers every prompt, check-in, resume
card and digest inside the Cassini app. It is built on the existing hub,
Postgres and Android app. See `decisions.md` for what he chose.

| File | What it holds |
|---|---|
| [decisions.md](decisions.md) | Riley's decisions of Dec 9 and 13 2026, dated, with his words where they exist. **Read first.** |
| [rollout.md](rollout.md) | The 30-day rollout, rebuilt around those decisions: small bounded chunks, each with a check |
| [architecture.md](architecture.md) | How the pieces plug into the hub, Postgres, ActivityWatch and the apps |
| [communication-profile.md](communication-profile.md) | The system-prompt block for the local models, plus the CLAUDE.md section |
| [observation-plan.md](observation-plan.md) | The 21-day self-observation experiment |
| [research-report.md](research-report.md) | The full evidence-graded research report this came from (written before the decisions; `decisions.md` wins where they differ) |

## Rules that still apply

Everything in `../build-plan/rules.md` applies to this layer too. In
particular: no orange or amber anywhere (this includes status colours for
"stale" or "needs attention"), never raise `versionName`, never store secrets
here, and stop at every open pick.

Two extra rules for this layer, from the research and from Riley:

1. **Plain rules decide when to prompt; models only write the words and the
   summaries.** Timing and thresholds must be inspectable code in the hub.
2. **A prompt Riley keeps ignoring pauses itself** and proposes a change. Tuning
   out is a signal, not noise.

## Not changed by this plan

`../build-plan/rules.md` and `../../QWEN.md` still name Qwen Code as the
overnight agent. If Riley has moved to a different agent, those two files need
updating in a separate change.
