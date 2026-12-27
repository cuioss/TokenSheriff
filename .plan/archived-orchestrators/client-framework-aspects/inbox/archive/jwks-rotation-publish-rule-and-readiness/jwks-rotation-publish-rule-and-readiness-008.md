envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:09:00Z

component=plan-marshall:phase-6-finalize
category=anti-pattern

# verdict_currency classify was called without its required --head-at-completion and with an undeclared --plan-id

The orchestrator's verdict-currency check at a finalize re-entry failed twice on argument shape before it could classify anything. `classify` requires `--head-at-completion` (the SHA stored on the step record) and declares no `--plan-id`.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978):

- 2026-12-07T17:49:12Z: `verdict_currency classify` was rejected with "Add the required flag(s) ... ['head-at-completion']".
- 2026-12-07T18:18:40Z: `verdict_currency` was rejected with "unrecognized arguments: --plan-id jwks-rotation-publish-rule-and-readiness".

Both calls came between step completions, so they are the orchestrator's re-entry currency checks. `classify --help` (checked here) declares `--step`, `--head-at-completion` (required), `--worktree-path` and `--live-head`, and no `--plan-id`.

## Rule

- Before calling `classify`, read the step record's `head_at_completion` and pass it. The verb does not look the record up by plan.
- Do not forward `--plan-id` to `verdict_currency`. If that is a recurring hazard, `classify` could accept `--plan-id` plus `--step` and resolve `head_at_completion` itself, which removes the hand-copied SHA.

## Context

- Component: `plan-marshall:phase-6-finalize` (`scripts/verdict_currency.py`, re-entry currency check in `SKILL.md`).
- Source: plan work log (rows c990b2 and b6aee1), `manage-logging signal-scan`, and `classify --help` on the installed copy.
