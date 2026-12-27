# Landing Analysis: PLAN-06 — `token-sheriff-session`: login, refresh, termination, ended event (SESSION-4 to SESSION-7)

epic: client-framework-aspects
workstream: WS-03
pr: #1009 (https://github.com/cuioss/TokenSheriff/pull/1009), merged through the merge queue as `f11ca9a7`

> Landing record for one shipped plan. Written by the `analyze` verb (inbox scan, message
> `session-lifecycle-and-termination-008.md`) after checking the lane's claims against git, the CI abstraction and
> the merged code. The plan's own report is a lead, not a fact.

## Deliverable Fidelity vs Spec

Spec: `plans/PLAN-06-session-lifecycle-and-termination.md`. Evidence: the diff `3780f5a1..f11ca9a7` (48 files, +7586 −692),
read by one read-only leaf; the orchestrator re-read every point marked "re-read" below at its `file:line` on `f11ca9a7`.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. SESSION-4 and SESSION-6 termination paths | shipped-as-specified | `ServerSessionBinding.java:245-254` (`bindReplacing`), `:329-342`, `:345` (`endAll`); `InMemorySessionStore.java:490-504` over the shipped CLIENT-35 `BySession`/`BySubject` selector; `SessionLogout.java:83-93` ends first, then runs `LogoutStep` (re-read); boot notice `:204` unchanged from #998 |
| 2. SESSION-5 refresh coordination | shipped-modified | Refresh goes through the new `TokenLifecycleManager.refreshBearer` (`TokenLifecycleManager.java:805`, re-read), not `refresh`; DPoP sessions excluded (`SessionRefreshCoordinator.java:282-285`, re-read); bounded back-off `:755-764` (re-read); no `switch` over `RefreshFailureClassification.Kind` in the module (ArchUnit `SessionArchitectureTest.java:78-83`) |
| 3. SESSION-7 session-ended event | shipped-as-specified | `SessionEndedListener.java:57`, `SessionEndCause.java:31-64` (the six spec causes), one report per removal `InMemorySessionStore.java:590-596`, throwing listener isolated `ServerSessionBinding.java:790-804` (re-read) |
| 4. Tests | shipped-as-specified | logout beating refresh `SessionLifecycleConcurrencyTest:142`; single-flight `:172`; back-channel by sid and sub `SessionBackChannelTerminationTest:115,137` with a positive control `:182`; one event per cause `SessionEndedEventPerCauseTest:123`; all 10 disposition rows `SessionRefreshDispositionTest:214-344` |
| 5. Requirements, specification, threat model, mapping | shipped-as-specified | `doc/session/requirements.adoc:134,153,236,254`; `threat-model.adoc:198-219`; `test-impl-mapping.adoc:328-402`; `LogMessages.adoc` `TokenSheriffSession-3` and `-102` |
| (not in spec) PLAN-05 L3-1 to L3-3 | added by operator decision | `InMemorySessionStore.java:348-349` compare-and-set on record and handle generation, `:427-428`, `requireSameIdentity :444-448` (all re-read); `SessionWriteIntegrityTest:76-153` pins all three |
| (not in spec) `token-sheriff-client` and `token-sheriff-validation` | added-unplanned, operator-approved | `refreshBearer` and its single-flight (`TokenLifecycleManager.java:805-859`, `:949-966`), `RefreshBearerTest`, two client docs; `TokenBuilder.java:247-258` (`amr` array of strings now maps to a string list; re-read) |

Done-when: (c) holds, no `switch` over the classification kind and the module consumes the disposition table, the logout step
and CLIENT-35. (b) holds trivially for the new APIs, which cannot compile at `3780f5a1`; only `SessionWriteIntegrityTest`
discriminates by assertion. (a) a green `verify` and (d) the Sonar read are the lane's claims and were not re-run (see Metrics and Routing).

## Three-Layer Analysis

