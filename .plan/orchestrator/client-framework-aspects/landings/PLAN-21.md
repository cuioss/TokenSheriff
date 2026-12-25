# Landing Analysis: PLAN-21 — Close the open findings of the epic, after a security audit

epic: client-framework-aspects
workstream: WS-08
pr: #1045 (`9bcc10a4`, deliverables 1 to 4), #1053 (`b3d51a25`, 5 and 6), #1055 (`0ce73653`, 7 to 10)

> Landing record for one shipped plan, landed as three pull requests. Written by the `analyze` verb on 2026-12-25 from
> the inbox message `rb-21-open-findings-001.md` (sender `rb-21-open-findings`, runbook lane, `/land-spec effort=high`,
> model `claude-opus-5-6`, plan-marshall 0.1.2319). The message is a lead; every point below names what it was checked
> against. The lane's own security-audit report is kept verbatim in the archived inbox message.

## Deliverable Fidelity vs Spec

Checked against git (`git diff <sha>^ <sha>` of the three squash commits, 252 distinct files), the CI abstraction
(all three pull requests `merged`, their merge commits on `origin/main`; #1055 had 22 of 22 checks passed at `cd037844`
when read at resume) and a read of the merged code at `0ce73653`.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 Security audit first | shipped-as-specified | Report with the files read is in the inbox message; 0 blockers; the one new major (M1, no refresh with `private_key_jwt`) is fixed: `TokenSheriffBffProducer.java:338` builds its own `RefreshFlow`, `BffPrivateKeyJwtRefreshBootTest` |
| 2 BFF challenge on every kind of endpoint | shipped-as-specified | `BffChallengeFilter.java:41`, `BffHttpSecurity.java:95`; `JaxRsChallengeContract` asserts the `login` member on both REST stacks |
| 3 BFF minors (a) to (l) | shipped-as-specified | `BffRoutes.java:280` and the code of each item read by the leaf; tests located by name |
| 4 Client step-up and refused requests | shipped-as-specified | `StepUpChallengeParser.java:130` refuses the challenge; `OAuthErrorReader.java:90`; `StepUpResultVerifierParityTest` |
| 5 Client refresh and logout | shipped-modified | (a) to (g) in `TokenLifecycleManager.java:895,1088`; **(h) declined** by the lane without asking: `CLIENT-38` unchanged, one sentence added (`doc/client/requirements.adoc:1251`). The spec said "ask the operator if both are defensible"; the lane judged only one defensible (no lookup by token in the `TokenStore` SPI). **SPI break:** `TokenStore.store` returns the replaced bundle (`TokenStore.java:49`) |
| 6 Session module (a) to (k) | shipped-as-specified | `RecentLogouts`, `InMemorySessionStore.java:236`, `SessionEntry.java:46`, `RefreshedClaims` as a class of its own |
| 7 Keys, error text, pending-login store | shipped-as-specified, plus m3 of the audit | `PrivateKeyJwtAuth`, `PublishableJwk`, `PemKeyPairLoader`, `InMemoryPendingAuthorizationStore.java:109`; `IdTokenValidationBridge` for one client (`:86`), passed by `TokenSheriffClientProducer.java:305` |
| 8 Guards and missing tests | shipped-as-specified | `CoverageIncludeTest.java:80`, `QuotedRegionTest`, `BffStepUpSpecIT.java:117`, `BffStepUpLevelSpecIT` |
| 9 Documents | shipped-as-specified, sampled | (b), (e), (g), (h) sampled against the text; (a), (c), (d), (f) located in the diff only, not proofread against the code |
| 10 Test stack and run instructions | shipped-as-specified | `scripts/lib-docker-compose.sh:45` (owner check), HTTPS sink in the test application, `.claude/skills/land-spec/SKILL.md:118,158` |

Added unplanned, all explained by the narrative: the wording of DV-14 (`IssuerConfig`, `AuthorizedPartyValidator`,
`JwtPropertyKeys`, the validation config document) and the fix of `TokenValidatorMetricsTest` (older than the plan).

