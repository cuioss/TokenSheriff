# WS-04: Validation extension for Quarkus

epic: quality-report-2026-12

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-04-quarkus-validation-extension.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Owns the validation extension for Quarkus: what it does at build time and per request (`@BearerAuth`, the token producer, configuration, the access log, cookie mode, DPoP, the rejection response) and what surrounds it (Dev UI, tests, metrics, health, guides, extension metadata, the integration-test module and its stack). Its findings are QK-*, TQ-* and the security and document findings of this extension. It closes when every such finding has landed or is shown closed.

## Scope

- In scope: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/` and its deployment module, `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`, `token-sheriff-quarkus-parent/e-2-e-playwright/`, `token-sheriff-quarkus-parent/doc/`.
- Out of scope: `token-sheriff-validation/` except what SA-4 needs (WS-01). The BFF and client extensions (WS-03): PLAN-02 leaves them and `doc/bff/` alone.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-02-quarkus-request-handling | shipped | Validation extension for Quarkus: build enforcement, configuration and request handling (three major defects open, see `epic.md`) |
| PLAN-07-quarkus-dev-ui-tests-guides | staged | Validation extension for Quarkus: Dev UI, tests, metrics, guides and the test stack |
| PLAN-11-quarkus-check-gaps | staged | Closes the gaps of the build and start checks PLAN-02 added |

## Sequencing and Surface Notes

- Three plans. PLAN-11 goes before PLAN-07. PLAN-02 changes runtime code, PLAN-07 mostly tests, guides and scripts. They share files of the extension and of the integration-test module, so they are not emitted together unless the operator says so.
