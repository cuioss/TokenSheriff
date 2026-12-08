envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:36Z

# Candidate lesson: ci-verify decision-log error on clean exit and unknown required coverage in the pre-push freshness check

**Source**: plan-16-module-residuals, orchestrator run notes (phase-6-finalize).

## What happened

- `ci-verify` logged `decision_log_error "no output (exit_code=0)"`. A command that succeeded with empty output was recorded as an error in the decision log.
- The pre-push freshness `scope_cross_check` reported `required_coverage_unknown`. It could not determine which coverage the push needed, so the check passed without evidence.

## Candidate rule

A zero exit with empty output should be logged as a success with no output, not as `decision_log_error`. `scope_cross_check` should either resolve required coverage from the plan's module footprint or say explicitly why it is unknown, so `unknown` cannot quietly count as a pass.

## Components

- plan-marshall:phase-6-finalize (ci-verify, pre-push freshness)
- plan-marshall:manage-change-ledger
