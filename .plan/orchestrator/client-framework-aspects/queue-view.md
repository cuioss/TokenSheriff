<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-27). SHIPPED: PLAN-01 to PLAN-25; the queue is empty, nothing is staged, nothing is running. PLAN-25 landed as #1078 (a6d4fa90), landings/PLAN-25.md. OPERATOR DECISIONS, one per turn, both in epic.md, Open Defects: (1) main builds Java 25 bytecode since #1012, so NiFi (Java 21) cannot load 0.9.11: accept that NiFi stays on 0.9.10, or bring validation and cui-http back to 21; to decide BEFORE 0.9.11 is cut. (2) an injected JsonWebToken or Principal takes the ID token of a login without a message: accept the documented limit, or stage a small plan for a WARN or a refusal. THEN, on the operator's word: close and archive the epic, write the hand-off note to API Sheriff epic api-sheriff-tokensheriff-dedup (the entries for PLAN-21 to PLAN-25, for API Sheriff, Audit Notary and NiFi), and the operator cuts 0.9.11 AFTER the archive (operator, 2026-12-26; latest tag 0.9.10); the release number goes into the note afterwards. OPERATOR'S RULE (2026-12-26): plans of the epic quality-report-2026-12 start only after THIS epic is closed; tell that epic through its inbox when it is. DROPPED by the operator on 2026-12-26: Java 27 in the build matrix. OPERATOR (2026-12-26): hand-off commands carry no effort. NOT OF THIS EPIC: #1054, #1056 to #1059, #1062, and any worktree this epic did not create; leave them alone. LEDGER: lands on the operator's word. client-framework-aspects-091 to 097 are filed in the plan-marshall lessons-routing inbox.
**Phase**: orchestrating
**Archived**: 25 rows in queue/archive/, 25 files in plans/archive/ and 11 charters in workstreams/archive/
**Queue** (staged, in order):
- (empty)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| — | (empty) | — | — | — | — |
