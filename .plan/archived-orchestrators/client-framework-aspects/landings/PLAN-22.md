# Landing Analysis: PLAN-22 — Refuse a token whose `typ` names another kind (SA-1, first part)

epic: client-framework-aspects
workstream: WS-09
pr: #1069 (`8e004760`)

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox message
> `rb-22-token-kind-refusal-001.md` (sender `rb-22-token-kind-refusal`, runbook lane, `/land-spec effort=high`, model
> `claude-fable-5-2`, plan-marshall 0.1.2319 against a lane of 0.1.2329). The message is a lead; every point below names
> what it was checked against.

## Deliverable Fidelity vs Spec

Checked against git (`git show 8e004760`, 24 files, 1451 lines added, 89 removed), the CI abstraction (#1069 `merged`,
merge commit on `origin/main`, checks `success` when read on 2026-12-26) and a read of the production change.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 Refuse a foreign `typ`, without a setting | shipped-as-specified, wider in spelling | `TokenHeaderValidator.validateTokenType` takes the kind from the sealed request; `ExpectedKind` holds the lists of the spec. Also refused: a value with a media type parameter or blanks (`mediaType`). Event and record 143 reused; `validateWithoutTokenType` untouched |
| 2 `expected-token-type` for access tokens only, long form | shipped-as-specified | the comparison runs for `AccessTokenRequest` only; both sides through `shortForm`; the configured value is reduced once in the constructor |
| 3 Tests for every pair of kinds | shipped-as-specified, more classes | `TokenKindMatrixTest` with the cells of the limit marked (`ACCEPTED_KNOWN_LIMIT`, `:296`), plus `TokenKindSpellingTest`, `TokenKindHeaderLayerTest`, `TokenHeaderValidatorTokenKindTest`, `TokenKindFixture`. The tests were located and sampled, not read in full; not run by the orchestrator |
| 4 Documents | shipped-as-specified; (f) answered "leave alone" | `doc/validation/requirements.adoc` VALIDATION-8.6 rewritten, id kept; threat model row S5 and a new open recommendation; `security-settings.adoc`, `IssuerConfig`, `quarkus-config-doc.adoc`, `JwtPropertyKeys`, the DEBUG line; `doc/LogMessages.adoc` |

**Surface.** 21 of 24 files lie inside the declared surface. Three do not, each one clause that stated the old rule:
`doc/bff/integrator-guide.adoc`, `doc/adr/0029-…` and `doc/developer/test-impl-mapping.adoc`. The HYPOTHESIS entry
`doc/quality-report/` was not touched: #1068 (`185da3d8`) removed that directory from `main` during the run. No other plan
of this epic was in flight.

## Three-Layer Analysis

Read inline by the orchestrator, **by reading, no build, no test run, no write**. No leaf was dispatched: one production
class carries the change.

- **Read at `8e004760`:** the full diff of `TokenHeaderValidator`, `TokenValidationRequest`, `IdTokenValidationPipeline`,
  `TokenClaimValidator`; the diff of `requirements.adoc`, `threat-model.adoc`, `integrator-guide.adoc`, ADR-0029;
  `RefreshTokenValidationPipeline` (searched for the header validator), `JwtHeader` (the `jwk` field).
- **Not read:** the five test classes beyond two searches, `IssuerConfig`, `JwtPropertyKeys`, `security-settings.adoc`,
  `security-reference.adoc`, `architecture.adoc`, `test-impl-mapping.adoc`.
- **Verdict:** layer 1 no finding; layer 2 one info; layer 3 no blocker and no major, two minors, one info.

### Layer 1 — Specified

No finding. The spec's limit (no refusal by claims, no audience setting) is kept and is written into the requirement, the
threat model and the test. The spec did not say what a refresh token is held to; the lane decided (see L2-1).

### Layer 2 — Implemented

- **L2-1 (info): the refusal for refresh tokens is not reachable today.** The message lists "a refresh token that is a JWT
  and goes through the header check" under newly refused. `RefreshTokenValidationPipeline` does not use
  `TokenHeaderValidator` (searched at `8e004760`), and the code comment at the `switch` says so. The branch is a guard for
  a later caller, not a change a consumer can notice. The hand-off note leaves it out.

### Layer 3 — Correct

- **L3-1 (minor, known limit): SA-1 is open in its main case.** An ID token typed `JWT` or without `typ` still passes as an
  access token, and the reverse. Keycloak types all three kinds `JWT`, so for a Keycloak deployment this plan changes
  nothing about the scenario of SA-1. The integrator guide now says this in plain words. Carried in Open Defects.
