# Landing Analysis: PLAN-02 — Validation extension for Quarkus: build enforcement, configuration and request handling

epic: quality-report-2026-12
workstream: WS-04
pr: #1096 (merged 2026-12-29 as `3d3ae043`), first part #1094 (merged 2026-12-29 as `e0f5e886`)

> Written by the `analyze` pass of 2026-12-29 from the landing message `rb-02-quarkus-request-handling-001.md`, one
> read-only leaf over both merges, and the orchestrator's own re-read at `3d3ae043`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

24 of 25 deliverables built, in two pull requests (84 and 40 files); the 25th was already on `main`. None is open. Three
of them carry a major defect (Layer 3).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 to 3 (part A: `@BearerAuth` enforced at build time) | shipped-modified | `BearerAuthEnforcement`; the spec's premise on sub-resources was wrong, a scan for `new` was added. Defects L3-1 and L3-2 |
| 4 to 7 (access log) | shipped-as-specified | `CustomAccessLogFilter`, `PathGlob` and their tests |
| 8 to 12 (strict configuration) | shipped-as-specified | `ConfigurationGuard`, `ConfigValueParser`. Defect L3-3 |
| 13 to 15 (integration specs) | shipped-as-specified | `DpopSpecIT`; `ParSpecIT` removed |
| 16 to 18 (one validation, DPoP scheme, public origin) | shipped-as-specified | `BearerTokenRequestState`, `DpopSchemeRule`, VALIDATION-11.3 and 11.4 |
| 19, 21, 22 (cookie guard, `JsonWebToken`, `getName`) | shipped-as-specified | `TokenCookieGuard`, `EmptyJsonWebToken`, VALIDATION-11.6, row E10 |
| 20 (SC-5) | dropped, done before | #1087; `@Typed` read at `BearerTokenProducer.java:615` by the leaf |
| 23 to 25 (problem documents, no JSON provider, mapper challenge) | shipped-as-specified | `ProblemDocument`, `RejectionWithoutJsonProviderBootTest`, `ProblemDetailExceptionMapper` |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf for this landing — reason: 124 files of security code over two merges, and one
  landing's read must not share context with another's.
- **Verdict:** layer 1 not shown by reading (1 info); layer 2 findings (2 info); **layer 3 findings: 3 major, 1 minor.**
- **Re-read by the orchestrator:** L3-1 to L3-4 at their lines, and for L3-3 the bytecode of SmallRye Config 4.2.2. For
  L3-2 only the presence of ArC's `SubclassSkipPredicate.isOverridenByBridgeMethod` was seen; what it skips is the leaf's
  reading. None of the four was reproduced by a run.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 (info) | The spec expected that comparing with the registered beans finds a new sub-resource; the run refuted it, because RESTEasy registers such a class as a bean | not_shown_by_reading | none | `BearerAuthEnforcement.java:275` |

**Layer 1 verdict:** not shown by reading — 1

### Layer 2 — Implemented

Every deliverable traces to code and to a test by name; most test bodies were not read. No file of the diff is
unexplained.

| Finding | Unborne claim | Verdict |
|---------|---------------|---------|
| L2-1 (info) | The message says 83 and 39 files; the diffs have 84 and 40 | checked by the leaf |
| L2-2 (info) | The comparison of `htu` uses the raw path for every consumer of the library (`DpopProofValidator.java:508`); the message does not name it among the changes a consumer notices | checked by the leaf |

