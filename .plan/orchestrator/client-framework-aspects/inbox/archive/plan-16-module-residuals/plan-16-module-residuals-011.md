envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:39Z

# Candidate lesson: post-merge `checks wait --adaptive` blocked 600s on a JMH benchmark job that gates nothing

**Source**: plan-16-module-residuals, PR #977 (squash 42f5d9ec), orchestrator run notes.

## What happened

After the merge, `ci checks wait --adaptive` waited the full 600s on the main-branch JMH benchmark job. That job is not a required check and gates nothing. The orchestrator stopped it by hand.

## Candidate rule

Post-merge check waits should wait only on required or gating checks (branch-protection required checks, or a configured allow-list), not on long-running informational jobs such as benchmarks. This project's JMH benchmark workflow should be excluded from the post-merge wait, or the adaptive wait should stop once every required check has finished.

## Components

- plan-marshall:tools-integration-ci
- plan-marshall:phase-6-finalize (post-merge checks)
