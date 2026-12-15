envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:05:04Z

# Candidate lesson: integration test HTTP request had no response timeout

- Source: review-bot finding 42ecef (coderabbitai, PR #997 inline, LogoutStepSpecIT.java:231)
- Resolution: fixed (commit 18bb65c3: request timeout set, redirects stay disabled)

## Observation

LogoutStepSpecIT set only connectTimeout(5s) on the end-session request. Java's HttpClient waits forever for response headers when no request timeout is set, and Failsafe adds no deadline, so a stalled Keycloak could block the integration suite until CI cancels it.

## Possible rule

Every java.net.http request in integration tests sets HttpRequest.timeout(...), not only the client connectTimeout. Classification is left to the orchestrator.
