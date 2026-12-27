# Landing Analysis: PLAN-03 — bounded, browser-bound pending-authorization store

epic: client-framework-aspects
workstream: WS-02
pr: #995 (merge `cc2274c9`, 2026-12-14 13:18:58Z)

## Deliverable Fidelity vs Spec

Corroborated against git (`cc2274c9`, 23 files, +1839 / -16), the PR (merged) and the merged code.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 store API and in-memory implementation | shipped-as-specified | `client/pending/`; `InMemoryPendingAuthorizationStore.java:115-158`; `StoreTest`, `BoundsTest`, `ConcurrencyTest` |
| 2 limits and defaults | shipped-as-specified | `PendingAuthorizationLimits.java:80-98`; refused at construction, `PendingAuthorizationLimitsTest.java:92-113` |
| 3 tests | shipped-as-specified | the four new test classes; `ClientNativeRuntimeInitializationTest.java:91` |
| 4 requirement, specification, ADR amendment | shipped-as-specified | `CLIENT-37` (`requirements.adoc:1045-1095`), `retrieval-flow.adoc:241`, ADR-0033 `:312-318`, two threat entries |
| 5 the no-shim decision points | shipped-as-specified | `retrieval-flow.adoc:235-239` |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`) — reason: one landing, and reading the merged
  concurrency code is the depth the dispatch rule names. The leaf reported one breach of its read-only limit: one
  `manage-logging work --plan-id none` call to log its skill load, before it applied the limit.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings. No blocker and no major.
- **Re-read by the orchestrator:** `InMemoryPendingAuthorizationStore.java:110-359`,
  `PendingAuthorizationStore.java:25-114`, `threat-model.adoc:266-291`, `BoundsTest:108-238`,
  `PendingAuthorizationLimitsTest.java:61-66`, ADR-0033 `:312-318`, `retrieval-flow.adoc:262-271`. The `info`
  points outside these ranges were not re-read and are leads.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 (minor) | browser binding makes the callback exemption safe: it holds against completing a login in the wrong browser, not against cancelling one | checked | refutes | ADR-0033 `:312-318` with L3-1 |
| L1-2 | no pending-authorization type existed before | checked | confirms | parent `365412cf` (leaf; not re-read) |
| L1-3 | `FlowContext` is run-time initialized; defaults are ADR-0033 Q3 | checked | confirms | `native-image.properties:1` (leaf; not re-read) |
| L1-4 | API Sheriff bounds 256 and 5 min | not_shown_by_reading | none | API Sheriff source not read; the settled verdict stands |

No corpus verdict was rewritten: the spec's claims already carry settled verdicts, and L1-1 matches no claim.

**Layer 1 verdict:** findings — 1

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1-5 | see the fidelity table | yes | none; the README and Quarkus native-image page edits follow from the new store | checked |

- **L2-1 (minor):** no test fails if `purgeExpired` stops freeing total slots (`InMemoryPendingAuthorizationStore.java:275`).
  `BoundsTest:108-119` frees through `remove()`; `:121-155` never assert total capacity afterwards.
- **L2-2 (info):** no test observes that an empty source queue is retired (`:189`, `:248`).
- Whether the race tests go red under a broken conditional remove is not shown by reading.

**Layer 2 verdict:** findings — 2; not shown by reading — 1

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 login cancellation: `take` removes the record on reference and binding alone; `state` is checked afterwards (`CallbackHandler.handle`). Neither the threat model (`:280-291`) nor the Javadoc (`PendingAuthorizationStore.java:31-39`) states it, and the API has no way to check `state` before consuming | `InMemoryPendingAuthorizationStore.java:132-149` | the victim visits an attacker page that sends the browser to the callback with any `code` / `state` while a login is in flight (`form_post` with `SameSite=None`; also `query` with `Lax` on a top-level navigation) | that login is lost; the attacker cannot complete one | minor |
| L3-2 the saturation `WARN` recurs once per freed slot | `:187-193`, `:229-231` | a flood on a full store while entries expire or are taken | `WARN` rate follows request traffic; the code matches the `CLIENT-37` "episode" wording | minor |
| L3-3 each refused start scans the whole store | `:124-126`, `:281-287` | unauthenticated starts against a full store | O(`maxTotal`) work per request, up to 100,000 records | minor |
| L3-4 no `try`/`finally` between the slot reservation and `records.put` | `:188-197` | a `SecureRandom` failure or an `Error` | one total slot leaks for good | info |
| L3-5 the source key has no length limit | `:116`, `:322-327` | a long application-derived key | retained in the map and in every record | info |

The leaf found no race that yields two winners, an overshoot of the total bound or counter drift.

**Layer 3 not shown by reading:** the native-image build of the new store and the AsciiDoc render (neither was run).

**Layer 3 verdict:** findings — 5 (3 minor, 2 info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` logging, Javadoc, pre-1.0, dependency, test-size, documentation and marker rules | as named | conforms | leaf reading of the added sources |
| `AGENTS.md:506` | usage examples for complex classes | deviates (minor) | no code example on `PendingAuthorizationStore` |
| `doc/client/requirements.adoc:1099-1100` | each requirement is in the best-practices checklist | deviates (minor) | `CLIENT-37` missing, as `CLIENT-26` to `-36` are |
| `AGENTS.md` coverage and pre-commit | gate and three-step verification | not_shown_by_reading | no build allowed; the PR states verify and CI green |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-2, L3-3, L2-1 | minor | see above |
| `// summary:` pairs pending-login defaults with `SameSite=Lax`, ambiguous beside the amended Q8 (not re-read) | info | ADR-0033 `:9` |
| formatter swapped expected and actual | info | `PendingAuthorizationLimitsTest.java:61-62` |
| Javadoc restates the limit constants as literals (not re-read) | info | `PendingAuthorizationLimits.java:26-32` |
| saturation warning no longer says started logins are kept (not re-read) | info | `ClientLogMessages.java:275` |
| "pending-login store" and "pending-authorization store" both used | info | ADR-0033, `requirements.adoc` |

## Metrics and Anomalies

- Tokens: 70,896,844. Duration: 21,351 s (about 5.9 h). Model `claude-sonnet-5-5`, effort high, plan-marshall 0.1.2253.
- Anomalies: a formatter commit after the reviews closed forced all three reviews to run again; the post-merge wait
  was stopped with a JMH benchmark run (49296983215) unfinished, result unknown.

## Routing and Merge Behavior

- Review: landing reported the three review numbers as `unknown`; `review-gate --pr-number 995` reads 0 unresolved,
  0 body findings, 0 handled. CodeRabbit raised two real defects that the internal reviews had missed (both fixed).
- CI/merge: merge queue; the PR states CI green including integration and end-to-end tests.
- Sonar: landing says 0; re-read 2026-12-14 gives 0 issues and 0 hotspots for pull request 995. Agrees.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled (annotations, defects, watches, hand-off note)
- [x] PLAN-04's requirement-id sentence updated (`CLIENT-37` is now taken)
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Profile `default`: recorded here, none staged without the operator's word.

- L3-1 (login cancellation): reported to the operator. It bears on PLAN-08, which consumes the store at the callback.
- L3-2, L3-3, L2-1 and the best-practices checklist gap: kept here.
- ADR candidate offered by the plan ("a bounded store of security state never evicts another owner's live entry to
  make room"): no file created; the operator decides.
- Candidate lessons: 14, disposed (`epic.md` Decisions, 2026-12-14).
