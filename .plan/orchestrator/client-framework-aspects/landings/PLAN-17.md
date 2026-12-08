# Landing Analysis: PLAN-17 — JWKS rotation publish rule and readiness state

epic: client-framework-aspects
workstream: WS-06
pr: #978 (https://github.com/cuioss/TokenSheriff/pull/978), merged through the merge queue as `0b06d067` (parent `42f5d9ec`)

> Landing record for one shipped plan. Written by `analyze` (inbox scan, message
> `jwks-rotation-publish-rule-and-readiness-013.md`, `landing-check complete: true`) after the claims were checked
> against git, the PR and the merged code.

## Deliverable Fidelity vs Spec

| # | Deliverable | Verdict | Evidence (at `0b06d067`) |
|---|-------------|---------|--------------------------|
| 1 | Comparison-basis install rule | shipped as specified | `HttpJwksLoader.java:199-202` (new reasons `DISCARD_NO_KEY_ID`, `DISCARD_NO_NEW_KEY_ID`, `DISCARD_INSTALLED_MOVED`), basis capture `:887-893`/`:952-961`, decision `:1044-1055`, commit under `lifecycleLock` `:1191-1207` |
| 2 | Non-fetching load state on `IssuerStatusView` | shipped as specified | `IssuerStatusView.java:86-98`; new `jwks/JwksLoadState.java`; `HttpJwksLoader` `:1116`, `:1128`; `JWKSKeyLoader.java:672-685` |
| 3 | Health check reads the split | shipped | `JwksEndpointHealthCheck.java:224-232` (`issuer.N.loadState`); UP/DOWN rule still `status == OK` (`:319`, `:336`) |
| 4 | Tests | shipped, one leg thin | `HttpJwksLoaderComparisonBasisTest` (forged-kid rotation installs `:121`, 8x50 flood `:301`, initial-load race), `HttpJwksLoaderLoadStateTest`, `TokenValidatorIssuerStatusTest`, `JwksEndpointHealthCheck*Test`. No test serves a strict subset of the basis ids (the "drops ids" leg) |
| 5 | ADR and documentation | shipped | ADR-0032 (new), ADR-0030 status names its successor, `doc/validation/{requirements,architecture,threat-model}.adoc`, `doc/LogMessages.adoc`, `openid-discovery.adoc`, `test-impl-mapping.adoc`, Quarkus docs |

Lane facts: 5/5 deliverables, steps all `done` up to `emit-landing`, `cleanup_owed=false`.

## Three-Layer Analysis

Read by one read-only `execution-context-level-3` leaf (resolved via `manage-config effort resolve-target --role
orchestrator.analyze`), because reading 36 changed files of concurrency-sensitive security code is the depth the
dispatch rule exists for. The orchestrator re-read these points itself: `HttpJwksLoader.java:1044-1056` and
`:1191-1207`, `JwksEndpointHealthCheck.java:166-172`, `test-impl-mapping.adoc:305-309`, `LogMessages.adoc:129`, and
the line counts of the two grown test classes.

**Verdict line:** L1 findings (1 minor), L2 findings (minors), L3 findings (3 minors, no defect).

### Layer 1 — Specified

- The OBSERVED premises (claims 0-6) hold at the base `42f5d9ec`. Persisted `corroborated`.
- HYPOTHESIS claim 7 (the in-flight guard alone decides "installed set unchanged") is refuted: the initial load installs
  without `fetchInFlight` (`HttpJwksLoader.java:534`), so the plan added an identity re-check under `lifecycleLock`
  (`:1198`). Persisted `contradicted`, rescoped `no` (the implementation absorbed it).
- HYPOTHESIS claim 8 (the health check reads `IssuerStatusView`) is half true: configured issuers are read through
  `IssuerConfig.getJwksLoader()` (`JwksEndpointHealthCheck.java:255`, `:265`); the view only on the external-validator
  path (`:288-289`). Persisted `contradicted`, rescoped `no`.
