# WS-08: Open findings of the epic

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Close what the landings of this epic left open in this repository: defects of the shipped code, weak or missing tests, and
documents that disagree with the code. It adds no feature. The workstream closes when PLAN-21 has landed and every finding it
names is fixed, or declined with a reason the operator accepted.

## Scope

- In scope: findings recorded in `landings/` and in `epic.md` § Open Defects and § Watches, as far as this repository owns them.
- Out of scope: findings another repository owns (`epic.md` § Open Defects), limits the operator accepted (ADR-0031), and parked
  features (the native public client).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-21-open-findings | running | audit first, then the open findings by module; PLAN-10 has landed |

## Sequencing and Surface Notes

- Runs after PLAN-10, which changes the BFF module, the integration-test module, `doc/bff/`, `doc/session/` and ADR-0033.
- The integration-test stack is one per machine: do not run it beside another plan that starts the stack.
