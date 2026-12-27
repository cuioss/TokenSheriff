envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:55:36Z

# Candidate lesson (review-bot finding, fixed in this run): requirement claimed every other error code becomes a plain TransportException

**Source signal:** automated review, fixed pr-comment finding 3c1983
**Reviewer:** coderabbitai, inline at `doc/client/requirements.adoc:945` (PR #987, reviewed commit 945a15f4)
**Fix:** TASK-15, commit ec35aefc

## Finding

The new `invalid_target` requirement said "any other code" from the token endpoint becomes a plain `TransportException`. That is wrong. `TokenEndpointClient` still maps `invalid_scope` to `InvalidScopeException`, and `invalid_grant` and client-authentication failures keep their typed mappings. The fix changed the wording to "any otherwise unrecognised code".

## Observation

When the docs added one new typed refusal, they summed up the remaining codes as "everything else", without checking that summary against the existing mapping table in `TokenEndpointClient`. This is the first of four review findings in this PR that all overstate or misscope the typed-error contract (see also cd76b6, bc0e99, 2d2ada). Each review round found the next inaccuracy.

## Possible directions (for the orchestrator to classify)

- When a doc states how error codes map to exceptions, list the full mapping from the code, not a sum-up of "all others".
