<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug consumer-seams-0-9-11`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug consumer-seams-0-9-11`, and `git add` the result. -->

# Queue view: Token Sheriff 0.9.11: library seams that retire API Sheriff's remaining copies

## START HERE

**Resume anchor**: Decomposed 2026-12-06: 3 staged plans (PLAN-01 jwks publish rule + readiness, PLAN-02 challenge parser + key seams, PLAN-03 sanitiser). Ledger landed via /plan-orchestrator land. NEXT: /plan-orchestrator next slug=consumer-seams-0-9-11 (emits PLAN-01; scope 2 admits PLAN-02 beside it). After all three ship: operator cuts Token Sheriff 0.9.11, then writes the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup (its WS-02 is parked on this release). Open: re-run corpus spec-skills once the executor is regenerated (epic.md Open Defects).
**Phase**: orchestrating
**Archived**: 0 rows in queue/archive/, 0 files in plans/archive/ and 0 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-01 (WS-01)
2. PLAN-02 (WS-02)
3. PLAN-03 (WS-02)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-01 | WS-01 | staged | doc/LogMessages.adoc; doc/adr/; doc/developer/test-impl-mapping.adoc; doc/validation/requirements.adoc; token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/health/JwksEndpointHealthCheck.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerStatusView.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/JwksLoader.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/http/ | plan-marshall |
| 2 | PLAN-02 | WS-02 | staged | doc/client/requirements.adoc; doc/client/specification/step-up-and-logout.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PemKeyPairLoader.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/JwkPublicMembers.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeParser.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/auth/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/dpop/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/http/BearerChallenge.java; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/http/ | plan-marshall |
| 3 | PLAN-03 | WS-02 | staged | doc/commons/requirements.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/JsonEscaper.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/error/ErrorTextSanitizer.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/util/JwkThumbprintUtil.java; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/error/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/util/ | plan-marshall |
