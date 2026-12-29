# Landing Analysis: PLAN-11 — Validation extension for Quarkus: close the gaps of the new start and build checks

epic: quality-report-2026-12
workstream: WS-04
pr: #1098 (merged 2026-12-29 as `ca321818`)

> Written by the `analyze` pass of 2026-12-29 from the landing message `rb-11-quarkus-check-gaps-001.md` and the
> orchestrator's own read of the production code at `ca321818`. By reading: no build, no test run. The bodies of the new
> tests were not read.

## Deliverable Fidelity vs Spec

Four of five deliverables are built as specified, one half of deliverable 3 was dropped because its premise is false.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 (L3-1, inherited locator) | shipped-as-specified | `BeanClassFiles.methodsRunBy`, used at `BearerAuthEnforcement.java:317-324`; `BearerAuthGenericSupertypeRefusalBootTest` |
| 2 (L3-2, generic supertypes) | shipped-as-specified | `BeanMethodSignatures.of` is the one rule in `isIntercepted`, `runMethod` and `businessMethods`; `BearerAuthGenericSupertypeBootTest` |
| 3 (method that runs; `Object` exemption) | shipped-modified | `toString()` with `@GET` on an interface is checked (`BearerAuthEnforcement.java:506`). The private superclass method stays a refusal: the message says a booted application shows that ArC does not intercept the default method beside it |
| 4 (L3-3, `.env` names) | shipped-as-specified | `ConfigurationGuard.check` takes the names of every `EnvConfigSource` and of variables of an active profile; `EnvFileStartupTest` |
| 5 (port 0) | shipped-as-specified | `ConfigurationGuard.isOrigin`: no port, or 1 to 65535 |

## Three-Layer Analysis

- **Dispatch:** inline. Six production files, read in full or as a diff.
- **Layer 1 (specified):** finding — 1, corrected by the run: the premise on the private superclass method was wrong.
- **Layer 2 (implemented):** every deliverable traces to code and to a test by name. No file of the diff is unexplained.
- **Layer 3 (correct):** no defect found by reading. Read with intent to break it: a covariant override (the bridge
  counts as override), a locator in a lambda (private synthetic methods are listed), an interface default beside a
  private method, an override that calls `super`, a class without a class file (errs on the side of a refusal).

## Minors kept here (no deliverable)

| Finding | Severity |
|---------|----------|
| The advice "neither final nor private" is wrong for a package-visible method inherited across packages; make it public or protected | minor |
| Packages of the same name in two class loaders are treated as one, as before | info |
| Not seen by the scan: a constructor reference, an instance inside another object. VALIDATION-11.3 names the limits | info |
| `https://host:` with an empty port is accepted as public origin | info |
| README and requirements do not name the split-package limit | info |
| L3-4 of PLAN-02 (a path can imitate status and duration inside its own access log line) stays open | minor |

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- Two routed integration runs were killed for memory (exit 137): the build server does not pass the limits of the caller's
  environment to the build. The run of PLAN-05 met the same on the same day. Only an in-process run applies them.

## Routing and Merge Behavior

- Review: 0 open threads. One finding in a review body; the message says it is handled, the gate cannot re-verify that
  because dispositions are not kept.
- CI: all checks of #1098 are green, re-read on 2026-12-29. The message says the four runs on `main` are green as well.
- Sonar: the message says 0 open new findings; not re-read.

## Reconciliation Actions

- [x] row `status`, `pr`, `landing` and `plan_marshall_plan_id` stamped; message and plan archived
- [x] epic.md and `findings-disposition.md` reconciled; L3-1 to L3-3 closed
- [x] staged specs re-read where they cite a file of #1098

## Follow-Ups

- PLAN-10: the check for unknown `sheriff.client` keys follows the environment rule of #1098 (note at deliverable 18).
- PLAN-10: `SessionRecordTest.shouldDifferInEveryComponent` can fail by chance (note; the test directory is declared there).
- Every staged spec: how to start the integration-test command so that the memory limits apply (note).
- For the operator: an issue at ArC (`open-decisions.md`, "Not in any plan").
- Hand-off to API Sheriff, Audit Notary and the NiFi extensions: the consumer-visible changes are listed in the archived
  message, section "Behaviour a consumer can notice".
