# WS-01: JWKS key-set lifecycle

epic: consumer-seams-0-9-11

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-01-jwks-key-set-lifecycle.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Make `HttpJwksLoader`'s unknown-kid refresh resistant to invented key ids and make a degraded key set
observable apart from a never-loaded one. Closes when API Sheriff can delete its `RetryingJwksLoader`
wrapper and build its readiness view on the library's issuer status alone.

## Scope

- In scope: `token-sheriff-validation` `jwks/http`, `commons/transport` (`LoaderStatus`,
  `HttpJwksLoaderConfig`), `IssuerStatusView`, the Quarkus JWKS health check, their tests, the ADR that
  supersedes ADR-0030's install rule, validation requirements and log messages.
- Out of scope: client-module seams (WS-02), sanitising (WS-02).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-01-jwks-rotation-publish-rule-and-readiness | staged | basis publish rule + stale-vs-unloaded state |

## Sequencing and Surface Notes

- Disjoint from WS-02 except appends to `doc/developer/test-impl-mapping.adoc` and `doc/LogMessages.adoc`.
