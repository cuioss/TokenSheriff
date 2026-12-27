envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:56:09Z

# Candidate lesson (review-bot finding, fixed in this run): integration test never closed its TokenValidator instances

**Source signal:** automated review, fixed pr-comment finding 5e6fce
**Reviewer:** coderabbitai, inline at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/ResourceIndicatorSpecIT.java:114` (also line 140) (PR #987, reviewed commit 945a15f4)
**Fix:** TASK-14, commit 36896b4c

## Finding

`ResourceIndicatorSpecIT` created a `TokenValidator` in two places and kept only its bridge. Each validator starts a cache-eviction scheduler when it is built (`AccessTokenCache.java:139-158`). Nothing closed the validators, not even on the path where the expected exception is thrown. The fix holds each validator in try-with-resources around the whole flow.

## Observation

`TokenValidator` is `Closeable` and owns background threads (eviction scheduler, owned JWKS loaders). Wrapping it in a `TokenValidationBridge` hides that, because the bridge has no cleanup method. The same defect then turned up again in a unit test one review round later (see f953b3).

## Possible directions (for the orchestrator to classify)

- Any test that builds a `TokenValidator` must close it (try-with-resources or `@AfterEach`), including tests that use it only through `TokenValidationBridge`.
- Consider making the bridge `AutoCloseable` or adding a shared test fixture, so the cleanup is not easy to forget.
