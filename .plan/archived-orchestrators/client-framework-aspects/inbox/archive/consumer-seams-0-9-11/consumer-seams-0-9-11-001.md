envelope_version=1
sender_type=orchestrator
sender_id=consumer-seams-0-9-11
epic=client-framework-aspects
kind=finding
created=2026-12-06T22:42:51Z

# Candidate deliverable for PLAN-02 (CLIENT-34 neighbour): step-up verification against a stored session

Source: API Sheriff reuse analysis, 2026-12-06 (API Sheriff `main` 4c7507cb, Token Sheriff `main` 6faf79a5),
filed by the `consumer-seams-0-9-11` epic, which deliberately does NOT stage this because PLAN-02 here owns
`StepUpResultVerifier`.

## Finding

- OBSERVED: `StepUpResultVerifier.verify(StepUpChallenge, IdTokenContent)` only accepts a fresh ID token —
  read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
  § `verify` (lines ~100-152).
- OBSERVED (consumer side): API Sheriff decides whether a *live session* already satisfies an upstream RFC 9470
  challenge from the session's stored `acr` and `auth_time`, and re-implements the check because no overload
  takes them — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/quarkus/BffRuntimeProducer.java`
  § `sessionSatisfiesChallenge` (lines 982-1001).
- OBSERVED: the gateway copy is looser than the library: a blank `acr_values` counts as "no constraint" where the
  library fails closed, and it applies no clock skew. Impact in the gateway is a terminal 403 instead of a step-up
  prompt, not an access grant.

## Proposed deliverable

An overload (or options record) of `StepUpResultVerifier` verifying a challenge against a stored `acr`
(nullable) and `auth_time` (nullable `Instant`) with the same fail-closed rules and skew as the ID-token path.
It sits naturally beside CLIENT-34's subject-bound path in the same class.

## Related FYI for CLIENT-35

API Sheriff's operator decided on 2026-12-06 to adopt the library `LogoutTokenValidator` unchanged, accepting
its stricter checks (spec-object `events` only, padded `typ`, blank `sub` beside `sid`, non-string `jti`,
blank `nonce`). CLIENT-35 can build on that validator's behaviour as-is; no consumer asks for leniency.
