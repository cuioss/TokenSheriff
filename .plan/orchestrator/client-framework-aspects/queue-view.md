<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-14). PLAN-03 (pending-authorization-store) and PLAN-05 (session-module-core) are RUNNING; both slots are used, nothing to emit. Next: analyze each landing. PLAN-04 is held until PLAN-03 has merged (7 shared files). Before PLAN-10 is emitted the operator decides: ADR-0033 lets only the BFF login IT join the integration-test module, the spec suite is wider. The ledger commits reach main only through land. Release: the whole 0.9.11 set has shipped; cutting it is the operator's act, then write the hand-off note to API Sheriff's epic api-sheriff-tokensheriff-dedup. Waiting on the operator, nothing staged without their word: PLAN-11 L3-1, PLAN-02 L3-1, L3-2 and L2-1, ADR-0033 L3-2..L3-8, PLAN-19 L3-1. Route new plan-marshall findings to that repository's lessons-routing inbox.
**Phase**: orchestrating
**Archived**: 11 rows in queue/archive/, 11 files in plans/archive/ and 3 charters in workstreams/archive/
**Running**:
- PLAN-03 (WS-02) — plan=pending-authorization-store
- PLAN-05 (WS-03) — plan=session-module-core
**Queue** (staged, in order):
1. PLAN-04 (WS-02)
2. PLAN-06 (WS-03)
3. PLAN-07 (WS-03)
4. PLAN-08 (WS-04)
5. PLAN-09 (WS-04)
6. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-03 | WS-02 | running | doc/LogMessages.adoc; doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc; doc/client/architecture.adoc; doc/client/requirements.adoc; doc/client/specification/retrieval-flow.adoc; doc/client/specification/test-strategy.adoc; doc/client/threat-model.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/; token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/ | plan-marshall |
| 2 | PLAN-04 | WS-02 | staged | doc/LogMessages.adoc; doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc; doc/client/requirements.adoc; doc/client/specification/step-up-and-logout.adoc; doc/client/specification/test-strategy.adoc; doc/client/specification/token-handling.adoc; doc/client/threat-model.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFailureClassification.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RefreshDisposition.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/LogoutStep.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java; token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshRedemptionTest.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/ | plan-marshall |
| 3 | PLAN-05 | WS-03 | running | bom/pom.xml; doc/LogMessages.adoc; doc/README.adoc; doc/client/architecture.adoc; doc/client/threat-model.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; pom.xml; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/ClientArchitectureTest.java; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/ | plan-marshall |
| 4 | PLAN-06 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 5 | PLAN-07 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 6 | PLAN-08 | WS-04 | staged | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 7 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | plan-marshall |
| 8 | PLAN-10 | WS-04 | staged | doc/README.adoc; doc/bff/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/ | plan-marshall |
