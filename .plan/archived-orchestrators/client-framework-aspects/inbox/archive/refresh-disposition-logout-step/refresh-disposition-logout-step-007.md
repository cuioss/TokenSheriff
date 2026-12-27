envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:38Z

# Candidate lesson: ADR-0033 follow-up note under-reported the behaviour changes

- Source: Q-Gate finding 92f810, phase 6-finalize, functional-review false_self_report, severity error
- Resolution: taken_into_account (functional review closed at 13b1822d with no blocking finding)

## Observation

The doc/adr/0033 follow-up note named two deliberate TokenLifecycleManager.refresh behaviour changes and omitted a third one introduced by e00b93f2: a reuse refusal from applyRefresh takes the reuse path.

## Possible rule

When documenting deliberate behaviour changes, derive the list from the commits that changed behaviour, not from the plan's original list; later commits in the same plan can add a change. Classification is left to the orchestrator.
