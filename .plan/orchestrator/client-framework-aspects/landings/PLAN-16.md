# Landing Analysis: PLAN-16 — Module residuals container (validation, benchmarking, client discovery)

epic: client-framework-aspects
workstream: WS-05
pr: #977 (https://github.com/cuioss/TokenSheriff/pull/977), merged through the merge queue as `42f5d9ec` (parent `7db2aa9a`)

> Landing record for one shipped plan. Written by `analyze` (inbox scan, message
> `plan-16-module-residuals-013.md`, `landing-check complete: true`) after the claims were checked against git, the
> PR and the merged code.

## Deliverable Fidelity vs Spec

| # | Deliverable | Verdict | Evidence (at `42f5d9ec`) |
|---|-------------|---------|--------------------------|
| 1 | `AccessTokenCache` Javadoc | shipped, wider than specified | both phrases gone; the Javadoc now also says a DPoP or custom-rule rejection refuses one request and does not evict (matches `AccessTokenValidationPipeline.java:173-195`) |
| 2 | Validation documentation | shipped, one item partial | `architecture.adoc:36` names max token age; "bounds token parts only" gone. **ADR-0017's readiness passage is still ONE sentence** (`:21-26`, joined by ", and"); facts unchanged |
| 3 | Benchmarking documentation | shipped | `local-testing.adoc`, `performance-scoring.adoc:136` (EWMA and badge baseline, verified against `ReportDataGenerator`), `README.adoc` |
| 4 | `JfrBenchmarkRunner` and `jmh.*` | shipped as "fixed values win, code kept" | rule stated in `benchmarking/doc/JFR-Instrumentation.adoc:112`; no test pins the fixed values |
| 5 | Endpoint drift guard | shipped | `DiscoveryResolver.checkedEndpoints` (`:289-299`), `EndpointSchemeCoverageTest` (`:67-74`) |
| 6 | Requirement-id guard follow-ups | shipped | `.svg` scanned with range labels, xref target check, prefix-less and wrapped shorthand, fall-through test; split into `RequirementIdIntegrityTest` (230), `RequirementIdSourcesTest` (389) and the helper `RequirementIdSources` (598) |
| 7 | COMMONS sub-id sentence | shipped | `doc/commons/requirements.adoc:334` |

Lane facts: 7/7, functional review 7 met / 0 with residuals, code review 0 blocking / 3 advisory, `cleanup_owed=false`.

## Three-Layer Analysis

Read by one read-only `execution-context-level-3` leaf (`orchestrator.analyze`), because reading a 13-file diff
including a regex parser is the depth the dispatch rule exists for. The leaf's one Bash call to `resolve-workflow`
was refused by the permission classifier; it read the standard from the plugin cache instead and did not work around
the refusal. The orchestrator re-read: ADR-0017 `:19-26`, `RequirementIdSources.java:325-335`, `:355-368`, `:495-503`,
`EndpointSchemeCoverageTest.java:96-104`, `DiscoveryResolver.java:286-292`, and the PR #977 body's size reason.

**Verdict line:** L1 findings (2 minors), L2 findings (minors), L3 findings (guard false negatives, minors; no blocker).

### Layer 1 — Specified

- The deliverable 1/2 premise that a DPoP or custom-rule rejection ends the cache window is false: the hit path never
  removes the entry. The lane corrected the docs to match the code, which goes beyond deliverable 1's "nothing more".
  Correct by the code; recorded here.
- Deliverable 5 says "record components", but `ProviderMetadata` is a `@CompiledJson` class with public fields. Claim 9
  already carries `contradicted` (cleanup), which outranks this reading; nothing persisted.
- The spec cites `SCANNED_EXTENSIONS` at both `:69` and `:65`, and pins other line references to `1022071f`.
- No claim verdict was persisted: every finding either matches a claim already `corroborated` (equal strength) or
  addresses deliverable text, not a Claim Label.

**Layer 1 verdict:** findings, 2 minors.

### Layer 2 — Implemented

- Every deliverable traces to code or documents. Deliverables 5 and 6 have tests that can fail. No touched file is
  unexplained. Extra, verified-correct claims were added in deliverables 2 and 3.
- Minors:
  - ADR-0017 is half split (Done-when "two sentences" only partly met);
  - `shouldReportMissingLabelForIncompleteCheckedSet` exercises the test's own helper, so it cannot fail on a
    production regression (the real guard is `shouldCheckEveryUrlValuedField`);
  - the guard Javadoc names the left-out file kinds only generically (not `.puml`, `.properties`, `.yml`, `.json`, `.xml`);
  - lane advisories confirmed: `DiscoveryResolver` Javadoc still calls `ProviderMetadata` immutable (`:49-50`) and
    claims the set is every URL-valued public field, which `issuer` is not; the suffix-only filter does not match the
    test name;
  - two added claims are not shown by reading: "non-JSON `jmh.result.format` fails report generation" and "an unknown
    DSL-JSON property skips `maxStringLength`".

**Layer 2 verdict:** findings, minors only.

### Layer 3 — Correct

No blocker. The guard has false negatives that let a stale id or link pass (reported to the operator this turn, per
profile `default`):

