envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:55:53Z

# Candidate lesson (review-bot finding, fixed in this run): typed invalid_target refusal documented for PAR, where it does not apply

**Source signal:** automated review, fixed pr-comment finding bc0e99
**Reviewer:** coderabbitai, inline at `doc/client/architecture.adoc:265` (PR #987, reviewed commit 3b14535a)
**Fix:** commit e53fc2e9

## Finding

The architecture table suggested that `invalid_target` always gives an `InvalidTargetException`. But a pushed authorization request (PAR) answered with HTTP 400 `invalid_target` gives a plain `TransportException` (`ParClient.java:144-149`). Only the token endpoint has the typed mapping. The fix limits the table to token-endpoint responses and says a refused PAR stays a plain `TransportException`.

## Observation

This is the third error-contract wording fix in this PR (after 3c1983 and cd76b6). The resource parameter goes on all five request kinds, including PAR, but the typed refusal was added only in `TokenEndpointClient`. The docs described the feature by its parameter (on every request) instead of by its refusal mapping (token endpoint only).

## Possible directions (for the orchestrator to classify)

- When a feature spans several request kinds but its error handling lives in one of them, say which request kind each error statement applies to.
- Or consider whether PAR should get the same typed `invalid_target` mapping, so the refusal behaves the same everywhere. This is a product decision for later client-framework plans.
