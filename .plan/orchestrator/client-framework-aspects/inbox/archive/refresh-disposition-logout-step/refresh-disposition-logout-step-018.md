envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:05:07Z

# Candidate lesson: removed-session cleanup logged throwables that may contain tokens

- Source: review-bot finding 5a1042 (coderabbitai, PR #997 review body, outside-diff, TokenLifecycleManager.java:1305-1306 and 1381-1382)
- Resolution: fixed (TASK-19, commit b083db5f: exception class name only, on refusal paths and the orphaned-successor revocation too, with tests)

## Observation

On the removed-session path, revokeAndClearFailClosed and holdsNewerGrant caught and logged the throwable at DEBUG. Both catches consumed the exception, so the class-name-only handler in disposeTerminatedSession never applied. A custom RevocationClient or TokenStore that puts token text in exception messages would leak it into DEBUG logs.

## Possible rule

On token-handling cleanup paths, log only the exception class name (plus masked session id); inner helpers that swallow exceptions must follow the same rule as the outer handler. Classification is left to the orchestrator.
