<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-22). PLAN-06 shipped (#1009, f11ca9a7), reconciled, archived; PLAN-05 L3-1 to L3-3 are fixed. Next action: PLAN-07 is running (operator confirmed 2026-12-22, started with land-spec); wait for its landing message from sender rb-07-session-step-up-and-binding-seam, then run analyze. After it ships, PLAN-08 is next, emitted as /land-spec on the ledger-worktree spec path (see epic.md Decisions). PLAN-08 to PLAN-10 stay sequenced (PLAN-08 on PLAN-07, PLAN-09 on PLAN-08, PLAN-10 on both). PLAN-10 was widened on 2026-12-22 (operator) to 6 deliverables: integrator guide with diagrams, session module documentation, both integration-container defects. Ask the operator whether the start script's LOG_TARGET_DIR overwrite (Open Defects) goes into its deliverable 6 too. PLAN-04 (#997), PLAN-05 (#998) and PLAN-06 (#1009) shipped and archived; inbox drained 2026-12-22; client-framework-aspects-091 to 095 filed in plan-marshall lessons-routing, uncommitted there. Ledger commits reach main only through the land verb; read land status for where the tree stands. 0.9.11 is not tagged (latest seen 0.9.10) and main carries PLAN-03 to PLAN-06 (the session module, opt-in), planned for a later release; cutting it is the operator act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. Operator decisions open: before PLAN-10 is emitted, ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; a repository default squash-commit message through ci repo (recurred in #1009); the PLAN-03 ADR candidate; whether to also run recipe-security-audit on the merged PLAN-06 code (PLAN-07's forced-in audit reads only its own footprint) before a release carries it. Waiting on the operator, nothing staged without their word: PLAN-06 L3-1 (internal NonValidatingJwtParser import, bears on PLAN-07), L3-2, L3-4; PLAN-03 L3-1 (login cancellation, bears on PLAN-08); PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1, PLAN-02 L3-1, L3-2 and L2-1, ADR-0033 L3-2 to L3-8, PLAN-19 L3-1. Three PLAN-06 workflow lessons were routed to plan-marshall lessons-routing (client-framework-aspects-088 to 090), uncommitted there until that repository own land. The restart-check was not re-run this session; the earlier registry-parity not_ready reading is unverified.
**Phase**: orchestrating
**Archived**: 15 rows in queue/archive/, 15 files in plans/archive/ and 4 charters in workstreams/archive/
**Running**:
- PLAN-07 (WS-03)
**Queue** (staged, in order):
1. PLAN-08 (WS-04)
2. PLAN-09 (WS-04)
3. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-07 | WS-03 | running | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-session/ | runbook |
| 2 | PLAN-08 | WS-04 | staged | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | runbook |
| 3 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | runbook |
| 4 | PLAN-10 | WS-04 | staged | AGENTS.md; README.md; doc/README.adoc; doc/bff/; doc/resources/diagrams/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
