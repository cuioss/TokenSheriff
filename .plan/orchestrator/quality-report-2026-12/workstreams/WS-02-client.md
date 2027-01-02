# WS-02: Client library: `token-sheriff-client`

epic: quality-report-2026-12

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-02-client.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Owns `token-sheriff-client`: the login (authorization request, callback, discovery, pushed authorization requests, step-up, configuration) and the life of the tokens (token endpoint, refresh, token store, userinfo, client authentication, DPoP proof generation), with their tests and documents. Its findings are CF-*, CL-*, TF-*, TL-* and the security and document findings of this module. It closes when every such finding has landed or is shown closed.

## Scope

- In scope: `token-sheriff-client/`, `doc/client/`, the properties of the client extension for Quarkus that a new client setting needs.
- Out of scope: The session module, the BFF extension and the rest of the client extension (WS-03). BF-27, which changes a client class for a BFF setting, is in PLAN-10.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-01-client-login-flow | shipped | Client login flow: provider binding, refusals, answer limits and step-up (without part F, which is part G of PLAN-05) |
| PLAN-05-client-token-endpoint-and-store | shipped | Client: token endpoint, client keys, ID token checks, token store and userinfo |
| PLAN-09-client-tests-documents-javadoc | shipped | Client: test gaps, refusal tests, texts and Javadoc references |
| PLAN-13-client-answers-revocation-events | staged | Client: answers read by name, revocation after a refused login, counted security events |

## Sequencing and Surface Notes

- The three plans share one module. PLAN-01 and PLAN-05 are the code plans; they share `TokenEndpointClient`, `IdTokenValidationBridge` and `doc/client/requirements.adoc`, so they are not emitted together unless the operator says so. PLAN-09 follows both.
- PLAN-01 leaves the BFF extension alone: where a new client setting needs a BFF property, PLAN-10 adds it.
- PLAN-09 follows PLAN-01, PLAN-05. PLAN-13 shares about 40 files with PLAN-09: never beside it.
