<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-24). RUNNING: PLAN-10 (operator, /land-spec effort=high); do not run another plan that starts the integration-test stack beside it. STAGED: PLAN-21, the last plan, ten deliverables, collects every open finding this repository owns, security audit first; it waits for PLAN-10. WHEN PLAN-10 LANDS (sender rb-10-bff-integration-native-and-docs): run analyze, put its residue into PLAN-21 where it fits (the cap of 10 deliverables is reached, so into an existing deliverable), re-ground PLAN-21, then emit it. handle-open of 2026-12-24 is in progress: OPERATOR DECISIONS OPEN, put one per turn: (1) when to cut 0.9.11, recommended after PLAN-21; (2) a repository default squash-commit message; (3) the PLAN-03 ADR candidate, a bounded store of security state never evicts another owner's live entry; (4) the stale ADR-0032 citations in Audit Notary and API Sheriff. RELEASE: 0.9.11 is not tagged (latest 0.9.10, checked 2026-12-24); cutting it is the operator's act, then write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup. LEDGER: last landed through #1041; everything of 2026-12-24 is local on chore/orchestrator-ledger until the next land. client-framework-aspects-091 to 097 are filed in the plan-marshall lessons-routing inbox.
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
