envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:46Z

# Candidate lesson: joining callers of a failed save got a fabricated exception

- Source: Q-Gate finding 3847f2, phase 6-finalize, code-review, TokenLifecycleManager.java:746-761, severity error
- Resolution: fixed (TASK-15, commit bba085e4)

## Observation

Callers joining an in-flight refresh whose save failed received a newly constructed IllegalStateException instead of the actual save failure.

## Possible rule

When single-flight joiners share an outcome, propagate the original failure to every joiner; do not synthesize a substitute exception. Classification is left to the orchestrator.
