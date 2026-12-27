envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:28Z

# Candidate lesson: unevidenced criterion D1.C1 - no red run against the pre-fix tree

- Source: Q-Gate finding 4774f3, phase 6-finalize, functional-review, severity error
- Resolution: taken_into_account (functional review closed at 13b1822d with no blocking finding)

## Observation

Criterion D1.C1 required the disposition-table and surviving-token tests to fail at cedbcc06 / 9c242518. No run against the pre-fix tree was recorded, so the functional review flagged the criterion as unevidenced.

## Possible rule

When a success criterion says "tests must fail at <pre-fix commit>", record the red run (commit, command, failing test names) during execute, not only the green run. This finding recurred for four criteria in the same plan (D1.C1, D2.C2, D3.C1, D4.C1). Classification is left to the orchestrator.
