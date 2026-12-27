# WS-11: The last leftovers of the epic

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

SA-1 is fixed by PLAN-22 to PLAN-24. This workstream closes its rest and the one older minor that no other epic owns, so that the
epic can close and 0.9.11 can be cut. It closes when PLAN-25 has landed.

## Scope

- In scope: bearer endpoints beside a login without a check that separates the kinds; settings of `IssuerConfig` that can never
  work; logout tokens without `typ`; the Dev UI; EC keys named `ECDSA`.
- Out of scope: every finding the epic `quality-report-2026-12` owns.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-25-token-kind-leftovers | shipped (#1078, `a6d4fa90`) | five deliverables, no new property |

## Sequencing and Surface Notes

- PLAN-25 depended on PLAN-24. No plan of this epic is live.
- The integration-test stack is one per machine.
