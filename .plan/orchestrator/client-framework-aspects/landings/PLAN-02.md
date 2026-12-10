# Landing Analysis: PLAN-02 — Step-up subject binding, back-channel session selector, ID-token groups

epic: client-framework-aspects
workstream: WS-02
pr: #986 (https://github.com/cuioss/TokenSheriff/pull/986), merged through the merge queue as `15ba1337`

Source: inbox message `step-up-binding-backchannel-selector-006.md` (kind `landing`), drained 2026-12-10, with five
`candidate-lesson` messages (`-001`..`-005`) from the same sender.
Lane facts as sent: 6 of 6 deliverables, `claude-sonnet-5-5` at effort `medium`, 62,966,705 tokens, 30,863 s wall clock,
plugin 0.1.2253. Functional review 5 met / 1 with residuals / 0 not met; code review 0 blocking, 15 advisory, 11 rules
cited. The four review and Sonar facts are `unknown`, so the landing check reports `complete: false`
(`unresolved_review_threads`, `review_body_findings_total`, `review_body_findings_handled`, `sonar_open_new_issues`).

## Deliverable Fidelity vs Spec

Checked against the merge diff (28 files, +3112 / −55).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. CLIENT-34 subject binding and stored-session verification | shipped-as-specified | `StepUpResultVerifier` (four-argument `verify`, `verifyStoredSession`), `StepUpSubjectMismatchException`; two new test classes |
| 2. CLIENT-35 back-channel logout handler | shipped-as-specified; the guard configurability question was moot (L1-3) | `BackChannelLogoutHandler`, `BackChannelLogoutResult`, `LogoutSessionSelector`, `BackChannelLogoutHandlerTest` |
| 3. ID-token groups accessor | shipped-as-specified | `IdTokenContent.getGroups`, `IdTokenContentTest` |
| 4. Tests | **shipped with three named cases missing** (L2-1, L2-2, L2-3) | see Layer 2 |
| 5. Requirements and specification | shipped-as-specified | `requirements.adoc` CLIENT-34 / CLIENT-35, `step-up-and-logout.adoc`, VALIDATION-10.4 cross-reference, mapping rows |
| 6. `StepUpHandler.initiatePushed` | shipped-as-specified | `StepUpHandler`, `AuthorizationCodeFlow` helper, `StepUpHandlerPushedTest` |
| (unplanned) | added-unplanned | Keycloak integration tests, a plain-HTTP `backchannel-sink` compose service with CGI script and receiver |

