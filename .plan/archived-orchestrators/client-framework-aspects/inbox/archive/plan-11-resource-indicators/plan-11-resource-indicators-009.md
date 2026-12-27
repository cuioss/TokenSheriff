envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:56:01Z

# Candidate lesson (review-bot finding, fixed in this run): exception Javadoc did not mention the nonce retry

**Source signal:** automated review, fixed pr-comment finding 2d2ada
**Reviewer:** coderabbitai, inline at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InvalidScopeException.java:37` (PR #987, reviewed commit 3b14535a)
**Fix:** commit e53fc2e9

## Finding

The `InvalidScopeException` Javadoc stated the other mappings with no conditions. A DPoP 400 `invalid_grant` response with a nonce can trigger a retry, and if the retry returns `invalid_target`, the caller gets `InvalidTargetException` instead. The fix updated both exception Javadocs (`InvalidScopeException`, `InvalidTargetException`): the other mappings are decided on the final answer after any DPoP nonce retry, and `invalid_scope` and `invalid_target` are recognised before it.

## Observation

This is the fourth error-contract wording fix in this PR. It is the same retry-order gap as cd76b6, which was fixed in `requirements.adoc` one round earlier. The earlier fix did not update every other place that states the same contract (Javadoc on both exception classes). So the reviewer had to find the same gap again, one file at a time, over three review rounds.

## Possible directions (for the orchestrator to classify)

- When fixing a wording error in a stated contract, search every place that restates it (requirements, architecture, specification, Javadoc of each involved type) and fix them all in one change, so the next review round does not find the same gap again.
