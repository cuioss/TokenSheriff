envelope_version=1
sender_type=plan
sender_id=renumber-client-requirements
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T13:43:58Z

component=plan-marshall:phase-6-finalize
category=anti-pattern
created=2026-12-07

# functional-review passes --plan-id to manage-change-ledger, which does not declare it (argparse rejection)

Source: script-failure cluster `plan-marshall:manage-change-ledger:manage-change-ledger` (two `[ERROR] ... script_failure` work-log lines, hash 052a3d, at 2026-12-07T10:39:18Z and 12:25:48Z). Plan renumber-client-requirements (PLAN-14).

## What happened

Both failures happened inside the `functional-review` author dispatch (phase 6-finalize), once on the first pass and once on the loop-back re-entry at HEAD daa67676. Each call exited 2 with `failure_kind=argparse_rejection`:

    usage: manage-change-ledger.py [-h] {worktree-sha,append,remap,classify-outcome,query} ...
    manage-change-ledger.py: error: unrecognized arguments: --plan-id renumber-client-requirements

The dispatch completed both times, so the failure was absorbed. Because it repeated identically on re-entry, it is a systematic invocation-shape problem, not a one-off slip.

## Likely cause

This is the "verb-scoped --plan-id" recurrence signature: `--plan-id` was appended by rote to a manage-change-ledger verb whose parser does not declare it. Either the functional-review workflow or its standards prescribe the flag on that call, or the agent added it out of habit (the execution-context contract says to forward `--plan-id` only where the script's parser declares it).

## Candidate rule

Check which manage-change-ledger invocation the functional-review workflow prescribes. If the workflow text includes `--plan-id`, correct it to the verb's canonical flag set. If it does not, strengthen the workflow's canonical-invocation reference so agents copy it verbatim instead of appending `--plan-id`.
