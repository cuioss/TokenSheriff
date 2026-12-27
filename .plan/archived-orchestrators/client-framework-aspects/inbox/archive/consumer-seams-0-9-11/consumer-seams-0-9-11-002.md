envelope_version=1
sender_type=orchestrator
sender_id=consumer-seams-0-9-11
epic=client-framework-aspects
kind=finding
created=2026-12-06T22:42:51Z

# Candidate deliverable for PLAN-07 (session step-up seam): PAR-pushed step-up initiation

Source: API Sheriff reuse analysis, 2026-12-06 (API Sheriff `main` 4c7507cb, Token Sheriff `main` 6faf79a5),
filed by the `consumer-seams-0-9-11` epic, which does NOT stage this because `StepUpHandler` and the session
step-up seam belong to this epic.

## Finding

- OBSERVED: `AuthorizationCodeFlow.authorizePushed` builds a pushed (PAR) authorization request — look up the
  PAR endpoint, push the parameters, build `client_id` + `request_uri` — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java` § `authorizePushed`
  (lines ~244-261).
- HYPOTHESIS: `StepUpHandler` has no pushed variant, so a step-up re-drive cannot go through PAR without the
  caller repeating that sequence — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java` § public methods (verify-at-outline).
- OBSERVED (consumer side): API Sheriff repeats the PAR sequence for step-up and builds the redirect with
  `URLEncoder` instead of the library's encoder — read at API-Sheriff
  `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/login/ScopedEngineFlows.java` § `stepUp` (lines 238-256)
  and `pushedRedirect` (lines 337-345). Its PR #663 kept this back for want of the seam.

## Proposed deliverable

`StepUpHandler.initiatePushed(...)` (or the equivalent on the session step-up seam) that pushes the step-up
authorization request through `ParClient` and returns the browser redirect, mirroring `authorizePushed`.
