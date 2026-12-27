envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:30Z

# Candidate lesson: unevidenced criterion D2.C2 - no red run against the pre-fix tree

- Source: Q-Gate finding 8b75c9, phase 6-finalize, functional-review, severity error
- Resolution: taken_into_account (functional review closed at 13b1822d with no blocking finding)

## Observation

Criterion D2.C2 required both deliberate behaviour changes to be pinned by tests that fail at 9c242518. No run against the pre-fix tree was recorded.

## Possible rule

Same shape as D1.C1, D3.C1 and D4.C1 in this plan: record the red run against the pre-fix commit for every "must fail at" criterion. Classification is left to the orchestrator.
