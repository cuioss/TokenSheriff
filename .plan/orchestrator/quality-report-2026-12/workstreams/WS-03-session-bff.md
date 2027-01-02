# WS-03: Session module, BFF extension and client extension for Quarkus

epic: quality-report-2026-12

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-03-session-bff.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Owns `token-sheriff-session`, the BFF extension for Quarkus and the client extension for Quarkus, with their tests and the documents under `doc/bff` and `doc/session`. Its findings are SE-*, BF-*, TS-* and the security and document findings of these modules, and the BFF side of SC-4, SA-3 and CF-2. It closes when every such finding has landed or is shown closed.

## Scope

- In scope: `token-sheriff-session/`, `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` and its deployment module, `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/` and its deployment module, `doc/bff/`, `doc/session/`.
- Out of scope: `token-sheriff-client/` except the class of BF-27 (WS-02). The validation extension for Quarkus (WS-04). SC-2, on which the operator decides.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-10-session-bff-client-extension | staged | Session module, BFF extension and client extension for Quarkus |
| PLAN-16-bff-standalone-application-seams | running | Seams a standalone BFF application lacks, and the documentation by usage; from the operator, not from a finding |

## Sequencing and Surface Notes

- Two plans, never side by side. They are the only plans of the epic whose surface holds main code of the BFF extension, its deployment module or `doc/bff/`; each is emitted on the operator's word only (`epic.md` § Watches).
- PLAN-10 follows PLAN-01 and PLAN-02, because three of its deliverables finish in the BFF extension what those plans start.
- PLAN-10 follows PLAN-01, PLAN-02.
