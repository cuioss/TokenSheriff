envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:43Z

# Candidate lesson: functional-review verdict refused (D2.C1/C3 unsupported)

- Source: Q-Gate finding a9ae1a, phase 6-finalize, functional-review-state verdict_refused, severity warning
- Resolution: taken_into_account (verifier accepted the verdict and answered may_close=true)

## Observation

The first functional-review verdict was refused: D2.C1/C3 were reported met but were unsupported because of the List.of().contains(null) NPE on a newer grant without a refresh token, and five blocking findings remained.

## Why it may matter to the epic

A met-claim was issued while a known regression was still open. Classification is left to the orchestrator.
