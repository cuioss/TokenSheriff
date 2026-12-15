envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:05:01Z

# Candidate lesson: coverage negative control did not exclude all contributing tests

- Source: review-bot finding d48af1 (coderabbitai, PR #997 inline, token-sheriff-client/pom.xml:296)
- Resolution: fixed (TASK-21, commit b083db5f: negative control re-run without all contributing tests)

## Observation

The documented negative control used -Dtest=!RefreshDispositionTest*, which left RefreshDispositionManagerTest and RefreshSaveFailureManagerTest enabled. Those reach RefreshDisposition.dispose through TokenLifecycleManager, so the recorded zero coverage was not established.

## Possible rule

A coverage negative control must suppress every test execution that reaches the target class (including indirect callers and integration tests), and record the matched red and green runs. Classification is left to the orchestrator.
