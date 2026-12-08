envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:09:08Z

component=plan-marshall:manage-solution-outline
category=anti-pattern

# get-deliverable was called with an invented --number instead of --deliverable-number

A phase-5 execute envelope called `manage-solution-outline get-deliverable --number N`. The verb declares `--deliverable-number` and `--plan-id`, so the call was rejected by argparse. This is the verb-paraphrase or flag-paraphrase signature already listed in the persona's "Never invent script subcommands" rule.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), at 2026-12-07T12:51:00Z during the third execute dispatch: "`--number` is not declared for `... get-deliverable`: ['deliverable-number', 'plan-id']". It happened once, and the envelope recovered and completed TASK-005.

## Rule

- Quote typed-ID flags verbatim from the canonical invocation block. The deliverable selector is `--deliverable-number`, in line with `--task-number`, `--lesson-id` and `--plan-id`.
- If a single occurrence is not worth a lesson on its own, treat this as recurrence evidence for the existing argparse-rejection rule and its `ARGUMENT_NAMING_*` guards, not as a new rule.

## Context

- Component: `plan-marshall:manage-solution-outline` (`get-deliverable`). The caller was the `plan-marshall:phase-5-execute` / `execute-task` envelope.
- Source: plan work log row 6a94f5 and `manage-logging signal-scan`. Low weight: one occurrence, recovered in-run.
