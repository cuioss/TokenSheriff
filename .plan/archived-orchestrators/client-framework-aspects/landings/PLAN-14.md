# Landing Analysis: PLAN-14 — Renumber the CLIENT requirements to be monotonic

epic: client-framework-aspects
workstream: WS-05
pr: #975 (https://github.com/cuioss/TokenSheriff/pull/975), merged through the merge queue as `0e629481` (parent `820ad6e9`)

> Landing record for one shipped plan. Written by `analyze` (inbox scan, message
> `renumber-client-requirements-006.md`) after the claims were checked against git, the PR and the merged code.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Renumbering map, published as "Former identifiers" | shipped-as-specified | `doc/client/requirements.adoc:842-867`. The 16 rows equal the document order at `9c242518`. CLIENT-1..14 are unchanged. |
| 2. Map applied everywhere | shipped-as-specified | 65 files, +280/-264. 195 of 215 hunks are exact images of the map, and the 20 exceptions are explained below. Per-file counts at HEAD show no stale citation. `doc/LogMessages.adoc` cites no CLIENT id, so the spec named it without need. |
| 3. Guard completion (CLIENT enforced) | shipped-as-specified | `RequirementIdIntegrityTest.java:89-93` enum COMMONS/VALIDATION/CLIENT. The pending mechanism was removed completely. A synthetic test (268-286) pins the former order, and the first violation it reports is CLIENT-23. |

Done-when: monotonic and resolving (conforms); guard enforces all three prefixes (conforms); ≤100 files (65, conforms);
`./mvnw verify` green and Sonar zero (not shown by reading). The lane reports `sonar_open_new_issues=0`, confirmed at head
`daa67676`, and CI was green at merge.

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`, the `orchestrator.analyze` surface), reason: this is the only
  landing in this drain, and verifying the map needed a hunk-by-hunk read of a 65-file diff.
- **Verdict:** layer 1 clean; layer 2 findings (1 minor); layer 3 clean (2 minor guard-reach gaps, no defect).

The orchestrator re-read these points: `RequirementIdIntegrityTest.java:46-49, 65, 89-93` (the Javadoc says "documentation
and sources" and `SCANNED_EXTENSIONS = {.adoc,.md,.java}`), `doc/client/requirements.adoc:258` (`xref:#CLIENT-22[]`),
`client-test-layers.svg:65,68,71,74` and `test-strategy.adoc` (matrix order 20..25,28,29,15,16,17,30,18,26,19,27).
The other `checked` points come from the leaf's hunk audit and are not re-read individually. They are recorded as
the leaf's evidence.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | The published map equals the document order at `9c242518` | checked | confirms | `requirements.adoc:842` |
| L1-2 | "Only ids change" had to give way for the overview sentence and the new section, which the deliverables require | checked | confirms | `requirements.adoc:24-31` |

**Layer 1 verdict:** clean. No verdict was persisted: the spec's claims already carry `corroborated`, and an equal-strength reading does not overwrite them.

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `requirements.adoc:842-867` | `RequirementIdIntegrityTest` order and resolution checks | none | checked |
| 2 | 65 files. Hand-corrected ranges: `FullFlowE2EIT.java:53` (old 1..22 expanded to its exact image) and `README.adoc:79` | the guard's no-dangling-reference check | none | checked |
| 3 | `RequirementIdIntegrityTest.java:89-99, 186-212` | the synthetic former-order test (268-286) | none | checked |

The lead about the `requirements.adoc:258` logout xref is confirmed fixed (CLIENT-22). The minor finding is the
`test-strategy.adoc:472-608` traceability matrix: its rows were renumbered in place but not reordered, so they are not
in id order. Every row still resolves.

**Layer 2 verdict:** findings — 1 minor.

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| none | — | — | — | — |

Two gaps in what the guard checks. Neither is a defect today, and the current values are correct:
- `SCANNED_EXTENSIONS` (`RequirementIdIntegrityTest.java:65`) excludes `.svg`, while the Javadoc (47-48) claims coverage of all documentation. A future id drift in `client-test-layers.svg` would pass unnoticed.
- The reference token needs the prefix on every number, so a shorthand like `CLIENT-26, -27` is invisible to the guard. No tracked source outside `.plan/` contains one.

