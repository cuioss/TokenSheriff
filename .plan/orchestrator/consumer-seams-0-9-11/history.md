# History: consumer-seams-0-9-11 — closed 2026-12-07 by transfer into `client-framework-aspects`

## Vision as pursued

Token Sheriff 0.9.11: library seams that retire API Sheriff's remaining copies (JWKS rotation publish rule
and readiness state, a multi-line challenge parser and key-material seams, a hardened log sanitiser and
JSON escaping). See `epic.md` § Vision, frozen as it stands.

## Terminal state (rendered by `resume-summary` before the close)

**Phase**: orchestrating
**Plan profile**: default
**Inbox (derived)**: 0 queued, 0 archived
**Archived**: 3 rows in queue/archive/, 3 files in plans/archive/ and 2 charters in workstreams/archive/
**Queue** (staged, in order):
- (empty)

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| — | (empty) | — | — | — | — |

## Queue outcome per plan

Read from `queue/archive/` (the live queue is empty):

| Plan | Status | Continued as |
|------|--------|--------------|
| PLAN-01 jwks-rotation-publish-rule-and-readiness | transferred | `client-framework-aspects` PLAN-17 |
| PLAN-02 challenge-parser-and-key-material-seams | transferred | `client-framework-aspects` PLAN-18 |
| PLAN-03 sanitiser-hardening-and-json-escaping | transferred | `client-framework-aspects` PLAN-19 |

Shipped 0, closed unshipped 3 (all `transferred`), parked 0.

## Decision record

The decisions of 2026-12-06 are in `epic.md` § Decisions and `logs/decision.log`. The close decision:
2026-12-07, operator: merge this epic into `client-framework-aspects`, so one orchestrator carries release
0.9.11. None of the three plans had launched. The reasons are recorded in `client-framework-aspects/epic.md`
§ Decisions (2026-12-07).

## Carried forward

- Open Defect: `inbox write --target-plan PLAN-NN` refuses a ledger plan id (`invalid_target_plan`) — carried
  to `client-framework-aspects` § Open Defects.
- Open Defect: `corpus spec-skills` fails (`extension_base`); the `Skills:` lines were filled by hand — carried
  to `client-framework-aspects` § Open Defects (the tool defect is routed as `client-framework-aspects-018`).
- Watch: `client-framework-aspects` PLAN-02/PLAN-11 shared-document appends — now one queue, covered by the
  specs' `Overlaps with:` lines.
- The 0.9.11 hand-off note to API Sheriff (`api-sheriff-tokensheriff-dedup`, WS-02) — carried to
  `client-framework-aspects` § Queue annotations "Release 0.9.11".

## Closing rationale

The work was not finished or abandoned: it continues unchanged in substance in `client-framework-aspects`
WS-06. This tree stays as the audit record of the decomposition of 2026-12-06.
