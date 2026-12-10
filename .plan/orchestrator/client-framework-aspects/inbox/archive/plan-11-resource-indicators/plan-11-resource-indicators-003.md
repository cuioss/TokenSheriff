envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:55:09Z

# Candidate lesson: `get-deliverable --number` instead of `--deliverable-number`

**Source signal:** script-failure cluster (notation `plan-marshall:manage-solution-outline:manage-solution-outline`)
**Plan:** plan-11-resource-indicators (PR #987, merged as 45c1fd0c)
**Phase:** 4-plan, 2026-12-09T15:10:11Z, log hash 6a94f5

## What happened

```
exit_code=2 failure_kind=argparse_rejection
`--number` is not declared for `manage-solution-outline get-deliverable`: ['deliverable-number', 'plan-id']
```

## Observation

The plan phase shortened the typed-ID flag `--deliverable-number` to `--number`. The argument-naming standard requires typed-ID flags, and this script follows it. The agent did not. Recovery cost one retry.

## Possible directions (for the orchestrator to classify)

- Check that every `get-deliverable` example in the phase-4-plan workflow and its standards spells out `--deliverable-number`. A stale `--number` example would explain the guess.
- Or accept `--number` as an alias, if this keeps happening across plans.