**Layer 2 verdict:** findings — 2

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `BearerAuthEnforcement.java:285-289` | a sub-resource locator that returns `new SubResource()` and is inherited from a superclass or an interface default method; `SubResource` is a bean with `@BearerAuth` | only the class file of the bean class itself is read, so the build passes, no interceptor runs, and the sub-resource answers without a token | major |
| L3-2 | `BearerAuthEnforcement.java:190-193, 415-433` | `@BearerAuth class UserResource extends Crud<User>` that overrides `create(T)` with `create(User)` | signatures are compared by erased types, so the generic method counts as unprotected and a valid application does not build | major |
| L3-3 | `ConfigurationGuard.java:156, 179-182` | a setting with a dash given only in a `.env` file, such as `SHERIFF_TOKEN_ISSUERS_DEFAULT_ISSUER_IDENTIFIER` | SmallRye lists the dotted name, the guard knows the names of the process environment only, and the application does not start ("Unknown Token-Sheriff property") | major |
| L3-4 | `CustomAccessLogFilter.java:239-242` | `GET /a%20-%3E%20200%20(1ms)` | spaces and punctuation stay, so a path can imitate the status and the duration inside its own log line; a new line cannot be forged | minor |

**Layer 3 not shown by reading:** the three major defects follow from the code and the libraries; a failing test for each
is still to be written. A profile variable (`_PROD_SHERIFF_TOKEN_…`) may fail like L3-3.

**Layer 3 verdict:** findings — 4

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `BearerAuth` Javadoc | the listed placements are enforced or refused | deviates | L3-1, L3-2 |
| AGENTS.md | broad catch only in a sanctioned form | conforms | `CustomAccessLogFilter.java:130-131`, listed there |
| AGENTS.md | LogRecords documented | conforms | `doc/LogMessages.adoc`; the heading still says 100-176 while 177 exists (note in PLAN-08) |
| AGENTS.md | a grown test class stays at or under 500 lines | not_shown_by_reading | `CustomAccessLogFilterTest` 595 to 628 lines |
| Spec | at most 100 changed files per pull request | conforms | 84 and 40 |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-4 above | minor | `CustomAccessLogFilter.java:239-242` |
| A private superclass method that shadows a secured interface default is refused wrongly (read) | minor | `BearerAuthEnforcement.java:390-403` |
| Port 0 is accepted as public origin (read) | info | `ConfigurationGuard.java:235` |
| The exemption of `Object` methods looks only at the annotations of the declared method, not at JAX-RS annotations from an interface (read) | minor | `BearerAuthEnforcement.java:108-109` |
| A generic default method, overridden through a bridge with fewer requirements (unverified) | minor | `BearerAuthEnforcement.java:189-193` |
| Not built, optional: the check of an `@Context JsonWebToken` parameter, and `BeanInfo.isProducerMethod()` | info | `TokenSheriffProcessor.java:640, 194-197` |

## Metrics and Anomalies

- Tokens: unknown. The runbook lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- Duration: not recorded.
- Anomalies: one integration run was killed for memory (exit 137) while the native image was built; the second was green.

## Routing and Merge Behavior

- Review: re-read on 2026-12-29: #1096 0 threads and 0 findings in review bodies, as the message says; #1094 0 threads
  and 15 body findings, handled count **not re-verified** because the dispositions are not kept. The message says no
  reviewer saw `427a07d1` (#1094) and `116a289d` (#1096).
- CI/merge: both merged through the merge queue; #1095 was merged into the second branch before it landed.
- Halt-answer provenance: eight questions at the start, answered by the user according to the message.
- Sonar: the message says 0. The re-read is `undecidable` (`head_revision_unavailable`), so the figure is unknown here.

## Reconciliation Actions

- [x] row `status`, `pr`, `landing` and `plan_marshall_plan_id` stamped
- [x] epic.md, `findings-disposition.md` and `open-decisions.md` reconciled
- [x] Open Defects opened for L3-1 to L3-3
- [x] resume anchor updated, `queue-view.md` regenerated

## Follow-Ups

Routed under `standards/plan-profiles/default.md`: no new plan without the operator's word; minor and info findings stay
here.

- L3-1 to L3-3: reported to the operator on 2026-12-29 and staged as PLAN-11 on their word.
- The message hands its residue to PLAN-10. PLAN-10 declares none of the classes concerned (`BearerAuthEnforcement`,
  `ConfigurationGuard`), so it is not folded there. The four rows on `BearerAuthEnforcement` and
  `ConfigurationGuard` went to PLAN-11; L3-4 and the two optional items stay in this record.
