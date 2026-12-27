# Landing Analysis: PLAN-04 — published refresh disposition and logout step

epic: client-framework-aspects
workstream: WS-02
pr: #997 (merge `708cbc74`, 2026-12-15)

## Deliverable Fidelity vs Spec

Corroborated against git (`708cbc74`, 37 files, +3991 / -286), the PR (merged) and the merged code. New ids: `CLIENT-38`
(the refresh disposition) and `CLIENT-39` (the logout step).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 disposition table and surviving token | shipped-as-specified | `RefreshDisposition.java:240-256`; ten rows reproduce the old `handleRefusedExchange` switch |
| 2 `TokenLifecycleManager` reads the table | shipped, with named behaviour changes | `TokenLifecycleManager.java:1081-1135`, `:1220-1230`; four changes listed in the PR body and ADR-0033 follow-up; the "unknown kind" edge is a compile-time guard (L2-2) |
| 3 logout step | shipped-as-specified | `LogoutStep.java:128-146`; refresh token, then access token; latched WARN then DEBUG |
| 4 tests | shipped, evidence limit | new test classes beside the manager's edge tests; "fails at `cedbcc06` / `9c242518`" rests on compile failures only |
| 5 requirements and specification | shipped; one checklist gap | `CLIENT-38` and `CLIENT-39` in requirements, traceability, test-strategy, threat-model and test-impl-mapping; absent from `best-practices.adoc` (L2-3) |
| 6 residual documentation defects | shipped; the table is not machine-guarded | "exactly two sources" gone; ADR-0010 states the nonce-retry conditions; the refusal-kind table carries a same-change note only (L2-1) |
| 7 consumer helpers | shipped-as-specified | `EndSessionFlow.java:78-82` (instance `SecureRandom`, so no native-image entry), `RotationResult` scope accessor, `ScopeTokens` |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`) — reason: one landing, and reading the merged
  refresh-path code is the depth the dispatch rule names. The leaf reported one boundary slip: a `git grep` over the whole
  tree without excluding `.plan/` printed a few lines from tracked ledger files; it opened none and used none.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings. No blocker and no major (the leaf rated L2-1 major; the
  orchestrator reads it as minor, see there).
- **Re-read by the orchestrator:** `token-handling.adoc:148-160`, `best-practices.adoc` (no `CLIENT-38`/`-39`),
  ADR-0033 `:480-488`, `LogoutStepSpecIT.java:219-223`, `RefreshDisposition.java:240-256`,
  `RefreshDispositionTest.java:47-54`, `LogoutStep.java:128-146`, `EndSessionFlow.java:78-86`,
  `TokenLifecycleManager.java:1086-1094`, `:1118-1135`, `:1220-1230`, `:1450-1460`, and the `708cbc74` diff of
  `RefreshInFlightFailureTest`, `BindingRefusalException`, `ScopeTokens`. Not re-read, so leads: the lock-order and
  newer-bundle-race reading of `TokenLifecycleManager.java:1081`, the session-id-rotation case at `:1124`, and the
  conformance rows other than the best-practices one.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 (minor) | deliverable 2 asks for an unknown kind to "take the failing default arm" while deliverable 1 asks for a table that fails on a new kind; an exhaustive switch meets the second with no default arm | checked | refutes | `RefreshDisposition.java:243` |
| L1-2 (minor) | deliverable 6 permits "derive it, or require a same-change update", while its Done-when asks "derived from, or guarded against" the enum; a note satisfies the first and not the second | checked | refutes | `token-handling.adoc:155-160`; spec Done-when |
| L1-3 (info) | "tests fail at `cedbcc06` / `9c242518`" cannot be settled by reading: tests and code arrive in one commit | not_shown_by_reading | none | spec Done-when |

No corpus verdict was rewritten: L1-1 and L1-2 match no settled claim, and L1-3 names a Done-when, not a claim.

**Layer 1 verdict:** findings — 2 (minor); not shown by reading — 1

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1, 3, 7 | yes | yes | `BindingRefusalException` (+ `StoredToken`) serve a fix the spec did not ask for (below); `ScopeTokens` serves deliverable 7 and is behaviour-identical to the old split | checked |
| 2 | yes | yes, except the unknown-kind edge | existing `RefreshInFlightFailureTest` edited, text only | checked |
| 5, 6 | yes | n/a | `best-practices.adoc` gap; table not guarded | checked |

- **L2-1 (minor):** nothing reads `Kind.values()` against the refusal-kind table; `RefreshFailureClassificationTest.java:162`
  checks the enum list only, not the document. The leaf rated this major. The orchestrator re-read the spec: deliverable 6
  itself allows a same-change note, which is what shipped, so the gap is the spec's own inconsistency (L1-2) and not an
  unmet deliverable.
- **L2-2 (minor):** the unknown-kind edge has no runtime test; `RefreshDispositionTest.java:47-53` says "the operator accepted
  this compile-time guard", which no file in the repository records.
- **L2-3 (minor):** `CLIENT-38` and `CLIENT-39` are not in `best-practices.adoc`; `requirements.adoc` says every requirement is
  reflected there. Third landing in a row with this gap (`CLIENT-26`..`-36`, `-37`, now `-38`, `-39`).
- **L2-4 (minor):** `LogoutStepSpecIT.java:221` and `EndSessionFlowTest.java:102`, `:276` check `verifyPostLogoutState(state, state)`,
  the value against itself; the assertion cannot fail on a state-binding defect.
- **L2-5 (minor):** `BindingRefusalException` and the `StoredToken` change are in no deliverable. They back a behaviour change
  the spec did not ask for (a store `IllegalStateException` is no longer read as a binding refusal), which the PR body does not
  list among its four changes.
- **L2-6 (minor):** `RefreshInFlightFailureTest` was edited (class Javadoc and one assertion message); the Done-when says existing
  lifecycle tests stay unchanged. Text only.
- **L2-7 (info):** the ADR-0033 follow-up note (`:488`) says a joiner now gets the leader's instance "not its cause"; the
  old `awaitInFlight` already rethrew the leader's instance, so behaviour changes only when the leader threw a
  `CompletionException`. The note overstates change (4).
- **L2-8 (info):** `ScopeTokens` and `ScopeTokensTest` are outside the declared surface; recorded, no action.

**Layer 2 verdict:** findings — 8 (6 minor, 2 info)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 the logout WARN latch is one never-reset flag per `LogoutStep` instance, shared by both token hints | `LogoutStep.java:138-145` | an authorization-server outage hours after the first failure on a long-lived step | later failures log at DEBUG only; as the spec and `step-up-and-logout.adoc` state | minor |
| L3-2 a cleanup failure on the removed-session path is swallowed and logged at DEBUG by class name | `TokenLifecycleManager.java:1118-1131` | `TokenStore.remove` or a `RevocationClient` throws after a rotation | a live successor or presented token can stay at the authorization server with nothing above DEBUG recording it | minor |
| L3-3 a session removed and re-stored under a new id during a non-rotating refresh gets its still-valid presented token revoked | `:1124` (not re-read; the landing documents it in `CLIENT-38`) | session-id rotation during an in-flight refresh | the moved session dies | minor |
| L3-4 the three keep-session rows share one DEBUG line that renders the table row | `:1220-1230` | `PRE_REDEMPTION`, `SCOPE_REFUSED`, not-rotated save failure | the old distinct wording is gone; the three cases are indistinguishable in a log | minor |
| L3-5 a joiner rethrows the leader's own exception instance on its own thread | `:1450-1460` | a joined refresh whose leader failed | one `Throwable` with one stack trace and suppressed list is shared across threads; no test pins the `IllegalStateException` a joiner gets after a leader `Error` | minor |

Read and found sound: the self-suppression guard (`:1086-1094`; `Throwable.addSuppressed(this)` would throw) and the instance
`SecureRandom` (`EndSessionFlow.java:78-82`, so `native-image.properties` and the CLIENT-30 holder list rightly stay
unchanged). The leaf found no lock-order inversion, clear-versus-newer-bundle race, quarantine hazard or log line carrying a
token value (not re-read in full).

**Layer 3 not shown by reading:** whether the new tests fail at the old commits, and Sonar's zero (the pull request is gone
from Sonar after the merge: the hotspot read returns 404, the issue search returns none).

**Layer 3 verdict:** findings — 5 (all minor)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` | at most 100 files per PR | conforms | 37 files |
| `AGENTS.md` | `CuiLogger` / `LogRecord` patterns | conforms | WARN through catalogued records 112-114, 118, 119; DEBUG plain strings (leaf; not re-read) |
| `AGENTS.md` | JSpecify null safety | conforms | `@Nullable` on rotated successor, state and redirect (leaf; not re-read) |
| `doc/client/requirements.adoc:1240` | each requirement is in the best-practices checklist | deviates (minor) | `CLIENT-38`, `CLIENT-39` absent (L2-3) |
| CLIENT-30 | a static `SecureRandom` holder is listed | conforms | none added |
| spec deliverable 6 | ADR-0010 states the nonce-retry conditions; "exactly two sources" is gone | conforms | the ADR diff and `token-handling.adoc` (leaf; not re-read) |
| project security rule | logout never throws, logs no token value | conforms | `LogoutStep.java:138-146` |

