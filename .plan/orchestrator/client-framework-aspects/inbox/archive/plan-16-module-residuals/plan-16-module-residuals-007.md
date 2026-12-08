envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:26Z

# Candidate lesson: orchestrator dispatch-path and verb-owner mistakes in phase-6-finalize

**Source**: plan-16-module-residuals, script-failure cluster `plan-marshall:manage-execution-manifest:manage-execution-manifest` plus the orchestrator's own run notes.

## What happened

1. The finalize steps `create-pr` and `sonar-roundtrip` were first dispatched with `workflow=plan-marshall:phase-6-finalize/standards/{step}.md`. Those docs live under `workflow/`, so `resolve-workflow` returned `workflow_not_found`. Other finalize steps, such as finalize-step-security-audit, do live under `standards/`, which makes the location easy to guess wrong.
2. `assert-step-recorded` was called on `manage-execution-manifest`, but it is a `manage-status` verb. The call failed with a script_failure.

## Candidate rule

The finalize dispatcher should take each step's workflow notation from the step's resolved descriptor (the manifest / step registry), not build `standards/` or `workflow/` paths itself. The phase-6-finalize SKILL could also state the step-to-path table once. Step-recording assertions belong to `manage-status`; the manifest script only composes and reads the step list.

## Components

- plan-marshall:phase-6-finalize
- plan-marshall:manage-execution-manifest
- plan-marshall:manage-status
