<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-27). SHIPPED: PLAN-01 to PLAN-25. ONE PLAN IS LIVE: PLAN-26 (WS-12, the final follow-up), RUNNING since 2026-12-27 (sender rb-26-final-follow-up). Its deliverable 5 is withdrawn by a message to its mailbox, because #1083 (a5506901) set token-sheriff-validation back to Java 21 on the operator's word; NiFi can take 0.9.11 with a cui-http built for Java 21. WHEN IT LANDS: analyze (did it take the message?), stamp plan_marshall_plan_id 26-final-follow-up, add its 'Configuration surface' to the hand-over (epic.md, Consumer hand-off notes), then on the operator's word close and archive the epic, write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup (the entries for PLAN-21 to PLAN-26, for API Sheriff, Audit Notary and NiFi), and the operator cuts 0.9.11 AFTER the archive (operator, 2026-12-26; latest tag 0.9.10); the release number goes into the note afterwards. BEFORE 0.9.11 IS CUT: cui-http 3.4 released and managed by the BOM (Watches). OPERATOR'S RULE (2026-12-26): plans of the epic quality-report-2026-12 start only after THIS epic is closed; tell that epic through its inbox when it is. DROPPED by the operator on 2026-12-26: Java 27 in the build matrix. OPERATOR (2026-12-26): hand-off commands carry no effort. NOT OF THIS EPIC: #1054, #1056 to #1059, #1062, and any worktree this epic did not create; leave them alone. LEDGER: lands on the operator's word; landed on 2026-12-27 as #1079 (dff24222); what follows is local only. client-framework-aspects-091 to 097 are filed in the plan-marshall lessons-routing inbox.
**Phase**: orchestrating
**Archived**: 25 rows in queue/archive/, 25 files in plans/archive/ and 11 charters in workstreams/archive/
**Running**:
- PLAN-26 (WS-12) — plan=rb-26-final-follow-up
**Queue** (staged, in order):
- (empty)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-26 | WS-12 | running | AGENTS.md; README.md; doc/LogMessages.adoc; doc/bff/; doc/commons/architecture.adoc; doc/developer/test-impl-mapping.adoc; doc/validation/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/; token-sheriff-validation/ | runbook |
