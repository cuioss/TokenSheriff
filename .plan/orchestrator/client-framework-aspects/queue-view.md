<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug client-framework-aspects`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug client-framework-aspects`, and `git add` the result. -->

# Queue view: Client framework aspects: session and BFF layers above the engine

## START HERE

**Resume anchor**: RESTART HERE (2026-12-25). DUE SATURDAY 2026-12-26: test Java 27 and put it back into the build matrix (epic.md, Watches, first entry; out since #1046, Adoptium offline); do it before the epic is archived. RUNNING: PLAN-21, the last plan (operator, /land-spec effort=high); ten deliverables, every open finding this repository owns, security audit first. Do not edit its spec. State on 2026-12-25: it ships as THREE pull requests; part 1 #1045 (9bcc10a4) and part 2 #1053 (b3d51a25) are merged, part 3 #1055 (fix/21-open-findings-3) is open with its checks running, so analyze all three together once #1055 is merged and the landing message is in the inbox. NOT OF THIS EPIC: #1054 (fix/qk-1-bearer-token-result-scope) and its worktree, leave both alone. Nothing else is staged or running; PLAN-01 to PLAN-20 have shipped, PLAN-10 as #1042. WHEN PLAN-21 LANDS (sender rb-21-open-findings): run analyze; the audit report and the declined items are the points to check. No operator decision is open; the squash default of TokenSheriff is PR title with an empty body since 2026-12-24. DONE 2026-12-24: the ADR-0033 citations are merged (Audit Notary #237, API Sheriff #734). RELEASE: 0.9.11 is not tagged (latest 0.9.10, checked 2026-12-24); the operator cuts it AFTER this epic is archived, so close and archive once PLAN-21 is analyzed, and write the hand-off note before the archive as far as possible, the release number after it, to API Sheriff epic api-sheriff-tokensheriff-dedup. ADR-0034 merged as #1044 (ea244474). LEDGER: the commits since #1043 are local only on chore/orchestrator-ledger, not pushed; they reach main with the next land, when the operator asks. client-framework-aspects-091 to 097 are filed in the plan-marshall lessons-routing inbox.
**Phase**: orchestrating
**Archived**: 20 rows in queue/archive/, 20 files in plans/archive/ and 7 charters in workstreams/archive/
**Running**:
- PLAN-21 (WS-08)
**Queue** (staged, in order):
- (empty)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-21 | WS-08 | running | .claude/skills/land-spec/SKILL.md; AGENTS.md; doc/; pom.xml; token-sheriff-client/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/; token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/; token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/; token-sheriff-session/; token-sheriff-validation/ | runbook |
