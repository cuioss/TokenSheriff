<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-26). SHIPPED: PLAN-01 to PLAN-24. ONE PLAN IS LIVE: PLAN-25 (WS-11, the rest of SA-1 and the last unowned leftovers), staged and emitted on 2026-12-26, not yet confirmed as running: `/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-25-token-kind-leftovers.md`. WHEN IT LANDS: analyze, add its 'Configuration surface' to the hand-over (epic.md, Consumer hand-off notes), then close and archive the epic, write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup (the entries for PLAN-21 to PLAN-25, for API Sheriff, Audit Notary and NiFi), and the operator cuts 0.9.11 AFTER the archive, when all fixes are in (operator, 2026-12-26; latest tag 0.9.10, checked 2026-12-24); the release number goes into the note afterwards. DROPPED by the operator on 2026-12-26: Java 27 in the build matrix. OPERATOR'S RULE (2026-12-26): plans of the epic quality-report-2026-12 start only after THIS epic is closed; that epic was told through its inbox. OPERATOR (2026-12-26): hand-off commands carry no effort. NOT OF THIS EPIC: #1054, #1056 to #1059, #1062, and any worktree this epic did not create; leave them alone. The squash default of TokenSheriff is PR title with an empty body since 2026-12-24. LEDGER: lands on the operator's word; the last landing before this anchor was #1066 (04ecda64), the next one carries everything up to the emit of PLAN-25. client-framework-aspects-091 to 097 are filed in the plan-marshall lessons-routing inbox.
**Phase**: orchestrating
**Archived**: 24 rows in queue/archive/, 24 files in plans/archive/ and 10 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-25 (WS-11)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-25 | WS-11 | staged | doc/LogMessages.adoc; doc/bff/; doc/developer/test-impl-mapping.adoc; doc/validation/; token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PrivateKeyJwtAuth.java; token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/auth/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/; token-sheriff-validation/ | runbook |
