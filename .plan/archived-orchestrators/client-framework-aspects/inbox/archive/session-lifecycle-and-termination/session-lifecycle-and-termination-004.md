envelope_version=1
sender_type=plan
sender_id=session-lifecycle-and-termination
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-20T22:06:26Z

component=plan-marshall:phase-5-execute
category=bug
title=Check-then-act across two components: a refresh eligibility check and its bundle capture must happen on the same read

## What happened

Two concurrency defects in the session refresh path were each found late:

- DPoP race (CodeRabbit finding 9f5562, PR 1009): the coordinator checked that the stored bundle was bearer-bound, then the engine captured its own bundle. A concurrent `storeTokens` could swap in a DPoP-bound bundle between the two, so the bearer refresh exchange would be sent for a sender-constrained grant. The fix moved the check into the new `TokenLifecycleManager.refreshBearer`, which declines on the same read whose refresh token it would send. This added public API to token-sheriff-client, on the operator's selection.
- Pending-claims overwrite (CodeRabbit finding 14fd0a): a failed refresh write kept ONE set of unwritten claims per session, so a later failure could overwrite an earlier one. The fix keeps up to two (`MAX_UNWRITTEN_PER_SESSION = 2`). `SessionRefreshInterleavingTest` proves the test fails with a cap of 1.

## Corrective action

When a decision (eligible, not DPoP, not ended) gates an action on data read elsewhere, move the decision to the component that reads the data the action will use, so both come from one read. For per-key bookkeeping that stands in for a retry, ask what happens when two failures overlap before writing the bound. Prove every race test fails against the unfixed code, as the 14fd0a test was; the 0c12479d tests were not shown to fail without the fix.
