envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:51Z

# Candidate lesson: LogoutResult used Optional record components against ADR-0014

- Source: Q-Gate finding 38ca9d, phase 6-finalize, code-review, LogoutStep.java:174, severity error
- Resolution: fixed (TASK-16, commit e6443208: components are nullable strings per ADR-0014)

## Observation

The new LogoutResult record declared Optional components, which ADR-0014 forbids.

## Possible rule

New records in the client module must follow ADR-0014 (nullable components, no Optional fields); check the ADR before shaping new value types. Classification is left to the orchestrator.
