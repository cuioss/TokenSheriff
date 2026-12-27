# History of the epic quality-report-2026-12

> Append-only. Text that left `epic.md` because its subject is closed, verbatim, under the heading its pointer names.

## Watches settled at the cleanup of 2026-12-27

Moved from `epic.md` § Watches on 2026-12-27. SA-1 landed with #1069, #1073, #1074 and #1078; the epic
`client-framework-aspects` was closed and archived on 2026-12-27 and the operator confirmed the order of the two epics
in this epic on the same day; the ledger landed with #1076 and #1089, so `source-report/` is on `main`.

- SA-1 belongs to `client-framework-aspects`. Its PLAN-22 (first part, with VC-17) landed as #1069 on 2026-12-26. Its
  PLAN-23 (second part) is emitted there and its PLAN-24 is staged. While one of them is in flight, the disjointness gate
  compares every candidate of this epic with it. The specs here were grounded at `04ecda64`, before #1069: a plan of
  WS-01 checks its claims about `TokenHeaderValidator` and `expected-token-type` at the start — re-check at every `next`.
- Order of the two epics, reported and not yet confirmed here. The orchestrator of `client-framework-aspects` wrote to
  this epic's inbox (`client-framework-aspects-001.md`, 2026-12-26) that the operator said in that session: "we will
  only start quality epic plans if this epic is closed". Until the operator says otherwise in this epic, record no plan
  of this epic as launched or running and emit no further one before `client-framework-aspects` is closed. PLAN-01 and
  PLAN-02 stay emitted and unlaunched. Its PLAN-23 and PLAN-24 change `token-sheriff-validation/`, the validation
  extension, the BFF extension and their documents: ground the specs of this epic again after both have landed —
  re-check at every `next`.
- The report copy in `source-report/` is on `main` only after the next ledger landing; the operator asks for a landing.
  A lane reads the report at the ledger-worktree path its spec names — re-check when the ledger has landed (the specs
  may then name the path on `main`).
