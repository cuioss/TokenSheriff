# Landing Analysis: PLAN-07 — Quarkus validation extension: Dev UI, tests, guides and the test stack

epic: quality-report-2026-12
workstream: WS-04
pr: #1106 (merged 2026-12-30 as `052a659e`)

> Written by the `analyze` pass of 2026-12-30 from the landing message `rb-07-quarkus-dev-ui-tests-guides-001.md`, the findings
> 002 and 003 of the same sender, one read-only review and the orchestrator's own re-read. By reading, at `150d7497`: no build,
> no test run.

## Deliverable Fidelity vs Spec

26 of 34 deliverables are built (94 files). Eight were left out at the limit of 100 files, as the spec says.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 to 10 (parts A to C) | shipped-as-specified | Dev UI service and components, Jest and browser tests, resolver tests |
| 11 | not started on `main` | a patch exists, never run: `.plan/temp/rb-07-quarkus-dev-ui-tests-guides/deliverable-11.patch` in the main checkout |
| 12 to 22 (parts D to F) | shipped-as-specified, except the points below | health checks, metrics guide and dashboard, integration specs |
| 23 to 29 (parts G, H) | dropped here, open on `main` | README and guide samples, Javadoc, dependencies, extension metadata |
| 30 to 34 (part I) | shipped-as-specified, except L3-2 | scripts, loopback ports, images by digest |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf. The orchestrator re-read every point below at its lines.
- **Layer 1 (specified):** clean, read with the Re-Grounding Notes.
- **Layer 2 (implemented):** findings — 2 (L2-1, L2-2). No file of the diff is unexplained.
- **Layer 3 (correct):** findings — 6. None in code a consumer runs, except the wording L3-5.

| Id | File:line | What | Severity |
|----|-----------|------|----------|
| L3-1 | `e-2-e-playwright/utils/test-logger.js:144` | Older than this plan. The screenshot before each test has no `catch`, so a failed picture fails the test. This is what dropped #1107 out of the merge queue. Why the capture fails is not established | major |
| L3-2 | `build-native-if-needed.sh:140` | Inputs are compared with the time the executable was written, the end of the build. A source changed during the build is older, so a stale executable is reused | minor |
| L3-3 | `HealthCheckResponsivenessIT.java:88` | No HTTP timeout: in the sequential test a request that never answers hangs the run | minor |
| L3-4 | `TokenSheriffDevUIRuntimeServiceTest.java:129` | The oversized token has no dots, so it is refused as malformed even without the size limit: the test cannot fail for what it names | minor |
| L3-5 | `TokenSheriffDevUIRuntimeService.java:293` | "At least one issuer has no usable keys" also for stale keys that are still used under `max-staleness` | info |
| L3-6 | `.github/dependabot.yml:36` | Older than this plan. The `docker` entry names a directory without a Dockerfile, so its run is red and three pinned base images get no updates | minor |
| L2-1 | `jest.setup-dom.js`, `devui-implementation.adoc:168` | Test helpers without a user, still documented | minor |
| L2-2 | `ValidationMetrics.java:88` | `errorsSince` with one argument has no caller | minor |

## Findings of the sender, checked on `main`

| Finding | Verdict |
|---------|---------|
| `start-integration-container.sh:277-280`: a dead host port is reported as a Keycloak that did not start | confirmed; the browser tests have the same wait |
| The same script: no `exit 1` after `up` stops the containers, and the stop execution of the `pom.xml` is not reached | confirmed |
| `AccessTokenCache.enforceSize` can evict the entry it has just stored (validation module) | taken from the message, not re-read |
| Without `default-key-id` the default JWE key follows the order of the property names, not the written one | taken from the message, not re-read |

The message 003 names the first two high priority on the user's word and replaces 002.

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- Host port 1090 of the build machine answers nothing since its restart on 2026-12-30. Neither the integration tests nor the
  browser tests can start there, for any plan, until Rancher Desktop or WSL is restarted.

## Routing and Merge Behavior

- Review: 0 open threads, 0 findings in review bodies (re-read). CI: green in the pull request and in the queue.
- The operator chose to merge on the CI runs, because the local command could not run at the head (as the message reports).
- Sonar: the message says 0 open new findings; not re-read.

## Reconciliation Actions

- [x] row `status`, `pr`, `landing` and `plan_marshall_plan_id` stamped; messages and plan archived
- [x] `findings-disposition.md`: 31 findings fixed, 12 stay open; `epic.md` reconciled
- [x] staged specs re-read where they cite a changed file

## Follow-Ups

- For a follow-up plan, on the operator's word: deliverables 11 and 23 to 29, the two defects of the start script, L3-1 to L3-5,
  L2-1, L2-2.
- PLAN-03 (note): L3-6, its deliverables own `dependabot.yml`.
- PLAN-04 or PLAN-06 (note at the cleanup): the cache eviction and the JWE key order.
