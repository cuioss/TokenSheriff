<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-21). PLAN-06 shipped (#1009, f11ca9a7), reconciled, archived; PLAN-05 L3-1 to L3-3 are fixed. Next action: PLAN-07 is emitted (/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-07-session-step-up-and-binding-seam.md") and waits for the operator to launch it. Launch it at execution_profile=full: the security-audit finalize step is tier full and was dropped for PLAN-06 at standard; confirm finalize-step-security-audit is in the plan's execution.toon phase_6.steps (see the PLAN-07 spec header). Record launched on their word and running only when they confirm the start. PLAN-08 to PLAN-10 stay sequenced behind it (PLAN-08 on PLAN-07, PLAN-09 on PLAN-08, PLAN-10 on both); nothing else is emittable. PLAN-04 (#997), PLAN-05 (#998) and PLAN-06 (#1009) shipped and archived; inbox empty. Ledger commits reach main only through the land verb; read land status for where the tree stands. 0.9.11 is not tagged (latest seen 0.9.10) and main carries PLAN-03 to PLAN-06 (the session module, opt-in), planned for a later release; cutting it is the operator act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. Operator decisions open: before PLAN-10 is emitted, ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; a repository default squash-commit message through ci repo (recurred in #1009); the PLAN-03 ADR candidate; whether to also run recipe-security-audit on the merged PLAN-06 code (PLAN-07's forced-in audit reads only its own footprint) before a release carries it. Waiting on the operator, nothing staged without their word: PLAN-06 L3-1 (internal NonValidatingJwtParser import, bears on PLAN-07), L3-2, L3-4; PLAN-03 L3-1 (login cancellation, bears on PLAN-08); PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1, PLAN-02 L3-1, L3-2 and L2-1, ADR-0033 L3-2 to L3-8, PLAN-19 L3-1. Three PLAN-06 workflow lessons were routed to plan-marshall lessons-routing (client-framework-aspects-088 to 090), uncommitted there until that repository own land. The restart-check was not re-run this session; the earlier registry-parity not_ready reading is unverified.
**Phase**: orchestrating
**Archived**: 15 rows in queue/archive/, 15 files in plans/archive/ and 4 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-07 (WS-03)
2. PLAN-08 (WS-04)
3. PLAN-09 (WS-04)
4. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-07 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-session/ | plan-marshall |
| 2 | PLAN-08 | WS-04 | staged | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 3 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | plan-marshall |
| 4 | PLAN-10 | WS-04 | staged | doc/README.adoc; doc/bff/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/ | plan-marshall |
