<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-23, 15:45). RUNNING: PLAN-08 (BFF extension core, PR #1033, checks green at 15:42, not queued); one slot of two is free. PLAN-20 shipped (#1030). NEXT: when PLAN-08 has landed (sender rb-08-bff-extension-core), run analyze, then emit PLAN-09 with /land-spec effort=high. On PLAN-08's landing check the cross-site check on the step-up start and that the step-up allowance defaults to none (both seen on its branch at ffb17f83), and PLAN-03 L3-1 at the edge. Nothing is emittable now: PLAN-09 waits on PLAN-08, PLAN-10 on PLAN-09. DECIDE BEFORE PLAN-09 STARTS: add token refresh and the expired-session sweep to PLAN-09 (no staged plan has them; recommended yes; HANDLE_RETIRED must then not clear the cookie). DECIDE BEFORE PLAN-10: ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; whether PLAN-10 takes PLAN-20 L3-1 to L3-4 (it edits the integration-test module; doc/session would be added to its surface). OTHER OPERATOR DECISIONS OPEN: whether to check the backlog of unplanned findings and report what a third plan would hold, without staging; a repository default squash-commit message through ci repo; the PLAN-03 ADR candidate; whether to run recipe-security-audit on the merged PLAN-06, PLAN-07 fixes and PLAN-20 code before a release (PLAN-20 had no audit). UNPLANNED, nothing staged without the operator's word: PLAN-20 L3-1 to L3-4; PLAN-07 L3-4; PLAN-06 L3-1, L3-2, L3-4; PLAN-03 L3-1; PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1; PLAN-02 L3-1, L3-2, L2-1; ADR-0033 L3-2 to L3-8; PLAN-19 L3-1. RELEASE: 0.9.11 is not tagged (latest seen 0.9.10) and main carries PLAN-03 to PLAN-07 and PLAN-20, planned for a later release; cutting it is the operator's act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. LEDGER: the PLAN-20 record goes to main with the land started 2026-12-23 after this anchor; run land status to see whether it closed. epic.md has 11 relocation candidates for the next cleanup. client-framework-aspects-091 to 097 are filed in plan-marshall lessons-routing, uncommitted there until that repository's own land.
**Phase**: orchestrating
**Archived**: 17 rows in queue/archive/, 17 files in plans/archive/ and 6 charters in workstreams/archive/
**Running**:
- PLAN-08 (WS-04)
**Queue** (staged, in order):
1. PLAN-09 (WS-04)
2. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-08 | WS-04 | running | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | runbook |
| 2 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | runbook |
| 3 | PLAN-10 | WS-04 | staged | AGENTS.md; README.md; doc/README.adoc; doc/bff/; doc/resources/diagrams/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
