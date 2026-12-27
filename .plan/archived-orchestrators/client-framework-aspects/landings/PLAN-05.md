# Landing Analysis: PLAN-05 — `token-sheriff-session` module, record, store, deadlines

epic: client-framework-aspects
workstream: WS-03
pr: #998 (merge `16c6d8c7`, 2026-12-15)

## Deliverable Fidelity vs Spec

Corroborated against git (`16c6d8c7`, 44 files), the PR (merged) and the merged code. The module carries `SESSION-1` to
`SESSION-3` and the log range `TokenSheriffSession-*` (ids 1, 2, 100, 101).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 module scaffold | shipped-as-specified | `pom.xml:29`, `bom/pom.xml:63-72`; session pom with `token-sheriff-parent`, release 21, allowed dependencies only; no `META-INF/native-image`, with a stated reason (`architecture.adoc:260-264`) |
| 2 record and store | shipped-as-specified | `SessionRecord` without tokens; 256-bit `SecureRandom` handle (`SessionHandle.java:55`), `MessageDigest.isEqual` compare (`:127`); in-memory two-index store, final non-SPI class (`InMemorySessionStore.java:117-120`) |
| 3 deadlines, bind and persist | shipped-as-specified | injectable clock; `replaceIfCurrent` gives written / gone / superseded and never creates (`InMemorySessionStore.java:379-399`); `bind` refused at the bound (`:188-196`) |
| 4 tests | shipped, evidence limit | concurrent bind at the bound (`ServerSessionBindingTest.java:311-340`), persist after end / reissue (`:363-440`), idle versus absolute expiry (`SessionDeadlineTest.java:100-189`); "fails at `9c242518`" is not shown by reading |
| 5 documentation set | shipped, one overclaim | `doc/session/` requirements, architecture, threat model; log rows `LogMessages.adoc:261-270` equal `SessionLogMessages.java`; see L3-6 and L3-3 for statements the code does not bear out |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf (`execution-context-level-3`) — reason: one landing, and reading the new concurrent
  store is the depth the dispatch rule names. The leaf reported one boundary slip: a `git diff` over a pathspec that included
  `.plan/project-architecture/_project.json` showed one hunk before it applied the no-`.plan/` rule; it wrote nothing.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings. No blocker and no major.
- **Re-read by the orchestrator:** `InMemorySessionStore.java:180-200`, `:285-330`, `:462-480`; `ServerSessionBinding.java:112-176`,
  `:300-345`; `SessionArchitectureTest.java:55-72`; `ClientArchitectureTest.java:58-66`; `threat-model.adoc:74-80`, `:110-119`;
  `architecture.adoc:272-279`; `bom/pom.xml:60-68`; the `16c6d8c7` file list. Not re-read, so leads: the lock-stripe and
  deferred-clear reading (exactly-once clear, no lock cycle, `InMemorySessionStore.java:499-570`,
  `ServerSessionBinding.java:371-426`), the constant-time and no-handle-in-logs reading, the expiry arithmetic, the index
  consistency, and the test line ranges named in the fidelity table.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 (minor) | the required rule "client and validation never depend on session" cannot fail: the Maven direction makes a session class unreachable from either classpath, so the ArchUnit rule documents the direction rather than guarding it | checked | refutes | `ClientArchitectureTest.java:61-65` |
| L1-2 (info) | the spec is consistent with `main`; the defaults (1 h, 30 min, 10,000, 10) match ADR-0033 Q4 | checked | confirms | `SessionConfiguration.java:59-68` (leaf; not re-read) |
| L1-3 (info) | the premises about API Sheriff's defaults, `TokenStore` as an SPI and Audit Notary's cookie concern other repositories | not_shown_by_reading | none | settled verdicts stand |
| L1-4 (info) | "BOM docs state opt-in" is met by an XML comment in the BOM only, with no documentation-page change | checked | confirms | `bom/pom.xml:63-67` |

No corpus verdict was rewritten: L1-1 matches no claim, and the settled verdicts on the cross-repository premises stand.

