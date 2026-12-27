envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:55:44Z

# Candidate lesson (review-bot finding, fixed in this run): docs left out that error mapping happens after the DPoP nonce retry

**Source signal:** automated review, fixed pr-comment finding cd76b6
**Reviewer:** coderabbitai, inline at `doc/client/requirements.adoc:1021` (PR #987, reviewed commit b4e6c7fe)
**Fix:** commit 3b14535a

## Finding

The requirement said `invalid_grant` maps to `CredentialRejectedException`, and a 5xx maps to `TransportException`, with no conditions. But `TokenEndpointClient.java:297-314` first retries a DPoP response that carries a `DPoP-Nonce` header, and only then classifies the result. So an `invalid_grant` + nonce response followed by a retry that returns 503 gives a plain `TransportException`. The fix says `invalid_scope` and `invalid_target` are recognised before the nonce retry, and `invalid_grant`, client-authentication refusals and 5xx are judged on the final answer after any retry.

## Observation

This is the second error-contract wording fix in this PR (first: 3c1983). The order of classification compared to the retry is a real behaviour difference, and it shows up only by reading the code path, not the mapping table. CodeRabbit's path instruction "verify that the mechanism exists ... and check whether an earlier path suppresses the guard" is what found it.

## Possible directions (for the orchestrator to classify)

- When documenting error mapping for a client that retries, say whether each mapping applies before or after the retry.
