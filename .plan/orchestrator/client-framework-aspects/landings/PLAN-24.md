# Landing Analysis: PLAN-24 — The ID token of a login is no bearer token by default (SA-1, second part, BFF)

epic: client-framework-aspects
workstream: WS-10
pr: #1074 (`cadeaa9f`)

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox message
> `rb-24-bff-token-kind-default-001.md` (sender `rb-24-bff-token-kind-default`, runbook lane, `/land-spec`, models
> `claude-fable-5-2` and `claude-opus-5-6`, plan-marshall 0.1.2339). The message is a lead; every point below names what it
> was checked against.

## Deliverable Fidelity vs Spec

Checked against git (`git show cadeaa9f`, 33 files, 1756 lines added, 58 removed), the CI abstraction (#1074 `merged`,
merge commit on `origin/main`, checks `success`) and a read of the whole production change.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 ID-token audience from the client | shipped-as-specified, by another mechanism | `LoginIssuerAudienceDefault`, a SmallRye `ConfigSourceInterceptor`: answers `expected-id-token-audience` of the login's entry with `sheriff.client.client-id`; a value of the integrator wins. It stays silent when the entry names no audience for access tokens |
| 2 The client id is no audience of bearer tokens | shipped-as-specified | `LoginIssuerAudience.entriesAcceptingClientId`, called from `BffConfigMapper.map`: `IllegalStateException` naming the key and the ways out; accepted with `shared-token-audience-allowed=true`, then WARN `TokenSheriffBff-112` at start |
| 3 Integration test | lane's claim, located | `BffTokenKindSpecIT`; the realm got an audience mapper and `integration.expected-audience` is the API. Not read in full, not run by the orchestrator |
| 4 Documents | shipped-as-specified | `doc/bff/integrator-guide.adoc` read: the two bullets are replaced, no text tells an integrator to list the client id. BFF-12, threat model, configuration reference and the ADR-0035 clause are in the file list, not read |

**Surface.** 27 of 33 files lie inside the declared surface. Six do not: `doc/LogMessages.adoc`, `doc/README.adoc`,
`doc/developer/test-impl-mapping.adoc`, and in the validation extension `JwtPropertyKeys.java` (Javadoc),
`quarkus-config-doc.adoc` and one new test class. `IssuerConfigResolver.java` was in the surface for another reason; it
gained one public static method, `enabledIssuerNames`. No other plan was in flight.

## Three-Layer Analysis

Read inline by the orchestrator, **by reading, no build, no test run, no write**. No leaf was dispatched.

- **Read at `cadeaa9f`:** `LoginIssuerAudience`, `LoginIssuerAudienceDefault`, the diffs of `BffConfigMapper`,
  `TokenSheriffBffProducer`, `BffLogMessages`, `IssuerConfigResolver`, `JwtPropertyKeys`; the guide's section on the issuer
  entry; `TokenValidator` (the maps keyed by issuer); the review bodies and the lane's answer on #1074.
- **Not read:** the tests, `requirements.adoc`, `threat-model.adoc`, the realm file.
- **Verdict:** layer 1 no finding; layer 2 one info; layer 3 no blocker, no major, one medium, one minor.

### Layer 1 — Specified

No finding.

### Layer 2 — Implemented

- **L2-1 (info): the default is set in the configuration, not in the producer.** `TokenValidatorProducer` offers no seam, so
  the lane answers the configuration key. The effect is the one the spec asked for; a reader of the effective configuration sees
  the source name "Token-Sheriff BFF: the client id as the ID-token audience of the login's issuer".

### Layer 3 — Correct

- **L3-1 (medium, the lane's residue): one configuration still takes the ID token of a login as a bearer token without a
  message.** `audience-validation-disabled=true` without a list, in an application that also has bearer endpoints. The spec
  exempts applications that only log users in, and the extension cannot tell the two apart at that place. Guide, refusal text
  and threat model name it.
- **L3-2 (minor, by design): a caller of `createIdToken` for other clients of the same issuer is refused** when the entry sets
  `expected-access-token-audience` and an `expected-audience` without the client id. CodeRabbit raised it; the lane documented it.
  The way out is an explicit `expected-id-token-audience`.
- **Checked and closed:** the entry is matched by `issuer-identifier`. That key is required for every enabled issuer
  (`IssuerConfig.java:1508-1517`), so no enabled entry of the login escapes the check by leaving it out.
- **Pre-existing:** two enabled entries with one issuer identifier are accepted and the last one wins
  (`TokenValidator.java:304-335`). Owned by the epic `quality-report-2026-12`, its PLAN-04, deliverable 12.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| Secure by default, relaxation explicit and logged | holds, limit in L3-1 | refusal at start, WARN 112 |
| A new public method outside the BFF extension is named | holds | `enabledIssuerNames`, in the message |
| Security review before the merge | lane's claim | 0 critical, 0 high, 1 medium (L3-1); the report is not in the message |
| Merge through the queue, checks green, comments resolved | holds | see Metrics for the two findings in a review body |

## Metrics and Anomalies

- `total_tokens`: unknown (`landing-check` reports the key as missing).
- Review: `review-gate` read after the merge reports 0 unresolved threads and 2 body findings `undisposed`, because the lane's
  dispositions were arguments of its own call. Both have an answer on the pull request, read by the orchestrator: one documented,
  one corrected in `3b703479`. No reviewer saw `3b703479` (two documents). Sourcery did not review (allowance used up).
- Sonar: the lane claims 0 open findings and 97.7 % coverage of new code. Read on 2026-12-26: `undecidable`
  (`head_revision_unavailable`); the analysed revision `3b703479` is the head the lane names.
- The workflow runs of `cadeaa9f` on `main`: reported green by the lane; not read.
- One native build was killed for memory beside a Maven run of another session (12.5 minutes and a second full run).

## Routing and Merge Behavior

One pull request, merged through the merge queue; `main` did not move during the run. The executor of the main checkout was
regenerated from 0.1.2319 to 0.1.2339 on the operator's agreement.

## Reconciliation Actions

- Row PLAN-24: `shipped`, `pr=1074`, `landing=landings/PLAN-24.md`, `plan_marshall_plan_id=24-bff-token-kind-default`; row, spec
  and charter WS-10 archived.
- Claims of the spec: the second hypothesis `corroborated` (at configuration level), the third `contradicted` (no comparison of
  the login's issuer with an entry existed; the lane added the rule).
- `epic.md`: SA-1 retired, its rest carried as one entry; hand-over entry for PLAN-24 rewritten; Decisions; Queue annotations.
- Inbox: `rb-24-bff-token-kind-default-001.md` archived.

## Follow-Ups

- Operator: L3-1 and the small rest of SA-1 (`epic.md`, Open Defects).
- Already owned by the epic `quality-report-2026-12`: duplicate issuer identifiers (PLAN-04, 12), `expected-client-id` of
  separators only (PLAN-02), dotted anchors (PLAN-03, 23), the published integration-test module (PLAN-03, 29).