The landing was read on three layers by one read-only leaf, and the orchestrator re-read every point recorded as
`checked` below that it names as re-read before writing it. The reading is **by reading, no build, no test run, no write**:
what only a run could show is tagged `not shown by reading`.

- **Dispatch:** one read-only leaf per landing (`execution-context-level-3`, `orchestrator.analyze`) — reason: reading 48 files of merged code across three modules is the depth the dispatch rule exists for, and the landing is the epic's largest so far.
- **Verdict:** layer 1 findings (2, both minor as rated here); layer 2 findings (3 minors); layer 3 findings (7 minors, no blocker, no major) —
  nothing is `not shown by reading` except the build, Sonar and run-dependent points listed below.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | Spec: "`token-sheriff-client` is consumed, unchanged" (Dependencies and Sequencing). The client gained public `refreshBearer`, a shared single-flight and a capture decline (+98 lines), and validation `TokenBuilder` changed too; the spec named neither as touched. The leaf rated it major; **rated minor here**: the operator chose the change ("Change the client now"), criterion D4.C1 was reworded with approval, and the PR body states it. The finding is that the spec premise was wrong, not that the landing was | checked | refutes | `TokenLifecycleManager.java:805` (re-read), `TokenBuilder.java:247-258` (re-read) |
| L1-2 | Spec: "`refresh()` is plain-bearer only, so a DPoP session fails closed". Incomplete: `refresh()` sent the token request first and failed closed only afterwards, burning the refresh token; there was no DPoP route. The landing resolves the spec's "state the route or exclude" by exclusion plus the new engine method | checked | refutes | `TokenLifecycleManager.java:949-962` (re-read), `SessionRefreshCoordinator.java:282-285` (re-read) |
| — | C5 (hypothesis: CLIENT-35, -38, -39 landed in the specified shapes) | checked | confirms | `BackChannelLogoutHandler.java:49`, `RefreshDisposition.java:85`, `LogoutStep.java:73` |
| — | C1 to C4 (API Sheriff and Audit Notary claims) | not_shown_by_reading | none | external repositories; the stamps from 2026-12-14 stand |

**Layer 1 verdict:** findings — 2 (both minor). No verdict is persisted: L1-1 and L1-2 name no corpus claim of a staged spec, and
C5 already carries `corroborated` (an equal-strength confirmation persists nothing).

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `ServerSessionBinding.java:245-254`, `SessionLogout.java:83-93` | `SessionLoginReplacementTest:81,105`, `SessionLogoutTest:125`, `SessionBackChannelTerminationTest:115,137` | none | checked |
| 2 | `SessionRefreshCoordinator.java:240-411`, `:755-764` | `SessionRefreshCoordinatorTest`, `SessionRefreshInterleavingTest`, `RefreshBearerTest:79,101,121,160` | out-of-surface client and validation files (explained, see L1-1) | checked |
| 3 | `SessionEndedListener.java:57`, `InMemorySessionStore.java:550-564` | `SessionEndedEventPerCauseTest:123`, `SessionLifecycleConcurrencyTest:265` | none | checked |
| 4 | — | all named cases present | none | checked |
| 5 | `doc/session/*`, `test-impl-mapping.adoc:328-402` | none executes the docs | `doc/README.adoc` and three JavaDoc-only edits (explained), formatter-only edits in `SessionDeadlineTest` and `SessionHandleTest` | checked |