**Layer 3 not shown by reading:** `./mvnw verify` and the Sonar read, which only a run could show.

**Layer 3 verdict:** clean.

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec standing constraint | Only ids change | conforms | Production Java changes are Javadoc and comments only. The non-mechanical hunks are the ones the deliverables require. |
| spec Done-when | ≤100 files | conforms | 65 files |
| guard Javadoc | Never contains a literal id | conforms | The former-order sample is built from bare numbers. |
| spec Done-when | `./mvnw verify` and Sonar | not_shown_by_reading | CI green at merge; lane Sonar read 0 at `daa67676` |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| M-1 traceability matrix rows not in id order | minor | `doc/client/specification/test-strategy.adoc:472-608` |
| M-2 the "retrieval & flow" and "step-up & logout" SVG range labels never covered old 23/24/25/27/29 (now 15..19). This predates the PR. | info | `doc/resources/diagrams/client-test-layers.svg:68,71` |

The guard-reach gaps (`.svg` excluded, shorthand invisible) are recorded as an Open Defect in `epic.md`, not here,
because the next requirement-id change would hit them.

## Metrics and Anomalies

- Tokens: 19,738,353 (`claude-sonnet-5-5`, effort low).
- Duration: 16,754 s wall time (about 4 h 39 min).
- Anomalies:
  - A CodeRabbit-found stale SVG id forced a fix after the gate. The push was then refused with `head_not_validated_by_gate`, and the full pre-push gate ran again (about 30 min).
  - Functional review loop-back 1/5 on the logout xref.
  - Two `manage-change-ledger --plan-id` argparse rejections in the functional-review dispatch.
  - One `review_completeness` `malformed_bot_flag` in branch-cleanup.
  - The e2e-tests CI job hung after 30/30 Playwright tests passed (30-min cancel); the re-run passed. This is a CI-harness teardown issue.

## Routing and Merge Behavior

- Review:
  - CodeRabbit and Sourcery took part; 13 threads, all resolved.
  - Re-read with `runbook_lane review-gate --pr-number 975` on 2026-12-07 after the merge: `unresolved_review_threads=0`, `review_body_findings_total=0`, `review_body_findings_handled=0`, `merge_allowed=true`.
  - The landing carried `unknown` for all three, because no review-gate step was in the manifest. The re-read settles them, and there is no difference to classify.
- CI/merge: green, merged through the merge queue. No rebase conflict. PLAN-17, which ran concurrently with 4 declared shared files, reported no collision.
- Sonar: `sonar_open_new_issues=0` (lane read at `daa67676`, `count_status=confirmed`), with no dismissals.

## Reconciliation Actions

- [x] row `status` → `shipped`
- [x] row `pr` stamped (975)
- [x] row `landing` stamped (`landings/PLAN-14.md`)
- [x] row `plan_marshall_plan_id` stamped (`renumber-client-requirements`)
- [x] The staged specs and charters were re-grounded through the map (19→24, 26→30, 27→18, 28→26, 29→19, 30→27) in PLAN-01, -02, -05, -08 and -11, in WS-02 and in `epic.md`. Verdict evidence lines and the Audit Notary external-citation note keep the old ids on purpose.
- [x] Open Defects in `epic.md`:
  - the landing came in incomplete, with three review keys `unknown`; this is settled by the re-read above;
  - the guard-reach gaps.
- [x] Candidate lessons -001..-005:
  - 001 promoted, 002 folded into it;
  - 003 promoted;
  - 004 and 005 routed to plan-marshall lessons-routing as `client-framework-aspects-021` and `-020`.
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Routing follows profile `default` § Handling leftovers: no follow-up becomes a spec without the operator's word.

- The guard-reach gaps (`.svg`, range labels, shorthand) are recorded as an Open Defect. The proposed home is a small validation-test plan when the operator decides.
- M-1 and M-2 are kept here.
- Audit Notary's `doc/tokensheriff.md` now has to translate through the Former identifiers table (old 26, 27, 29 → 30, 18, 19). The Consumer hand-off note in `epic.md` has been updated.