Done-when "existing step-up tests unchanged" holds: the only test files the merge modified are additions to
`IdTokenContentTest` and the IT helper `KeycloakAdminSupport`.

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`) — reason: 28 files of security code (subject binding,
  replay-guard use, PAR redirect), read apart from PLAN-11's context.
- **Verdict:** layer 1 findings (1 major, 2 minor/info); layer 2 findings (1 major, 2 minor); layer 3 findings (1 major
  pre-existing, 3 minor).
- **Points the orchestrator re-read:** `StepUpChallengeParser.java:103-135`; `requirements.adoc` CLIENT-34 stored-session
  text; `step-up-and-logout.adoc:138-142`; `StepUpResultVerifierStoredSessionTest.java` (no `IdTokenContent`, no `verify(`);
  `IdTokenContentTest.java:144-150`; `StepUpHandlerPushedTest.java:70`; `StepUpHandler.java:195`;
  `threat-model.adoc:164-170,474`; `AGENTS.md:518`; `BackChannelLogoutReceiver.java:55-60`;
  `KeycloakAdminSupport.java:175,183`; compose `backchannel-sink` block. **The leaf's clean readings of subject binding,
  replay-guard use and the PAR redirect were not re-read.**

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 | "a blank or unparseable `acr_values` is a constraint that cannot be met, never 'no constraint'" | checked | refutes | holds only for a hand-built `StepUpChallenge`: the library parser turns a blank `acr_values` into "no constraint" (`StepUpChallengeParser.java:107-117`). **Major, spec premise** |
| L1-2 | the spec cites VALIDATION-13.4 / 13.5 | checked | refutes | they are VALIDATION-10.4 / 10.5; the landed docs use the right ids. Minor |
| L1-3 | decide whether the replay guard must become caller-configurable | checked | refutes | capacity and window were already configurable through the `LogoutTokenValidator` builder. Info (leaf's reading) |

### Layer 2 — Implemented

| Finding | Severity | Claim | Evidence |
|---------|----------|-------|----------|
| L2-1 | major | Deliverable 4 "the same inputs agreeing with the ID-token path": no test runs both paths, so nothing fails if they drift (the implementation is shared today) | `StepUpResultVerifierStoredSessionTest.java` |
| L2-2 | minor | Deliverable 4 "an empty array" for groups: no case (absent is covered) | `IdTokenContentTest.java:144-150` |
| L2-3 | minor | Deliverable 6 "an authorization endpoint that already has a query": `AUTH_ENDPOINT` has none | `StepUpHandlerPushedTest.java:70` |

Deliverables 1, 2, 3, 5 and 6 otherwise trace to code and to tests that can fail. The constant-time compare is by
construction only: no test would fail if it became `equals`.

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 (pre-existing parser behaviour, now also feeds `verifyStoredSession`) | `StepUpChallengeParser.java:125-135` | a challenge with `acr_values` and a non-numeric or int-overflowing `max_age` | the `max_age` constraint is dropped silently (DEBUG only); verification accepts a session of any authentication age | major |
| L3-2 | compose `backchannel-sink`, `BackChannelLogoutReceiver.java:56` | any peer on the `jwt-integration` network | plain, unauthenticated HTTP holds and serves test logout tokens, against `AGENTS.md:518`; test scope, loopback-only publish, tmpfs, read-only, caps dropped; image pinned by tag | minor |
| L3-3 | `StepUpHandler.java:195` | every `initiatePushed` call | a new `ParClient`, so a new `HttpClient` per step-up, none closed | minor |
| L3-4 | `threat-model.adoc:164-170` | — | CLIENT-35 maps to T-LOGOUT, which names no forged or replayed logout token | minor |

Information (leaf's reading): the `jti` is consumed before the caller ends sessions, so an IdP retry after a failed
session lookup is refused as replayed, and CLIENT-35 does not say so; a blank expected issuer or subject is not rejected
and matches only an identically blank claim.

**Layer 3 not shown by reading:** integration-test results (`PushedStepUpSpecIT` skips by `assumeTrue` when no PAR
endpoint is advertised); no IT calls the subject-bound or stored-session verification.

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md:518` | HTTPS for all integration tests | deviates | the sink and receiver; recorded only in the IT module README |
| `AGENTS.md` § exception recipe | narrow the catch | deviates | `KeycloakAdminSupport.java:175,183` `catch (RuntimeException \| AssertionError)` for cleanup and rethrow |
| `AGENTS.md` § Testing | parameterized for 3+ variants | deviates | four same-shaped null-argument tests (`StepUpResultVerifierSubjectBindingTest.java:239`, leaf's reading) |
| `AGENTS.md` § Logging, Pre-1.0, test class size; JSpecify | | conforms | leaf's reading |

## Metrics and Anomalies

- Tokens 62,966,705; wall clock 30,863 s (about 8.6 h).
- One ~200k-token envelope lost because code cited CLIENT-34 before its anchor existed (lesson `2026-12-10-05-001`).
- `review_completeness` returned `guard_action: loop_back` beside `participation_complete: true`; not investigated.
- A local integration run may have disturbed containers of another plan (lane's note, not verified).

## Routing and Merge Behavior

- Review: CodeRabbit reviewed `4e545990` only, not the later fix commits; Sourcery refused the diff on size. Both inline
  findings (IT cleanup) were fixed. `runbook_lane review-gate` on 2026-12-10: 0 unresolved threads, 0 / 0 review-body
  findings, `merge_allowed: true`. The landing wrote `unknown`, read as the claim it is.
- CI: 25 of 25 checks pass or skip. Merged 22:58 UTC as `15ba1337`.
- Sonar: the plan-less open-issue read answers `undecidable` (`head_revision_unavailable`, the branch is gone). The
  SonarCloud API with `resolved=false` returns 0 open issues, 0 hotspots; gate OK, new coverage 100.0, at analysis
  revision `68b4ab99`.

## Reconciliation Actions

- [x] row → `shipped`, stamped `pr`, `landing`, `plan_marshall_plan_id`; pair archived
- [x] no corpus verdict persisted (the layer-1 findings name no claim label of the spec)
- [x] `epic.md` reconciled; five candidate lessons dispositioned

## Follow-Ups

Plan profile `default`: minor and info findings stay here; layer-3 defects go to the operator and are staged only on
their word.

- To the operator: L3-1 (parser drops `max_age`), L3-2 (plain-HTTP sink — the operator chose the receiver's placement,
  plain HTTP was not asked as its own question), L2-1 (missing parity test).
- Lane residue kept here: no IT for unmet `acr_values`; README wording on certificate validation against trust-all TLS in
  the `PushedStepUpSpecIT` browser leg; `step-up-and-logout.adoc` overstates what that spec covers; a negative `max_age`
  ordering test cannot fail; integration specs do not close their `HttpClient`s.
- Lessons: `-003` → `2026-12-10-05-001`; `-004` + `-005` → `2026-12-10-05-002`; `-001`, `-002` held (plan-marshall-owned).
