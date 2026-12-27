# Landing Analysis: PLAN-23 — An audience per kind of token and claims required of an access token (SA-1, second part)

epic: client-framework-aspects
workstream: WS-10
pr: #1073 (`dec3cdcd`)

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox message
> `rb-23-token-kind-audience-001.md` (sender `rb-23-token-kind-audience`, runbook lane, `/land-spec effort=high`, model
> `claude-fable-5-2`, plan-marshall 0.1.2319 against a lane of 0.1.2329 at the start and 0.1.2339 at the end). The message
> is a lead; every point below names what it was checked against.

## Deliverable Fidelity vs Spec

Checked against git (`git show dec3cdcd`, 38 files, 3241 lines added, 86 removed), the CI abstraction (#1073 `merged`,
merge commit on `origin/main`, checks `success` when read on 2026-12-26) and a read of the production change.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 Audience per kind, fallback to `expectedAudience` | shipped-as-specified | `IssuerConfig.getEffectiveAudience(TokenType)` (`IssuerConfig.java:496`): own list, else `expectedAudience`; `TokenClaimValidator.java:101-102` reads it per kind; `JwtPropertyKeys` and `IssuerConfigResolver` carry the properties |
| 2 Shared value refused at build unless the switch | shipped-as-specified, with one rule the spec left open | `validateAudienceConfiguration` (`IssuerConfig.java:1382`): refusal only once a list per kind is set; `expectedAudience` alone is never refused (L3-1). Switch default `false` (`:575`); WARN `TokenSheriff-174` |
| 3 Optional claims required of an access token | shipped-as-specified | `AccessTokenRequiredClaimsValidator`: empty list or another kind returns; own event `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`, WARN `TokenSheriff-175` |
| 4 Tests, limit cells flipped, one Keycloak IT | lane's claim, located | `TokenKindAudienceMatrixTest`, `TokenKindAudienceRulesTest`, `SharedTokenAudienceStartupTest`, `TokenKindAudienceSpecIT` named by the lane; not read and not run by the orchestrator. Checks of #1073 green |
| 5 Documents with reference links, ADR | shipped but for one sentence | VALIDATION-8.8 and 8.9, `doc/LogMessages.adoc` 174 to 176, ADR-0035 with links to RFC 8725 3.11 and 3.12, RFC 9068 2.2, 4 and 5, RFC 9700 2.3, RFC 8707 2, OIDC Core 2, 3.1.3.6, 3.1.3.7, 3.3.2.11 (read on `main`). **Not met:** `doc/bff/integrator-guide.adoc:163` still says `expected-audience` applies to every token; the spec put `doc/bff/` out of reach (L1-1) |

The lane counts 4 of 5 deliverables done for the one sentence of deliverable 5. That count is right and the cause is the spec.

**Surface.** 35 of 38 files lie inside the declared surface. Three do not: `README.md` (the sample audience is now the
API, not the client id), `doc/README.adoc` (the ADR index line) and
`token-sheriff-quarkus-parent/doc/integration/metrics-integration.adoc` (the event lists, the new event and four older
ones that were missing). No file of the BFF extension and none under `doc/bff/` was touched. No other plan was in flight.

## Three-Layer Analysis

Read inline by the orchestrator, **by reading, no build, no test run, no write**. No leaf was dispatched.

- **Read at `dec3cdcd`:** `IssuerConfig` (`getEffectiveAudience`, `validateAudienceConfiguration` and its helpers),
  `AccessTokenRequiredClaimsValidator`, the consumers of the audience getters, `doc/LogMessages.adoc` 174 to 176, the
  links of ADR-0035, the diff of the three files outside the surface, `doc/bff/integrator-guide.adoc:155-167`.
- **Not read:** the tests, `AudienceValidator`, `IssuerConfigResolver`, the Dev UI, the documents under `doc/validation/`
  beyond a search for the requirement ids, the body of the ADR. The external links were not opened by the orchestrator.
