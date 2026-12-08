envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:32Z

# Candidate lesson: `pr wait-for-comments` was moved to the background at 180s despite a 240s timeout

**Source**: plan-16-module-residuals, PR #977, orchestrator run notes (automatic-review step).

## What happened

The automatic-review step ran `ci pr wait-for-comments` with a 240s wait, but the host moved the Bash call to the background at about 180s. The synchronous-return path was lost, and the result had to be recovered separately.

## Candidate rule

The Bash `timeout` passed for `pr wait-for-comments` must exceed the command's own wait budget plus headroom. The automatic-review workflow should derive the Bash timeout from the configured wait (for example wait + 60s, capped at the `harness bash-timeout-ceiling`) rather than relying on the default. Alternatively, it should cap the command's wait below the effective Bash timeout, so a long wait is never moved to the background.

## Components

- plan-marshall:automatic-review
- plan-marshall:tools-integration-ci