**Surface.** 242 of 252 files lie inside the declared surface. Ten do not: eight in `token-sheriff-client-quarkus` and its
deployment module (the spec names them as adjacent, "untouched unless a changed client signature reaches it"; it did, and a
new `JoinedRefreshExceptionMapper` was added there) and two in `token-sheriff-validation-quarkus`, which the spec does not
name. The root `pom.xml` was declared and not touched. No other plan was in flight, so no collision followed.

## Three-Layer Analysis

The landing was read on three layers by one read-only leaf, and the orchestrator re-read the points named below before
writing them here. The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf for this landing (`execution-context-level-3`, 338,461 tokens, 158 tool uses) — reason:
  three merge commits with 291 changed files of security code are more than an inline read can carry.
- **Re-read by the orchestrator at `origin/main` (`0ce73653`):** `BffEndpoints.java:470-492,528-560` and every use of
  `revokeReplaced`, `ServerSessionBinding.java:258-284`, `BffRequest.java:160-175`, `doc/bff/integrator-guide.adoc:148-176`,
  `IdTokenValidationBridge.java:60-100`, `TokenStore.java:40-56`, `AGENTS.md:338-342,412-416,541`, the `@DefaultBean` sites
  of `TokenSheriffClientProducer` (`:248`, `:263`), `lib-docker-compose.sh:40-55`, `PrivateKeyJwtAuth.java:238-250`,
  `doc/bff/requirements.adoc:338-349`, and the pom changes of the three commits. Every other `checked` row of the leaf is
  an **unverified lead**: recorded as the leaf gave it, not re-read.
- **Not opened by the leaf:** `TokenEndpointClient` (searched only), `PushedAuthorizationEndpointMissingException`,
  `ClientAuthenticationFailedException`, `InvalidTargetException`, `RefreshRedemption`, `SessionCookieBinding`,
  `StepUpCompletion`, `SessionAugmentor`, `BffConfigMapper`, the BFF `quarkus-config-doc.adoc`. Read in part:
  `TokenLifecycleManager`, `ServerSessionBinding`, `BffEndpoints`. Most tests were located by name, not read.
- **Verdict:** layer 1 findings (2); layer 2 findings (2 minor); layer 3 findings (1 major that predates the plan and is
  its declared residue, 2 minor, 1 info) and 2 points not shown by reading.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | Claim 6, "the replaced grant can be handed back without breaking a `TokenStore` a consumer wrote" | checked (re-read) | refutes | `TokenStore.java:49`: `store` now returns `Optional<StoredToken>`. The lane says "only partly"; persisted as `contradicted`, rescoped |
| L1-2 | Deliverable 9 (g) calls both gaps of the minimal configuration start failures | checked (re-read) | refutes | `doc/bff/integrator-guide.adoc:156-159`: only the missing audience decision stops the start; a missing issuer entry refuses the logins. The lane corrected the premise and the guide says so |
| L1-3 | Claim 1, "Quarkus REST behaves the same" | not_shown_by_reading | none | `BffChallengeFilter.java:41` and a booted Quarkus REST test exist; the behaviour before the change needs a run. The verdict stays `unverifiable` |
| — | Claims 0, 2, 3, 4, 5, 7 | checked (leaf) | confirms | each true at the base and changed as specified; their `corroborated` verdicts stand |

**Layer 1 verdict:** findings — 2; not shown by reading — 1

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `SessionGate.java:206`, `TokenSheriffBffProducer.java:338` | `BffPrivateKeyJwtRefreshBootTest:128` (located) | none | checked |
| 2 | `BffHttpSecurity.java:95`, `BffChallengeFilter.java:41` | `JaxRsChallengeContract` (assertions read), `BffOffImplicitBasicBootTest`, `WholeApplicationProtectedContract` | none | checked |
| 3 | `BffRoutes.java:280` and each item's code | `LoginGuardTest`, `SessionGateRaceTest`, `StepUpFailureTest`, three boot tests (located) | none | checked |
| 4 | `StepUpChallengeParser.java:130`, `OAuthErrorReader.java:90` | `StepUpChallengeParserTest`, `ParClientTest:196`, `WwwAuthenticateParserTest:203` (located) | none | checked |
| 5 | `TokenLifecycleManager.java:409,895,1088` | `RefreshGrantContractTest`, `RefreshSessionRemovedCleanupTest`; (e), (f) read | none | checked |
| 6 | `InMemorySessionStore.java:236`, `SessionEntry.java:46` | `SessionLogoutDuringLoginTest`, `RetiredHandleTest`, `RefreshedClaimsTest` (located) | none | checked |
| 7 | `InMemoryPendingAuthorizationStore.java:109`, `IdTokenValidationBridge.java:86` | `PrivateKeyJwtAuthKeyFitTest`, `PublishableJwkTest`, `FloodTest`, `ClientBindingTest` (located) | none | checked |
| 8 | `CoverageIncludeTest.java:80` | the guards are the tests; `EndpointSchemeCoverageTest`, `QuotedRegionTest` located only | none | checked |
| 9 | `doc/bff/integrator-guide.adoc:953` and the other documents | `QuotedRegionTest` for quoted regions | **L2-1** | checked, sampled |
| 10 | `lib-docker-compose.sh:45` | `StackOwnershipTest` (located) | none | checked |

