<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-23, night). PLAN-09 shipped (#1040, ea419013). EMITTED, waiting for the operator to start it: PLAN-10, the last plan; do not run it beside another plan that starts the integration-test stack. OPEN QUESTION TO THE OPERATOR: whether PLAN-10 also fixes the PLAN-09 defects (L3-1 major: the 401 of a JAX-RS endpoint has no body and no login address; L3-2 to L3-8, L2-1, L2-2 minor) as deliverable 7; if PLAN-10 already runs, they need a plan of their own. The no-release warning for the BFF logout and idle session is retired; no security audit ran on the code of PLAN-06, PLAN-07 fixes, PLAN-20, PLAN-08 and PLAN-09. WHEN PLAN-10 LANDS: run analyze, then the epic has no staged plan left. OTHER OPERATOR DECISIONS OPEN: a backlog check of unplanned findings for a possible further plan; a repository default squash-commit message through ci repo; the PLAN-03 ADR candidate; recipe-security-audit before a release. UNPLANNED, nothing staged without the operator's word: PLAN-09's and PLAN-08's findings against the session and client modules; PLAN-07 L3-4; PLAN-06 L3-1, L3-2, L3-4; PLAN-04 L3-1 to L3-5 and the best-practices checklist gap; PLAN-05 L3-4 to L3-6; PLAN-11 L3-1; PLAN-02 L3-1, L3-2, L2-1; ADR-0033 L3-2 to L3-8; PLAN-19 L3-1. RELEASE: 0.9.11 was not tagged when last checked (latest seen 0.9.10); cutting it is the operator's act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. epic.md has relocation candidates for the next cleanup. client-framework-aspects-091 to 097 are filed in plan-marshall lessons-routing, uncommitted there until that repository's own land.
**Phase**: orchestrating
**Archived**: 19 rows in queue/archive/, 19 files in plans/archive/ and 6 charters in workstreams/archive/
**Running**:
- PLAN-10 (WS-04)
**Queue** (staged, in order):
1. PLAN-21 (WS-08)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-10 | WS-04 | running | AGENTS.md; README.md; doc/README.adoc; doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc; doc/bff/; doc/resources/diagrams/; doc/session/architecture.adoc; doc/session/threat-model.adoc; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/README.adoc; token-sheriff-session/doc/ | runbook |
| 2 | PLAN-21 | WS-08 | staged | .claude/skills/land-spec/SKILL.md; AGENTS.md; doc/; pom.xml; token-sheriff-client/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/; token-sheriff-validation/ | runbook |
