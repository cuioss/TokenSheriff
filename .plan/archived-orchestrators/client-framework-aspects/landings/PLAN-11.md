# Landing Analysis: PLAN-11 — RFC 8707 resource indicators

epic: client-framework-aspects
workstream: WS-02
pr: #987 (https://github.com/cuioss/TokenSheriff/pull/987), merged through the merge queue as `45c1fd0c`

Source: inbox message `plan-11-resource-indicators-012.md` (kind `landing`), drained 2026-12-10, with eleven
`candidate-lesson` messages (`-001`..`-011`) from the same sender.
Lane facts as sent: 6 of 6 deliverables (the outline's count; the spec has 5), `claude-sonnet-5-5` at effort `medium`
(self-reported), 79,230,039 tokens, 40,029 s wall clock, plugin 0.1.2253. Functional review 5 met / 1 with residuals / 0
not met; code review 0 blocking, 0 advisory, 0 rules cited. Review threads 0, review-body findings 3 / 3, Sonar new
issues 0. Landing check `complete: true`.

## Deliverable Fidelity vs Spec

Checked against the merge diff (47 files, +3817 / −208).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Configuration and per-call options | shipped-modified: user-info is refused too; `EndpointSchemePolicy` moved to `config` (operator-selected) | `ResourceIndicatorValidator`, `ClientConfiguration`, `AuthorizationRequestOptions` |
| 2. Wire format on all five requests, typed `invalid_target` | shipped-as-specified | `AuthorizationRequestBuilder`, `ParClient`, `TokenEndpointClient`, `RefreshFlow`, `ClientCredentialsFlow`, `InvalidTargetException` |
| 3. Quarkus configuration | shipped-as-specified | `ClientRuntimeConfig`, `ClientConfigMapper`, `TokenSheriffClientProducer` |
| 4. Tests | shipped-as-specified, with two guard gaps (L2-1, L2-2) | five new test classes |
| 5. Requirement and specification | shipped-as-specified: **CLIENT-36** (34 and 35 went to PLAN-02) | `requirements.adoc`, specifications, threat model, config doc, ADR-0010 |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`) — reason: 47 files across the client and Quarkus modules,
  read apart from PLAN-02's context.
- **Verdict:** layer 1 findings (2 minor/info); layer 2 findings (3 minor, 1 not shown by reading); layer 3 findings
  (1 major, conditional; 5 minor).
- **Points the orchestrator re-read:** `TokenLifecycleManager.java:110-117,490,829-855,1028-1035`;
  `AuthorizationCodeFlow.java:407-409`; `RefreshFlow.java:215-217,292-311`; `RefreshRedemption.java:39`;
  `InboundErrorNormalizer.java:52-62`; `retrieval-flow.adoc:111-137`; `token-handling.adoc:110-131`;
  no `8707` in `references.adoc`. **Not re-read:** the validator's refusal set and the no-echo reading, the five-request
  coverage claim, the test-gap and boot-refusal rows.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 | the Objective offers per-call override for every request, the client-credentials grant included | checked | refutes | no deliverable gives that grant a per-call list; code and CLIENT-36 follow the deliverables. Minor |
| L1-2 | https-or-opted-in-http | checked | refutes | narrower than RFC 8707 §2 (any absolute URI; `urn:` is refused). Info (leaf's reading) |
| L1-3 | Done-when "existing request and flow tests stay green unchanged" | checked | refutes | tests edited for a method rename, a package move and a refactored scope-nonce test; no wire expectation weakened (leaf's reading) |
| L1-4 | premises: no `resource` parameter, three-argument refresh exists, id free | checked | confirms | at `15ba1337` |

### Layer 2 — Implemented

All five deliverables trace to code and tests.

| Finding | Severity | Claim | Evidence |
|---------|----------|-------|----------|
| L2-1 | minor | "byte-identical by default" is guarded for client credentials and refresh only, not for code exchange and PAR | `ResourceIndicatorWireFormatTest.java:250` |
| L2-2 | not shown | the boot refusal is proved by calling the observer directly, not by a deployment test | `TokenSheriffClientResourceConfigTest.java:79` |
| L2-3 | minor | RFC 8707 is missing from the client bibliography | `doc/client/references.adoc` |

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `TokenLifecycleManager.java:845` with `AuthorizationCodeFlow.java:409` | resources [A] configured, authorization with per-call [B], later lifecycle refresh | the exchange names B, the lifecycle refresh names A. A strict server answers `invalid_target` → `SCOPE_REFUSED`, session kept, every later refresh fails the same way, no WARN. A lenient server replaces the session token with one for A. The session records no resources | **major** (needs the override) |
| L3-2 | `RefreshFlow.java:294` | resource-only override | the four-argument `refresh` refuses empty scopes, so a client without configured scopes must invent one | minor |
| L3-3 | `TokenLifecycleManager.java:490` | per-resource refresh of a lifecycle-held session | `applyRefresh` overwrites the session token with the restricted one; skipping it keeps a rotated refresh token. The new section does not mention it | minor |
| L3-4 | `InboundErrorNormalizer.java:52-62` | callback `error=invalid_target` | reported as an unrecognised error | minor |
| L3-5 | `TokenLifecycleManager.java:114,598,1029`, `RefreshRedemption.java:39` | — | Javadoc and comments say `SCOPE_REFUSED` is `invalid_scope` only | minor |
| L3-6 | `retrieval-flow.adoc:111-137` | a caller composing `ParClient` itself | the text does not say that `resources()` must be pushed too, while the exchange still sends the configured list | minor |

Information (leaf's reading): a public `FlowContext.create` context sends the configured list on exchange whatever the
caller put in the authorization request (CLIENT-36 forbids it, the API does not enforce it); a refused PAR with
`invalid_target` stays a plain `TransportException` (documented).

**Layer 3 not shown by reading:** whether Keycloak's HTTP 400 for two resources means a two-resource configuration breaks
every token request there; the consumer configuration doc does not warn.

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` § Pre-1.0, overloads, logging, parameterized tests; JSpecify; CWE-117 | | conforms | leaf's reading |
| `AGENTS.md` § Test Class Size | over 500 lines needs a reason in the PR body | conforms | `ResourceIndicatorWireFormatTest` is 528 lines; the PR body names the two long test classes |
| `AGENTS.md` § Build | `RefreshFlow` coverage floor | not_shown_by_reading | needs a build |

## Metrics and Anomalies

- Tokens 79,230,039; wall clock 40,029 s (about 11.1 h) — the largest of the epic so far.
- Four review findings in a row corrected wording of the typed-error contract (existing lessons `2026-12-08-08-002`,
  `2026-11-19-21-001`).
- One end-to-end CI failure (a browser screenshot error) passed on a single job re-run.
- The plan ran beside PLAN-02; the shared `StepUpHandler` change was absorbed and pushed step-up now carries `resource`.

## Routing and Merge Behavior

- Review: six CodeRabbit inline findings, all fixed and replied to. CodeRabbit last reviewed `3b14535a` and refused the
  final head on quota; Sourcery refused on size. `review-gate` on 2026-12-10 reads 0 / 0 / 0 against the landing's
  0 / 3 / 3; every record predates the merge, so the difference is classified `undecidable`, not a false claim.
- CI: 25 of 25 checks pass or skip. The post-merge Maven Build, End-to-End, Integration and Scorecard runs on `45c1fd0c`
  succeeded.
- Sonar: the plan-less read answers `undecidable` (branch gone); the SonarCloud API with `resolved=false` returns 0 open
  issues, 0 hotspots; gate OK, new coverage 98.5, at analysis revision `e53fc2e9`.

## Reconciliation Actions

- [x] row → `shipped`, stamped `pr`, `landing`, `plan_marshall_plan_id`; pair archived
- [x] no corpus verdict persisted (no layer-1 finding names a claim label)
- [x] `epic.md` reconciled; eleven candidate lessons dispositioned

## Follow-Ups

Plan profile `default`: minor and info findings stay here; layer-3 defects go to the operator and are staged only on
their word.

- To the operator: L3-1. A fix records the session's resources (or refuses the combination) in the lifecycle manager.
- PLAN-05..07 (session module) must decide whether a session records its resource list.
- Product question from message `-008`: should a refused PAR also map `invalid_target` to the typed exception?
- Keycloak does not implement RFC 8707; the acceptance criterion was rewritten on the operator's selection.
- Lessons: `-010` + `-011` → `2026-12-10-05-003`; `-006`..`-009` discarded as recurrences; `-003` discarded as a recurrence
  of `2026-11-21-13-003`; `-001`, `-002`, `-004`, `-005` held (plan-marshall-owned).
