envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:56:17Z

# Candidate lesson (review-bot finding, fixed in this run): unit test left a TokenValidator open after every test

**Source signal:** automated review, fixed pr-comment finding f953b3
**Reviewer:** coderabbitai, inline at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshFlowResourceOverrideTest.java:81` (PR #987, reviewed commit b4e6c7fe)
**Fix:** commit 3b14535a

## Finding

The setup of `RefreshFlowResourceOverrideTest` built a caching `TokenValidator` and never closed it, so each test run left a daemon eviction executor running until the JVM exited. The fix keeps the validator in a field and closes it in `@AfterEach`. The two other new resource tests that built one got the same fix.

## Observation

This is the same defect as 5e6fce (the integration test), and it was fixed only one review round later. When TASK-14 fixed the integration test, it did not check the other new tests in the PR for the same pattern. So it took an extra review round, which used CodeRabbit's hourly review allowance ("0 remain after this review").

## Possible directions (for the orchestrator to classify)

- When a review-bot finding names a defect pattern (here: a Closeable `TokenValidator` that is never closed), check every file in the PR's footprint for that pattern before pushing the fix, not just the line that was flagged.
