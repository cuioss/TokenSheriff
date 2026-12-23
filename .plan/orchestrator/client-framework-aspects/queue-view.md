<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-23). RUNNING, both slots taken (scope 2): PLAN-08 (BFF extension core) and PLAN-20 (cleanup), both started by the operator with /land-spec. NEXT: when the operator says drain, run analyze; landings come from senders rb-08-bff-extension-core and rb-20-session-and-script-cleanup. On PLAN-08's landing check that it added the cross-site check on the step-up start and handled max_age=0 (the note the operator pasted into it), and whether PLAN-20 makes a max_age workaround removable. Nothing is emittable: PLAN-09 waits on PLAN-08, PLAN-10 on PLAN-09 and PLAN-20. OPEN QUESTIONS asked, not answered: (1) add token refresh and the expired-session sweep to PLAN-09 (no staged plan has them; decide before PLAN-09 starts); (2) check the backlog of unplanned findings from older landings (such as PLAN-04 in the client engine) and report what a third plan would hold, without staging; it would need scope 3. Mentioned to the operator: PLAN-20 carries no security-audit gate although it changes how step-up freshness is judged. OTHER OPERATOR DECISIONS OPEN: before PLAN-10 is emitted, ADR-0033 lets only the BFF login IT join the integration-test module while the spec suite is wider; a repository default squash-commit message through ci repo (recurred in #1009); the PLAN-03 ADR candidate; whether to run recipe-security-audit on the merged PLAN-06 code (PLAN-07's audit read only its own footprint, before its review fixes) before a release. UNPLANNED, nothing staged without the operator's word: PLAN-07 L3-4; PLAN-06 L3-1, L3-2, L3-4; PLAN-03 L3-1 (PLAN-08 reports closing it at the edge, verify at its landing); PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1; PLAN-02 L3-1, L3-2, L2-1; ADR-0033 L3-2 to L3-8; PLAN-19 L3-1. RELEASE: 0.9.11 is not tagged (latest seen 0.9.10) and main carries PLAN-03 to PLAN-07 (session module, opt-in), planned for a later release; cutting it is the operator's act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. LEDGER: landed through #1028 (PLAN-07 record); later commits are local on chore/orchestrator-ledger until the next land. client-framework-aspects-091 to 097 are filed in plan-marshall lessons-routing, uncommitted there until that repository's own land.
**Phase**: orchestrating
**Archived**: 16 rows in queue/archive/, 16 files in plans/archive/ and 5 charters in workstreams/archive/
**Running**:
- PLAN-08 (WS-04)
- PLAN-20 (WS-07)
**Queue** (staged, in order):
1. PLAN-09 (WS-04)
2. PLAN-10 (WS-04)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-08 | WS-04 | running | bom/pom.xml; doc/LogMessages.adoc; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/pom.xml; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/ | runbook |
| 2 | PLAN-09 | WS-04 | staged | doc/LogMessages.adoc; doc/README.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java | runbook |
| 3 | PLAN-10 | WS-04 | staged | AGENTS.md; README.md; doc/README.adoc; doc/bff/; doc/resources/diagrams/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
| 4 | PLAN-20 | WS-07 | running | AGENTS.md; README.md; doc/README.adoc; doc/client/requirements.adoc; doc/developer/test-impl-mapping.adoc; doc/session/; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierTest.java; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/; token-sheriff-session/README.adoc; token-sheriff-session/doc/; token-sheriff-session/src/ | runbook |