- **L3-1 shorthand separators** (`RequirementIdSources.java:331-332`): only `,` `/` `&` `and` `or` directly after an
  id. `ID-25, and -26`, `ID-25; -26`, `ID-25 to -26` pass; an en-dash range is not parsed as a range.
- **L3-2 wrapped shorthand in comments** (`:366`): the continuation line is joined after `strip()`, so a Javadoc
  `* -27` or `// -27` continuation never matches. Markdown quote or list leaders likewise.
- **L3-3 xref targets** (`:500-501`): only targets ending in `requirements.adoc`, or none, are checked against the
  linked document. `xref:…/security-reference.adoc#ID-5[]`, `link:` and `<<doc#ID,…>>` are checked against the
  prefix's own catalog only.
- **L3-4 drift-guard filter** (`EndpointSchemeCoverageTest.java:102`): only `String` fields whose JSON name ends in
  `_endpoint` or `_uri`. A field without an explicit JSON name, a non-`String` URL field or `service_documentation`
  is never required.
- **L3-5 comma items after a range also match prose** (`:462`): `ID-1..3,500 ms` reads as ID-500 (a false positive).
- **L3-6 nullness**: `checkedEndpoints` returns `Map<String, String>` holding nulls in a `@NullMarked` package
  (`DiscoveryResolver.java:289`); runtime-safe.

**Layer 3 not shown by reading:** `./mvnw verify`, the AsciiDoc build, Sonar, and whether `java.io.tmpdir` could sit
under a repository root (`repositoryRootFallsBackToStart`).

**Layer 3 verdict:** no defect in production code; guard false negatives (minors).

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| Test class at or under 500 lines, or PR-body reason | conforms | test classes 230/389/121; the 598-line helper `RequirementIdSources` has its reason in PR #977 body |
| Splitting is a pure move (advice) | deviates | split by role with new tests in the same PR (advice, not a gate) |
| Parameterized tests for 3+ variants | deviates | `RequirementIdSourcesTest` packs order, shorthand and dangling cases into `assertAll` methods |
| JSpecify | deviates | L3-6 |
| CuiLogger | conforms | no new logging |
| Ids frozen; docs change no behaviour | conforms | only `commons/requirements.adoc:334` sentence; production diff is Javadoc plus a behaviour-preserving extraction |

## Minors kept here (no deliverable)

All L1/L2 minors and L3-1 to L3-6. Profile `default`: minors stay in the landing record. L3-1 to L3-4 are the
same family as the retired guard-reach Open Defect: the next requirement-id change or a new discovery field could
slip through again. The operator decides whether they become a small validation-test plan.

## Metrics and Anomalies

- Tokens: 24,233,448 (`claude-sonnet-5-5`, effort low, plan-marshall 0.1.2253; the model stamp is self-reported).
- Duration: 19,244 s wall time (about 5 h 21 min).
- Anomalies: one code-review loop-back (TASK-10 pushed a test class past 500 lines, TASK-12 split it); the pre-commit
  build reverted narrowed `throws` clauses (lesson `2026-12-08-08-001`); a CodeRabbit walkthrough edit reopened a
  finding after a PR-body edit; the post-merge `checks wait` blocked 600 s on the JMH benchmark run.

## Routing and Merge Behavior

- Review: re-read with `runbook_lane review-gate --pr-number 977` at 2026-12-08T08:06Z, after the merge
  (2026-12-07T21:20:20Z): `unresolved_review_threads=0` (landing 0, equal), `review_body_findings_total=0` (landing 2).
  The difference rests on records that predate the merge, so it is `undecidable`. The gate also reported
  `thread_concern_remains` for thread `PRRT_kwDOOA6qMM7Az44s` (`architecture.adoc`, `maxStringLength`): the thread is
  resolved and outdated, and the reply names fix commit `7cda5ae`; no open concern. `review_body_findings_handled=2`
  is not re-verified.
- Neither bot re-reviewed the final head `12ac00f6` (CodeRabbit hourly quota); participation was met at an earlier head.
- CI/merge: green, merged through the merge queue, no rebase. PLAN-17 (concurrent) collided on
  `doc/validation/architecture.adoc` as the emit gate predicted (1 file); PLAN-17 rebased onto this merge.
- Sonar: `sonar_open_new_issues=0` (lane read).

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr` (977), `landing`, `plan_marshall_plan_id` stamped
- [x] Open Defect "Requirement-id guard reach" retired: deliverable 6 shipped (`.svg`, range labels, shorthand); the
      remaining false negatives are L3-1 to L3-3 above
- [x] residual table in `epic.md` § Open Defects: PLAN-13 guard follow-ups and PLAN-15 rows carried by PLAN-16 are
      discharged
- [x] candidate lessons -001..-012 dispositioned (see `epic.md` § Decisions 2026-12-08)
- [x] resume anchor and `queue-view.md`

## Follow-Ups

Profile `default`: no follow-up becomes a spec without the operator's word.

- L3-1 to L3-4 (guard and drift-guard false negatives), the ADR-0017 second sentence, and the `DiscoveryResolver`
  Javadoc wording: candidates for a small validation/client test plan, on the operator's word.
