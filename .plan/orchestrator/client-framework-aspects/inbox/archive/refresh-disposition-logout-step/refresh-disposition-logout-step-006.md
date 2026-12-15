envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:36Z

# Candidate lesson: unevidenced criterion D4.C1 - no red run against the pre-fix tree

- Source: Q-Gate finding 09c199, phase 6-finalize, functional-review, severity error
- Resolution: taken_into_account (functional review closed at 13b1822d with no blocking finding)

## Observation

Criterion D4.C1 required the logout step tests to fail at 9c242518. No run against the pre-fix tree was recorded.

## Possible rule

Same shape as D1.C1, D2.C2 and D3.C1 in this plan: record the red run against the pre-fix commit for every "must fail at" criterion. Classification is left to the orchestrator.