- **L3-2 (minor): `expected-token-type` naming a foreign type is not refused at start.** `logout+jwt` or `dpop+jwt` as the
  configured value refuses every access token at runtime; a value with a parameter matches nothing. Fails closed;
  documented by the lane, not checked by the orchestrator in the documents.
- **L3-3 (info, the lane's own finding): a DPoP proof as a client makes it never reaches the `typ` check.** `JwtHeader`
  holds `jwk` as a `String` (`JwtHeader.java:80`), so a header with a `jwk` object fails at decoding. Refused either way;
  the event differs (`FAILED_TO_DECODE_JWT`). Written into VALIDATION-8.6.
- **Setting no longer narrows `createIdToken`.** With `expected-token-type` set, `createIdToken` accepts every token of the
  issuer that is not typed `at+jwt`, `logout+jwt` or `dpop+jwt`. This is deliverable 2 as written and is what an unset
  setting did before. CodeRabbit asked for an explicit acceptance; the lane took the spec as that acceptance. The operator
  approved the scope when the plan was staged; it is named here so the acceptance is on record.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| No new setting, API, event or log record | holds | `shortForm` and `mediaType` are package-private statics; record 143 reused |
| Untrusted header text is sanitized before it is logged or put into a message | holds, improved | the exception message now uses the sanitized `typ` (one place of VC-2) |
| Security review before the merge (spec) | lane's claim | two runs named with their commits; reports not in the message |
| Merge through the queue, checks green, comments resolved | holds | `pr view` merged; `review-gate` 0 unresolved threads on 2026-12-26 |

## Minors kept here (no deliverable)

| Id | What | Where it goes |
|----|------|---------------|
| m1 | `LogoutTokenValidator` and `DpopProofValidator` compare `typ` literally (no parameter, no blanks) | second part of SA-1, if staged |
| m2 | `secevent+jwt` and `token-introspection+jwt` are not on the lists (declined by the lane: the spec fixes the list) | second part of SA-1, if staged |
| m3 | VC-2: raw `alg` and `typ` in the other exception messages of `TokenHeaderValidator` | epic `quality-report-2026-12` owns VC-2 |
| m4 | No validation of `expected-token-type` at start (L3-2) | second part of SA-1, if staged |

## Metrics and Anomalies

- `total_tokens`: unknown (the lane cannot read it; `landing-check` reports the key as missing). Effort `high` was emitted;
  the lane records `not-named`.
- Sonar: the lane claims 0 open new-code findings at `4d772b4e`. Read on 2026-12-26: `undecidable`
  (`head_revision_unavailable`, the head branch is deleted); analysed revision `4d772b4e`. The lane's claim stands unverified.
- Review bodies: the lane counts 6 findings, all answered; `review-gate` counts 0. The difference is disclosed by the lane.
  Sourcery did not review (allowance used up), so one of the two review bots is missing for this change.
- The workflow runs of `8e004760` on `main`: reported green by the lane; not read (the CI abstraction reads pull requests).
- Two builds of the lane were killed for memory (native-image limits not set; two heavy builds at once). No test failed.
  The limits are not in `AGENTS.md` or the runbook's integration-test command.
- The build wrapper printed `exit 0` beside `status: killed`. Lesson candidate for plan-marshall.

## Routing and Merge Behavior

One pull request, merged through the merge queue. Worktree and branch removed by the lane (the worktree list shows none
for the plan). The pull request was opened before the local integration-test run; the checks were green at every head by
the lane's account.

## Reconciliation Actions

- Row PLAN-22: `shipped`, `pr=1069`, `landing=landings/PLAN-22.md`, `plan_marshall_plan_id=22-token-kind-refusal`; row,
  spec and charter WS-09 archived.
- Claims 7 to 9 of the spec stamped `corroborated` at `8e004760`.
- `epic.md`: Open Defects (SA-1 narrowed to its second part), Consumer hand-off notes (what PLAN-22 changed), Decisions,
  Queue annotations.
- Inbox: `rb-22-token-kind-refusal-001.md` and `quality-report-2026-12-001.md` archived; the second was a notice about the
  moved report and is settled by the landing (4 (f) answered as it advised).

## Follow-Ups

- Operator: the second part of SA-1 — stage it here, hand it to the epic `quality-report-2026-12`, or accept it for 0.9.11.
- Operator or a small plan: name the native-build memory limits in `AGENTS.md` or the land-spec skill.
- Hand-off note to API Sheriff, Audit Notary and the NiFi extensions: text in `epic.md`, sent when the epic closes.
