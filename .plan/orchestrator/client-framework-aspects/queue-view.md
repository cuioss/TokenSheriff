<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-23, evening). PLAN-08 shipped (#1033, b58a0ba8). EMITTED, waiting for the operator to launch: PLAN-09 with /land-spec effort=high; nothing is running. When it is launched, record it running. PLAN-10 waits on PLAN-09; do not run it beside another plan that starts the integration-test stack. OPERATOR DECISION OPEN, best before PLAN-09 is launched: whether PLAN-09 also fixes PLAN-08 L3-1, L3-4 to L3-8, L2-1 and L2-2 (landings/PLAN-08.md); it would be a 7th deliverable. NO RELEASE before PLAN-09 has landed: the logout has no CSRF check and no request renews a session yet. WHEN PLAN-09 LANDS (sender rb-09-bff-csrf-identity-and-hooks): run analyze; check that a refused logout sends no clearing cookie, HANDLE_RETIRED clears none, one refresh coordinator is shared, and refreshes are bounded without expires_in; then emit PLAN-10. OTHER OPERATOR DECISIONS OPEN: a backlog check of unplanned findings for a possible further plan; a repository default squash-commit message through ci repo; the PLAN-03 ADR candidate; whether to run recipe-security-audit on the merged PLAN-06, PLAN-07 fixes, PLAN-20 and PLAN-08 code before a release. UNPLANNED, nothing staged without the operator's word: PLAN-08 minors and its findings against the session and client modules; PLAN-07 L3-4; PLAN-06 L3-1, L3-2, L3-4; PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1; PLAN-02 L3-1, L3-2, L2-1; ADR-0033 L3-2 to L3-8; PLAN-19 L3-1. RELEASE: 0.9.11 is not tagged (latest seen 0.9.10); cutting it is the operator's act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. LEDGER: this state is carried by the land after #1035. epic.md has relocation candidates for the next cleanup. client-framework-aspects-091 to 097 are filed in plan-marshall lessons-routing, uncommitted there until that repository's own land.
**Phase**: orchestrating
**Archived**: 18 rows in queue/archive/, 18 files in plans/archive/ and 6 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-09 (WS-04)
2. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | runbook |
| 2 | PLAN-10 | WS-04 | staged | AGENTS.md; README.md; doc/README.adoc; doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc; doc/bff/; doc/resources/diagrams/; doc/session/architecture.adoc; doc/session/threat-model.adoc; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