- **L2-1 (minor, re-read): one hand-off note of the lane is wrong.** The message says "The BFF revokes the replaced access
  token after a login or step-up". Only the step-up revokes (`BffEndpoints.java:538`, the single caller of `revokeReplaced`);
  a login that replaces a session revokes nothing (`ServerSessionBinding.java:263-266`, "nothing is revoked"), and `BFF-11`
  is titled "Revocation of the grant a step-up replaced". The hand-off note in `epic.md` carries the corrected statement.
- **L2-2 (minor): "tests seen failing first", "integration tests green in CI" and "Sonar 0 and 0" cannot be settled by
  reading.** The lane lists the tests that were not seen failing first, as the Done-when asks.
- **Residue confirmed still open** (leaf; `BffRequest.java:169` re-read): the record `Proof` has no `toString` override and
  prints the CSRF token, as do the records at `AuthorizationCodeFlow.java:501` and `StepUpHandler.java:279`; no WARN 120
  without a revocation endpoint (`TokenLifecycleManager.java:1527`); the unwritten-claims map drops its oldest entry
  (`SessionRefreshCoordinator.java:435`); a step-up whose session ends right after the write is answered `COMPLETED`
  (`ServerSessionCookieBinding.java:178`); the owner check uses `docker ps` without `-a` (`lib-docker-compose.sh:48`, re-read).

**Layer 2 verdict:** findings — 2 (both minor)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 (SA-1 of the quality report; predates the plan, declared as residue) | `doc/bff/integrator-guide.adoc:162-173` (re-read); the check itself is the bearer path of `token-sheriff-validation` | An application that logs users in and also accepts bearer tokens lists the client id in `expected-audience`. The ID token of a login, which the logout address carries through the browser, is sent in `Authorization` to an endpoint without a required scope | The ID token is accepted as a bearer token: nothing tells it from an access token by default. Only the guide's advice (require a scope, check the audience yourself) mitigates it | major |
| L3-2 | `IdTokenValidationBridge.java:71` (re-read) | A library user without the Quarkus extension keeps the public one-argument constructor | The ID token is tied to no client (`iss`, `aud`, `azp` unchecked beyond the validator), so m3 of the audit stays open for that user. The Javadoc says so; the extension and the guide use the two-argument one | minor |
| L3-3 | `ServerSessionBinding.java:271-279` (re-read) | A back-channel logout of the new provider session arrives during a login over a live cookie | `bindReplacing` ends the presented session before `bind` can refuse the logged-out login: the answer is `400` and the old session is gone too | info |

