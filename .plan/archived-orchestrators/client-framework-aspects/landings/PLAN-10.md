# Landing Analysis: PLAN-10 — `token-sheriff-bff-quarkus`: Keycloak integration tests, native image, integrator's guide

epic: client-framework-aspects
workstream: WS-04
pr: #1042 (https://github.com/cuioss/TokenSheriff/pull/1042), merged through the merge queue as `d4856a4e` on 2026-12-24

> Landing record for one shipped plan. Written 2026-12-24 by the `analyze` verb (inbox scan, message
> `rb-10-bff-integration-native-and-docs-001.md`) after checking the run's claims against git, the CI abstraction and the merged
> code. The run's own report is a lead, not a fact. Run with `/land-spec`.

Paths: `G` is `doc/bff/integrator-guide.adoc`; `IT/` is `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`.

## Deliverable Fidelity vs Spec

Spec: `plans/archive/PLAN-10-bff-integration-native-and-docs.md`. Evidence: `git show d4856a4e` (41 files, +3642 −19). No production
Java of the extension changed.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Integration-test wiring | shipped-modified | the client `bff-client` is static in the realm file, because the application's client id is configuration |
| 2. IT suite | shipped-as-specified | eight `Bff*SpecIT` classes; the `503` applies to the total bound only, a source at its own bound loses its oldest login |
| 3. Native proof | shipped-as-specified | `integration-tests / test` passed on the pull request and in the merge queue |
| 4. Guide and configuration reference | partial | complete in scope, five diagrams, snippets equal the tagged regions; wrong or missing content: L3-1, L2-1 to L2-3 |
| 5. ADR-0033 CI follow-up | shipped-as-specified | integration tests 8.4 minutes after, 5.8 to 7.4 before; trigger is about 20 |
| 6. PLAN-20 L3-1 to L3-4 | shipped-as-specified | documents agree with `SessionStepUp` and `StepUpResultVerifier`; the image tag is pinned in both start executions |

## Three-Layer Analysis

The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf (`execution-context-level-3`, `orchestrator.analyze`) — reason: the workflow asks for one per landing.
- **Re-read by the orchestrator** at `d4856a4e`: L3-1 to L3-3, L2-1 to L2-7. Also checked by the orchestrator: links, image targets and SVGs,
  snippets against the tagged regions, review threads, merge-queue runs, Sonar gate.
- **Verdict:** layer 1 clean; layer 2 findings (3 major, 4 minor or info); layer 3 findings (1 major, 2 minor).

### Layer 1 — Specified

Two premises of the spec were wrong and the run said so: no generator for the configuration reference exists, and only the total bound of
the pending-login store answers `503`. **Layer 1 verdict:** clean.

### Layer 2 — Implemented

| Finding | Claim | Evidence |
|---------|-------|----------|
| L2-1 (major) | The "minimal working configuration" does not work alone: it has no `sheriff.token.issuers.*` entry. The prose asks for one, without a snippet and without saying that an expected audience, or audience validation switched off, is mandatory. The reference's minimal configuration does not mention it. The table of start failures has neither message | `G:127-162`, `quarkus-config-doc.adoc` § Minimal Configuration, `IssuerConfig.java:1023-1030`, `IssuerConfigResolver.java:110` |
| L2-2 (major) | The recipe without the extension leaves out the token refresh (`SessionRefreshCoordinator.refreshIfDue`), so sessions built by it are never refreshed and groups never change. It also calls the pending-login store the reader's work although the client ships one, and does not say to emit the headers `recordAccess` returns | `G:665-678`, `SessionGate.java:159`, `SessionCookieBinding.java:95` |
| L2-3 (major) | "The tokens stay on the server" is false for a logout: the answer hands the front end an address with the raw ID token as `id_token_hint`. That is standard; the sentence is wrong. Also in the components diagram and `doc/bff/threat-model.adoc:34` | `G:23-24`, `EndSessionFlow.java:148-151`, `BffEndpoints.java:282` |
| L2-4 (minor) | Stale: `doc/README.adoc:35` calls the extension "under construction and not ready for use"; `doc/client/threat-model.adoc:549-550` says its threat model is not written; `doc/session/architecture.adoc:26` and `doc/session/threat-model.adoc:30` say "later" | — |
| L2-5 (minor) | The step-up test's comment says it fails when Keycloak does not ask for credentials. The helper accepts a direct redirect; only the `auth_time` check would notice | `BffStepUpSpecIT.java:68-69`, `BffBrowser.java:162-165` |
| L2-6 (info) | "In every other case 204" leaves out a provider without an end-session endpoint and the `500` of a failed logout; one start-failure message reads differently | `G:326`, `LogoutStep.java:151`, `BffProblem.java:68`, `BffConfigMapper.java:176` |
| L2-7 (info) | Nothing guards the guide's snippets against drift; no integration test asks for `acr_values` (both reported by the run) | — |

**Layer 2 verdict:** findings — 7

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `IT/.../bff/BffApplicationResource.java:125-134`, quoted at `G:395-409` | `GET /bff-app/sensitive` without `confirmed-after`, or with `0` | the example's step-up check takes its threshold from the caller, so the protected action is served without a step-up; a reader who copies it ships that | major |
| L3-2 | `G:354-356` | a front end on another origin, listed as trusted | the guide does not mention CORS, without which the browser blocks the calls, nor that a step-up cannot be started from there | minor |
| L3-3 | `G:597-599` | several replicas, routed by a hash of the session cookie | at the callback there is no session cookie yet, and a step-up replaces it; the affinity has to be the load balancer's own | minor |

The leaf rated L3-1 a blocker. Recorded as major: it is an example in a guide and in a test application, no production code, and not released.

**Layer 3 not shown by reading:** whether the login test's "return address stays here" check can fail when Keycloak offers PAR; what the
start does without any issuer entry; an exported `DOCKER_IMAGE_TAG` losing against the pinned one.

**Layer 3 verdict:** findings — 3

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `CLAUDE.md` § Git Workflow | merge queue, green checks, comments answered and resolved | conforms | 5 of 5 threads resolved, merge-group runs green |
| `AGENTS.md` | the documentation hub is accurate | deviates | L2-4 |
| `AGENTS.md` | HTTPS for all integration tests | conforms | `BffBrowser.java` |

## Metrics and Anomalies

- Tokens: `unknown`; `land-spec` measures none. The landing check names nothing else as missing.
- Anomalies: the first pre-commit run hit its time limit; the capacity test adds about 65 seconds to every integration-test run.

## Routing and Merge Behavior

- Review: CodeRabbit reviewed `09c342d8`, 5 inline findings and 2 in the review body, all fixed or answered. **No reviewer read `f6cac132`**, the last commit.
- `review-gate` re-read: 0 open threads. Its body count is 0 where the run counted 2 by hand; both were answered.
- Sonar: quality gate OK on the pull request. The count of open issues (0) is the run's own figure.
- No collision with another plan. Branch and worktree are gone.

## Reconciliation Actions

- L3-1 to L3-3 and L2-1 to L2-7 folded into PLAN-21, deliverables 8 and 9.
- Recorded without a plan: with the step-up on, a callback that belongs to no started login answers `401 no-session` instead of `400`. It is
  documented in the guide and refuses either way.