## Minors kept here (no deliverable)

L1-1, L1-2, L2-1 to L2-8 and L3-1 to L3-5 above, plus the lane's own advisories: `doc/LogMessages.adoc:214` and the matching
`ClientLogMessages` wording (`:79` record 3, `:292` record 118); ADR-0033 `:482-483` misstates the old behaviour; the coverage
comment in `token-sheriff-client/pom.xml` and the `RefreshFailureClassification` note omit the CLIENT-38 copy;
`RefreshSessionRemovedCleanupTest` Javadoc and assertion; `RefreshRedemptionTest` could be parameterized; the
`LogoutResult` constructor does not enforce the paired state; a Javadoc follow-up to cite `CLIENT-38` and `CLIENT-39`.
Outside the plan: `AGENTS.md:168` lists five coverage-gated classes while 15 are gated (operator decision, nothing waits on
it); `RotationResult.toString()` prints the server-controlled `grantedScope` unsanitized (predates the plan).

## Metrics and Anomalies

- Tokens: 91,344,767. Duration: 39,972 s (about 11.1 h). Model `claude-sonnet-5-5` (self-reported), effort unknown,
  plan-marshall 0.1.2253 (finalize documents loaded from 0.1.2272).
- Anomalies: the post-merge CI wait timed out with a JMH benchmark run (49441484000) unfinished; it finished green before the
  message was written. Second landing in this epic with this shape (routed to plan-marshall as `-083`). CodeRabbit did not
  review the last commit `888e47cc` (quota used up) and Sourcery did not review (diff too large).

## Routing and Merge Behavior

- Review: the landing reported 0 unresolved threads and 7 review-body findings, 7 handled (counted by hand from two CodeRabbit
  bodies; no finalize step records them). `review-gate --pr-number 997`, read 2026-12-15, gives 0 unresolved, 0 body findings,
  0 handled. The records are older than the merge and the gate's read time was not retained, so the difference is
  **undecidable**, not a false claim. `review_body_findings_handled` is not re-verified (the progress file is not readable).
- CI/merge: merge queue (`708cbc74`). The `landing-check` is `complete: false` for one key, `effort` (`unknown`).
- Sonar: landing says 0 at head `888e47cc`; the pull request can no longer be read after the merge (hotspots 404, issue
  search empty). Not re-verified; the landing's figure stands as the lane's own read.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Profile `default`: recorded here, none staged without the operator's word.

- L3-1 to L3-5 (minor): reported to the operator in the same turn.
- L2-3 (best-practices checklist, third recurrence): offered to the operator for a fix plan.
- Candidate lessons: 19, disposed (`epic.md` Decisions, 2026-12-15).
