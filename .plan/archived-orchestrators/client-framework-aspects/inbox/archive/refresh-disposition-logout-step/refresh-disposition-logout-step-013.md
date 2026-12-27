envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:53Z

# Candidate lesson: refresh promises empty for a removed session, but a failing cleanup throws

- Source: Q-Gate finding 0e30f2, phase 6-finalize, code-review, TokenLifecycleManager.java:631-633, severity error
- Resolution: taken_into_account (code review closed at 87b53143 with no blocking finding)

## Observation

The refresh contract promises an empty result for a session removed while the refresh was in flight, but a failing cleanup on that path throws instead.

## Why it may matter to the epic

The documented contract and the failure behaviour of the cleanup path disagree. Classification is left to the orchestrator.