| Finding | Claim | Verdict | Evidence |
|---------|-------|---------|----------|
| L2-1 | The narrative says "the pom gates eight classes". The pom has **nine** `include` entries and both docs list the same nine; the narrative count is wrong, pom and docs agree | checked, refutes | `token-sheriff-session/pom.xml:173-185` (re-read) |
| L2-2 | The narrative names three test classes over 500 lines. The tree has **five**: `SessionRefreshCoordinatorTest` 1069, `SessionRefreshInterleavingTest` 603 (new, not named), `SessionRefreshDispositionTest` 530, `InMemorySessionStoreTest` 939 (grown from 860, not named), `ServerSessionBindingTest` 814 (shrank). `AGENTS.md:172-176` wants a PR-body reason for each created or grown class | checked, refutes | line counts re-read; the PR body names three of the four created or grown classes and omits `SessionRefreshInterleavingTest` |
| L2-3 | The advisory "a cycle rule that cannot fail yet" holds: the per-package rule's pattern yields one slice; the effective rule is the layers rule (`:97-99`, with a negative control). `architecture.adoc:520-526` says "the per-package slices are free of cycles", which overstates it. This is PLAN-05 L3-6, still open | checked, confirms | `SessionArchitectureTest.java:68` |

**Layer 2 verdict:** findings — 3 (all minor). The code-trace verdict for every deliverable is clean.

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `SessionRefreshCoordinator.java:35` | any refresh that patches `sid`/`acr` | The module imports `validation.pipeline.NonValidatingJwtParser`, whose JavaDoc says "internal to Token-Sheriff and not part of the public API" (`NonValidatingJwtParser.java:129`, re-read). `architecture.adoc:515` states "published packages only"; the ArchUnit rule bans only `..internal..` package names, so the dependency passes unnoticed. The `amr` typing gap was closed in `TokenBuilder`, but `sid`/`acr` are patched by a second JWT decode here | minor |
| L3-2 | `SessionRefreshCoordinator.java:401-405` | three superseded record writes in a row | `applyClaims` returns `REFRESHED` and drops the new groups without keeping them for retry (`keepUnwritten` is reached only on an exception). A group removed at the IdP can stay in the record until a later refresh. Documented as a residual window | minor |
| L3-3 | `SessionRefreshCoordinator.java:471,487` | a refreshed ID token with no `groups`, or a groups mapper that yields a string | The record's groups are emptied: fail closed, but an availability effect. Matches the spec's "groups from the refreshed ID token"; documented | minor |
| L3-4 | `SessionRefreshCoordinator.java:277` | an IdP that returns no `expires_in` | A success clears the back-off and sets none, and `refreshDue` is true whenever expiry is unknown (`ServerSessionBinding.java:416-422`, re-read), so every sequential `refreshIfDue` redeems the refresh token again. Concurrent calls collapse through single-flight; scheduling is the caller's, so this is amplification, not a defect | minor |
| L3-5 | `TokenLifecycleManager.java:830-834` | a `refresh()` caller that joins an in-flight `refreshBearer` which declined a DPoP bundle | gets `Optional.empty()` instead of a refresh, and empty is also the "session removed" signal. Documented; very narrow (a bundle swapped to DPoP between the coordinator's read and the capture) | minor |
| L3-6 | `SessionLogout.java:89` | a handle naming no live session, or a session without tokens | returns `LogoutResult(null, null)`: no IdP end-session redirect, so a user whose local session expired while the IdP session lives gets no IdP logout from this call. Documented (`SessionLogout.java:36-41`); a design trade-off | minor |
| L3-7 | `SessionRefreshCoordinator.java:142`, `ServerSessionBinding.java` | — | `SessionRefreshCoordinator` is 774 lines (orchestration, back-off, retry bookkeeping and about 250 lines of claim parsing in `RefreshedClaims`), `ServerSessionBinding` 928, the coordinator's class JavaDoc carries about 80 lines of caveats. Maintainability (SRP), no functional defect found | minor |

Held, with the point re-read: the unwritten-claims map is bounded at 10,000 sessions with 2 entries each (`:704-718`, re-read); the back-off bound holds because purge, size check and insert are one synchronized step (`:755-764`, re-read; at the cap with no passed entry a refusal is simply not throttled); listener and token-clear failures are isolated as `FutureTask` failures including `Error` (`ServerSessionBinding.java:790-804`, re-read), so the store's report loop is never interrupted; the lock order (one session stripe, then the store monitor, ends reported after leaving the monitor, events under a lock deferred) was traced without a second session lock; the DPoP guard takes the constraint check and the refresh token from the same `tokenStore.retrieve` under the grant lock (`TokenLifecycleManager.java:949-962`, re-read); the `amr` change is narrow: only key `amr`, only a JSON array of strings, only when no mapper is configured, and it applies to every token `TokenBuilder` maps (consumers outside this repository, API Sheriff for one, were not inspected).

**Layer 3 not shown by reading:** (i) whether the nested-class JaCoCo includes (`ServerSessionBinding.TokenCustody`, `.ClearCapture`, `SessionRefreshCoordinator.RefreshedClaims`) actually bind, and whether any include is an empty gate: only a clean `verify` with the negative control the pom comment demands could show it, and no guard exists (open advisory); (ii) real interleavings (logout against refresh, single-flight, the three `RECORD_WRITE_ATTEMPTS`) and the flakiness of the thread-based tests; (iii) the worst-case heap of the unwritten-claims map (not computed).

**Layer 3 verdict:** findings — 7 (all minor); not shown by reading — 3.

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| AGENTS.md:156 | `CuiLogger` as `private static final LOGGER` | conforms | `SessionRefreshCoordinator.java:144`, `ServerSessionBinding.java:131`, `InMemorySessionStore.java:116` |
| AGENTS.md:157-161 | `LogRecord` for INFO/WARN, ranges, `%s` only | conforms | `SessionLogMessages.java` INFO 3, WARN 102 |
| AGENTS.md:160 | every log message documented in `doc/LogMessages.adoc` | conforms | `-3`, `-102` present, `-101` updated |
| ADR-0033 Q12 | JSpecify `@NullMarked` on every package | conforms | `session/package-info.java:51`, `session/internal/package-info.java:31` |
| ADR-0033 Q12 | framework-neutral: no Quarkus, Vert.x, CDI, jakarta | conforms | rule `SessionArchitectureTest.java:44-55` |
| Spec Done (c) | no `switch` over `RefreshFailureClassification.Kind` | conforms | `SessionArchitectureTest.java:78-83` |
| Spec standing constraint | never revoke on back-channel termination | conforms | `InMemorySessionStore.java:490-504`, `SessionBackChannelTerminationTest:132,159` |
| ADR-0033 Q5, `architecture.adoc:515` | build only on published client and validation packages | **deviates** | L3-1 |
| AGENTS.md:172-176 | test class at or under 500 lines when created or grown, else a PR-body reason | **deviates** (reason incomplete) | L2-2; `@Nested` is used in all four |
| AGENTS.md:189-193 | parameterized tests for 3+ similar variants | **deviates** (style) | `SessionRefreshDispositionTest.java:214-344`: 10 row methods, 6 with the same arrange/assert shape |
| AGENTS.md:168-170, `pom.xml` | per-class JaCoCo gate binds the lifecycle classes | not_shown_by_reading | Layer 3 note (i) |

## Minors kept here (no deliverable)

The default profile keeps minors and infos in the landing record and does not chase them. The seven layer-3 minors, the three
layer-2 minors and the two layer-1 minors above stay here, and the three layer-3 defects with an operator-visible effect (L3-1,
L3-2, L3-4) are named in the turn's report.

| Finding | Severity | File:line |
|---------|----------|-----------|
| L1-1, L1-2 | minor | `TokenLifecycleManager.java:805`, `:949-962` |
| L2-1, L2-2, L2-3 | minor | `pom.xml:173-185`, test classes, `SessionArchitectureTest.java:68` |
| L3-1 to L3-7 | minor | see Layer 3 |
| 13 code-review and 18 functional-review advisories | advisory | not itemised by the lane; named only by theme in its report |

## Metrics and Anomalies

- Tokens: 177,377,876 (the lane's figure; `unknown` per phase).
- Duration: 189,621 s of wall time (about 52.7 hours, 2.2 days).
- Anomalies: **every loop-back budget was spent** — code-review 6 of 6 (one round granted by the operator), functional-review 5 of 5, wait-region triage 3 of 5 — and the plan still shipped with 13 code-review and 18 functional-review advisories open. 12 functional-review findings were `false_self_report` (stale sentences after fix tasks; lesson routed). `effort` is `unknown` in the landing facts (`landing-check` `complete: false`, `missing_keys: effort`). The lane says its post-merge CI wait timed out on "Run JMH Benchmarks"; the job **passed** (run 50685007256, 1583 s), so nothing is outstanding. The lane's account of the scope change is accurate: the spec said the client is untouched and it was not.

## Routing and Merge Behavior

- Review: CodeRabbit (one included review per hour) and Sourcery skipped. Re-read through `runbook_lane review-gate --pr-number 1009`: `unresolved_review_threads` 0, `review_body_findings_total` 0, `review_body_findings_handled` 0 (complete), `merge_allowed: true`, matching the landing's 0 / 0 / 0; no difference to classify. The handled count was not re-verified against the plan's findings store (the plan directory was not read).
- CI/merge: all 25 checks on the PR read `pass`, `skipping` or `neutral` (CodeRabbit), none failing, including `sonar-build` and the three Java builds. Merged through the merge queue; the squash message is GitHub's default queue message, not the title-summary-trailer form (the open operator decision on a repository default message, recurring here). Remote branch `feature/session-lifecycle-and-termination` is gone; `cleanup_owed=false` is consistent with it.
- Halt-answer provenance: not examined (no plan directory read).
- Sonar: the landing reports 0 new-code issues and 0 hotspots at head `614108ae`; the orchestrator did **not** re-read it (the Sonar project key was not found in the repository configuration). Recorded as the lane's claim, not re-verified; the `sonar-build` check passed. The 11 smells outside new code are not part of this plan.

## Reconciliation Actions

- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-06 --status shipped`
- [x] row `pr` stamped — `1009`
- [x] row `landing` stamped — `landings/PLAN-06.md`
- [x] row `plan_marshall_plan_id` stamped — `session-lifecycle-and-termination`
- [x] epic.md narrative reconciled: PLAN-05 L3-1 to L3-3 retired (fixed, re-read), L3-4 to L3-6 stay open, queue annotation for PLAN-06 and PLAN-07, Open Defects for L3-1/L3-2/L3-4 of this landing, a Watch for the missing security audit
- [x] resume anchor updated in `resume_anchor.md`
- [x] `queue-view.md` regenerated and committed with the row change
- [x] seven candidate-lesson messages dispositioned: four promoted (`2026-12-20-22-002` to `-005`), three routed to plan-marshall's `lessons-routing` (`client-framework-aspects-088` to `-090`)

## Follow-Ups

Routed under the epic's plan profile `default` (`standards/plan-profiles/default.md`, § Handling leftovers): no finding is staged, minors and
infos stay in this record, and layer-3 defects are reported to the operator in the same turn.

- **L3-1 (the internal-package import)** — Open Defect in `epic.md`; bears on PLAN-07, which will extend the same module. Staged only on the operator's word.
- **L3-2 and L3-4 (stale groups after three superseded writes; refresh amplification without `expires_in`)** — Open Defect in `epic.md`.
- **PLAN-05 L3-4 to L3-6** — still open and undecided; L3-6 is re-confirmed by L2-3.
- **No security-audit step ran.** `plan-marshall:recipe-security-audit` can be run on the merged change — a Watch in `epic.md`, operator's call.
- **ADR-0033's dated follow-up still says the session module "does not exist yet"** — folded into the PLAN-07 Watch/annotation as a documentation correction to carry; not staged.
- **Coverage guard for an include that matches no class** — open advisory of the plan; lesson `2026-12-20-22-005` records it; not staged.
