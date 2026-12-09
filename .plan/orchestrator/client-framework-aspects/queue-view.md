<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: 2026-12-09: PLAN-18 (#980) and PLAN-19 (#982, 8acd9d22) SHIPPED and archived; PLAN-19 landing in landings/PLAN-19.md. PLAN-01 (ADR-0033, session and BFF modules) is still running; its ADR commit (#983, b30fb088) is on main but its inbox message has not arrived, so it is not reconciled. One slot is free (scope 2): the next emit is pending. Release 0.9.11 left: PLAN-02, PLAN-11. After PLAN-01 lands, re-ground PLAN-05..10 against the accepted ADR with cleanup before emitting them. Open for the operator: five plan-marshall candidate lessons held in inbox/ (challenge-parser-and-key-material-seams-001, -002; sanitiser-hardening-and-json-escaping-001, -003, -004), file them with the foreign-store override or route them to plan-marshall; the PLAN-19 layer-3 minor (renderCauseChain and a throwing getMessage) and four stale documents are in landings/PLAN-19.md and stay there unless the operator wants a plan; cleanup suggested (5 relocation candidates).
**Phase**: orchestrating
**Archived**: 8 rows in queue/archive/, 8 files in plans/archive/ and 2 charters in workstreams/archive/
**Running**:
- PLAN-01 (WS-01)
**Queue** (staged, in order):
1. PLAN-02 (WS-02)
2. PLAN-03 (WS-02)
3. PLAN-04 (WS-02)
4. PLAN-05 (WS-03)
5. PLAN-06 (WS-03)
6. PLAN-07 (WS-03)
7. PLAN-08 (WS-04)
8. PLAN-09 (WS-04)
9. PLAN-10 (WS-04)
10. PLAN-11 (WS-02)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-01 | WS-01 | running | doc/README.adoc; doc/adr/; doc/client/README.adoc; doc/client/architecture.adoc; doc/client/threat-model.adoc | plan-marshall |
| 2 | PLAN-02 | WS-02 | staged | doc/client/requirements.adoc; doc/client/specification/step-up-and-logout.adoc; doc/developer/test-impl-mapping.adoc; doc/validation/requirements.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/BackChannelLogoutHandler.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/IdTokenContent.java; token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/logout/LogoutTokenReplayGuard.java | plan-marshall |
| 3 | PLAN-03 | WS-02 | staged | doc/LogMessages.adoc; doc/client/requirements.adoc; doc/client/specification/retrieval-flow.adoc; doc/client/threat-model.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/; token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/ | plan-marshall |
| 4 | PLAN-04 | WS-02 | staged | doc/LogMessages.adoc; doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc; doc/client/requirements.adoc; doc/client/specification/step-up-and-logout.adoc; doc/client/specification/token-handling.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RefreshDisposition.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/LogoutStep.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshRedemptionTest.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/ | plan-marshall |
| 5 | PLAN-05 | WS-03 | staged | bom/pom.xml; doc/README.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; pom.xml; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/ClientArchitectureTest.java | plan-marshall |
| 6 | PLAN-06 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 7 | PLAN-07 | WS-03 | staged | doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 8 | PLAN-08 | WS-04 | staged | bom/pom.xml; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 9 | PLAN-09 | WS-04 | staged | doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 10 | PLAN-10 | WS-04 | staged | doc/README.adoc; doc/bff/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/ | plan-marshall |
| 11 | PLAN-11 | WS-02 | staged | doc/client/requirements.adoc; doc/client/specification/retrieval-flow.adoc; doc/client/specification/token-handling.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/ClientConfiguration.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilder.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestOptions.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlow.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParClient.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/; token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/config/ClientConfigMapper.java; token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/config/ClientRuntimeConfig.java | plan-marshall |
