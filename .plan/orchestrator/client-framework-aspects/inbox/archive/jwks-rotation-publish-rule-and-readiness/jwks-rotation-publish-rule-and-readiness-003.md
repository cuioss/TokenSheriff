envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:08:06Z

component=plan-marshall:manage-status
category=improvement

# A loop-back close refuses an operator's re-fire waiver at a new head even when the rebase is patch-identical

`manage-status` loop-back `close` refuses an operator's waiver of the review re-fire at a new head with `close_head_not_validated`, even when the head moved only by a patch-identical rebase (`git range-diff` shows every commit as `=`). `verdict_currency` cannot preserve the earlier verdicts either, because the review steps declare no `verdict_inputs`. An operator who chose to waive the re-fire still had to pay for two full review rounds.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), branch cleanup rebased 48c3e4fe -> deca28bc onto a main that had advanced (#977). The rebase was patch-identical for the PR's own commits. The operator chose to waive re-firing functional-review and code-review at the new head. The loop-back close refused the waiver (`close_head_not_validated`), so both reviews were re-run in full at deca28bc (work log 2026-12-08T06:02-06:07Z).

The re-run was not wasted in this case. The functional review caught F7: #977 had touched `doc/validation/architecture.adoc`, which the PR also edits. So the refusal protected something real here. The open question is the shape of the waiver, not whether reviews should re-fire.

## Rule

- Either offer a narrower waiver: when `git range-diff` is all `=` and the upstream commits touch none of the footprint paths (computed by script, never asserted in prose), carry the earlier verdict forward with the evidence recorded. Or declare `verdict_inputs` on the review steps so `verdict_currency` can decide this mechanically.
- If upstream commits touch footprint paths, as #977 did here, the re-fire stays mandatory.

## Context

- Component: `plan-marshall:manage-status` (loop-back close) and `plan-marshall:phase-6-finalize` (`verdict_currency`, review-step `verdict_inputs`).
- Source: the orchestrator's finalize account. The rebase and the re-run review rounds at the new head are confirmed in the plan work log. The refusal code and the range-diff result are from the orchestrator's account only.
- Neighbour: lesson 2026-11-19-07-008 (when a closing full code-review round may reuse byte-identical readings). That lesson is about reuse inside a round, and this one is about carrying a verdict across a head move. They are related but have different root causes.
