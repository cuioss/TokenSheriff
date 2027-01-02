# WS-01: Validation library: `token-sheriff-validation`

epic: quality-report-2026-12

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-01-validation.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Owns `token-sheriff-validation`: what it decides about a token (pipelines, claim and header checks, DPoP proofs, JWE decryption, key and algorithm acceptance) and how it gets what it needs (issuer configuration, JWKS and well-known loading, transport, egress, log records), with the tests and the documents of both. Its findings are VC-*, VS-*, TA-*, TB-* and the security and document findings of this module. It closes when every such finding of `findings-disposition.md` has landed or is shown closed.

## Scope

- In scope: `token-sheriff-validation/`, `doc/validation/`, `doc/commons/`, the rows of `doc/LogMessages.adoc` that belong to this module.
- Out of scope: The `typ` check of `TokenHeaderValidator` and `expected-token-type` (epic `client-framework-aspects`, SA-1). The extensions for Quarkus (WS-03, WS-04).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-04-validation-key-loading-and-configuration | shipped | Validation: key loading, issuer configuration, transport and log texts |
| PLAN-06-validation-keys-dpop-jwe | shipped | Validation: key acceptance, DPoP proofs and JWE decryption |
| PLAN-08-validation-refusals-tests-documents | staged | Validation: refusal rules, test accuracy and the security documents |

## Sequencing and Surface Notes

- The three plans share one module. PLAN-04 and PLAN-06 are the code plans and change different packages; PLAN-08 follows both.
- A plan of this workstream is compared with the plans of `client-framework-aspects` that are in flight in the same module at every `next`.
- `doc/LogMessages.adoc` is appended to by plans of several workstreams; such entries are declared `[append]`.
- PLAN-08 follows PLAN-04, PLAN-06.
