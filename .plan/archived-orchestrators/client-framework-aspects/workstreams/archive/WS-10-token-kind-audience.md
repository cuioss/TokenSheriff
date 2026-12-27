# WS-10: Kinds of tokens told apart by audience and claims (SA-1, second part)

epic: client-framework-aspects

> Charter document for one workstream. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

After PLAN-22 an ID token typed `JWT` still passes as an access token, because one audience list serves both kinds. This
workstream gives each kind its own audience, refuses a value valid for both by default, and makes the BFF extension apply it
without a setting. It follows RFC 8725, RFC 9068, OpenID Connect Core, RFC 9700 and OWASP ASVS 5.0, not a guess from ID-token
claims. It closes when PLAN-23 and PLAN-24 have landed and the open defect SA-1 is retired or its rest is accepted.

## Scope

- In scope: audience per kind and required claims in `token-sheriff-validation` and its Quarkus extension (PLAN-23); the BFF
  default, its refusal at start and the integrator guide (PLAN-24); the documents, with references; the configuration surface
  for the hand-over to API Sheriff, Audit Notary and the NiFi extensions.
- Out of scope: refusals on `nonce`, `at_hash`, `c_hash`; the minors m1, m2 and m4 of `landings/PLAN-22.md`; every other finding
  of the quality report (epic `quality-report-2026-12`).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-23-token-kind-audience | shipped (#1073) | audience per kind, refusal of a shared value by default, required claims, documents |
| PLAN-24-bff-token-kind-default | shipped (#1074) | BFF default and refusal at start, guide; after PLAN-23 and the operator's release of BFF main code |

## Sequencing and Surface Notes

- PLAN-24 depends on PLAN-23.
- Both share files with staged plans of the epic `quality-report-2026-12`; the overlap question goes to the operator at emit.
- PLAN-24 touches main code of the BFF extension: ask the operator before it is emitted.
- The integration-test stack is one per machine.