- Minor: the Done-when "the existing unknown-kid tests hold unchanged except the discard-reason name" contradicts
  deliverable 1, because the old kid-absent and spray tests must flip to "installs". The plan changed both tests, which
  is correct. Spec-authoring note only; the spec is archived with this landing.

**Layer 1 verdict:** findings, 1 minor.

### Layer 2 — Implemented

- Every deliverable traces to code and to a test that fails at the base. No touched file is unexplained.
- The declared Expected Surface under-listed `JWKSKeyLoader.java`, the new `JwksLoadState.java`,
  `doc/validation/architecture.adoc` and the Quarkus docs. The `architecture.adoc` overlap with PLAN-16 had been
  predicted by the gate at emit time (1 file, from PLAN-16's live plan), and the functional review at the rebased head
  caught it (F7). No live spec needs a surface correction.
- Minors (the lane's own advisories, all confirmed):
  - no test for a fetched set that drops ids (a strict subset of the basis);
  - nothing pins the load-state write order (`publishOk` `:1220-1221`, `close()` `:1982`,
    `JWKSKeyLoader.java:445-448`); the close-race branch of `commitIfInstalledUnchanged` (`:1195-1196`) has no test of its own;
  - `test-impl-mapping.adoc:307-308`: the health row omits `JwksEndpointHealthCheckLoadOrderTest`;
  - `LogMessages.adoc:129` (TokenSheriff-173) lists 6 of 9 reasons. The omission predates the PR.
- The functional-review fix holds: the class Javadoc, `fetchForUnknownKid`, LogMessages 173, ADR-0032,
  `architecture.adoc` and `openid-discovery.adoc` all say only the initial load can replace the captured set.

**Layer 2 verdict:** findings, minors only.

### Layer 3 — Correct

- The install decision is atomic: epoch and installed identity are re-checked together under `lifecycleLock` right
  before `commitKeySet` (`:1198`). Each installation builds a fresh `JWKSKeyLoader`, so identity has no ABA.
- Basis capture is race-safe: `commitKeySet` retires before it publishes, and capture reads installed first, then retired.
- No path installs on fewer conditions than before. The only dropped condition is the triggering kid, as specified.
- Empty or blank key-id sets are discarded (`DISCARD_NO_KEY_ID`).
- No sensitive data is exposed through the new accessors or the health payload.
- Minors (reported to the operator in this turn, per profile `default`):
  - **L3-1 opt-in-off path is not byte-for-byte unchanged.** It is equivalent in behaviour, but `getKeyInfo` now
    allocates on every miss (`:849`, `:868-878`), and the shared `commitKeySet`, `publishOk` and `close()` write orders
    changed. No test pins the opt-in-off path.
  - **L3-2 threat-model over-claim.** `doc/validation/threat-model.adoc:215` says an invented kid cannot install
    anything the endpoint does not *newly* publish. Ids retired beyond grace, or evicted by `maxRetiredKeySets`, count
    as new, so an endpoint that serves only old ids installs them (with grace 0, for example). This is by the spec's
    basis definition and equals what a periodic refresh does; only the sentence over-claims.
  - **L3-3 the aggregate `loading` flag conflates states** (`JwksEndpointHealthCheck.java:170` counts every
    `UNDEFINED`). A loaded-but-stale issuer still makes the payload say loading, and a terminal first-load ERROR reads
    `NEVER_LOADED`. The split exists per issuer only.

**Layer 3 not shown by reading:** `./mvnw verify`, the Sonar read, real-scheduler interleavings, and how flaky the
timing-sensitive flood test is.

**Layer 3 verdict:** no defect; 3 minors.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| CuiLogger, LogRecord for INFO/WARN/ERROR | conforms | discards via `WARN.UNKNOWN_KID_REFRESH_DISCARDED` |
| Every log message documented | conforms | TokenSheriff-173 updated (incomplete reason list, see L2) |
| Javadoc standards, package-info | conforms | `JwksLoadState` carries an ordering and thread-safety contract |
| JSpecify | conforms | `@Nullable` from `org.jspecify` |
| Test class at or under 500 lines, or PR-body reason | conforms | `JwksEndpointHealthCheckTest` 632, `JWKSKeyLoaderTest` 628; PR #978 body § "Test class size" gives the reason |
| Every new test class mapped | deviates | `JwksEndpointHealthCheckLoadOrderTest` missing |
| Additive public API, `LoaderStatus` unchanged | conforms | default methods only |

## Minors kept here (no deliverable)

L1 Done-when wording; the L2 minors above; L3-1 to L3-3. Profile `default`: minors stay in the landing record. The
operator decides whether L3-2 (one threat-model sentence) and the mapping row go into a staged plan.

## Metrics and Anomalies

- Tokens: 46,261,351 (`claude-sonnet-5-5`, effort low, plan-marshall 0.1.2253).
- Duration: 79,455 s wall time (about 22 h, including overnight waits on review-bot quotas).
- Anomalies:
  - Execute escalation fact (only the initial load can move the set) did not reach the documentation task, which wrote
    the opposite into four documents; the functional review caught them (`false_self_report` x4) at the cost of a loop-back.
  - CodeRabbit hourly quota twice backgrounded `wait-for-comments` at 180 s.
  - Sourcery's monthly quota answered the re-review at the rebased head `deca28bc`; the operator chose to merge without
    it. CodeRabbit (required) reviewed `deca28bc` with no actionable comments.
  - `manage-change-ledger --plan-id` rejected four times (recurrence of `client-framework-aspects-021`).
  - Post-merge e2e on main: one Playwright self-test (`self-devui-accessible`) failed on a screenshot protocol error;
    the re-run (48006098527) passed. A known-flake class (lesson "Track a repeating Playwright accessibility-spec failure").

## Routing and Merge Behavior

- Review: re-read with `runbook_lane review-gate --pr-number 978` at 2026-12-08T08:06Z, after the merge
  (2026-12-08T06:54:20Z): `unresolved_review_threads=0` (landing 0, equal), `review_body_findings_total=1` (landing 2).
  The difference rests on records that predate the merge, so it is `undecidable` (landing-payload-spec § Re-reading).
  The one undisposed body item (CodeRabbit "Additional comments", review of 2026-12-07T20:10Z at `f02ed1a6`: release the
  caller pool in `finally`) is fixed in the merged code (`HttpJwksLoaderComparisonBasisTest.java:326-328`).
  `review_body_findings_handled=2` is not re-verified (the plan's progress file is archived).
- CI/merge: the branch was rebased (`48c3e4fe` → `deca28bc`) onto `main` carrying #977, both reviews re-fired at the
  new head, then merged through the merge queue. `record-merge` refused `rebased` + `merge_queue`
  (routed as `client-framework-aspects-029`).
- Sonar: `sonar_open_new_issues=0` (lane read).

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr` (978), `landing`, `plan_marshall_plan_id` stamped
- [x] layer-1 verdicts persisted on PLAN-17 claims 0-8 (`client-framework-aspects/analyze`)
- [x] **ADR number collision:** PLAN-17 took ADR-0032. Every live spec, charter and `epic.md` reference to PLAN-01's
      session/BFF ADR was re-pointed to ADR-0033 (60 references); PLAN-01 claim 0 persisted `contradicted`, rescoped `yes`.
- [x] candidate lessons -001..-012 dispositioned (see `epic.md` § Decisions 2026-12-08)
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Profile `default`: no follow-up becomes a spec without the operator's word.

- L3-2 threat-model sentence, the mapping row, the "drops ids" test leg, and a write-order test: candidate residuals for
  a later WS-06 or validation plan, on the operator's word.
- External: Audit Notary docs (`doc/concepts/authentication-and-identity.adoc:228,341`,
  `doc/use-cases/01-access.adoc:30,491,507`) and the API Sheriff ledger (`api-sheriff-tokensheriff-dedup/epic.md:80`)
  name the session/BFF decision "Token Sheriff's ADR-0032", which is now the JWKS ADR. Recorded as an Open Defect.