**Layer 1 verdict:** findings — 1 (minor); not shown by reading — 1

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1-5 | yes | yes (not run) | `.plan/project-architecture/_project.json` and `token-sheriff-session/enriched.json` (tooling metadata, named only in the PR body) | checked |

- **L2-1 (minor):** two tooling-metadata files under `.plan/project-architecture/` are in the diff and in no deliverable
  (`_project.json` re-read in the file list).
- **L2-2 (minor):** `ServerSessionBindingTest` is 940 lines and `InMemorySessionStoreTest` 860, over the 500-line guideline
  (acknowledged follow-up).
- **L2-3 (minor):** `ROTATION_FAMILY_CAP` restates the client engine's private 10,000 (`ServerSessionBinding.java:100`) and the
  tests read the constant itself, so drift is undetectable (acknowledged follow-up).
- **L2-4 (info):** the narrative's "no contending-thread test pins the lock ordering" is only partly true: a two-thread
  barrier-clock test of cross-stripe subject-changing re-issues exists (`ServerSessionBindingTest.java:490-551`).
- **L2-5 (info):** the narrative's six tests in "End of an expired session" is borne out (`:760-886`).
- **L2-6 (info):** the squash trailer names Claude Opus 5.5 and embeds the CodeRabbit block (routed to plan-marshall as `-084`).
- Not shown by reading: that the new tests fail at `9c242518`, the JaCoCo gate firing, `./mvnw verify`, CI, and Sonar zero.

**Layer 2 verdict:** findings — 6 (3 minor, 3 info); not shown by reading — 2

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 `reissue` replaces on presence alone, so a step-up built from a stale `ResolvedSession` overwrites a record a concurrent `persist` wrote | `InMemorySessionStore.java:292-318` | a step-up resolved before a refresh or a group removal, written after it | the older record comes back, removed groups included; `T-STALE-RECORD` is listed as mitigated and names `persist` only (`threat-model.adoc:110-118`) | minor |
| L3-2 `reissue` and `persist` find the session by creation order only, so a `ResolvedSession` taken under a handle a re-issue already retired can still mint a new valid handle | `ServerSessionBinding.java:318-330` | a snapshot held across a re-issue | a handle the caller no longer holds is replaced by another; the session is not hijacked, but retirement is not final for the snapshot's holder | minor |
| L3-3 a `persist` or `reissue` whose replacement carries a different `iss` or `sub` moves the session and ends the new subject's oldest live sessions | `InMemorySessionStore.java:292-318` (Javadoc: "applies the new subject's per-subject bound first") | a refresh whose record carries another subject | contradicts `threat-model.adoc:77-78` ("No live session of another subject is ended for it") and `architecture.adoc:133-134`; no rule rejects an identity change | minor |
| L3-4 every `bind` refused at a full store runs a full scan of up to 10,000 entries under the one global monitor | `InMemorySessionStore.java:188-196`, `:466-474` | a login flood against a store full of live sessions | every resolve stalls behind each refused bind; O(n) per refusal | minor |
| L3-5 `SESSION_TOTALS_BY_MANAGER` only grows | `ServerSessionBinding.java:117`, `:168-172` | many short-lived bindings over one long-lived manager | the combined total passes the manager's rotation cap and `TokenSheriffSession-100` fires although no binding is live | minor |
| L3-6 `session_slices_are_free_of_cycles` matches one slice only (pattern `session.(*)..` yields `internal`), so it cannot fail, yet `architecture.adoc:276-277` cites per-package slices as cycle-free; only the layers rule has a negative control | `SessionArchitectureTest.java:64-67` | any cycle between the root package and `internal` | a rule that reports nothing; a documentation claim it does not support | minor |
| L3-7 deadlines follow the injected `Clock`; the default is `Clock.systemUTC`, a wall clock | `ServerSessionBinding.java:133` (leaf; not re-read) | a clock step | sessions shorten or extend | info |