**Layer 3 not shown by reading:**
- L3-4 (minor if true): `PrivateKeyJwtAuth.java:244` compares `key.getAlgorithm()` with `EC` exactly. An EC key whose
  provider names it `ECDSA` (the leaf names Bouncy Castle's PEM conversion, from library knowledge) would be refused at
  construction, so the application would not start. Only a run with such a provider shows it.
- L3-5: the total deadline of twice the read timeout is coded (`BackChannelHttp.java:598`); that a stalled body is really
  cut on the baseline JDK needs a run.

No further defect was found by reading in: the logout memory, the expected and the replaced grant, the PEM loader, the
pending-login store, the challenge parser, the BFF challenge and its own paths, the five retired handles, the stack script.

**Layer 3 verdict:** findings — 4 (1 major, 2 minor, 1 info); not shown by reading — 2

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` | Broad catches only in the listed forms, with the suppression directive | conforms | `PemKeyPairLoader.java:359`, `BffEndpoints.java:545`, `OAuthErrorReader.java:260,290` (leaf) |
| `AGENTS.md` | The list of broad-catch sites names what the tree holds | deviates (minor) | `AGENTS.md:340` and `:414` still name `TokenEndpointClient` for the two DSL-JSON catches, which moved to `OAuthErrorReader` (re-read) |
| `AGENTS.md:541` | `TokenSheriffClientProducer` moves off `@DefaultBean` when next changed | deviates (minor) | `0ce73653` changed the producer; `@DefaultBean` remains at `:248` and `:263` (re-read) |
| `AGENTS.md` | Log messages are documented in `doc/LogMessages.adoc` | conforms | `TokenSheriffClient-120`, `TokenSheriffBff-111` (leaf) |
| `AGENTS.md` | No dependency added without approval | conforms | the pom diffs are coverage includes and comments only (re-read) |
| `AGENTS.md` | HTTPS for all integration tests | conforms | the plain-HTTP sink is removed (leaf) |
| `AGENTS.md` | A grown test class above 500 lines gets its reason in the PR body | conforms for #1055 | its body names `ResourceIndicatorWireFormatTest` and `RequirementIdSources` (read at resume); #1045 and #1053 not read |
| `AGENTS.md` | A preferred overload does not bypass an existing override (ADR-0006) | conforms | `RefreshFlow.java:332-333` (leaf) |
| `AGENTS.md` | Pre-1.0: no deprecation, no rewrite markers | conforms | search of `src/main` (leaf) |
| spec, Standing Constraints | New public API only with a requirement id | conforms, sampled | `CLIENT-10`, `-12`, `-22`, `-36`, `-38`, `BFF-11`, `SESSION-8` (leaf) |
| spec, Standing Constraints | Changed defaults named in the PR and the inbox message | conforms for #1055 and the message, with the one wrong entry L2-1 | body of #1055, "Changes a consumer can notice" |
| spec, Standing Constraints | Audit before the fixes and again over the changed security lines | not_shown_by_reading | the narrative names four audits; nothing but the narrative states it |

## Minors kept here (no deliverable)

Under profile `default`, minors and infos stay in this record.

| Finding | Severity | File:line |
|---------|----------|-----------|
| L2-1 wrong hand-off note on revocation after a login (corrected in `epic.md`) | minor | `BffEndpoints.java:538` |
| L3-2 the one-argument `IdTokenValidationBridge` constructor checks no client | minor | `IdTokenValidationBridge.java:71` |
| L3-3 a refused login over a live cookie also ends the old session | info | `ServerSessionBinding.java:271-279` |
| L3-4 EC key named `ECDSA` by its provider (not shown by reading) | minor | `PrivateKeyJwtAuth.java:244` |
| `AGENTS.md` names `TokenEndpointClient` for catches that moved | minor | `AGENTS.md:340,414` |
| `TokenSheriffClientProducer` still uses `@DefaultBean` | minor | `TokenSheriffClientProducer.java:248,263` |
| Default `toString` of `BffRequest.Proof`, `AuthorizationRedirect`, `StepUpRequest` prints content | minor | `BffRequest.java:169` |
| No WARN `TokenSheriffClient-120` without a revocation endpoint | info | `TokenLifecycleManager.java:1527` |
| `SessionRefreshCoordinator` drops the oldest of 10,000 unwritten claim records | info | `SessionRefreshCoordinator.java:435` |
| A step-up whose session ends right after the write is answered `COMPLETED` | info | `ServerSessionCookieBinding.java:178` |
| The owner check of the integration stack sees running containers only | minor | `lib-docker-compose.sh:48` |
| Quality report, untouched: DC-13, DC-19, BF-5, DC-1, SE-16, CF-5; the report still lists TF-11, BF-19, SE-1, SE-3, DC-16, DV-14 as open although the plan fixed them | info | quality report on `main` (the lane's statement, not re-read) |
| Nine test classes above 500 lines, all near or above it before | info | named in the inbox message |
| Five notes for the runbook (`--timeout` on long builds, audit before the native run, `java:S3077` and `java:S8786`, `-Djacoco.haltOnFailure=false`, agreed turns for native builds) | info | inbox message, Residue |

## Metrics and Anomalies

- Tokens: `unknown`. The runbook lane measures none; the landing is **incomplete** at this one key, as PLAN-04 to PLAN-10
  and PLAN-20 were. The first audit used 179,824 tokens (the lane's figure).
- Duration: staged and started 2026-12-24; all three pull requests merged on 2026-12-25; the landing message is stamped
  2026-12-25T21:08:06Z. No wall-clock figure is carried.
- Anomalies (the lane's account, from the message and `.plan/temp/rb-21-open-findings/progress.md`): three pull requests
  instead of one, decided without asking, to stay below 100 files each; commits no CodeRabbit review saw (`a696f38e`,
  `86c28021`, `1a5cf31d..18c1f553`, `35ea37ef`, `8f765f07`), covered by the lane's own audit agents; one compiler failure
  in gate 1 at `54dd879b` that did not repeat (a race with OpenRewrite is suspected, not proven); `build (27)` needed three
  runs for the JDK download; one `e2e-tests` rerun for a screenshot error; `main` moved four times during the last gates
  (#1058 conflicted with 10 (c)); the executor was behind the lane's plugin version at start and end.
- `steps`, split on the last colon: `setup:done`, `implement:done`, `build-gate:done`, `self-review:clear`, `pr:done`,
  `reviews:done`, `merge:done`.

## Routing and Merge Behavior

- Review: CodeRabbit on all three; Sourcery refused the size of each. Re-read on 2026-12-25T21:11Z with `review-gate`:
  `unresolved_review_threads` 0 on #1045, #1053 and #1055, as the landing says. `review_body_findings_total`: the landing
  says 25 (17 + 2 + 6, "by my count"), the gate's parser counts 0 on each. The lane states this difference itself; no
  record created after the merges explains it, so it is `undecidable` under the landing-payload rule, not a false claim.
  `review_body_findings_handled` (25): **not re-verified** — the progress file carries no `finding:` lines, only prose
  ("replies posted, threads resolved").
- CI/merge: all three merged through the merge queue. The run of the merge commit `0ce73653` on `main` was not read (the CI
  abstraction reads pull requests only); the lane reported its Maven job still running and the other two green.
- Halt-answer provenance: none; the lane asked no question.
- Sonar: the landing says `0`. The re-read is `undecidable` for all three (`head_revision_unavailable`: the head branches
  are deleted). The analysed revisions are `86c28021`, `18c1f553` and `8f765f07`, the final heads the progress file names,
  so the figure stays the lane's claim on those heads.

## Reconciliation Actions

- [x] claim 6 of the spec persisted `contradicted`, rescoped `yes` — `corpus set-verdict`
- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-21 --status shipped`
- [x] row `pr` stamped — `1045,1053,1055`
- [x] row `landing` stamped — `landings/PLAN-21.md`
- [x] row `plan_marshall_plan_id` stamped — `21-open-findings` (from the sender `rb-21-open-findings`)
- [x] `epic.md` reconciled: queue annotation, decision, hand-off notes for both consumers, the two watches PLAN-21 carried
  retired, SA-1 recorded as an open defect
- [x] inbox message archived, then the plan pair archived — `inbox archive`, `archive-plan`
- [x] resume anchor updated, `queue-view.md` regenerated and committed with the row change

## Follow-Ups

Routing under `standards/plan-profiles/default.md`:

- **L3-1 (SA-1, major): reported to the operator in the turn of this analysis; not staged.** It needs a plan for
  `token-sheriff-validation` (telling an ID token from an access token on the bearer path, and an audience setting of its
  own for that path). No staged plan exists to fold it into. Recorded as an Open Defect in `epic.md`.
- **5 (h) declined without the operator's word:** recorded in Decisions; it is not a major, and the Done-when asks the
  operator's word for a declined major only.
- **L2-1:** corrected where it matters, in the hand-off notes.
- **Minors and infos:** kept in the table above.
- **Surface:** nothing to correct in a staged spec; no plan is staged.