- **Verdict:** layer 1 one minor (the spec's own); layer 2 two infos; layer 3 no blocker and no major, three minors.

### Layer 1 — Specified

- **L1-1 (minor, defect of the spec): a "Done when" named all documents beside an excluded folder.** Deliverable 5 asked
  that no document states one audience list for every token; the standing constraints forbade `doc/bff/`. The lane kept
  the constraint and reported the sentence. PLAN-24 carries it.

### Layer 2 — Implemented

- **L2-1 (info): one change reaches an issuer that sets no new property.** The `Set` methods of the builder copy their
  argument, the two older ones (`expectedAudience`, `expectedClientId`) included. A caller that changed its set after
  handing it over no longer changes the configuration. In the hand-over.
- **L2-2 (info): WARN 174 is logged whenever the switch is set**, also when no value is shared and no list per kind is set.

### Layer 3 — Correct

- **L3-1 (minor, by design): the secure default does not reach the configuration the BFF guide advises.**
  `expected-audience=client-id,api` alone is accepted without a message, because the refusal starts only with a list per
  kind ("no behaviour change"). So an application that follows `doc/bff/integrator-guide.adoc:163-166` is as open to SA-1
  after this plan as before. PLAN-24 closes it for the BFF extension; a plain resource server closes it by naming the API
  alone.
- **L3-2 (minor, documented): the lists separate the kinds only if no token carries an audience of the other kind.** A
  token passes with one matching `aud` value, and the build compares lists, not tokens.
- **L3-3 (minor, documented): the required claims work in one direction.** They refuse an ID token as an access token;
  nothing keeps an access token from `createIdToken` but the audience.
- **Named, not graded:** with `audienceValidationDisabled(true)` and the list of one kind alone, the other kind is not
  checked and only WARN 176 says so. The lane decided this without asking; it follows the meaning of the older switch.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| Secure by default, relaxation explicit and logged | holds within the new settings | default `false`, WARN 174; limit in L3-1 |
| No behaviour change without a new property | holds but for L2-1 | the lane's claim of unchanged tests; checks green |
| "Configuration surface" section in the pull request and the message | holds | both carry it; the hand-over in `epic.md` is written from it |
| Each new public API has a requirement id | holds | VALIDATION-8.8, 8.9 |
| Security review before the merge | lane's claim | a reviewer agent read `bc6eca7f`; the report is not in the message |
| BFF main code and `doc/bff/` untouched | holds | file list of `dec3cdcd` |
| Merge through the queue, checks green, comments resolved | holds | `pr view` merged; `review-gate` 0 unresolved threads |

## Minors kept here (no deliverable)

| Id | What | Where it goes |
|----|------|---------------|
| m1 | `expected-client-id=, ,` leaves the `azp` check off without a message (older than the plan) | operator; not staged |
| m2 | A `null` element in an audience list ends in a `NullPointerException` at `build()` | operator; not staged |
| m3 | The Dev UI does not show the switch, the required claims and `audience-validation-disabled`; the lists are logged at DEBUG | operator; not staged |
| m4 | An unused getter `TokenClaimValidator.getExpectedAudience` and a dead `MISSING_RECOMMENDED_ELEMENT` branch (older) | epic `quality-report-2026-12`, if it wants them |
| m5 | A logout token without a `typ` header still passes `createIdToken` when its claims pass (threat model S5) | operator; not staged |

## Metrics and Anomalies

- `total_tokens`: unknown (`landing-check` reports the key as missing). Effort `high` was emitted; the lane records
  `not-named`.
- Sonar: the lane claims 0 open new-code findings, 98.4 % coverage of new code. Read on 2026-12-26: `undecidable`
  (`head_revision_unavailable`); the analysed revision `191524c8` is the head the lane names.
- Review bodies: the lane counts 3 findings, all handled; `review-gate` counts 0. Sourcery did not review (allowance
  used up). The two fix commits `bc6eca7f` and `191524c8` were read by CodeRabbit in its thread answers only.
- The workflow runs of `dec3cdcd` on `main`: reported green by the lane; not read (the CI abstraction reads pull
  requests).
- A native image build was killed once (exit code 137): a build routed through the build server does not receive the
  memory limits of the call. The lane ran the heavy builds in-process afterwards.
- `DocumentedPackagePatternTest` was red on `main` from #1070 until #1072: the Maven jobs of a change of documents only
  are skipped.
- The lane version moved by 20 during the run, above the 10 the runbook names.

## Routing and Merge Behavior

One pull request, merged through the merge queue. `main` was merged once before the pull request (#1072; one conflict in
`.claude/skills/land-spec/SKILL.md`, resolved to the text of `main`). #1071 moved `main` later in `.github/workflows/`
only and was not merged before the merge, which the spec asked for; the queue builds on `main`. Worktree and branch
removed by the lane.

## Reconciliation Actions

- Row PLAN-23: `shipped`, `pr=1073`, `landing=landings/PLAN-23.md`, `plan_marshall_plan_id=23-token-kind-audience`; row
  and spec archived. Charter WS-10 stays: PLAN-24 is live.
- Claims 8 to 10 of the spec (the three hypotheses) stamped `corroborated` at `dec3cdcd`.
- `epic.md`: Consumer hand-off notes (the STAGED entry rewritten from "Configuration surface"), Open Defects (SA-1),
  Decisions, Queue annotations.
- Inbox: `rb-23-token-kind-audience-001.md` archived.

## Follow-Ups

- Operator: release main code of the BFF extension for PLAN-24, or decide otherwise. Until then L3-1 stands.
- PLAN-24 before its emit: add `doc/bff/integrator-guide.adoc:158-167` and the configuration reference of the BFF
  extension as the lane's residue names them (the spec already carries the guide).
- Operator: m1, m2, m3 and m5.