Read and found sound (leaf, not re-read): each ended session is cleared exactly once and no clear is lost; no lock cycle and no
clear under the store monitor; per-subject eviction picks the oldest by creation counter and a bind racing a sweep is
serialised by the monitor; the 256-bit handle is compared in constant time and neither the handle nor the internal id reaches a
log, `toString` or exception; expiry saturates at `Instant.MAX`; both indexes stay consistent on every end path, a
subject-changing re-issue included; the module compiles for Java 21 with no unnamed variable.

**Layer 3 not shown by reading:** the `session-lifecycle-coverage-check` in `token-sheriff-session/pom.xml:160` (three classes,
no drift guard and no recorded negative control; whether it binds), the build, the tests and Sonar.

**Layer 3 verdict:** findings — 7 (6 minor, 1 info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` | at most 100 files per PR | conforms | 44 files |
| `AGENTS.md` | `CuiLogger` / `LogRecord`, module prefix and range, no `ApiSheriff-*` ids | conforms | `SessionLogMessages.java` (leaf; not re-read) |
| `AGENTS.md` | JSpecify and Lombok | conforms | leaf; not re-read |
| `AGENTS.md` | tests of at most 500 lines | deviates (minor) | L2-2 |
| spec | allowed dependencies only; no Quarkus, Vert.x, CDI or Servlet | conforms | session pom (leaf; not re-read); the rule has no negative control |
| spec | `SessionArchitectureTest` enforces framework-agnostic, published packages only, cycle-free slices | deviates (minor) | L3-6; the layers rule substitutes and has a negative control |
| spec | client and validation never depend on session | conforms | rules exist, and cannot fail by construction (L1-1) |
| spec | Java 21 baseline | conforms | release 21; no unnamed variable (leaf) |
| spec | API Sheriff and Audit Notary untouched | conforms | the diff touches TokenSheriff paths only (leaf) |

## Minors kept here (no deliverable)

L1-1, L2-1 to L2-3, L3-1 to L3-7 above, plus the lane's own follow-ups: a few published docs do not say that a changed
subject ends the new subject's sessions (L3-3); `doc/developer/test-impl-mapping.adoc` lags the newest tests; the README module
table and `AGENTS.md` project structure do not list the new module.

## Metrics and Anomalies

- Tokens: 53,669,668 (a floor: the token population is mixed). Duration: 138,991 s (about 38.6 h; the plan was parked for
  long stretches). Model `claude-sonnet-5-5` (self-reported), effort unknown, plan-marshall 0.1.2253.
- Anomalies: a late CodeRabbit Major finding on `end(handle)` of an expired session cost a fix task and a full re-run of review
  and gate (routed to this repository as lesson `2026-12-15-17-008`); the merge gate refused once for two pending 5-execute
  scope-creep warnings (routed to plan-marshall as `-085`); an edited CodeRabbit walkthrough reopened its finding three times
  (`-086`); the squash trailer is wrong (`-084`).

## Routing and Merge Behavior

- Review: the landing reported `unresolved_review_threads=0` and `review_body_findings_total` / `_handled` as `unknown`.
  `review-gate --pr-number 998`, read 2026-12-15, gives 0 unresolved, 0 body findings, 0 handled. The `unknown` was an
  unobserved fact, and the re-read settles it at 0; nothing contradicts the landing.
- CI/merge: merge queue (`16c6d8c7`); the landing says 22 checks green at `b2c7d160`.
- Sonar: landing says 0 issues and 0 hotspots at `b2c7d160`; the pull request can no longer be read after the merge (hotspots
  404, issue search empty). Not re-verified; the lane's figure stands.
- `landing-check`: `complete: false` for `effort`, `review_body_findings_total`, `review_body_findings_handled`.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing` stamped (`plan_marshall_plan_id` was already stamped)
- [x] `epic.md` narrative reconciled
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Profile `default`: recorded here, none staged without the operator's word.

- L3-1 to L3-6 (minor): reported to the operator in the same turn. L3-1 and L3-3 bear on PLAN-06 and PLAN-07, which wrap
  `SessionBinding` for step-up and refresh.
- Candidate lessons: 5, disposed (`epic.md` Decisions, 2026-12-15).
