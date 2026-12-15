# WS-02: Engine seams

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Publish the protocol-level building blocks that both BFF consumers re-implemented, in the published-seam
style of CLIENT-18, CLIENT-19, CLIENT-26 and CLIENT-27, inside `token-sheriff-client` (and, where the existing type lives there,
`token-sheriff-validation`). None of them involves a cookie or a session store. The workstream closes
when its engine requirements are implemented, documented, tested and released: CLIENT-34 to CLIENT-36
(shipped), plus the pending-authorization store (PLAN-03) and the disposition table and logout step
(PLAN-04), which take the next free ids from CLIENT-37 at implementation time.

## Scope

- In scope:
  - `token-sheriff-client`: the `flow`, `lifecycle`, `logout` and `internal` packages, plus a new
    pending-authorization package.
  - `token-sheriff-validation`: the `logout` package and `IdTokenContent`.
  - `doc/client/` and `doc/validation/` requirements and specification.
- Out of scope: session records, cookies, HTTP endpoints, Quarkus wiring (WS-03, WS-04). The addendum's
  §8.1 native registration is out: it shipped in 0.9.10 as CLIENT-30.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-02-step-up-binding-and-backchannel-selector | shipped (#986) | CLIENT-34, CLIENT-35 (narrowed to the selector), ID-token groups accessor |
| PLAN-03-pending-authorization-store | staged | new CLIENT id; browser-bound record, amends ADR-0033 |
| PLAN-04-refresh-disposition-and-logout-step | staged | two new CLIENT ids |
| PLAN-11-resource-indicators | shipped (#987) | RFC 8707 `resource` on every authorization/token request (CLIENT-36); ADR-independent |

## Sequencing and Surface Notes

- PLAN-01 (ADR-0033) has shipped, so nothing waits for it any more.
- PLAN-03 and PLAN-04 share `doc/client/requirements.adoc`, `internal/ClientLogMessages.java`,
  `doc/LogMessages.adoc` and other documents. Two or more shared files trigger the operator overlap
  question at `next`. The expected answer is to run them one after another.
