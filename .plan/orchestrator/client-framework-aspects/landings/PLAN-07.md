# Landing Analysis: PLAN-07 — `token-sheriff-session`: step-up, cookie-level binding seam, session-info view (SESSION-8 to SESSION-10)

epic: client-framework-aspects
workstream: WS-03
pr: #1022 (https://github.com/cuioss/TokenSheriff/pull/1022), merged through the merge queue as `aab711a7`

> Landing record for one shipped plan. Written 2026-12-23 by the `analyze` verb (inbox scan, message
> `rb-07-session-step-up-and-binding-seam-001.md`) after checking the run's claims against git, the CI abstraction and
> the merged code. The run's own report is a lead, not a fact. The plan was run with `/land-spec`.

## Deliverable Fidelity vs Spec

Spec: `plans/PLAN-07-session-step-up-and-binding-seam.md`. Evidence: the diff `aab711a7^..aab711a7` (55 files,
+9154 −176), read by one read-only leaf.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. SESSION-8 step-up into the same session | shipped-as-specified | `SessionStepUp.java`, `internal/StepUpTransactionStore.java`; `SessionStepUpTest` covers same and other subject and issuer, replay, expiry, and logout during the exchange |
| 2. SESSION-9 cookie-level binding seam | shipped-as-specified | `SessionCookieBinding.java`, `ServerSessionCookieBinding.java`; round trip, re-issue, duplicate header, capability flag, selector end |
| 3. SESSION-10 session-info view | shipped-as-specified | `SessionInfoView.java`; `401`, `403`, claim filter, native types through a real `TokenValidator` |
| 4. Tests | shipped-as-specified | the named cases trace to tests with assertions that can fail |
| 5. Documentation and threat model | shipped-as-specified | `doc/session/*`, `test-impl-mapping.adoc`, ADR-0033 `[#follow-up-cookie-seam]`; SESSION-1 to SESSION-10 listed |
| (not in spec) `token-sheriff-client` | added-unplanned, reported | `StepUpResultVerifier` reads `auth_time` as a NumericDate; test and CLIENT-12 sentence |
| (not in spec) changes to PLAN-06 contracts | added-unplanned, reported | the latest retired handle still ends the session; token read through the handle check; refresh back-off keyed to the refused refresh token |

Done-when: (b) holds by construction, the new types do not exist before the merge; (c) and (d) hold by reading; (a) a
green `verify` and (e) the Sonar result are the run's claims (see Routing).

## Three-Layer Analysis

The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf (`execution-context-level-3`, `orchestrator.analyze`) — reason: 55 files of merged
  code is the depth the dispatch rule exists for.
- **Re-read by the orchestrator** at `aab711a7`: L3-1, L3-2, L3-3, L3-4, L2-1 and the two file sizes of L2-2. L1-1, L1-2,
  L3-5 and the leaf's other points were not re-read and stand as the leaf's reading.
- **Verdict:** layer 1 findings (2 minor, both resolved by the landing); layer 2 findings (1 minor, 2 info); layer 3
  findings (4 minor, no blocker, no major).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 | "A never-creating update that re-issues the handle makes a logout win." Not sufficient while a retired handle ended nothing; the landing changed that rule | checked | refutes | spec deliverable 1; `ServerSessionBinding.java:426` |
| L1-2 | "Consumes the shipped `reissue`, no second path." `reissue` wrote the record only; the landing added a token-carrying overload, `SessionBinding.tokens` and `ResolvedSession.of` | checked | refutes | spec header |

No verdict is persisted: neither finding names a corpus claim, and the spec is archived.

**Layer 1 verdict:** findings — 2

### Layer 2 — Implemented

Every deliverable traces to code and to a test that can fail (table above).

| Finding | Claim | Verdict | Evidence |
|---------|-------|---------|----------|
| L2-1 | The displaced grant's hand-off is "recorded as a follow-up": no follow-up entry exists in `doc/session/`, only the residual risk | checked, refutes | `threat-model.adoc:521` |
| L2-2 | Two test classes grew past 500 lines (1131 and 875); the leaf found no reason in the squash message | size re-read; reason not re-checked | `SessionRefreshCoordinatorTest`, `ServerSessionBindingTest` |
| L2-3 | The security audit ran at `413b8350`; the fixes of five review rounds came after it and were not audited again | progress file, re-read | `.plan/temp/rb-07-session-step-up-and-binding-seam/progress.md` § Security audit |

