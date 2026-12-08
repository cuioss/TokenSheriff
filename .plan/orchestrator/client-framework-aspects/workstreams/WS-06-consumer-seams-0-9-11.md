# WS-06: Consumer seams for release 0.9.11

epic: client-framework-aspects

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-06-consumer-seams-0-9-11.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Transferred 2026-12-07 from the `consumer-seams-0-9-11` epic (its WS-01 and WS-02, closed into this one).
Make `HttpJwksLoader`'s unknown-kid refresh resistant to invented key ids, make a degraded key set
observable apart from a never-loaded one, and publish the small library APIs whose absence forced API
Sheriff to keep its own copies: a multi-line `WWW-Authenticate` challenge parser, a bytes-based PEM key-pair
loader with typed refusal reasons, a publishable public-JWK builder, and a hardened log sanitiser. Closes
when API Sheriff (its epic `api-sheriff-tokensheriff-dedup`, WS-02) can replace each gateway copy named in
the specs with a library call, with no loss of operator-facing behaviour.

## Scope

- In scope: `token-sheriff-validation` `jwks/http`, `commons/transport` (`LoaderStatus`,
  `HttpJwksLoaderConfig`), `IssuerStatusView`, the Quarkus JWKS health check, the ADR that supersedes
  ADR-0030's install rule; `token-sheriff-client` `flow` (new parser only), `auth/PemKeyPairLoader`,
  `dpop/JwkPublicMembers` and a publishable-JWK builder; `commons/error` (`ErrorTextSanitizer`) and the
  JSON-escaper duplication; their tests, requirements, log messages and docs.
- Out of scope: `StepUpResultVerifier`, `StepUpHandler`, `lifecycle`, `logout` (PLAN-02, PLAN-04, PLAN-07).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-17-jwks-rotation-publish-rule-and-readiness | shipped (#978, ADR-0032, archived) | basis publish rule + stale-vs-unloaded state; security item |
| PLAN-18-challenge-parser-and-key-material-seams | staged | client module; PLAN-14 shipped (#975), admitted |
| PLAN-19-sanitiser-hardening-and-json-escaping | staged | sanitiser + JSON escaping; PLAN-14 shipped (#975), admitted |

## Sequencing and Surface Notes

- PLAN-17 is disjoint from PLAN-18 and PLAN-19 except appends to `doc/developer/test-impl-mapping.adoc`
  and `doc/LogMessages.adoc`.
- PLAN-18 and PLAN-19 wait for PLAN-14, which edits the same client source files.
