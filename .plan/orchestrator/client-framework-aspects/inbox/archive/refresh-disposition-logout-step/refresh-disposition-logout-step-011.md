envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:48Z

# Candidate lesson: store IllegalStateException misread as a binding refusal

- Source: Q-Gate finding 7afbc0, phase 6-finalize, code-review, TokenLifecycleManager.java:964-969, severity error
- Resolution: fixed (TASK-15, commit bba085e4: only the BindingRefusalException subtype takes the binding path)

## Observation

Any IllegalStateException thrown by the token store was handled as a binding refusal instead of a failed save, because the catch matched the broad JDK type.

## Possible rule

Do not signal a domain decision with a general JDK exception type that collaborators can also throw; use a dedicated subtype and catch only that. Classification is left to the orchestrator.
