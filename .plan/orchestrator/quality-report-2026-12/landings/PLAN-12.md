# Landing Analysis: PLAN-12 — Test stack and guides

epic: quality-report-2026-12
workstream: WS-05
pr: #1113 (merged 2026-12-31T08:03:55Z as `faa2117f`, 50 files)

> Written by the `analyze` pass of 2026-12-31 from the landing message `rb-12-test-stack-and-guides-001.md`, the provider's
> state of the pull request and of `main`, and a three-layer read of `faa2117f`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

All twelve deliverables trace to code. Deliverable 4 (build stamp) has no test, deliverable 1 is only partly pinned.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 (a failed start says what failed) | shipped-modified | `StackStartFailureTest`; real containers for Keycloak only (landing). Dex and Zitadel have the healthy case only, `start-dev-environment.sh` has no test |
| 2 (a failed start leaves nothing running) | shipped-as-specified | `start-integration-container.sh`; the end-to-end start script keeps its containers (L1-2) |
| 3 (a failed screenshot fails no test) | shipped-as-specified | landing; the cause of the protocol error is not found |
| 4 (checks that hold) | shipped-modified | `build-native-if-needed.sh:88-121`; nothing under `src/test` names the script (L2-1) |
| 5 to 9 | shipped-as-specified | traced by the three-layer read |
| 10 (Javadoc) | shipped-as-specified | traced by the three-layer read |
| 11 (two dependencies) | shipped-as-specified | operator's answers in the landing; see L3-1 |
| 12 (one metadata file) | shipped-as-specified | status `preview` on the operator's word |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf, its own, because merged code of one landing is read in depth.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings, one major.
- **Re-read by the orchestrator:** L3-1 to L3-7, L2-1, L2-2. L1-2, L3-8 and the two layer-2 rows without a defect were not re-read
  and are leads.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | Deliverable 11 found no use of `jakarta.validation` and did not look at what else the validator brought: the JAX-RS API | checked | refutes | `quarkus-hibernate-validator-4.0.2.1.pom:94-97` |
| L1-2 | Deliverable 2 names only `start-integration-container.sh`; a failed end-to-end start still leaves Keycloak up on 1090 and 1443 | lead | refutes | `e-2-e-playwright/scripts/start-dev-environment.sh:65` |

**Layer 1 verdict:** findings — 2

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence (file:line) |
|---------|-------|---------|----------------------|
| L2-1 | The stamp-before-build fix has no test; the landing's "each seen to fail first" does not hold for it | checked | `build-native-if-needed.sh:121`, no match under `src/test` |
| L2-2 | Deliverable 1 is pinned for Keycloak only | lead (test file not re-read) | `StackStartFailureTest.java:266` |

**Layer 2 verdict:** findings — 2

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `token-sheriff-validation-quarkus/pom.xml:80-84`; `TokenSheriffProcessor.java:315-318` | A consumer of the extension with no REST stack of its own | `jakarta.ws.rs-api` came with the removed validator and may now be missing, while `CustomAccessLogFilter` and `BearerTokenInterceptor`, which import JAX-RS, are registered unconditionally. The landing's consumer notes name `jakarta.validation` only | major |
| L3-2 | `scripts/lib-docker-compose.sh:100-101` | An application that started once and now hangs | "started" is read from the whole container log, so the fault reads as a port forwarding fault | minor |
| L3-3 | `scripts/start-dev-environment.sh:53-62` | A port that never answers | the wait counts 2 s per round of up to 4 s: it lasts up to twice the limit and prints wrong seconds | minor |
| L3-4 | `scripts/lib-docker-compose.sh:146` | Zitadel | the printed check command drops the `Host` header the wait used | minor |
| L3-5 | `token-sheriff-quarkus-parent/doc/configuration/native-image-configuration.adoc:203` | A reader who copies the command | `additional-build-args` overrides the application line and drops the HTTPS protocols, against line 94 of the same page | minor |
| L3-6 | `scripts/start-integration-container.sh:536-547, 606-617` | A port that accepts and never answers | `curl` without `--max-time` hangs the script and defers the cleanup | minor |
| L3-7 | `token-sheriff-validation-quarkus/pom.xml:71` | — | the client extension declares the JAX-RS API, the validation extension does not (same cause as L3-1) | minor |
| L3-8 | `native-image-configuration.adoc:55` | — | the resource patterns `**/*.json,**/*.yaml` would embed key files | info (lead) |

**Layer 3 not shown by reading:** L3-1: whether an application without any REST stack fails to build or start. Only the direct
dependency POMs were read, not the full tree.

**Layer 3 verdict:** findings — 7

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec, Standing Constraints | the failing test of a defect first | deviates | L2-1 |
| AGENTS.md § Tests | three or more variants are parameterized | deviates | stale-keys test keeps three methods; the landing says why |
| AGENTS.md § Pre-Commit Validation | the integration-test command succeeds | deviates | not run locally (host ports dead); the operator accepted the CI run |
| AGENTS.md § Working Rules | ask before adding a dependency | conforms | operator's answer quoted |
| spec, Standing Constraints | at most 100 changed files | conforms | 50 |

## Minors kept here (no deliverable)

L3-2 to L3-7, L1-2, L2-1, L2-2 (minor), L3-8 (info); files and lines above. `doc/validation/security-reference.adoc:37` and
`doc/validation/faq/keycloak.adoc:26` still cite RFC 7519 for a mandatory `sub` (PLAN-08 owns them).

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- A Dependabot update run for `glob` is red on `main` (update run 52928202313), not caused by this change.
- The cause of the screenshot protocol error is open.

## Routing and Merge Behavior

- Review: 0 open threads (re-read). Two findings in a review body (re-read); "handled" is not re-verified, no disposition
  record survives.
- CI: Maven Build, Integration Tests, End-to-End Tests and Scorecard are green on `main` at `faa2117f`; one Dependabot update run is red.
- Merge: queue. No review covers the last head `d1ddcb3e` (rate limit).
- Sonar: the landing says 0 open; re-read undecidable, the head branch is deleted.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] message archived, plan and row archived
- [x] epic.md and `findings-disposition.md` reconciled

## Follow-Ups

Profile `default`: nothing is staged without the operator's word.

- L3-1 (major): reported to the operator on 2026-12-31; a fix plan on their word.
- Minors: kept in this record.
