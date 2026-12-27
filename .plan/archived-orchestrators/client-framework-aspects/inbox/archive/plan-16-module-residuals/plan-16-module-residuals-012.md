envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:44Z

# Candidate lesson: deliverable D2 (C1) needed an operator-authorized rewrite

**Source**: plan-16-module-residuals, orchestrator run notes.

## What happened

Deliverable D2 (TASK-3, "Align the validation documentation with the cache Javadoc and the JWKS size bound"), item C1, needed a rewrite that the operator authorized explicitly. The orchestrator's notes do not say exactly why, but the same docs drew the cache-window findings 1b7693 and 813352 (see candidate 04).

## Candidate rule

Check across epic plans: if spec items for documentation alignment keep needing operator-authorized rewrites, the plan spec should state which code behavior each sentence must match, so phase 5 does not have to guess. Classification is left to the orchestrator. This plan does not have the details of why the first version was rejected beyond the review findings already listed.

## Components

- plan-marshall:plan-orchestrator (epic plan-spec authoring)
