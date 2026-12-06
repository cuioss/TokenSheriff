# WS-02: Consumer seams

epic: consumer-seams-0-9-11

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-02-consumer-seams.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Publish the small library APIs whose absence forced API Sheriff to keep its own copies: a multi-line
`WWW-Authenticate` challenge parser, a bytes-based PEM key-pair loader with typed refusal reasons, a
publishable public-JWK builder, and a hardened log sanitiser. Closes when each gateway copy named in the
plan specs can be replaced by a library call with no loss of operator-facing behaviour.

## Scope

- In scope: `token-sheriff-client` `flow` (new parser only), `auth/PemKeyPairLoader`,
  `dpop/JwkPublicMembers` and a publishable-JWK builder; `token-sheriff-validation` `commons/error`
  (`ErrorTextSanitizer`) and the JSON-escaper duplication; their tests and docs.
- Out of scope: `StepUpResultVerifier`, `StepUpHandler`, `lifecycle`, `logout` — owned by the
  `client-framework-aspects` epic (PLAN-02, PLAN-04, PLAN-07).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-02-challenge-parser-and-key-material-seams | staged | client module |
| PLAN-03-sanitiser-hardening-and-json-escaping | staged | validation `commons` |

## Sequencing and Surface Notes

- PLAN-02 and PLAN-03 are disjoint apart from appends to `doc/developer/test-impl-mapping.adoc`.
- PLAN-02 appends to `doc/client/requirements.adoc`, which `client-framework-aspects` PLAN-02/PLAN-11 also
  append to — append/append, half weight.
