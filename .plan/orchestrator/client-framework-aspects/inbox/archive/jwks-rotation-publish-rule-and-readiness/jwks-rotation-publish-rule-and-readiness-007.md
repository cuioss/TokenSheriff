envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:08:53Z

component=plan-marshall:manage-change-ledger
category=anti-pattern

# manage-change-ledger declares no --plan-id, yet review authors append it four times in one plan

`manage-change-ledger` declares no `--plan-id` on its router or on its verbs (`worktree-sha`, `append`, `remap`, `classify-outcome`, `query`). The ledger is keyed to the worktree. Review-author envelopes still appended `--plan-id {plan_id}` to it, which is rejected by argparse every time. It is the most frequent script failure in this plan.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), `manage-logging signal-scan` reports it as one of three failing notations. The work log holds four identical rejections:

- 2026-12-07T13:57:54Z and 16:35:02Z, inside functional-review dispatches.
- 2026-12-07T21:33:03Z, and 2026-12-08T06:04:08Z inside a code-review author round.

All four read "manage-change-ledger.py: error: unrecognized arguments: --plan-id jwks-rotation-publish-rule-and-readiness". The router usage line printed with each rejection shows the error is raised before any verb parses. `query --help` (checked here) declares only `--kind` and `--exit-code`.

The verb that was called is not recorded in the log line. It is probably a freshness read (`worktree-sha` or `query`) made by the review author.

## Rule

- Agents must not append `--plan-id` by rote to a `manage-*` call. The plan-scoped naming invites it, but this script is worktree-keyed.
- One of the two sides should change. Either `manage-change-ledger` accepts and ignores (or validates) a `--plan-id` on its read verbs, or the functional-review and code-review workflow docs quote the exact canonical invocation of every ledger call they prescribe. A recurring argparse rejection on the same notation should be fixed at the doc that prompts the call.

## Context

- Component: `plan-marshall:manage-change-ledger`. Likely prompting docs: `plan-marshall:phase-6-finalize` `workflow/functional-review.md` and `workflow/code-review.md` (not verified here).
- Source: plan work log (four `script_failure` rows, hash d0286d) and `manage-logging signal-scan` (`script_failure: 7` across three notations). Checked with `query --help` on the installed copy.
