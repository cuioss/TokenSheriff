# Landing Analysis: PLAN-20 — Cleanup: session module documentation, start script, step-up and refresh defects

epic: client-framework-aspects
workstream: WS-07
pr: #1030 (https://github.com/cuioss/TokenSheriff/pull/1030), merged through the merge queue as `b589e903`

> Landing record for one shipped plan. Written 2026-12-23 by the `analyze` verb (inbox scan, message
> `rb-20-session-and-script-cleanup-001.md`) after checking the run's claims against git, the CI abstraction and the
> merged code. The run's own report is a lead, not a fact. The plan was run with `/land-spec`.

## Deliverable Fidelity vs Spec

Spec: `plans/PLAN-20-session-and-script-cleanup.md`. Evidence: the diff `b589e903^..b589e903` (33 files, +1729 −111),
read by one read-only leaf.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Session module documentation | shipped-as-specified | `token-sheriff-session/README.adoc`, `token-sheriff-session/doc/README.adoc`; entries in `README.md`, `AGENTS.md`, `doc/README.adoc` |
| 2. Container start script | shipped-modified, reported | image choice, passed tag and passed `LOG_TARGET_DIR` as specified; write access is given to the files the containers write, not to their directories (L1-1) |
| 3. `max_age=0` step-up can succeed | shipped-as-specified | `StepUpResultVerifier.java:229-280,378-400`, `SessionStepUp.java:228,293-294` |
| 4. Retired handle is not reported gone | shipped-as-specified, one documented limit | `SessionRefreshOutcome.HANDLE_RETIRED`, `SessionRefreshCoordinator.java:252,270,289,299-312`; limit: L2-1 |
| (not in spec) nine files beyond the declared surface | added-unplanned, five of them named in the report | `StepUpHandler` with its test, `docker-compose.jfr.yml`, two files of the `run-benchmark-suite` skill, two client specification documents, the integration-test README, the new `StepUpResultVerifierStepUpStartTest` |

`StepUpResultVerifierTest.java` was declared and not touched; its tests are in the new class.

## Three-Layer Analysis

The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf (`execution-context-level-3`, `orchestrator.analyze`) — reason: 33 files of merged
  code across engine, session module and scripts is the depth the dispatch rule exists for.
- **Re-read by the orchestrator** at `b589e903`: L1-1, L2-1, L2-3, L3-1 to L3-8, and the spec's four premises at
  `e32fb276`. L2-2 and the per-test trace were not re-read and stand as the leaf's reading.
- **Verdict:** layer 1 findings (1 minor); layer 2 findings (3 info); layer 3 findings (4 minor, 4 info; no blocker, no
  major).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 | "Give that user write access to the log directory": the default log directory is the module's `target/`, which holds the native executable, so the wording would open it to every local user. The run was right to deviate | checked | refutes | spec deliverable 2; `start-integration-container.sh:39-79` |
| — | The four OBSERVED claims hold at `e32fb276` | checked | confirms | verdicts persisted on the spec |

**Layer 1 verdict:** findings — 1

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence |
|---------|-------|---------|----------|
| L2-1 | Only the handle retired by the latest re-issue is known. After two re-issues within one request a live session is still answered `GONE`. Narrower than the deliverable, documented in the Javadoc, not in the run's report | checked | `SessionRefreshOutcome.java:66-74`, `internal/SessionEntry.java:184-193` |
| L2-2 | Deliverable 2 has no automated test: image choice, `LOG_TARGET_DIR`, the application log and the refusal branches were shown by the run's manual starts only | checked by the leaf | `WellKnownRetryConfigSpecIT` reads only the probe's log |
| L2-3 | The report gives "398 of its 400 lines" as the reason for the new test class; the project's guideline is 500 lines. No effect | checked | `AGENTS.md:174-178` |

Every other deliverable traces to a test that can fail for the defect it names.

