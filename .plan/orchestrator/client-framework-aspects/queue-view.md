<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-10). PLAN-02 (#986) and PLAN-11 (#987) are SHIPPED and archived (landings/PLAN-02.md, PLAN-11.md); nothing is in flight and nothing is emitted. This anchor travels with the 2026-12-10 ledger land; if 'land status' shows a pushed_marker, run land to finish it. Next: (1) run cleanup before any emit: renumber stale CLIENT ids in PLAN-03, PLAN-04, PLAN-06, PLAN-08, PLAN-09, WS-02 (next free CLIENT-37), re-ground PLAN-05..10 against ADR-0033, add the browser-bound pending-login requirement, relocate settled epic.md entries (compact reported 9 candidates, 2 unclassified). (2) Release: the whole 0.9.11 set has shipped; cutting it is the operator's act, then write the hand-off note to API Sheriff's epic api-sheriff-tokensheriff-dedup. Waiting on the operator, nothing staged without their word: PLAN-11 L3-1 (lifecycle refresh drops per-call resources), PLAN-02 L3-1 (parser drops max_age), PLAN-02 L3-2 (plain-HTTP test sink), PLAN-02 L2-1 (no test that the stored-session and ID-token step-up paths agree), ADR-0033 L3-1..L3-9, PLAN-19 L3-1. All plan-marshall findings were moved to that repository's lessons-routing inbox on 2026-12-10 (messages -033 to -072, cuioss/plan-marshall#2127); route new ones there the same way, never hold them.
**Phase**: orchestrating
**Archived**: 11 rows in queue/archive/, 11 files in plans/archive/ and 3 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-03 (WS-02)
2. PLAN-04 (WS-02)
3. PLAN-05 (WS-03)
4. PLAN-06 (WS-03)
5. PLAN-07 (WS-03)
6. PLAN-08 (WS-04)
7. PLAN-09 (WS-04)
8. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-03 | WS-02 | staged | doc/LogMessages.adoc; doc/client/requirements.adoc; doc/client/specification/retrieval-flow.adoc; doc/client/threat-model.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/; token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/ | plan-marshall |
| 2 | PLAN-04 | WS-02 | staged | doc/LogMessages.adoc; doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc; doc/client/requirements.adoc; doc/client/specification/step-up-and-logout.adoc; doc/client/specification/token-handling.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RefreshDisposition.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/LogoutStep.java; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshRedemptionTest.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/ | plan-marshall |
| 3 | PLAN-05 | WS-03 | staged | bom/pom.xml; doc/README.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; pom.xml; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/ClientArchitectureTest.java | plan-marshall |
| 4 | PLAN-06 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 5 | PLAN-07 | WS-03 | staged | doc/developer/test-impl-mapping.adoc; doc/session/ | plan-marshall |
| 6 | PLAN-08 | WS-04 | staged | bom/pom.xml; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 7 | PLAN-09 | WS-04 | staged | doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 8 | PLAN-10 | WS-04 | staged | doc/README.adoc; doc/bff/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/ | plan-marshall |
