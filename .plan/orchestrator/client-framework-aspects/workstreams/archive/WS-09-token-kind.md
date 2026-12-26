# WS-09: Kinds of tokens in the validation module (SA-1)

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

The BFF of this epic makes one issuer entry serve logins and bearer endpoints, and the validation module does not tell the kinds
of tokens apart (SA-1 of the quality report). This workstream closes the part of SA-1 that the `typ` header can settle, before the
release 0.9.11. It closes when PLAN-22 has landed; the rest of SA-1 stays an open defect of the epic until the operator decides.

## Scope

- In scope: the `typ` header check of `token-sheriff-validation`, the scope of `expected-token-type` (VC-17), their tests and documents.
- Out of scope: refusals by claims, an audience setting for the bearer path, the configuration sample, and every other finding of
  the quality report.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-22-token-kind-refusal | running | refuse a foreign `typ` by default; `expected-token-type` for access tokens only |

## Sequencing and Surface Notes

- No other plan is staged or running. The integration-test stack is one per machine.
- Changes what a validator accepts: API Sheriff, Audit Notary and the NiFi extensions use this module; the hand-off note follows the landing.