**Layer 2 verdict:** findings — 3

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `doc/session/architecture.adoc:665,674` | an integrator who builds from the sequence diagram | it stores no start instant and shows the four-argument `verify`, the form that refuses `max_age=0` as stale | minor |
| L3-2 | `doc/session/threat-model.adoc:236-241` | the provider's clock differs from the application's | `auth_time` is the provider's clock, the start is ours. Provider ahead and ignoring `max_age=0`: an authentication made shortly before the step-up is accepted. Provider behind, zero skew: a fresh one is refused and the transaction used up. The document names neither | minor |
| L3-3 | integration-tests `pom.xml:342,516` | `DOCKER_IMAGE_TAG=jfr` or the JFR overlay exported in the shell, a leftover `:jfr` image | the build makes `distroless`, the start honours the shell, and the integration tests run against the stale `jfr` image. The build executions pin the tag, the start executions do not | minor |
| L3-4 | `start-integration-container.sh:134-138` | `jfr` asked for, no such image | the message says to run `-Pintegration-tests`, which builds `distroless` only | minor |
| L3-5 | `start-integration-container.sh:67,74` | another local user can write to a caller-passed `LOG_TARGET_DIR` | a planted link is followed and its target emptied or made writable for everyone; the default `target/` is not exposed | info |
| L3-6 | `start-integration-container.sh:58-60,74` | a caller-passed directory with mode 700 | it stays searchable for everyone and its `quarkus.log` is writable for everyone; documented, accepted by the run and not by the operator | info |
| L3-7 | integration-tests `README.adoc:515` | the multi-IDP profile | the log is replaced there even while the application runs | info |
| L3-8 | `StepUpResultVerifier.java:278` | a custom verifier with its own rule for `max_age=0` in a form without the start | the rule is not reached; documented in the Javadoc and CLIENT-34 | info |

**Layer 3 not shown by reading:** whether a real provider's `auth_time` completes a `max_age=0` step-up (no integration
test redeems the code), and every container start.

**Layer 3 verdict:** findings — 8

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec Standing Constraints | framework neutrality; BFF modules, `bom` and quarkus parent pom untouched | conforms | diff stat, imports |
| spec Standing Constraints | no older authentication passes for `max_age` above 0 | conforms | `StepUpResultVerifier.java:233-236,274-276` |
| `AGENTS.md` Test Class Size | new classes at or under 500 lines | conforms | 374, 222, 213 lines (leaf) |
| `AGENTS.md` Logging | documented log messages | conforms | no log call added (leaf) |
| code and governing document agree | — | deviates | L3-1, L3-2 |

## Minors kept here (no deliverable)

All of the findings above stay here until the operator decides otherwise.

## Metrics and Anomalies

- Tokens: `unknown` (the run measured none), so the landing is incomplete on that key.
- Duration: not recorded. Model `claude-fable-5-2`, effort high, plugin 0.1.2314.
- Anomalies: PLAN-08 and this run broke each other's integration-test stacks several times. The compose project, image
  tags and ports are one per machine, and one run's `clean` removes the other's containers. One native build was killed
  for lack of memory.

## Routing and Merge Behavior

- Review: CodeRabbit. `unresolved_review_threads` 0, reproduced. `review_body_findings_total`: the run counts 6,
  `review-gate` re-read on 2026-12-23 reports 0 — `undecidable`, as for PLAN-07 (`client-framework-aspects-096`).
  `review_body_findings_handled` 6: not re-verified. Sourcery reviewed nothing (quota).
- Commits no reviewer read, by the run's report: `0f89fb0c`, the merge `e4792b1f` and `2411b7b0`.
- CI/merge: merge queue; the merge-group run 51350315765 concluded `success`.
- Halt-answer provenance: none.
- Sonar: the run's 0 is **not re-verified**. `read_open_issues` answers `undecidable` after the merge
  (`head_revision_unavailable`); its analysis revision is the branch head `2411b7b0`.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled; four defects moved to `history.md`; defects and watches opened
- [x] resume anchor updated; `queue-view.md` regenerated

## Follow-Ups

Profile `default`: nothing becomes a spec without the operator's word.

- L3-1 to L3-4: Open Defect in `epic.md`, reported to the operator.
- `HANDLE_RETIRED` must not clear the cookie: Watch, for whichever plan adds token refresh to the extension.
- One compose stack per machine: Watch; it bears on PLAN-10, which runs integration tests throughout.
- PLAN-08's `max_age` allowance: its branch already defaults it to none (`ffb17f83`); verify at its landing.
