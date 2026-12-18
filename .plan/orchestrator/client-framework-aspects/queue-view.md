<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-15). PLAN-04 (#997) and PLAN-05 (#998) shipped and archived; nothing is running; inbox empty; the ledger and the plan-marshall lessons-routing messages (-073 to -087) are landed on both mains. PLAN-06 is the one plan the gate admits (PLAN-07 waits for it); on 2026-12-18 the operator confirmed it had not started and its command was emitted again; the operator confirms the start. Before PLAN-06 is launched the operator decides PLAN-05 L3-1 to L3-3 (reissue is presence-only, a retired handle's snapshot can still re-issue, a subject change ends the new subject's oldest sessions): they bear on SESSION-5 and SESSION-8. 0.9.11 is not tagged yet (latest 0.9.10) and main carries PLAN-03, PLAN-04 and PLAN-05 (the session module, opt-in), planned for a later release; cutting it is the operator's act, then write the hand-off note to API Sheriff's epic api-sheriff-tokensheriff-dedup. Operator decisions open: before PLAN-10 is emitted, ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; a repository default squash-commit message through ci repo (the merge queue copies the PR body and stale trailers); the PLAN-03 ADR candidate. Waiting on the operator, nothing staged without their word: PLAN-03 L3-1 (login cancellation, bears on PLAN-08), PLAN-04 L3-1 to L3-5 and the best-practices checklist gap (third recurrence), PLAN-05 L3-1 to L3-6, PLAN-11 L3-1, PLAN-02 L3-1, L3-2 and L2-1, ADR-0033 L3-2 to L3-8, PLAN-19 L3-1. handle-open decided one item and presents the rest one per turn. The restart-check reads not_ready only for registry parity (the plan-marshall registry pin, repinned in that repository with registry_pin.py --apply).
**Phase**: orchestrating
**Archived**: 14 rows in queue/archive/, 14 files in plans/archive/ and 4 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-06 (WS-03)
2. PLAN-07 (WS-03)
3. PLAN-08 (WS-04)
4. PLAN-09 (WS-04)
5. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-06 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-session/ | plan-marshall |
| 2 | PLAN-07 | WS-03 | staged | doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-session/ | plan-marshall |
| 3 | PLAN-08 | WS-04 | staged | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | plan-marshall |
| 4 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | plan-marshall |
| 5 | PLAN-10 | WS-04 | staged | doc/README.adoc; doc/bff/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/ | plan-marshall |
