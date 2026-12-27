# WS-12: Final follow-up

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Closes the one medium PLAN-25 left (an injected `JsonWebToken` or `Principal`), the last small findings without an owner, and the
documents for Java 25 (withdrawn: #1083 settled it). The epic closes and 0.9.11 is cut when PLAN-26 has landed.

## Scope

- In scope: the start check of the BFF extension, two settings of `IssuerConfig`, three small corrections, the Java level in the
  documents.
- Out of scope: every finding the epic `quality-report-2026-12` owns; the Java level of `token-sheriff-validation` (#1083).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-26-final-follow-up | running | deliverables 1 to 4; 5 replaced after #1083 (operator): CI cannot override the module's Java level; no new property |

## Sequencing and Surface Notes

- PLAN-26 depends on PLAN-25 (landed). No other plan of this epic is live.
- The integration-test stack is one per machine.
