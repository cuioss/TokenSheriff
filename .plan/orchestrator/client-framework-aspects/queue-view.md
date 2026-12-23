<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-23). PLAN-06 shipped (#1009, f11ca9a7), reconciled, archived; PLAN-05 L3-1 to L3-3 are fixed. Next action: PLAN-20 (cleanup, staged and emitted 2026-12-23) waits for the operator to start it: /land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-20-session-and-script-cleanup.md effort=high; record running only on their confirmation. PLAN-08 is running; wait for its landing from rb-08-bff-extension-core, then analyze and check whether it added the step-up cross-site check the operator passed to it. PLAN-09 follows PLAN-08; PLAN-10 needs PLAN-09 and PLAN-20. Ask: add token refresh and expired-session sweep to PLAN-09 (no staged plan has them)? PLAN-04 (#997), PLAN-05 (#998) and PLAN-06 (#1009) shipped and archived; inbox drained 2026-12-22; client-framework-aspects-091 to 097 filed in plan-marshall lessons-routing, uncommitted there. Ledger commits reach main only through the land verb; read land status for where the tree stands. 0.9.11 is not tagged (latest seen 0.9.10) and main carries PLAN-03 to PLAN-06 (the session module, opt-in), planned for a later release; cutting it is the operator act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. Operator decisions open: before PLAN-10 is emitted, ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; a repository default squash-commit message through ci repo (recurred in #1009); the PLAN-03 ADR candidate; whether to also run recipe-security-audit on the merged PLAN-06 code (PLAN-07's audit read only its own footprint, before its review fixes) before a release carries it. Waiting on the operator, nothing staged without their word: PLAN-07 L3-1 to L3-4; PLAN-06 L3-1 (internal NonValidatingJwtParser import), L3-2, L3-4; PLAN-03 L3-1 (login cancellation, bears on PLAN-08); PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1, PLAN-02 L3-1, L3-2 and L2-1, ADR-0033 L3-2 to L3-8, PLAN-19 L3-1. Three PLAN-06 workflow lessons were routed to plan-marshall lessons-routing (client-framework-aspects-088 to 090), uncommitted there until that repository own land. The restart-check was not re-run this session; the earlier registry-parity not_ready reading is unverified.
**Phase**: orchestrating
**Archived**: 16 rows in queue/archive/, 16 files in plans/archive/ and 5 charters in workstreams/archive/
**Running**:
- PLAN-08 (WS-04)
**Queue** (staged, in order):
1. PLAN-09 (WS-04)
2. PLAN-10 (WS-04)
3. PLAN-20 (WS-07)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-08 | WS-04 | running | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | runbook |
| 2 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | runbook |
| 3 | PLAN-10 | WS-04 | staged | AGENTS.md; README.md; doc/README.adoc; doc/bff/; doc/resources/diagrams/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
| 4 | PLAN-20 | WS-07 | staged | AGENTS.md; README.md; doc/README.adoc; doc/client/requirements.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierTest.java; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/; token-sheriff-session/README.adoc; token-sheriff-session/doc/; token-sheriff-session/src/ | runbook |