**Layer 2 verdict:** findings — 3

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `SessionStepUp.java:321`; `StepUpResultVerifier.java:108,257` | challenge `max_age=0`, completion one second or more after `auth_time`, default verifier (zero skew) | a successful re-authentication is refused as stale and the transaction is used up | minor |
| L3-2 | `SessionRefreshCoordinator.java:260-263` | a refresh concurrent with a step-up | `GONE` although the session lives under the new handle; a caller that clears the cookie on `GONE` can drop the new one | minor |
| L3-3 | `ServerSessionBinding.java:65` | a maintainer relying on the Javadoc | it says a new grant is written only through `storeTokens`; `storeOrEnd` (line 342) also writes one | minor |
| L3-4 | `internal/StepUpTransactionStore.java:266` | host clock jumps forward, then is corrected | later transactions stay takeable past their lifetime and count against the total bound | minor |
| L3-5 | `SessionInfoView.java:245` | a store holding another subject's ID token | its claims are disclosed, since `iss`/`sub` are not compared with the session record | info |

**Layer 3 not shown by reading:** the interleavings of step-up against refresh, logout and poll, and lock contention of
`tokens()` over a remote `TokenStore`.

**Layer 3 verdict:** findings — 5

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` Logging, Javadoc, OpenRewrite, dependencies, documentation | as written | conforms | leaf reading of the diff |
| `AGENTS.md` Test Class Size | a reason in the PR body over 500 lines | deviates | L2-2 |
| `AGENTS.md` Pre-1.0 | remove unused methods | deviates (info, not re-read) | two-argument `SessionBinding.reissue` |
| spec Write-Boundary and framework neutrality | no `.plan/orchestrator/` edit; no Quarkus, Vert.x, CDI | conforms | diff stat and imports |
| `AGENTS.md` pre-commit and coverage | must pass | not_shown_by_reading | needs a run |

## Minors kept here (no deliverable)

L2-2, L2-3, L3-5 and the run's own list of unreachable lines.

## Metrics and Anomalies

- Tokens: `unknown` (the run measured none), so the landing is incomplete on that key.
- Duration: not recorded.
- Model `claude-fable-5-2`, effort high, plugin 0.1.2311.
- Anomalies: executor skew at setup, continued on the user's answer; one integration-test `timeout` at the learned bound,
  rerun with a higher one; five builds read as finished while still running (`status` read for `job_status`), all
  re-read afterwards as `success`; the gate cycle ran nine times.

## Routing and Merge Behavior

- Review: CodeRabbit, five rounds. `unresolved_review_threads` 0, reproduced. `review_body_findings_total`: the run counts
  25, `review-gate` re-read on 2026-12-23 reports 0 — `undecidable`, the gate parsed none then either (routed to
  plan-marshall as `client-framework-aspects-096`). `review_body_findings_handled` 25: not re-verified.
- CI/merge: merge queue, no conflict; `origin/main` merged into the branch three times.
- Halt-answer provenance: none (one setup question, answered by the user).
- Sonar: **not re-verified.** `read_open_issues` answers `undecidable` after the merge (`head_revision_unavailable`). The
  quality gate reads `OK` (new coverage 98.9) and the analysis revision is the branch head `4e6388c8`. The unfiltered issue
  search lists 19 entries, the number the run says it fixed; two of them were checked fixed on `aab711a7`.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled; defects and watches opened
- [x] resume anchor updated; `queue-view.md` regenerated

## Follow-Ups

Profile `default`: nothing becomes a spec without the operator's word.

- L3-1 to L3-4: Open Defect in `epic.md`.
- Engine: no exchange hands back the displaced grant and no refresh takes the expected grant (four residual risks rest
  on it): Watch.
- Sealed-cookie consumers cannot observe an ended session: Watch; belongs in PLAN-10's integrator guide.
- `land-spec` wording on `build_server wait` (`job_status`): Watch.
- `review-gate` parser and learned build bound: routed to plan-marshall (`-096`, `-097`).
